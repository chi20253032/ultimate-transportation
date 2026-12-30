package dev.ut.infra;

import dev.ut.infra.OwnLine.Node;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Laying a line with the track tool: every click adds a point, and the track through the points shows at once.
 * Each player has one line in the making. Everything is decided here, on the server.
 */
public final class TrackDrafts {
    public static final TrackDrafts INSTANCE = new TrackDrafts();

    private static final double NEAREST = 4.0;
    private static final double FARTHEST = 256.0;
    /** Two platforms need this much track between them. */
    private static final double STATION_GAP = 34.0;
    private static final double LONGEST = 20_000.0;
    private static final int MOST_LINES = 60;

    /** A line in the making; {@code id} is the finished line it changes, or empty for a new one. */
    public record Draft(String id, List<Node> nodes, InfraManager.Fork fork) {
        Draft(String id, List<Node> nodes) {
            this(id, nodes, null);
        }
    }

    /** How much track (m) a branch shares with the line it leaves, so that it swings out like at a switch. */
    private static final double SHARED = 14;

    private final Map<UUID, Draft> drafts = new HashMap<>();
    private int version;

    private TrackDrafts() {
    }

    public void clear() {
        drafts.clear();
        version++;
    }

    public Draft of(UUID player) {
        return drafts.get(player);
    }

    /** Goes up with every change, so that players are sent only what changed. */
    public int version() {
        return version;
    }

    private void set(UUID player, Draft draft) {
        if (draft == null) drafts.remove(player);
        else drafts.put(player, draft);
        version++;
    }

    private static void say(ServerPlayer player, String text) {
        player.sendOverlayMessage(Component.literal(text));
    }

    /** How far along the way to the first clicked point a branch has more points of its own. */
    private static final double[] SWING = {0.15, 0.35, 0.6};

    /**
     * Points on an even curve that leaves the other line in its direction. Without them the track would first
     * swing to the wrong side, onto the platform, and then turn too sharply.
     */
    private static List<Vec3> swingOut(Vec3 before, Vec3 lead, Vec3 to) {
        double dx = lead.x - before.x, dz = lead.z - before.z, d = Math.max(1e-6, Math.hypot(dx, dz));
        dx /= d;
        dz /= d;
        double cx = to.x - lead.x, cz = to.z - lead.z, l = Math.max(1e-6, Math.hypot(cx, cz));
        // It arrives leaning over the straight way as much as it left it.
        double dot = 2 * (cx * dx + cz * dz) / l, ex = dot * cx / l - dx, ez = dot * cz / l - dz;
        List<Vec3> out = new ArrayList<>();
        for (double u : SWING) {
            double u2 = u * u, u3 = u2 * u, a = 2 * u3 - 3 * u2 + 1, b = u3 - 2 * u2 + u, c = 3 * u2 - 2 * u3, e = u3 - u2;
            out.add(new Vec3(a * lead.x + b * l * dx + c * to.x + e * l * ex, lead.y + (to.y - lead.y) * u, a * lead.z + b * l * dz + c * to.z + e * l * ez));
        }
        return out;
    }

    private static List<Node> with(List<Node> nodes, Node node) {
        List<Node> out = new ArrayList<>(nodes);
        out.add(node);
        return out;
    }

    /** The name for the next station: "3番駅" after two of them. */
    private static String stationName(List<Node> nodes) {
        for (int i = 1; ; i++) {
            String name = i + "番駅";
            if (nodes.stream().noneMatch(n -> n.station().equals(name))) return name;
        }
    }

