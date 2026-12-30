package dev.ut.infra;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.phys.Vec3;

/**
 * A rail line a player laid: the points they clicked, in world coordinates, and which of them are stations.
 * The smooth track between the points is computed ({@link TrackCurve}), never saved. Pure data: no blocks and
 * no entities belong to the track itself.
 *
 * @param ring whether the track goes on from the last point to the first: trains then run round and round
 */
public record OwnLine(String id, String name, int color, List<Node> nodes, boolean ring) {
    public static final int[] COLORS = {0x2E7DD1, 0xE8543F, 0x36A852, 0xF2B632, 0x8E5BD0, 0x1FA7A2, 0xE06AA0, 0x8A5A3B};
    public static final int MAX_NODES = 400;

    /** One clicked point; {@code station} is its name, or empty when the track only passes. */
    public record Node(Vec3 at, String station) {
        public boolean isStation() {
            return !station.isEmpty();
        }
    }

    public OwnLine {
        nodes = List.copyOf(nodes);
    }

    public OwnLine withName(String name) {
        return new OwnLine(id, name, color, nodes, ring);
    }

    public OwnLine withColor(int color) {
        return new OwnLine(id, name, color, nodes, ring);
    }

    public OwnLine withNodes(List<Node> nodes) {
        return new OwnLine(id, name, color, nodes, ring);
    }

    /** Whether the track and its stations lie where the other line's do, whatever they are called. */
    public boolean sameTrack(OwnLine o) {
        if (ring != o.ring || nodes.size() != o.nodes.size()) return false;
        for (int i = 0; i < nodes.size(); i++) {
            if (!nodes.get(i).at().equals(o.nodes.get(i).at()) || nodes.get(i).isStation() != o.nodes.get(i).isStation()) return false;
        }
        return true;
    }

    public OwnLine closed() {
        return new OwnLine(id, name, color, nodes, true);
    }

    public TrackCurve.Curve curve() {
        return curve(nodes, ring);
    }

    public static TrackCurve.Curve curve(List<Node> nodes, boolean ring) {
        List<TrackCurve.Point> points = new ArrayList<>(nodes.size());
        boolean[] level = new boolean[nodes.size()];
        for (int i = 0; i < level.length; i++) {
            Vec3 at = nodes.get(i).at();
            points.add(new TrackCurve.Point(at.x, at.y, at.z));
            level[i] = nodes.get(i).isStation();
        }
        return TrackCurve.through(points, level, ring);
    }

    /** Stations by the key commands and saved data use: the line's id and the number of the station's point. */
    public RouteNetwork route() {
        return route(at -> null);
    }

    /** @param shared the key of the station another line already has at a place, or null: branches share it */
    public RouteNetwork route(java.util.function.Function<Vec3, String> shared) {
        TrackCurve.Curve curve = curve();
        Vec3[] points = curve.points().stream().map(p -> new Vec3(p.x(), p.y(), p.z())).toArray(Vec3[]::new);
        List<RouteNetwork.StopSpec> stops = new ArrayList<>();
        double length = 0;
        for (int i = 1; i < points.length; i++) length += points[i].distanceTo(points[i - 1]);
        for (int i = 0; i < nodes.size(); i++) {
            if (!nodes.get(i).isStation()) continue;
            String known = shared.apply(nodes.get(i).at());
            stops.add(new RouteNetwork.StopSpec(known != null ? known : id + "/" + i, nodes.get(i).station(), curve.nodeIndex()[i]));
        }
        // The board's clock runs 72 times as fast as ours; a train covers about 9 m a second, stops included.
        double end = Math.max(60, length / 9.0 * 72.0);
        return new RouteNetwork(id, name, name, points, end, Math.max(600, end), stops, ring);
    }

    public CompoundTag toNbt() {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", id);
        nbt.putString("name", name);
        nbt.putInt("color", color);
        if (ring) nbt.putBoolean("ring", true);
        ListTag list = new ListTag();
        for (Node node : nodes) {
            CompoundTag c = new CompoundTag();
            c.putDouble("x", node.at().x);
            c.putDouble("y", node.at().y);
            c.putDouble("z", node.at().z);
            if (node.isStation()) c.putString("station", node.station());
            list.add(c);
        }
        nbt.put("nodes", list);
        return nbt;
    }

    /** Null when what was saved is no line. */
    public static OwnLine fromNbt(CompoundTag nbt) {
        ListTag list = nbt.getListOrEmpty("nodes");
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_NODES, list.size()); i++) {
            CompoundTag c = list.getCompoundOrEmpty(i);
            nodes.add(new Node(new Vec3(c.getDoubleOr("x", 0), c.getDoubleOr("y", 64), c.getDoubleOr("z", 0)), c.getStringOr("station", "")));
        }
        String id = nbt.getStringOr("id", "");
        if (id.isEmpty() || nodes.stream().filter(Node::isStation).count() < 2) return null;
        return new OwnLine(id, nbt.getStringOr("name", id), nbt.getIntOr("color", COLORS[0]), nodes,
                nbt.getBooleanOr("ring", false) && nodes.size() > 2);
    }
}
