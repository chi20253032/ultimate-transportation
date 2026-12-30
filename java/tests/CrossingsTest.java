import dev.ut.infra.Crossings;
import java.util.ArrayList;
import java.util.List;

/** Where the tracks of two lines cross. Run without the game. */
public class CrossingsTest {
    private static int checks;

    private static Crossings.Track line(String id, double x0, double y0, double z0, double x1, double y1, double z1) {
        double length = Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0));
        int n = (int) Math.ceil(length / 2);
        List<double[]> points = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            double u = (double) i / n;
            points.add(new double[]{x0 + (x1 - x0) * u, y0 + (y1 - y0) * u, z0 + (z1 - z0) * u, length * u});
        }
        return new Crossings.Track(id, points);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Crossings.Track east = line("east", -100, 64, 0, 100, 64, 0);
        List<Crossings.Meet> right = Crossings.find(List.of(east, line("north", 0, 64, -100, 0, 64, 100)));
        check(right.size() == 1, "a cross meets once: " + right);
        Crossings.Meet m = right.getFirst();
        check(Math.abs((m.fromA() + m.toA()) / 2 - 100) < 1.5 && Math.abs((m.fromB() + m.toB()) / 2 - 100) < 1.5, "in the middle of both: " + m);
        check(m.toA() - m.fromA() > 9 && m.toA() - m.fromA() < 15, "as long as a train's width and some room: " + m);
        List<Crossings.Meet> flat = Crossings.find(List.of(east, line("slant", -100, 64, -20, 100, 64, 20)));
        check(flat.size() == 1 && flat.getFirst().toA() - flat.getFirst().fromA() > 30, "a flat angle takes longer: " + flat);
        check(Crossings.find(List.of(east, line("above", 0, 70, -100, 0, 70, 100))).isEmpty(), "a viaduct is no crossing");
        check(Crossings.find(List.of(east, line("beside", -100, 64, 4, 100, 64, 4))).isEmpty(), "nor are two tracks side by side");
        check(Crossings.find(List.of(east, line("same", -100, 64, 1, 100, 64, 1))).isEmpty(), "nor two in one place all along");
        check(Crossings.find(List.of(east, line("n1", -50, 64, -50, -50, 64, 50), line("n2", 50, 64, 50, 50, 64, -50))).size() == 2, "two lines, two crossings");
        // There and back over the same line.
        List<double[]> loop = new ArrayList<>(line("", -20, 64, -60, -20, 64, 40).points());
        for (double[] p : line("", -20, 64, 40, 20, 64, 40).points()) loop.add(new double[]{p[0], p[1], p[2], 100 + p[3]});
        for (double[] p : line("", 20, 64, 40, 20, 64, -60).points()) loop.add(new double[]{p[0], p[1], p[2], 140 + p[3]});
        List<Crossings.Meet> twice = Crossings.find(List.of(east, new Crossings.Track("loop", loop)));
        check(twice.size() == 2, "a loop crosses twice: " + twice);
        check(!twice.get(0).key().equals(twice.get(1).key()), "and each has its own name");
        // A figure of eight: two points, and the end that lies at the beginning is no crossing.
        List<double[]> eight = new ArrayList<>();
        double[][] corners = {{0, 0}, {0, 60}, {40, 60}, {40, 30}, {-40, 30}, {-40, -30}, {0, -30}, {0, 0}};
        double way = 0;
        for (int i = 0; i + 1 < corners.length; i++) {
            List<double[]> part = line("", corners[i][0], 64, corners[i][1], corners[i + 1][0], 64, corners[i + 1][1]).points();
            for (double[] p : part) eight.add(new double[]{p[0], p[1], p[2], way + p[3]});
            way = eight.getLast()[3];
        }
        List<Crossings.Meet> self = Crossings.find(List.of(new Crossings.Track("eight", eight)));
        check(self.size() == 1 && self.getFirst().a().equals("eight") && self.getFirst().b().equals("eight"), "a line crosses itself once: " + self);
        check(Math.abs((self.getFirst().fromA() + self.getFirst().toA()) / 2 - 30) < 2 && Math.abs((self.getFirst().fromB() + self.getFirst().toB()) / 2 - 170) < 2, "at both of its places: " + self);
        System.out.println("Crossings: " + checks + " checks passed");
    }
}
