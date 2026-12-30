package dev.ut.infra;

import java.util.ArrayList;
import java.util.List;

/**
 * Railway block signalling logic (data layer, mirrored from ut-core's
 * `signal` module so all platforms agree on the same aspects).
 *
 * A block is a stretch of a route measured in arc-length metres from the
 * route start. Occupancy derives from train head positions along the route.
 * This layer computes aspects only; rendering signal lamps in the world is
 * the platform renderer's job. No game entities are involved.
 */
public final class SignalLogic {
    public enum Aspect { GREEN, YELLOW, RED }

    /** A signalling block: [startM, endM) in route arc length. */
    public record Block(String id, double startM, double endM) {
        public boolean contains(double posM) {
            return posM >= startM && posM < endM;
        }
    }

    private SignalLogic() {
    }

    /** Occupancy of each block given train head positions (arc-length metres). */
    public static List<Boolean> occupancy(List<Block> blocks, double[] trainPositionsM) {
        List<Boolean> result = new ArrayList<>(blocks.size());
        for (Block b : blocks) {
            boolean occupied = false;
            for (double p : trainPositionsM) {
                if (b.contains(p)) {
                    occupied = true;
                    break;
                }
            }
            result.add(occupied);
        }
        return result;
    }

    /** Aspect for a train about to enter block `index`. */
    public static Aspect aspectFor(int index, List<Boolean> occupied) {
        if (index >= 0 && index < occupied.size() && occupied.get(index)) return Aspect.RED;
        if (index + 1 < occupied.size() && occupied.get(index + 1)) return Aspect.YELLOW;
        return Aspect.GREEN;
    }

    /** The same on a ring, where the first block follows the last. */
    public static Aspect aspectFor(int index, List<Boolean> occupied, boolean ring) {
        Aspect aspect = aspectFor(index, occupied);
        return ring && aspect == Aspect.GREEN && index == occupied.size() - 1 && occupied.get(0) ? Aspect.YELLOW : aspect;
    }

    /**
     * Split a route of `lengthM` into consecutive blocks of `blockLengthM`
     * (the last block may be shorter). Block ids are `prefix-0`, `prefix-1`, ...
     */
    public static List<Block> uniformBlocks(String prefix, double lengthM, double blockLengthM) {
        List<Block> blocks = new ArrayList<>();
        if (lengthM <= 0 || blockLengthM <= 0) return blocks;
        int i = 0;
        for (double start = 0; start < lengthM; start += blockLengthM, i++) {
            blocks.add(new Block(prefix + "-" + i, start, Math.min(lengthM, start + blockLengthM)));
        }
        return blocks;
    }
}
