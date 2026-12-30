package dev.ut.infra;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * Geometry of one rail line: one of the two built-in ones (mirroring
 * common/routes-example.json) or a player's own ({@link OwnLine}).
 * A route is a polyline in "local" coordinates; {@link InfraManager} maps
 * local to world coordinates through a shared anchor:
 * world = anchor + (local.x, local.y - 64, local.z).
 *
 * Arc length is measured along the polyline from the first point. All
 * signalling, timetable and autopilot math works in arc metres.
 *
 * Two lines are built in. Both share the same local frame and the same
 * endpoints — Central (0,64,0) and Airport (240,64,0) — so one anchor
 * places the whole network and Central/Airport are genuine shared
 * (transfer) stations:
 *
 * - Central Loop Line: bulges to the +z (south) side, z up to 40, with an
 *   intermediate stop at Harbor. Length ~253.0 m.
 * - Airport Express Line: runs on the -z (north) side, z down to -16,
 *   nonstop Central <-> Airport. Because every loop point has z >= 0 and
 *   every express point has z <= 0, the two polylines meet only at the
 *   shared endpoints: no crossings and no shared track segments, so the
 *   lines can be signalled and operated independently. Length ~243.2 m
 *   (shorter than the loop, and with no intermediate stop its scheduled
 *   end-to-end time is 240 s against the loop's 300 s).
 */
public final class RouteNetwork {
    public static final String LOOP_ROUTE_ID = "ut:loop_line";
    public static final String EXPRESS_ROUTE_ID = "ut:airport_express";

    /** A stop on the way: at the point with this index. */
    public record StopSpec(String id, String name, int pointIndex) {
    }

    private final String id;
    private final String name;
    private final String shortName;
    private final Vec3[] points;
    private final double scheduledEndToEndS;
    private final double headwayS;
    private final double[] cumulative; // arc length at each point
    private final double minX, maxX, minZ, maxZ;
    /** Boxes around every {@link #GROUP} segments: {minX, maxX, minZ, maxZ}, to skip far ones. */
    private final double[][] groups;
    private static final int GROUP = 16;
    /** Where vehicles stood when their place on the track was last asked for (trains ask many times a tick). */
    private final Vec3[] askedAt = new Vec3[64];
    private final double[] answered = new double[64];
    private final double length;
    private final List<Station> stops;
    private final boolean ring;

    public RouteNetwork(String id, String name, String shortName, Vec3[] points,
                         double scheduledEndToEndS, double headwayS,
                         List<StopSpec> stopSpecs) {
        this(id, name, shortName, points, scheduledEndToEndS, headwayS, stopSpecs, false);
    }

    /** @param ring the last point is the first one again, and arc lengths count round and round */
    public RouteNetwork(String id, String name, String shortName, Vec3[] points,
                         double scheduledEndToEndS, double headwayS,
                         List<StopSpec> stopSpecs, boolean ring) {
        this.ring = ring;
        this.id = id;
        this.name = name;
        this.shortName = shortName;
        this.points = points;
        this.scheduledEndToEndS = scheduledEndToEndS;
        this.headwayS = headwayS;
        cumulative = new double[points.length];
        double acc = 0;
        for (int i = 1; i < points.length; i++) {
            acc += points[i].distanceTo(points[i - 1]);
            cumulative[i] = acc;
        }
        length = acc;
        double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z0 = Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        groups = new double[(points.length - 2) / GROUP + 1][];
        for (int g = 0; g < groups.length; g++) {
            double[] box = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
            for (int i = g * GROUP; i <= Math.min(points.length - 1, (g + 1) * GROUP); i++) {
                box[0] = Math.min(box[0], points[i].x);
                box[1] = Math.max(box[1], points[i].x);
                box[2] = Math.min(box[2], points[i].z);
                box[3] = Math.max(box[3], points[i].z);
            }
            groups[g] = box;
            x0 = Math.min(x0, box[0]);
            x1 = Math.max(x1, box[1]);
            z0 = Math.min(z0, box[2]);
            z1 = Math.max(z1, box[3]);
        }
        minX = x0;
        maxX = x1;
        minZ = z0;
        maxZ = z1;
        java.util.ArrayList<Station> built = new java.util.ArrayList<>();
        for (StopSpec spec : stopSpecs) {
            double arc = cumulative[spec.pointIndex()];
            built.add(new Station(spec.id(), id, spec.name(), points[spec.pointIndex()],
                    arc, scheduledEndToEndS * arc / length));
        }
        stops = List.copyOf(built);
    }

    /** The original loop line: Central - Harbor - Airport via the south side. */
    public static RouteNetwork loopLine() {
        return new RouteNetwork(
                LOOP_ROUTE_ID, "Central Loop Line", "Loop Line",
                new Vec3[]{
                        new Vec3(0, 64, 0),
                        new Vec3(60, 64, 20),
                        new Vec3(120, 64, 40),
                        new Vec3(180, 64, 20),
                        new Vec3(240, 64, 0),
                },
                300.0, 1200.0,
                List.of(
                        new StopSpec("ut:central", "Central Station", 0),
                        new StopSpec("ut:harbor", "Harbor Station", 2),
                        new StopSpec("ut:airport", "Airport Station", 4)));
    }

    /** Nonstop Central <-> Airport express via the north side. */
    public static RouteNetwork airportExpress() {
        return new RouteNetwork(
                EXPRESS_ROUTE_ID, "Airport Express Line", "Express Line",
                new Vec3[]{
                        new Vec3(0, 64, 0),
                        new Vec3(80, 64, -16),
                        new Vec3(160, 64, -16),
                        new Vec3(240, 64, 0),
                },
                240.0, 900.0,
                List.of(
                        new StopSpec("ut:central", "Central Station", 0),
                        new StopSpec("ut:airport", "Airport Station", 3)));
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String shortName() {
        return shortName;
    }

    /** Scheduled end-to-end running time (service seconds). */
    public double scheduledEndToEndS() {
        return scheduledEndToEndS;
    }

    /** Timetable headway (service seconds). */
    public double headwayS() {
        return headwayS;
    }

    public double length() {
        return length;
    }

    public boolean ring() {
        return ring;
    }

    /** The place on the track an arc length means: round a ring as often as need be, else no further than the ends. */
    public double place(double s) {
        return ring ? s - Math.floor(s / length) * length : Math.max(0, Math.min(length, s));
    }

    /** How far {@code to} is from {@code from} along the track; on a ring the shorter way, negative backwards. */
    public double apart(double from, double to) {
        double d = to - from;
        return ring ? d - Math.rint(d / length) * length : d;
    }

    /** How far a train going {@code dir} has from one place to another; on a ring never negative. */
    public double ahead(double from, double to, int dir) {
        double d = (to - from) * dir;
        return ring ? d - Math.floor(d / length) * length : d;
    }

    /** The polyline vertices in local coordinates (unmodifiable view). */
    public List<Vec3> points() {
        return List.of(points);
    }

    public List<Station> stops() {
        return stops;
    }

    public Station stop(int index) {
        return stops.get(index);
    }

    /** Index of the stop with this station id on this route, or -1. */
    public int stopIndexOf(String stationId) {
        for (int i = 0; i < stops.size(); i++) {
            if (stops.get(i).id().equals(stationId)) return i;
        }
        return -1;
    }

    /** Local position at arc length s (see {@link #place}). */
    public Vec3 positionAt(double s) {
        s = place(s);
        int seg = segmentAt(s);
        double segLen = cumulative[seg + 1] - cumulative[seg];
        double t = segLen <= 0 ? 0 : (s - cumulative[seg]) / segLen;
        return points[seg].lerp(points[seg + 1], t);
    }

    /** Unit direction of travel (xz) at arc length s, for +arc travel. */
    public Vec3 directionAt(double s) {
        int seg = segmentAt(place(s));
        Vec3 d = points[seg + 1].subtract(points[seg]);
        double len = Math.hypot(d.x, d.z);
        return len <= 0 ? new Vec3(0, 0, 1) : new Vec3(d.x / len, 0, d.z / len);
    }

    /** Yaw (degrees) facing the +arc direction of travel at arc length s. */
    public float yawAt(double s) {
        Vec3 d = directionAt(s);
        return (float) Math.toDegrees(Math.atan2(-d.x, d.z));
    }

    /** Slope at arc length s for +arc travel: 0.03 climbs 3 m in 100 m. */
    public double slopeAt(double s) {
        int seg = segmentAt(place(s));
        Vec3 d = points[seg + 1].subtract(points[seg]);
        double flat = Math.hypot(d.x, d.z);
        return flat <= 0 ? 0 : d.y / flat;
    }

    /** Whether a local position could be within {@code margin} metres of the track; false is certain. */
    public boolean near(Vec3 local, double margin) {
        return local.x >= minX - margin && local.x <= maxX + margin && local.z >= minZ - margin && local.z <= maxZ + margin;
    }

    /**
     * Arc length of the point on the route nearest to a local position.
     * Also returns the lateral distance via {@link #lateralDistance}.
     */
    public double arcOf(Vec3 local) {
        int slot = (Double.hashCode(local.x) * 31 + Double.hashCode(local.z)) >>> 26;
        Vec3 before = askedAt[slot];
        if (before != null && before.x == local.x && before.z == local.z && before.y == local.y) return answered[slot];
        double best = 0;
        double bestDistSq = Double.MAX_VALUE;
        for (int g = 0; g < groups.length; g++) {
            double[] box = groups[g];
            double ox = Math.max(0, Math.max(box[0] - local.x, local.x - box[1]));
            double oz = Math.max(0, Math.max(box[2] - local.z, local.z - box[3]));
            if (ox * ox + oz * oz >= bestDistSq) continue;
            for (int i = g * GROUP; i < Math.min(points.length - 1, (g + 1) * GROUP); i++) {
                Vec3 a = points[i], b = points[i + 1];
                double abx = b.x - a.x, abz = b.z - a.z;
                double lenSq = abx * abx + abz * abz;
                double t = lenSq <= 0 ? 0 : Math.max(0, Math.min(1,
                        ((local.x - a.x) * abx + (local.z - a.z) * abz) / lenSq));
                double dx = local.x - (a.x + abx * t), dz = local.z - (a.z + abz * t);
                // The height counts too: a track may cross over itself.
                double dy = local.y - (a.y + (b.y - a.y) * t);
                double distSq = dx * dx + dz * dz + dy * dy;
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = cumulative[i] + (cumulative[i + 1] - cumulative[i]) * t;
                }
            }
        }
        askedAt[slot] = local;
        answered[slot] = best;
        return best;
    }

    /** Horizontal distance from a local position to the nearest route point. */
    public double lateralDistance(Vec3 local) {
        Vec3 on = positionAt(arcOf(local));
        return Math.hypot(local.x - on.x, local.z - on.z);
    }

    private int segmentAt(double s) {
        int lo = 0, hi = cumulative.length - 2;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (s <= cumulative[mid + 1]) hi = mid;
            else lo = mid + 1;
        }
        return lo;
    }
}