    /** A click of the tool on the ground. */
    public void click(ServerPlayer player, Vec3 at, boolean station) {
        UUID who = player.getUUID();
        Draft draft = drafts.get(who);
        InfraManager infra = InfraManager.INSTANCE;
        if (draft == null) {
            InfraManager.Spot spot = infra.spotNear(at, 3.0);
            OwnLine line = spot != null && spot.own() ? infra.ownLine(spot.lineId()) : null;
            if (line != null) {
                if (!line.ring() && spot.at().distanceTo(line.nodes().getLast().at()) < 4) {
                    set(who, new Draft(line.id(), line.nodes()));
                    say(player, "「" + line.name() + "」の終わりから続けます。");
                } else if (!line.ring() && spot.at().distanceTo(line.nodes().getFirst().at()) < 4) {
                    set(who, new Draft(line.id(), line.nodes().reversed()));
                    say(player, "「" + line.name() + "」の始まりから続けます。");
                } else if (infra.forkNear(spot.at()) != null) {
                    InfraManager.Fork fork = infra.forkNear(spot.at());
                    OwnLine from = infra.ownLine(fork.lineId());
                    Node first = from.nodes().stream().filter(n -> n.station().equals(fork.station())).findFirst().orElseThrow();
                    set(who, new Draft("", List.of(first), fork));
                    say(player, "「" + from.name() + "」の" + fork.station() + "から支線を始めます。次の場所（" + (int) STATION_GAP + " m より先）を右クリック。");
                } else if (station) {
                    say(player, addStation(player.level(), line, spot.at()));
                } else {
                    say(player, "「" + line.name() + "」の途中です。しゃがんで右クリックすると、ここに駅ができます。");
                }
                return;
            }
            if (infra.ownLines().size() >= MOST_LINES) {
                say(player, "線路は" + MOST_LINES + "本までです。");
                return;
            }
            set(who, new Draft("", List.of(new Node(at, "1番駅"))));
            say(player, "1番駅を置きました。次の場所を右クリック。しゃがんで右クリックすると駅になります。");
            return;
        }
        if (draft.fork() != null && draft.nodes().size() == 1) {
            Vec3 lead = infra.leadFrom(draft.fork(), at, SHARED), from = draft.nodes().getFirst().at();
            if (lead == null || Math.hypot(at.x - from.x, at.z - from.z) < STATION_GAP || Math.hypot(at.x - lead.x, at.z - lead.z) > FARTHEST) {
                say(player, "支線は、駅から " + (int) STATION_GAP + " m より先、線路ののびている向きへ始めてください。");
                return;
            }
            List<Node> nodes = with(draft.nodes(), new Node(lead, ""));
            for (Vec3 p : swingOut(infra.leadFrom(draft.fork(), at, SHARED - 1), lead, at)) nodes.add(new Node(p, ""));
            tryNode(player, draft, nodes, new Node(at, station ? stationName(draft.nodes()) : ""));
            return;
        }
        Node first = draft.nodes().getFirst(), last = draft.nodes().getLast();
        double gap = Math.hypot(at.x - last.at().x, at.z - last.at().z);
        if (draft.fork() == null && draft.nodes().size() > 1 && Math.hypot(at.x - first.at().x, at.z - first.at().z) < NEAREST) {
            // Back at the beginning: the line becomes a ring.
            if (draft.nodes().size() < 3) {
                say(player, "輪にするには、もう1か所まわり道をしてから始まりの駅を右クリックしてください。");
            } else if (gap > FARTHEST) {
                say(player, "始まりの駅まで遠すぎます（" + Math.round(gap) + " m）。" + Math.round(FARTHEST) + " m までで区切ってください。");
            } else {
                player.sendSystemMessage(Component.literal(finish(player, true)));
            }
            return;
        }
        if (gap < NEAREST) {
            if (station && !last.isStation()) {
                List<Node> nodes = new ArrayList<>(draft.nodes());
                nodes.removeLast();
                tryNode(player, draft, nodes, new Node(last.at(), stationName(nodes)));
            } else {
                say(player, "近すぎます。もう少し先を右クリックしてください。");
            }
            return;
        }
        if (gap > FARTHEST) {
            say(player, "遠すぎます（" + Math.round(gap) + " m）。" + Math.round(FARTHEST) + " m までで区切ってください。");
            return;
        }
        tryNode(player, draft, draft.nodes(), new Node(at, station ? stationName(draft.nodes()) : ""));
    }

    private void tryNode(ServerPlayer player, Draft draft, List<Node> before, Node node) {
        List<Node> nodes = with(before, node);
        if (nodes.size() > OwnLine.MAX_NODES) {
            say(player, "1本の線路に置ける点は" + OwnLine.MAX_NODES + "個までです。空に向けて右クリックすると完成します。");
            return;
        }
        String trouble = node.isStation() ? stationTrouble(nodes, false) : null;
        if (trouble != null) {
            say(player, trouble);
            return;
        }
        TrackCurve.Curve curve = OwnLine.curve(nodes, false);
        double length = length(curve);
        if (length > LONGEST) {
            say(player, "1本の線路は " + Math.round(LONGEST / 1000) + " km までです。");
            return;
        }
        set(player.getUUID(), new Draft(draft.id(), nodes, draft.fork()));
        StringBuilder sb = new StringBuilder(node.isStation() ? node.station() + "を置きました。" : nodes.size() + "点め。");
        sb.append("全長 ").append(Math.round(length)).append(" m");
        if (curve.steepest() > 0.08) sb.append("（急な坂 ").append(Math.round(curve.steepest() * 100)).append("%）");
        if (curve.tightest() < 20) sb.append("（急カーブ 半径").append(Math.round(curve.tightest())).append(" m）");
        sb.append("。空に向けて右クリックで完成、しゃがんで空に右クリックでひとつ戻す");
        if (nodes.size() > 2) sb.append("、始まりの駅を右クリックで輪になる");
        sb.append("。");
        say(player, sb.toString());
    }

