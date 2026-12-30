package dev.ut.infra;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the points a player clicked into a track a train can run on: a smooth curve through every point,
 * level at the stations, with gentle slopes between different heights. Plain numbers only, so that it is
 * tested without the game.
 */
public final class TrackCurve {
    /** Distance (m) between two points of the finished curve. */
    public static final double STEP = 2.0;
    /** Half the length (m) of the level stretch at a station. */
    public static final double LEVEL = 13.0;

    public record Point(double x, double y, double z) {
        double flat(Point o) {
            return Math.hypot(x - o.x, z - o.z);
        }
    }

    /**
     * @param points    the curve, about {@link #STEP} apart
     * @param nodeIndex where each clicked point ended up in {@code points}
     * @param steepest  the steepest slope, 0.03 being 3 %
     * @param tightest  the smallest radius (m), or infinity for a straight line
     */
    public record Curve(List<Point> points, int[] nodeIndex, double steepest, double tightest) {
    }

    private TrackCurve() {
    }

    public static Curve through(List<Point> nodes, boolean[] level) {
        return through(nodes, level, false);
    }

    /**
     * @param level which of the nodes are stations and have to lie level
     * @param ring  whether the track goes on from the last node to the first; the curve then ends where it begins
     */
    public static Curve through(List<Point> nodes, boolean[] level, boolean ring) {
        int n = nodes.size();
        if (n < (ring ? 3 : 2)) throw new IllegalArgumentException("a track needs two points, a ring three");
        List<double[]> flat = new ArrayList<>();
        int[] index = new int[n];
        for (int i = 0; i < (ring ? n : n - 1); i++) {
            Point p1 = nodes.get(i), p2 = nodes.get((i + 1) % n);
            Point p0 = i > 0 || ring ? nodes.get((i + n - 1) % n) : new Point(2 * p1.x - p2.x, 0, 2 * p1.z - p2.z);
            Point p3 = i + 2 < n || ring ? nodes.get((i + 2) % n) : new Point(2 * p2.x - p1.x, 0, 2 * p2.z - p1.z);
            index[i] = flat.size();
            int steps = Math.max(1, (int) Math.round(p1.flat(p2) / STEP));
            for (int k = 0; k < steps; k++) flat.add(centripetal(p0, p1, p2, p3, (double) k / steps));
        }
        if (!ring) index[n - 1] = flat.size();
        Point end = nodes.get(ring ? 0 : n - 1);
        flat.add(new double[]{end.x, end.z});

        double[] arc = new double[flat.size()];
        for (int i = 1; i < arc.length; i++) {
            arc[i] = arc[i - 1] + Math.hypot(flat.get(i)[0] - flat.get(i - 1)[0], flat.get(i)[1] - flat.get(i - 1)[1]);
        }
        double[] y = ring ? ringHeights(nodes, level, index, arc) : heights(nodes, level, index, arc);
        List<Point> out = new ArrayList<>(arc.length);
        double steepest = 0, tightest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < arc.length; i++) {
            out.add(new Point(flat.get(i)[0], y[i], flat.get(i)[1]));
            if (i > 0 && arc[i] > arc[i - 1]) steepest = Math.max(steepest, Math.abs(y[i] - y[i - 1]) / (arc[i] - arc[i - 1]));
            if (i > 1) tightest = Math.min(tightest, radius(flat.get(i - 2), flat.get(i - 1), flat.get(i)));
            else if (i == 1 && ring) tightest = Math.min(tightest, radius(flat.get(flat.size() - 2), flat.get(0), flat.get(1)));
        }
        return new Curve(List.copyOf(out), index, steepest, tightest);
    }

    /** Catmull-Rom with centripetal spacing: it passes every point and never loops back on itself. */
    private static double[] centripetal(Point p0, Point p1, Point p2, Point p3, double u) {
        double t0 = 0, t1 = t0 + knot(p0, p1), t2 = t1 + knot(p1, p2), t3 = t2 + knot(p2, p3);
        double t = t1 + (t2 - t1) * u;
        double[] out = new double[2];
        for (int axis = 0; axis < 2; axis++) {
            double a = v(p0, axis), b = v(p1, axis), c = v(p2, axis), d = v(p3, axis);
            double a1 = mix(a, b, t0, t1, t), a2 = mix(b, c, t1, t2, t), a3 = mix(c, d, t2, t3, t);
            double b1 = mix(a1, a2, t0, t2, t), b2 = mix(a2, a3, t1, t3, t);
            out[axis] = mix(b1, b2, t1, t2, t);
        }
        return out;
    }

    private static double v(Point p, int axis) {
        return axis == 0 ? p.x : p.z;
    }

    private static double knot(Point a, Point b) {
        return Math.max(1e-3, Math.sqrt(a.flat(b)));
    }

    private static double mix(double a, double b, double ta, double tb, double t) {
        return a + (b - a) * (t - ta) / (tb - ta);
    }

    private static double radius(double[] a, double[] b, double[] c) {
        double ab = Math.hypot(b[0] - a[0], b[1] - a[1]), bc = Math.hypot(c[0] - b[0], c[1] - b[1]), ca = Math.hypot(a[0] - c[0], a[1] - c[1]);
        double area = Math.abs((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])) / 2;
        return area < 1e-9 ? Double.POSITIVE_INFINITY : ab * bc * ca / (4 * area);
    }

    /** Three times round, of which the middle one counts: so it meets itself without a step or a kink. */
    private static double[] ringHeights(List<Point> nodes, boolean[] level, int[] index, double[] arc) {
        int n = nodes.size(), m = arc.length - 1;
        List<Point> laps = new ArrayList<>();
        boolean[] levels = new boolean[3 * n];
        int[] places = new int[3 * n];
        double[] arcs = new double[3 * m + 1];
        for (int lap = 0; lap < 3; lap++) {
            laps.addAll(nodes);
            for (int i = 0; i < n; i++) {
                levels[lap * n + i] = level[i];
                places[lap * n + i] = lap * m + index[i];
            }
            for (int i = 0; i <= m; i++) arcs[lap * m + i] = lap * arc[m] + arc[i];
        }
        return java.util.Arrays.copyOfRange(heights(laps, levels, places, arcs), m, 2 * m + 1);
    }

    /** The height along the track: through every node without overshooting, level around the stations. */
    private static double[] heights(List<Point> nodes, boolean[] level, int[] index, double[] arc) {
        List<double[]> knots = new ArrayList<>();
        double total = arc[arc.length - 1];
        for (int i = 0; i < nodes.size(); i++) {
            double at = arc[index[i]], y = nodes.get(i).y;
            if (level[i]) {
                double from = Math.max(0, at - LEVEL), to = Math.min(total, at + LEVEL);
                knots.removeIf(k -> k[0] >= from - 1e-6 && k[2] == 0);
                // Two platforms closer than their level stretches share the way between them.
                if (!knots.isEmpty() && knots.getLast()[0] >= from) {
                    double[] last = knots.removeLast();
                    double middle = (last[3] + at) / 2;
                    knots.add(new double[]{Math.max(last[3], middle - 1), last[1], 1, last[3]});
                    knots.add(new double[]{middle + 1, y, 1, at});
                } else {
                    knots.add(new double[]{from, y, 1, at});
                }
                if (to > knots.getLast()[0] + 1e-6) knots.add(new double[]{to, y, 1, at});
            } else if (knots.isEmpty() || at > knots.getLast()[0] + 1e-6) {
                knots.add(new double[]{at, y, 0, at});
            }
        }
        int n = knots.size();
        double[] x = new double[n], v = new double[n], m = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = knots.get(i)[0];
            v[i] = knots.get(i)[1];
        }
        for (int i = 1; i < n - 1; i++) {
            double left = (v[i] - v[i - 1]) / (x[i] - x[i - 1]), right = (v[i + 1] - v[i]) / (x[i + 1] - x[i]);
            m[i] = left * right <= 0 ? 0 : 2 * left * right / (left + right);
        }
        if (n > 1) {
            m[0] = (v[1] - v[0]) / (x[1] - x[0]);
            m[n - 1] = (v[n - 1] - v[n - 2]) / (x[n - 1] - x[n - 2]);
        }
        double[] y = new double[arc.length];
        int k = 0;
        for (int i = 0; i < arc.length; i++) {
            while (k < n - 2 && arc[i] > x[k + 1]) k++;
            if (n == 1 || arc[i] <= x[0]) y[i] = v[0];
            else if (arc[i] >= x[n - 1]) y[i] = v[n - 1];
            else {
                double h = x[k + 1] - x[k], t = (arc[i] - x[k]) / h, t2 = t * t, t3 = t2 * t;
                y[i] = (2 * t3 - 3 * t2 + 1) * v[k] + (t3 - 2 * t2 + t) * h * m[k] + (-2 * t3 + 3 * t2) * v[k + 1] + (t3 - t2) * h * m[k + 1];
            }
        }
        return y;
    }
}
