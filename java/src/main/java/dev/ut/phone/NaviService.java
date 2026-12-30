package dev.ut.phone;

import dev.ut.block.UtBlocks;
import dev.ut.network.DestinationListPayload;
import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Server side of the car navigation (improvement session 3, team N;
 * guidance strengthened in session 4).
 *
 * Everything is computed from the road autopilot's PUBLIC API
 * ({@link RoadDriveManager#isDriving}, {@code activeRoutePoints},
 * {@code computeDestinations}, {@code planPreviews}, {@code startDrive},
 * {@code cancel}) — this class never reaches into the planner's
 * internals. Guidance figures are derived from the remaining route
 * polyline the autopilot itself reports:
 *
 *  - remaining distance: the polyline length from the vehicle's
 *    current position through the remaining waypoints (along the
 *    route, never straight-line);
 *  - ETA: remaining / the driver's recent average speed (an EMA of
 *    the actual speed sampled every snapshot), falling back toward
 *    60 % of the vehicle's top speed only while the EMA is still
 *    near zero (e.g. just departed or stuck);
 *  - next turn: the first route vertex whose segment bearing changes
 *    by >= 30 degrees, with the along-route distance to it; the
 *    following instruction ("thenTurn") is the next such vertex, or
 *    "到着" when no further turn remains;
 *  - arrival: when a drive ends, the vehicle's distance to the last
 *    known target decides between the "arrived" and "ended" states,
 *    which stay visible until the next drive starts;
 *  - rerouting: flagged for one snapshot when the remaining route
 *    visibly changed (remaining distance grew, or the route's middle
 *    jumped) — the observable signature of an autopilot replan.
 *
 * The destination list merges the player's favourites and recent
 * destinations (session-scoped, kept here) ahead of the freshly
 * computed candidates, and unreachable entries carry the planner's
 * failure reason so the UI can say WHY, not just "no".
 *
 * Players subscribe by opening the navi screen ("open"); while
 * subscribed they receive a fresh snapshot every 10 ticks from
 * {@link #tick} (driven by PhoneService's per-tick watcher hook, so
 * no extra tick registration was needed). "go" applies exactly the
 * same authority checks as the destination map's DriveGo handler:
 * seat-0 driver of a road vehicle, key for a locked vehicle, and no
 * departures from a taxi (taxi rides are dispatched from the phone).
 */
public final class NaviService {
    private NaviService() {
    }

    /** Max route points per snapshot (long routes are downsampled). */
    private static final int MAX_ROUTE_POINTS = 400;
    /** Bearing change at a route vertex that counts as a turn. */
    private static final double TURN_MIN_ANGLE_DEG = 30.0;
    /** A turn closer than this is treated as "being turned now" and skipped. */
    private static final double TURN_MIN_AHEAD_M = 4.0;
    /** Two turns closer together than this read as one manoeuvre. */
    private static final double TURN_MIN_GAP_M = 15.0;
    /** Distance to the target at drive end that still counts as arrival. */
    private static final double ARRIVAL_RADIUS_M = 20.0;
    /** How many recent destinations the navi remembers per player. */
    private static final int MAX_RECENTS = 3;

    private static final Set<UUID> subscribers = new HashSet<>();
    private static final Map<UUID, List<RoadDriveManager.Destination>> lastDestinations =
            new HashMap<>();
    private static final Map<UUID, String> driveLabels = new HashMap<>();
    private static final Map<UUID, Boolean> wasDriving = new HashMap<>();
    private static final Map<UUID, List<RoadDriveManager.Destination>> favorites =
            new HashMap<>();
    private static final Map<UUID, List<RoadDriveManager.Destination>> recents =
            new HashMap<>();
    private static final Map<UUID, DriveStats> stats = new HashMap<>();
    private static int tickCounter;