    private static double length(TrackCurve.Curve curve) {
        double length = 0;
        for (int i = 1; i < curve.points().size(); i++) length += curve.points().get(i).flat(curve.points().get(i - 1));
        return length;
    }

    /** Why the last node cannot be a station, or null when it can. */
    private static String stationTrouble(List<Node> nodes, boolean ring) {
        TrackCurve.Curve curve = OwnLine.curve(nodes, ring);
        double[] at = new double[nodes.size()];
        double arc = 0;
        for (int i = 1, node = 0; i < curve.points().size(); i++) {
            arc += curve.points().get(i).flat(curve.points().get(i - 1));
            while (node < at.length && curve.nodeIndex()[node] <= i) {
                if (curve.nodeIndex()[node] == i) at[node] = arc;
                node++;
            }
        }
        double before = Double.NEGATIVE_INFINITY;
        if (ring) {
            if (nodes.stream().filter(Node::isStation).count() < 2) return "輪にするには駅が2つ以上いります。しゃがんで右クリックすると駅になります。";
            for (int i = 0; i < at.length; i++) if (nodes.get(i).isStation()) before = at[i] - arc;
        }
        for (int i = 0; i < at.length; i++) {
            if (!nodes.get(i).isStation()) continue;
            if (at[i] - before < STATION_GAP) return "駅と駅の間は " + Math.round(STATION_GAP) + " m 以上あけてください。";
            before = at[i];
        }
        return null;
    }

    /** A click into the air: the line is done, or, sneaking, the last point goes. */
    public void air(ServerPlayer player, boolean undo) {
        UUID who = player.getUUID();
        Draft draft = drafts.get(who);
        if (draft == null) return;
        if (undo) {
            if (draft.nodes().size() <= 1) {
                set(who, null);
                say(player, "線路づくりをやめました。");
            } else {
                // The shared piece at the beginning of a branch goes with the first point behind it.
                int left = draft.fork() != null && draft.nodes().size() == 3 + SWING.length ? 1 : draft.nodes().size() - 1;
                set(who, new Draft(draft.id(), draft.nodes().subList(0, left), draft.fork()));
                say(player, "ひとつ戻しました（残り" + left + "点）。");
            }
            return;
        }
        String result = finish(player);
        player.sendSystemMessage(Component.literal(result));
    }

    public String cancel(ServerPlayer player) {
        if (drafts.get(player.getUUID()) == null) return "作りかけの線路はありません。";
        set(player.getUUID(), null);
        return "作りかけの線路を消しました。";
    }

    public String finish(ServerPlayer player) {
        return finish(player, false);
    }

    /** @param ring joins the end to the beginning, so that trains run round and round */
    private String finish(ServerPlayer player, boolean ring) {
        UUID who = player.getUUID();
        Draft draft = drafts.get(who);
        if (draft == null) return "作りかけの線路はありません。";
        List<Node> nodes = new ArrayList<>(draft.nodes());
        if (nodes.size() < 2) return "まだ駅がひとつです。次の場所を右クリックしてから完成させてください。";
        // A line ends at a station, so that trains can turn back there.
        Node last = nodes.getLast();
        if (!ring && !last.isStation()) {
            nodes.removeLast();
            nodes.add(new Node(last.at(), stationName(nodes)));
        }
        String trouble = stationTrouble(nodes, ring);
        if (trouble != null) return "完成できません。" + trouble;
        InfraManager infra = InfraManager.INSTANCE;
        OwnLine before = draft.id().isEmpty() ? null : infra.ownLine(draft.id());
        OwnLine line;
        if (before != null) {
            line = before.withNodes(nodes);
            infra.clearStations(player.level(), before.id());
        } else {
            String id = infra.freeLineId();
            int number = Integer.parseInt(id.substring(4));
            line = new OwnLine(id, "路線" + number, OwnLine.COLORS[(number - 1) % OwnLine.COLORS.length], nodes, false);
        }
        if (ring) line = line.closed();
        infra.putLine(line);
        infra.buildStations(player.level(), line.id());
        set(who, null);
        int blocks = inTheWay(player.level(), line, false);
        long stations = nodes.stream().filter(Node::isStation).count();
        return "「" + line.name() + "」" + (ring ? "が輪になりました" : "ができました") + "：駅 " + stations + "、全長 " + Math.round(length(line.curve())) + " m。"
                + (blocks > 0 ? "線路の上に " + blocks + " 個のブロックがあり、電車が止まります。道具を空に向けて右クリックし「じゃまなブロックを掘る」を押してください。" : "")
                + "道具を空に向けて右クリックすると、電車を走らせたり名前を変えたりできます。";
    }

