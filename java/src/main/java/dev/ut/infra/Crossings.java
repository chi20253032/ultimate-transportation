package dev.ut.infra;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the places where the tracks of two lines, or two parts of one, cross on the level, so that their trains can take turns there.
 * Plain numbers only, so that it is tested without the game.
 */
public final class Crossings {
    /** Middles of two tracks nearer than this (m) leave no room for a train on each. */
    public static final double TOO_NEAR = 3.2;
    /** A track this much higher (m) passes over the other one. */
    public static final double OVER = 5.0;
    /** Room (m) before the place where two trains would touch. */
    public static final double BEFORE = 3.0;
    /** Two tracks that lie in each other this long (m) are no crossing: whoever built that has a reason. */
    public static final double LONGEST = 120.0;
    /** Points of one track this near each other along it (m) are simply its next ones. */
    private static final double NEXT = 25;
    private static final double CELL = 8;

    /** A track as points {x, y, z, metres from its beginning}, at most two metres apart. */
    public record Track(String id, List<double[]> points) {
    }

    /** One crossing: where it begins and ends on either line, in metres from the line's beginning. A line can cross itself. */
    public record Meet(String a, String b, double fromA, double toA, double fromB, double toB) {
        public String key() {
            return a + "x" + b + "@" + Math.round(fromA);
        }
    }

    private Crossings() {
    }

    public static List<Meet> find(List<Track> tracks) {
        Map<Long, List<int[]>> cells = new HashMap<>();
        for (int t = 0; t < tracks.size(); t++) {
            List<double[]> points = tracks.get(t).points();
            for (int i = 0; i < points.size(); i++) cells.computeIfAbsent(cell(points.get(i)[0], points.get(i)[2], 0, 0), k -> new ArrayList<>()).add(new int[]{t, i});
        }
        List<Meet> out = new ArrayList<>();
        for (int t = 0; t < tracks.size(); t++) {
            Map<Integer, List<double[]>> near = new HashMap<>();
            for (double[] p : tracks.get(t).points()) {
                for (int cx = -1; cx <= 1; cx++) for (int cz = -1; cz <= 1; cz++) {
                    for (int[] other : cells.getOrDefault(cell(p[0], p[2], cx, cz), List.of())) {
                        if (other[0] < t) continue;
                        double[] q = tracks.get(other[0]).points().get(other[1]);
                        if (other[0] == t) {
                            double length = tracks.get(t).points().getLast()[3];
                            // The end of a ring lies at its beginning.
                            if (q[3] - p[3] < NEXT || p[3] + length - q[3] < NEXT) continue;
                        }
                        // Between the points of the two tracks there is up to a metre each.
                        if (Math.hypot(p[0] - q[0], p[2] - q[2]) < TOO_NEAR + 0.4 && Math.abs(p[1] - q[1]) < OVER) near.computeIfAbsent(other[0], k -> new ArrayList<>()).add(new double[]{p[3], q[3]});
                    }
                }
            }
            for (Map.Entry<Integer, List<double[]>> e : near.entrySet()) {
                List<double[]> hits = e.getValue();
                hits.sort(Comparator.comparingDouble(h -> h[0]));
                List<double[]> open = new ArrayList<>();
                for (double[] h : hits) {
                    double[] meet = null;
                    for (double[] m : open) if (h[0] - m[1] < 8 && h[1] > m[2] - 8 && h[1] < m[3] + 8) meet = m;
                    if (meet == null) {
                        open.add(new double[]{h[0], h[0], h[1], h[1]});
                    } else {
                        meet[1] = Math.max(meet[1], h[0]);
                        meet[2] = Math.min(meet[2], h[1]);
                        meet[3] = Math.max(meet[3], h[1]);
                    }
                }
                for (double[] m : open) {
                    if (m[1] - m[0] > LONGEST || m[3] - m[2] > LONGEST) continue;
                    out.add(new Meet(tracks.get(t).id(), tracks.get(e.getKey()).id(), m[0] - BEFORE, m[1] + BEFORE, m[2] - BEFORE, m[3] + BEFORE));
                }
            }
        }
        return out;
    }

    private static long cell(double x, double z, int dx, int dz) {
        return ((long) Math.floor(x / CELL) + dx) << 32 ^ ((long) Math.floor(z / CELL) + dz) & 0xFFFFFFFFL;
    }
}
