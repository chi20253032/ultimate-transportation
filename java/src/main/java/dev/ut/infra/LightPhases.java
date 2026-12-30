package dev.ut.infra;

import java.util.ArrayList;
import java.util.List;

/**
 * The traffic lights' clock. Lights close to each other belong to one junction: those that face along the same
 * street are green together, and the crossing street waits. Plain numbers only, tested without the game.
 */
public final class LightPhases {
    /** Lights at most this far (m) apart belong to one junction. */
    public static final double JUNCTION_M = 26.0;
    public static final int GREEN = 0, YELLOW = 1, RED = 2;
    /** Lengths in ticks. After yellow, everybody waits a moment. */
    public static final int GREEN_T = 240, YELLOW_T = 50, ALL_RED_T = 30;
    public static final int HALF = GREEN_T + YELLOW_T + ALL_RED_T;

    /** A light: where it stands, and the direction (degrees) its lamps face. */
    public record Light(double x, double y, double z, float yaw) {
    }

    private LightPhases() {
    }

    /** What every light shows at a time. */
    public static int[] at(List<Light> lights, long time) {
        int[] junction = junctions(lights);
        int[] out = new int[lights.size()];
        for (int i = 0; i < out.length; i++) {
            Light first = lights.get(junction[i]);
            // The street is the same whether one looks up or down it.
            double turn = Math.abs(Math.IEEEremainder(lights.get(i).yaw - first.yaw, 180));
            long phase = Math.floorMod(time + (turn > 45 ? HALF : 0), 2L * HALF);
            out[i] = phase < GREEN_T ? GREEN : phase < GREEN_T + YELLOW_T ? YELLOW : RED;
        }
        return out;
    }

    /** For every light the number of the first light of its junction. */
    static int[] junctions(List<Light> lights) {
        int[] first = new int[lights.size()];
        java.util.Arrays.fill(first, -1);
        for (int i = 0; i < first.length; i++) {
            if (first[i] >= 0) continue;
            List<Integer> open = new ArrayList<>(List.of(i));
            first[i] = i;
            while (!open.isEmpty()) {
                Light a = lights.get(open.removeLast());
                for (int k = 0; k < first.length; k++) {
                    Light b = lights.get(k);
                    if (first[k] < 0 && Math.abs(a.y - b.y) < 8 && Math.hypot(a.x - b.x, a.z - b.z) <= JUNCTION_M) {
                        first[k] = i;
                        open.add(k);
                    }
                }
            }
        }
        return first;
    }
}
