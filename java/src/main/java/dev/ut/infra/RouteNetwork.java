package dev.ut.infra;

import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * Geometry of one built-in rail line (mirrors common/routes-example.json).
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

    private record StopSpec(String id, String name, int pointIndex) {
    }

    private final String id;
    private final String name;
    private final String shortName;
    private final Vec3d[] points;
    private final double scheduledEndToEndS;
    private final double headwayS;
    private final double[] cumulative; // arc length at each point
    private final double length;
    private final List<Station> stops;

    private RouteNetwork(String id, String name, String shortName, Vec3d[] points,
                         double scheduledEndToEndS, double headwayS,
                         List<StopSpec> stopSpecs) {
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
                new Vec3d[]{
                        new Vec3d(0, 64, 0),
                        new Vec3d(60, 64, 20),
                        new Vec3d(120, 64, 40),
                        new Vec3d(180, 64, 20),
                        new Vec3d(240, 64, 0),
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
                new Vec3d[]{
                        new Vec3d(0, 64, 0),
                        new Vec3d(80, 64, -16),
                        new Vec3d(160, 64, -16),
                        new Vec3d(240, 64, 0),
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

    /** The polyline vertices in local coordinates (unmodifiable view). */
    public List<Vec3d> points() {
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

    /** Local position at arc length s (clamped to the route). */
    public Vec3d positionAt(double s) {
        s = Math.max(0, Math.min(length, s));
        int seg = segmentAt(s);
        double segLen = cumulative[seg + 1] - cumulative[seg];
        double t = segLen <= 0 ? 0 : (s - cumulative[seg]) / segLen;
        return points[seg].lerp(points[seg + 1], t);
    }

    /** Unit direction of travel (xz) at arc length s, for +arc travel. */
    public Vec3d directionAt(double s) {
        int seg = segmentAt(Math.max(0, Math.min(length, s)));
        Vec3d d = points[seg + 1].subtract(points[seg]);
        double len = Math.hypot(d.x, d.z);
        return len <= 0 ? new Vec3d(0, 0, 1) : new Vec3d(d.x / len, 0, d.z / len);
    }

    /** Yaw (degrees) facing the +arc direction of travel at arc length s. */
    public float yawAt(double s) {
        Vec3d d = directionAt(s);
        return (float) Math.toDegrees(Math.atan2(-d.x, d.z));
    }

    /**
     * Arc length of the point on the route nearest to a local position.
     * Also returns the lateral distance via {@link #lateralDistance}.
     */
    public double arcOf(Vec3d local) {
        double best = 0;
        double bestDistSq = Double.MAX_VALUE;
        for (int i = 0; i < points.length - 1; i++) {
            Vec3d a = points[i], b = points[i + 1];
            Vec3d ab = b.subtract(a);
            double lenSq = ab.x * ab.x + ab.z * ab.z;
            double t = lenSq <= 0 ? 0 : Math.max(0, Math.min(1,
                    ((local.x - a.x) * ab.x + (local.z - a.z) * ab.z) / lenSq));
            Vec3d p = a.lerp(b, t);
            double dx = local.x - p.x, dz = local.z - p.z;
            double distSq = dx * dx + dz * dz;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = cumulative[i] + Math.sqrt(lenSq) * t;
            }
        }
        return best;
    }

    /** Horizontal distance from a local position to the nearest route point. */
    public double lateralDistance(Vec3d local) {
        Vec3d on = positionAt(arcOf(local));
        return Math.hypot(local.x - on.x, local.z - on.z);
    }

    private int segmentAt(double s) {
        for (int i = 0; i < cumulative.length - 1; i++) {
            if (s <= cumulative[i + 1]) return i;
        }
        return cumulative.length - 2;
    }
}
