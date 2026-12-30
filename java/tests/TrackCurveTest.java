import dev.ut.infra.TrackCurve;
import dev.ut.infra.TrackCurve.Point;
import java.util.List;

/** java -cp … TrackCurveTest: the track through clicked points, without the game. */
public final class TrackCurveTest {
    private static int checks, failures;

    private static void check(boolean fine, String what) {
        checks++;
        if (!fine) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        TrackCurve.Curve straight = TrackCurve.through(List.of(new Point(0, 64, 0), new Point(100, 64, 0)), new boolean[]{true, true});
        check(straight.points().size() == 51 && straight.steepest() == 0 && straight.tightest() > 1e6, "a straight line stays straight: " + straight.tightest());

        List<Point> nodes = List.of(new Point(0, 64, 0), new Point(60, 64, 0), new Point(100, 70, 40), new Point(100, 70, 120), new Point(40, 66, 160));
        TrackCurve.Curve curve = TrackCurve.through(nodes, new boolean[]{true, false, false, true, true});
        for (int i = 0; i < nodes.size(); i++) {
            Point want = nodes.get(i), got = curve.points().get(curve.nodeIndex()[i]);
            check(Math.hypot(want.x() - got.x(), want.z() - got.z()) < 1e-6, "passes over node " + i + ": " + got);
            check(Math.abs(want.y() - got.y()) < 1e-6, "at its height at node " + i + ": " + got);
        }
        Point before = curve.points().getFirst();
        double turn = 0, lastYaw = Double.NaN;
        for (Point p : curve.points().subList(1, curve.points().size())) {
            double gap = Math.hypot(p.x() - before.x(), p.z() - before.z());
            check(gap > 0.5 && gap < 4, "even steps: " + gap);
            check(p.y() >= 64 - 1e-9 && p.y() <= 70 + 1e-9, "never above or below what was clicked: " + p);
            double yaw = Math.atan2(p.z() - before.z(), p.x() - before.x());
            if (!Double.isNaN(lastYaw)) turn = Math.max(turn, Math.abs(Math.IEEEremainder(yaw - lastYaw, 2 * Math.PI)));
            lastYaw = yaw;
            before = p;
        }
        check(turn < 0.2, "no corner: " + turn);
        check(curve.tightest() > 15 && curve.tightest() < 200, "the bend's radius: " + curve.tightest());
        check(curve.steepest() > 0.05 && curve.steepest() < 0.3, "the slope: " + curve.steepest());
        int station = curve.nodeIndex()[3];
        for (int i = station - 5; i <= station + 5; i++) check(Math.abs(curve.points().get(i).y() - 70) < 1e-6, "level at the platform: " + curve.points().get(i));

        TrackCurve.Curve close = TrackCurve.through(List.of(new Point(0, 64, 0), new Point(16, 66, 0), new Point(30, 64, 0)), new boolean[]{true, true, true});
        for (Point p : close.points()) check(!Double.isNaN(p.y()) && p.y() >= 64 - 1e-9 && p.y() <= 66 + 1e-9, "stations side by side: " + p);

        // A ring: it closes, without a corner or a step where it does.
        List<Point> corners = List.of(new Point(0, 64, 0), new Point(80, 64, 0), new Point(110, 70, 50), new Point(80, 70, 110), new Point(0, 66, 110), new Point(-30, 64, 50));
        TrackCurve.Curve ring = TrackCurve.through(corners, new boolean[]{true, false, false, true, false, false}, true);
        List<Point> round = ring.points();
        check(round.getFirst().equals(round.getLast()), "ends where it begins: " + round.getFirst() + " " + round.getLast());
        for (int i = 0; i < corners.size(); i++) {
            Point want = corners.get(i), got = round.get(ring.nodeIndex()[i]);
            check(Math.hypot(want.x() - got.x(), want.z() - got.z()) < 1e-6 && Math.abs(want.y() - got.y()) < 1e-6, "the ring passes over node " + i + ": " + got);
        }
        int m = round.size() - 1;
        for (int i = 0; i < m; i++) {
            Point a = round.get((i + m - 1) % m), b = round.get(i), c = round.get(i + 1);
            double bend = Math.atan2(c.z() - b.z(), c.x() - b.x()) - Math.atan2(b.z() - a.z(), b.x() - a.x());
            check(Math.abs(Math.IEEEremainder(bend, 2 * Math.PI)) < 0.2, "no corner on the ring at " + i + ": " + bend);
            check(Math.abs((c.y() - b.y()) - (b.y() - a.y())) < 0.12, "no kink on the ring at " + i);
        }
        for (int i = -5; i <= 5; i++) check(Math.abs(round.get((i + m) % m).y() - 64) < 1e-6, "level on both sides of where it closes: " + i);

        System.out.println(checks + " checks, " + failures + " failed");
        if (failures > 0) System.exit(1);
    }
}