    /** Puts a new station into a finished line. */
    public String addStation(ServerLevel world, OwnLine line, Vec3 at) {
        InfraManager infra = InfraManager.INSTANCE;
        TrackCurve.Curve curve = line.curve();
        int nearest = 0;
        for (int i = 0; i < curve.points().size(); i++) {
            TrackCurve.Point p = curve.points().get(i), q = curve.points().get(nearest);
            if (Math.hypot(p.x() - at.x, p.z() - at.z) < Math.hypot(q.x() - at.x, q.z() - at.z)) nearest = i;
        }
        // The last points of a ring lie at its first station.
        if (line.ring() && nearest > curve.points().size() - 4) nearest = 0;
        int after = 0;
        while (after + 1 < curve.nodeIndex().length && curve.nodeIndex()[after + 1] <= nearest) after++;
        List<Node> nodes = new ArrayList<>(line.nodes());
        TrackCurve.Point p = curve.points().get(nearest);
        Node station = new Node(new Vec3(p.x(), p.y(), p.z()), stationName(nodes));
        // On top of a clicked point, that point becomes the station.
        if (nearest - curve.nodeIndex()[after] < 3) {
            if (nodes.get(after).isStation()) return "ここはもう駅です。";
            nodes.set(after, station);
        } else {
            nodes.add(after + 1, station);
        }
        String trouble = stationTrouble(nodes, line.ring());
        if (trouble != null) return trouble;
        infra.clearStations(world, line.id());
        infra.putLine(line.withNodes(nodes));
        infra.buildStations(world, line.id());
        return "「" + line.name() + "」に" + station.station() + "を作りました。";
    }

    /** Half the width (m) and the height (m) a train needs free. */
    private static final double FREE_HALF = 1.6;
    private static final int FREE_HIGH = 5;

    /**
     * Counts the blocks a train on this line would run into, and with {@code dig} takes them away. Where water
     * would come in, glass keeps it out. Only the part of the world that is loaded is looked at.
     */
    public int inTheWay(ServerLevel world, OwnLine line, boolean dig) {
        java.util.LinkedHashSet<BlockPos> way = new java.util.LinkedHashSet<>();
        List<TrackCurve.Point> points = line.curve().points();
        for (int i = 0; i + 1 < points.size(); i++) {
            TrackCurve.Point a = points.get(i), b = points.get(i + 1);
            double flat = Math.max(1e-6, a.flat(b)), sx = (b.z() - a.z()) / flat, sz = -(b.x() - a.x()) / flat;
            for (double t = 0; t < 1; t += 0.25) {
                double x = a.x() + (b.x() - a.x()) * t, y = a.y() + (b.y() - a.y()) * t, z = a.z() + (b.z() - a.z()) * t;
                for (double side = -FREE_HALF; side <= FREE_HALF; side += 0.4) {
                    // The bed itself may stand in the ground: what counts is what a train would hit.
                    int from = (int) Math.floor(y + 0.4);
                    for (int dy = 0; dy < FREE_HIGH; dy++) {
                        way.add(new BlockPos((int) Math.floor(x + sx * side), from + dy, (int) Math.floor(z + sz * side)));
                    }
                }
            }
        }
        List<BlockPos> hit = new ArrayList<>();
        for (BlockPos pos : way) {
            if (!world.isLoaded(pos)) continue;
            BlockState state = world.getBlockState(pos);
            if (state.isAir() || state.getDestroySpeed(world, pos) < 0) continue;
            // A chest and the like is in the way, but what is in it is not to be lost: that one is left to the player.
            if (dig && state.hasBlockEntity()) continue;
            boolean wet = !state.getFluidState().isEmpty();
            if (wet || !state.getCollisionShape(world, pos).isEmpty()) hit.add(pos);
        }
        if (dig) {
            for (BlockPos pos : hit) {
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                    BlockPos next = pos.relative(d);
                    if (!way.contains(next) && !world.getFluidState(next).isEmpty()) {
                        world.setBlock(next, Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
            for (BlockPos pos : hit) world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return hit.size();
    }
}