    /** Per-player guidance bookkeeping across snapshots of one drive. */
    private static final class DriveStats {
        double emaSpeed = -1;      // m/s; -1 = no samples yet this drive
        double prevRemaining = -1; // remaining distance at the last snapshot
        long prevRouteKey;         // coarse hash of the last route polyline
        Vec3 prevMid;             // middle point of the last route polyline
        Vec3 lastTarget;          // last known target point while driving
        double lastRemaining;      // last remaining distance while driving
        String endState = "";      // "arrived" / "ended" once a drive is over
        boolean manualStop;        // the last drive was stopped from the navi
    }

    // ------------------------------------------------------------------
    // Requests from the client
    // ------------------------------------------------------------------

    public static void handleAction(MinecraftServer server, ServerPlayer player,
                                    NaviRequestPayload payload) {
        switch (payload.action()) {
            case "open" -> {
                subscribers.add(player.getUUID());
                send(server, player, true, "");
            }
            case "close" -> {
                subscribers.remove(player.getUUID());
                wasDriving.remove(player.getUUID());
                // A later "go" must not act on a list the player can
                // no longer see; "open"/"list" rebuild it.
                lastDestinations.remove(player.getUUID());
            }
            case "list" -> send(server, player, true, "");
            case "go" -> go(server, player, payload.index());
            case "stop" -> stop(server, player);
            case "fav" -> fav(server, player, payload.index());
            default -> {
            }
        }
    }

