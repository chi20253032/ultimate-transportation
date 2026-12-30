import dev.ut.infra.LightPhases;
import dev.ut.infra.LightPhases.Light;
import java.util.List;

/** java -cp … LightPhasesTest: the traffic lights' clock, without the game. */
public final class LightPhasesTest {
    private static int failures;

    private static void check(boolean fine, String what) {
        if (fine) return;
        failures++;
        System.out.println("FAIL " + what);
    }

    public static void main(String[] args) {
        // A junction of two streets with a light in each of the four arms, and another junction far away.
        List<Light> lights = List.of(new Light(0, 64, 8, 0), new Light(0, 64, -8, 180), new Light(8, 64, 0, 270), new Light(-8, 64, 0, 90),
                new Light(300, 64, 0, 90));
        int[] greens = new int[5];
        for (long t = 0; t < 2L * LightPhases.HALF; t++) {
            int[] now = LightPhases.at(lights, t);
            check(now[0] == now[1] && now[2] == now[3], "both ends of a street show the same at " + t);
            check(now[0] == LightPhases.RED || now[2] == LightPhases.RED, "never both streets at " + t);
            for (int i = 0; i < 5; i++) if (now[i] == LightPhases.GREEN) greens[i]++;
        }
        for (int g : greens) check(g == LightPhases.GREEN_T, "each gets its turn: " + g);
        check(LightPhases.at(List.of(), 5).length == 0, "no lights");
        System.out.println(failures + " failed");
        if (failures > 0) System.exit(1);
    }
}