    private static void go(MinecraftServer server, ServerPlayer player, int index) {
        String refusal = null;
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (v == null) {
            refusal = "車両に乗っていません。";
        } else if (!Integer.valueOf(0).equals(v.riders.get(player.getUUID()))) {
            refusal = "カーナビからの出発は運転席でのみできます。";
        } else {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"road".equals(def.category())) {
                refusal = "カーナビは道路車両用です。";
            } else if (TaxiService.TAXI_DEF.equals(v.definitionId)) {
                refusal = "タクシー乗車中はスマホのタクシータブで行き先を指定してください。";
            } else if (v.locked && !UtBlocks.hasKey(player, v.uuid)) {
                refusal = "施錠されています。対応する車両キーが必要です。";
            }
        }
        if (refusal != null) {
            player.sendSystemMessage(Component.literal(refusal));
            send(server, player, false, refusal);
            return;
        }
        List<RoadDriveManager.Destination> dests = lastDestinations.get(player.getUUID());
        if (dests == null || index < 0 || index >= dests.size()) {
            // No (or stale) list: answer with a fresh one instead of departing.
            send(server, player, true, "先に目的地リストを取得してください。");
            return;
        }
        RoadDriveManager.Destination dest = dests.get(index);
        VehicleManager.INSTANCE.cancelParkAssist(v.uuid);
        String result = RoadDriveManager.INSTANCE.startDrive(server, player, v, dest);
        if (result != null && result.startsWith("自動運転を開始しました")) {
            driveLabels.put(player.getUUID(), dest.label());
            recordRecent(player.getUUID(), dest);
            DriveStats st = stats.computeIfAbsent(player.getUUID(), k -> new DriveStats());
            st.endState = "";
            st.manualStop = false;
        }
        player.sendSystemMessage(Component.literal(result));
        PhoneService.recordDriveStart(player, result);
        send(server, player, false, result);
    }

    private static void stop(MinecraftServer server, ServerPlayer player) {
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        String msg;
        if (v != null && RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
            RoadDriveManager.INSTANCE.cancel(v.uuid, true);
            driveLabels.remove(player.getUUID());
            DriveStats st = stats.computeIfAbsent(player.getUUID(), k -> new DriveStats());
            st.manualStop = true;
            st.endState = "ended";
            msg = "自動運転を停止しました。";
        } else {
            msg = "自動運転中ではありません。";
        }
        player.sendSystemMessage(Component.literal(msg));
        send(server, player, false, msg);
    }

    private static void fav(MinecraftServer server, ServerPlayer player, int index) {
        List<RoadDriveManager.Destination> dests = lastDestinations.get(player.getUUID());
        if (dests == null || index < 0 || index >= dests.size()) {
            send(server, player, true, "先に目的地リストを取得してください。");
            return;
        }
        RoadDriveManager.Destination dest = dests.get(index);
        List<RoadDriveManager.Destination> favs =
                favorites.computeIfAbsent(player.getUUID(), k -> new ArrayList<>());
        String msg;
        if (removeMatching(favs, dest)) {
            msg = "お気に入りから外しました: " + dest.label();
        } else {
            favs.add(dest);
            msg = "お気に入りに追加しました: " + dest.label();
        }
        VehicleManager.INSTANCE.markDirty();
        player.sendSystemMessage(Component.literal(msg));
        send(server, player, true, msg);
    }

    private static void recordRecent(UUID playerUuid, RoadDriveManager.Destination dest) {
        List<RoadDriveManager.Destination> list =
                recents.computeIfAbsent(playerUuid, k -> new ArrayList<>());
        removeMatching(list, dest);
        list.add(0, dest);
        while (list.size() > MAX_RECENTS) list.remove(list.size() - 1);
        VehicleManager.INSTANCE.markDirty();
    }

    /** Two list entries are "the same place" by label + target proximity. */
    private static boolean sameDest(RoadDriveManager.Destination a,
                                    RoadDriveManager.Destination b) {
        return a.label().equals(b.label())
                && horizontalDistance(a.target(), b.target()) < 2.0;
    }

    private static boolean removeMatching(List<RoadDriveManager.Destination> list,
                                          RoadDriveManager.Destination dest) {
        for (int i = 0; i < list.size(); i++) {
            if (sameDest(list.get(i), dest)) {
                list.remove(i);
                return true;
            }
        }
        return false;
    }

    private static boolean containsMatching(List<RoadDriveManager.Destination> list,
                                            RoadDriveManager.Destination dest) {
        for (RoadDriveManager.Destination d : list) {
            if (sameDest(d, dest)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Live snapshots for subscribers
    // ------------------------------------------------------------------

    /** Called every server tick from PhoneService.tickWatchers. */
    public static void tick(MinecraftServer server) {
        if (++tickCounter % 10 != 0 || subscribers.isEmpty()) return;
        for (UUID uuid : new ArrayList<>(subscribers)) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) {
                subscribers.remove(uuid);
                wasDriving.remove(uuid);
                continue;
            }
            VehicleState v = VehicleManager.INSTANCE.vehicleOf(uuid);
            if (v == null) {
                ServerPlayNetworking.send(player,
                        NaviDataPayload.empty("車両に乗っていません。"));
                subscribers.remove(uuid);
                wasDriving.remove(uuid);
                driveLabels.remove(uuid);
                continue;
            }
            boolean driving = RoadDriveManager.INSTANCE.isDriving(v.uuid);
            DriveStats st = stats.computeIfAbsent(uuid, k -> new DriveStats());
            String msg = "";
            Boolean was = wasDriving.put(uuid, driving);
            if (Boolean.TRUE.equals(was) && !driving) {
                // The drive just ended: arrival only if the vehicle
                // actually reached (near) the target and the end was
                // not a manual navi stop.
                boolean arrived = !st.manualStop && st.lastTarget != null
                        && (horizontalDistance(v.position, st.lastTarget) <= ARRIVAL_RADIUS_M
                        || st.lastRemaining <= ARRIVAL_RADIUS_M);
                st.endState = arrived ? "arrived" : "ended";
                String label = driveLabels.get(uuid);
                msg = arrived
                        ? "目的地" + (label != null ? "「" + label + "」" : "") + "に到着しました"
                        : "自動運転が終了しました（目的地には到達していません）";
                driveLabels.remove(uuid);
                st.manualStop = false;
                st.emaSpeed = -1;
            } else if (!Boolean.TRUE.equals(was) && driving) {
                st.endState = "";
                st.manualStop = false;
                st.emaSpeed = -1;
                st.prevRemaining = -1;
                st.prevRouteKey = 0;
                st.prevMid = null;
            }
            send(server, player, false, msg);
        }
    }

    private static void send(MinecraftServer server, ServerPlayer player,
                             boolean includeList, String message) {
        ServerPlayNetworking.send(player, buildSnapshot(server, player, includeList, message));
    }

    // ------------------------------------------------------------------
    // Snapshot construction
    // ------------------------------------------------------------------

    public static NaviDataPayload buildSnapshot(MinecraftServer server, ServerPlayer player,
                                                boolean includeList, String message) {
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (v == null) return NaviDataPayload.empty(message);
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        int speedKmh = (int) Math.round(Math.abs(v.speed) * 3.6);
        boolean road = def != null && "road".equals(def.category());
        boolean driving = road && RoadDriveManager.INSTANCE.isDriving(v.uuid);
        DriveStats st = stats.computeIfAbsent(player.getUUID(), k -> new DriveStats());

        List<DestinationListPayload.RoutePoint> route = new ArrayList<>();
        double remaining = 0;
        int etaSec = 0;
        String nextTurn = "";
        int nextTurnM = 0;
        String thenTurn = "";
        int thenTurnM = 0;
        int turnRouteIndex = -1;
        int thenRouteIndex = -1;
        String destLabel = "";
        boolean rerouted = false;
        if (driving) {
            List<Vec3> points = RoadDriveManager.INSTANCE.activeRoutePoints(v.uuid);
            int n = points.size();
            // cum[i] = along-route distance from the vehicle to points[i-1]
            // (cum[0] = 0 at the vehicle itself).
            double[] cum = new double[n + 1];
            Vec3 prev = v.position;
            for (int i = 0; i < n; i++) {
                cum[i + 1] = cum[i] + horizontalDistance(prev, points.get(i));
                prev = points.get(i);
            }
            remaining = cum[n];

            // ETA from the recent average speed (EMA over snapshots),
            // blended toward the cruise estimate while the EMA is low.
            double speed = Math.abs(v.speed);
            st.emaSpeed = st.emaSpeed < 0 ? speed : st.emaSpeed * 0.65 + speed * 0.35;
            double cruise = def != null ? Math.max(1.0, def.maxSpeed() * 0.6) : 6.0;
            double effective = st.emaSpeed >= 1.5
                    ? st.emaSpeed : Math.max(st.emaSpeed, cruise * 0.5);
            etaSec = remaining < 1 ? 0
                    : (int) Math.ceil(remaining / Math.max(effective, 0.8));

            if (n > 0) {
                st.lastTarget = points.get(n - 1);
                st.lastRemaining = remaining;
            }

            // Reroute detection: remaining grew, or the route's middle
            // jumped — the observable signature of a replan.
            long key = routeKey(points);
            if (st.prevRouteKey != 0 && key != st.prevRouteKey) {
                boolean grew = st.prevRemaining >= 0 && remaining > st.prevRemaining + 25;
                Vec3 mid = n > 0 ? points.get(n / 2) : null;
                boolean midJumped = mid != null && st.prevMid != null
                        && horizontalDistance(mid, st.prevMid) > 60;
                rerouted = grew || midJumped;
            }
            st.prevRouteKey = key;
            st.prevRemaining = remaining;
            st.prevMid = n > 0 ? points.get(n / 2) : null;

            // Turn guidance from the route geometry: bearing of each
            // segment, turns are vertices with a >= 30 degree change.
            int turnIdx = -1;
            int thenIdx = -1;
            double turnDiff = 0;
            double thenDiff = 0;
            if (n >= 2) {
                double[] seg = new double[n];
                for (int i = 0; i < n; i++) {
                    Vec3 a = i == 0 ? v.position : points.get(i - 1);
                    Vec3 b = points.get(i);
                    seg[i] = Math.toDegrees(Math.atan2(-(b.x - a.x), b.z - a.z));
                }
                for (int i = 0; i + 1 < n; i++) {
                    double diff = wrapDegrees(seg[i + 1] - seg[i]);
                    if (Math.abs(diff) < TURN_MIN_ANGLE_DEG) continue;
                    double at = cum[i + 1];
                    if (turnIdx < 0) {
                        if (at < TURN_MIN_AHEAD_M) continue;
                        turnIdx = i;
                        turnDiff = diff;
                    } else if (at >= cum[turnIdx + 1] + TURN_MIN_GAP_M) {
                        thenIdx = i;
                        thenDiff = diff;
                        break;
                    }
                }
            }
            if (turnIdx >= 0) {
                nextTurn = classifyTurn(turnDiff);
                nextTurnM = (int) Math.round(cum[turnIdx + 1]);
                if (thenIdx >= 0) {
                    thenTurn = classifyTurn(thenDiff);
                    thenTurnM = (int) Math.round(cum[thenIdx + 1]);
                } else {
                    thenTurn = "到着";
                    thenTurnM = (int) Math.round(remaining);
                }
            } else if (n > 0) {
                nextTurn = remaining <= ARRIVAL_RADIUS_M ? "到着" : "直進";
                nextTurnM = (int) Math.round(remaining);
            }

            String label = driveLabels.get(player.getUUID());
            if (label != null) {
                destLabel = label;
            } else if (n > 0) {
                Vec3 t = points.get(n - 1);
                destLabel = "目的地 (" + Math.round(t.x) + ", " + Math.round(t.z) + ")";
            }
            // Downsampled route for the mini-map, always keeping the
            // turn vertices so the client can mark them exactly.
            Set<Integer> keep = new TreeSet<>();
            int step = Math.max(1, n / MAX_ROUTE_POINTS);
            for (int i = 0; i < n; i += step) keep.add(i);
            if (n > 0) keep.add(n - 1);
            if (turnIdx >= 0) keep.add(turnIdx);
            if (thenIdx >= 0) keep.add(thenIdx);
            for (int idx : keep) {
                if (idx == turnIdx) turnRouteIndex = route.size();
                if (idx == thenIdx) thenRouteIndex = route.size();
                Vec3 p = points.get(idx);
                route.add(new DestinationListPayload.RoutePoint(p.x, p.z));
            }
        } else {
            st.prevRemaining = -1;
            st.prevRouteKey = 0;
            st.prevMid = null;
        }
        String driveState = driving ? "driving"
                : (st.endState.isEmpty() ? "idle" : st.endState);

        List<NaviDataPayload.Dest> dests = new ArrayList<>();
        if (includeList && road) {
            ServerLevel world = (ServerLevel) player.level();
            List<RoadDriveManager.Destination> computed =
                    RoadDriveManager.INSTANCE.computeDestinations(world, v);
            // Merge order: favourites, recents, computed candidates —
            // deduplicated by place; the merged list is what "go"/"fav"
            // indices refer to.
            List<RoadDriveManager.Destination> favs =
                    favorites.getOrDefault(player.getUUID(), List.of());
            List<RoadDriveManager.Destination> recs =
                    recents.getOrDefault(player.getUUID(), List.of());
            List<RoadDriveManager.Destination> merged = new ArrayList<>();
            List<Boolean> favFlags = new ArrayList<>();
            List<Boolean> recFlags = new ArrayList<>();
            for (RoadDriveManager.Destination d : favs) {
                mergeDest(merged, favFlags, recFlags, d, true, false);
            }
            for (RoadDriveManager.Destination d : recs) {
                mergeDest(merged, favFlags, recFlags, d, false, true);
            }
            for (RoadDriveManager.Destination d : computed) {
                mergeDest(merged, favFlags, recFlags, d,
                        containsMatching(favs, d), containsMatching(recs, d));
            }
            lastDestinations.put(player.getUUID(), merged);
            List<RoadDriveManager.PlanResult> previews =
                    RoadDriveManager.INSTANCE.planPreviews(world, v, merged);
            for (int i = 0; i < merged.size(); i++) {
                RoadDriveManager.Destination d = merged.get(i);
                RoadDriveManager.PlanResult plan =
                        i < previews.size() ? previews.get(i) : null;
                boolean known = plan != null;
                boolean reachable = known && plan.reachable();
                String fail = known && !reachable && plan.failReason() != null
                        ? plan.failReason() : "";
                dests.add(new NaviDataPayload.Dest(
                        d.label(), d.target().x, d.target().y, d.target().z,
                        d.parking(), d.heightSensitive(),
                        reachable, known,
                        (int) Math.round(d.target().distanceTo(v.position)),
                        fail, favFlags.get(i), recFlags.get(i)));
            }
        }

        return new NaviDataPayload(
                v.uuid.toString(), v.definitionId, speedKmh, driving, destLabel,
                (int) Math.round(remaining), etaSec, nextTurn, nextTurnM,
                route, v.position.x, v.position.z, Math.round(v.yaw),
                dests, includeList, message,
                thenTurn, thenTurnM, turnRouteIndex, thenRouteIndex,
                driveState, rerouted);
    }

    /** Adds dest to the merged list (or ORs its flags into the existing entry). */
    private static void mergeDest(List<RoadDriveManager.Destination> merged,
                                  List<Boolean> favFlags, List<Boolean> recFlags,
                                  RoadDriveManager.Destination dest,
                                  boolean fav, boolean rec) {
        for (int i = 0; i < merged.size(); i++) {
            if (sameDest(merged.get(i), dest)) {
                favFlags.set(i, favFlags.get(i) || fav);
                recFlags.set(i, recFlags.get(i) || rec);
                return;
            }
        }
        merged.add(dest);
        favFlags.add(fav);
        recFlags.add(rec);
    }

    private static String classifyTurn(double diffDeg) {
        if (Math.abs(diffDeg) >= 150) return "Uターン";
        return diffDeg > 0 ? "右折" : "左折";
    }

    /** Coarse route fingerprint: size + first/middle/last points at 1 m grain. */
    private static long routeKey(List<Vec3> points) {
        if (points.isEmpty()) return 0;
        Vec3 f = points.get(0);
        Vec3 m = points.get(points.size() / 2);
        Vec3 l = points.get(points.size() - 1);
        long h = points.size();
        h = h * 31 + Math.round(f.x) * 131L + Math.round(f.z);
        h = h * 31 + Math.round(m.x) * 131L + Math.round(m.z);
        h = h * 31 + Math.round(l.x) * 131L + Math.round(l.z);
        return h;
    }

    private static double horizontalDistance(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double wrapDegrees(double d) {
        d = d % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    /** The favourites and the last destinations of everybody, for the save. */
    public static ListTag save() {
        ListTag list = new ListTag();
        for (boolean favorite : new boolean[]{true, false}) {
            (favorite ? favorites : recents).forEach((player, places) -> places.forEach(d -> {
                CompoundTag c = new CompoundTag();
                c.store("player", UUIDUtil.CODEC, player);
                c.putBoolean("favorite", favorite);
                c.putString("label", d.label());
                c.putDouble("x", d.target().x);
                c.putDouble("y", d.target().y);
                c.putDouble("z", d.target().z);
                c.putBoolean("parking", d.parking());
                c.putBoolean("level", d.heightSensitive());
                list.add(c);
            }));
        }
        return list;
    }

    public static void load(ListTag list) {
        favorites.clear();
        recents.clear();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompoundOrEmpty(i);
            c.read("player", UUIDUtil.CODEC).ifPresent(player -> (c.getBooleanOr("favorite", false) ? favorites : recents)
                    .computeIfAbsent(player, k -> new ArrayList<>()).add(new RoadDriveManager.Destination(c.getStringOr("label", ""),
                            new Vec3(c.getDoubleOr("x", 0), c.getDoubleOr("y", 64), c.getDoubleOr("z", 0)),
                            c.getBooleanOr("parking", false), c.getBooleanOr("level", false))));
        }
    }

    /** Drop all runtime state (world stop / switch). */
    public static void clear() {
        subscribers.clear();
        lastDestinations.clear();
        driveLabels.clear();
        wasDriving.clear();
        favorites.clear();
        recents.clear();
        stats.clear();
    }
}
