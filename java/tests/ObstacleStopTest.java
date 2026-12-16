import dev.ut.infra.ObstacleStopLogic;

/**
 * Standalone test harness for the autopilot obstacle stop
 * (improvement 2026-12-15 item 2). No Minecraft/Fabric on the
 * classpath: it exercises the production math in
 * {@link ObstacleStopLogic} through a tick loop that mirrors the
 * running branch of InfraManager.stepAutopilots exactly —
 * station-profile desired speed, braking-curve cap from the
 * movement limit, speed slew, arc integration, hard position clamp.
 * The obstacle geometry fed to the logic mirrors what
 * InfraManager.constraintFor computes from live vehicles/players/
 * blocks; that wiring itself is verified by compilation
 * (java/manual-build.sh), not by this harness.
 *
 * Run:
 *   javac -d /tmp/ut-obstacle-test \
 *     java/src/main/java/dev/ut/infra/ObstacleStopLogic.java \
 *     java/tests/ObstacleStopTest.java
 *   java -cp /tmp/ut-obstacle-test ObstacleStopTest
 */
public final class ObstacleStopTest {
    private static int checks;
    private static int failures;

    // Commuter train head car (VehicleDefinition ut:commuter_train_front).
    private static final double HEAD_HALF = 10.0;      // length 20
    private static final double TRAIN_HALF_W = 1.45;   // width 2.9
    private static final double TRAIN_Y = 64.0;
    private static final double TRAIN_H = 3.6;
    private static final double CRUISE = 12.0;         // InfraManager CRUISE_MPS
    private static final double DT = 1.0 / 20.0;

    /** Supplies the movement limit (m) for the train's current arc. */
    private interface Limit {
        double at(double arc, int dir, double t);
    }

    private record Result(double startArc, double brakeStartArc, double stopArc,
                          double stopTimeS, double finalSpeed,
                          double minGap, boolean overlapped, boolean stopped) {
    }

    /**
     * Mirror of InfraManager.stepAutopilots' running branch with a
     * far-away target station (desired = cruise unless limited).
     * {@code nearFace} is the obstacle's near-face arc, used only to
     * measure the front-face gap; pass NaN when there is none.
     */
    private static Result simulate(double startArc, int dir, double startSpeed,
                                   Limit limit, double nearFace, double maxSeconds) {
        return simulate(startArc, dir, startSpeed, limit, nearFace, maxSeconds, true);
    }

    private static Result simulate(double startArc, int dir, double startSpeed,
                                   Limit limit, double nearFace, double maxSeconds,
                                   boolean breakOnStop) {
        double arc = startArc;
        double speed = startSpeed;
        double brakeStartArc = Double.NaN;
        double minGap = Double.POSITIVE_INFINITY;
        boolean overlapped = false;
        boolean stopped = false;
        double t = 0;
        for (int tick = 0; tick < maxSeconds / DT; tick++) {
            t += DT;
            double limitDist = limit.at(arc, dir, t);
            double desired = CRUISE;
            if (limitDist < Double.POSITIVE_INFINITY) {
                desired = Math.min(desired,
                        ObstacleStopLogic.desiredSpeedForLimit(limitDist));
            }
            if (Double.isNaN(brakeStartArc) && desired < CRUISE - 0.01
                    && speed >= CRUISE - 0.01) {
                brakeStartArc = arc;
            }
            speed = ObstacleStopLogic.stepSpeed(speed, desired, DT);
            double prevArc = arc;
            arc += dir * speed * DT;
            if (limitDist < Double.POSITIVE_INFINITY) {
                double limitCenter = prevArc + dir * limitDist;
                if ((arc - limitCenter) * dir > 0) {
                    arc = limitCenter;
                    speed = 0;
                }
            }
            if (!Double.isNaN(nearFace)) {
                double front = arc + dir * HEAD_HALF;
                double gap = (nearFace - front) * dir;
                minGap = Math.min(minGap, gap);
                if (gap < 0) overlapped = true;
            }
            if (speed < 0.05 && limitDist <= 0.35) {
                stopped = true;
                // Keep ticking briefly so the settle to exactly 0 and
                // the final gap are the true end state.
                if (speed == 0.0 && breakOnStop) break;
            }
        }
        return new Result(startArc, brakeStartArc, arc, t, speed,
                minGap, overlapped, stopped);
    }

    private static void check(String name, boolean ok, String detail) {
        checks++;
        if (!ok) failures++;
        System.out.printf("%s %-52s %s%n", ok ? "PASS" : "FAIL", name, detail);
    }

    private static String fmt(Result r, int dir) {
        double travelled = (r.stopArc() - r.startArc()) * dir;
        double braking = Double.isNaN(r.brakeStartArc()) ? Double.NaN
                : (r.stopArc() - r.brakeStartArc()) * dir;
        return String.format(
                "travelled=%.2f m brakingDist=%.2f m stopArc=%.2f "
                        + "finalGap=%.2f m minGap=%.2f m time=%.1f s",
                travelled, braking, r.stopArc(),
                Double.isInfinite(r.minGap()) ? Double.NaN : r.minGap(),
                r.minGap(), r.stopTimeS());
    }

    public static void main(String[] args) {
        // ---- 1. Stopped train ahead (session-16 limit, gap 3 m) ----
        // Leader near face (span lo) at arc 100; head centre starts 0.
        {
            double near = 100.0;
            Limit limit = (arc, dir, t) -> Math.max(0.0,
                    (near - ObstacleStopLogic.MIN_GAP_M - HEAD_HALF) - arc);
            Result r = simulate(0, 1, CRUISE, limit, near, 60);
            System.out.println("[1] stopped train ahead: " + fmt(r, 1));
            check("1 stops behind train ahead", r.stopped() && !r.overlapped(), fmt(r, 1));
            check("1 final gap = MIN_GAP + settle offset",
                    r.minGap() > 3.0 && r.minGap() < 3.6, "gap=" + r.minGap());
            check("1 braking distance from 12 m/s ~60 m",
                    (r.stopArc() - r.brakeStartArc()) > 55
                            && (r.stopArc() - r.brakeStartArc()) < 65,
                    "braking=" + (r.stopArc() - r.brakeStartArc()));
        }

        // ---- 2. Car standing on the track (non-rail vehicle) ----
        // city_car: length 4.4, width 1.8, height 2.38, centre arc 100, aligned.
        {
            double centre = 100.0, near = centre - 2.2;
            Limit limit = (arc, dir, t) -> ObstacleStopLogic.obstacleLimitDist(
                    arc, dir, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    centre, 0.0, 2.2, 0.9, TRAIN_Y, 2.38,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            Result r = simulate(0, 1, CRUISE, limit, near, 60);
            System.out.println("[2] car on track: " + fmt(r, 1));
            check("2 stops behind car, no overlap",
                    r.stopped() && !r.overlapped(), fmt(r, 1));
            check("2 final gap ~ OBSTACLE_GAP + settle",
                    r.minGap() > 2.0 && r.minGap() < 2.6, "gap=" + r.minGap());
        }

        // ---- 3. Solid block wall across the track (scan model) ----
        // Wall near face at arc 100. Each tick the scan samples
        // front+0.25, +1.25, ...; first sample inside the wall binds.
        {
            double face = 100.0;
            Limit limit = (arc, dir, t) -> {
                double front = arc + dir * HEAD_HALF;
                for (double d = 0.25; d <= ObstacleStopLogic.BLOCK_SCAN_AHEAD_M;
                     d += ObstacleStopLogic.BLOCK_SCAN_STEP_M) {
                    double sample = front + dir * d;
                    if ((sample - face) * dir >= 0) {
                        return ObstacleStopLogic.blockLimitDist(
                                arc, dir, HEAD_HALF, sample);
                    }
                }
                return Double.POSITIVE_INFINITY;
            };
            Result r = simulate(0, 1, CRUISE, limit, face, 60);
            System.out.println("[3] block wall: " + fmt(r, 1));
            check("3 stops before wall, no overlap",
                    r.stopped() && !r.overlapped(), fmt(r, 1));
            check("3 gap to wall face >= OBSTACLE_GAP - scan step",
                    r.minGap() >= ObstacleStopLogic.OBSTACLE_GAP_M
                            - ObstacleStopLogic.BLOCK_SCAN_STEP_M - 1e-9,
                    "gap=" + r.minGap());
            check("3 braking distance fits scan lookahead",
                    (r.stopArc() - r.brakeStartArc())
                            < ObstacleStopLogic.BLOCK_SCAN_AHEAD_M
                            - ObstacleStopLogic.OBSTACLE_GAP_M,
                    "braking=" + (r.stopArc() - r.brakeStartArc()));
        }

        // ---- 4. Player standing on the track centre ----
        {
            double centre = 100.0, near = centre - 0.3;
            Limit limit = (arc, dir, t) -> ObstacleStopLogic.obstacleLimitDist(
                    arc, dir, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    centre, 0.0, 0.3, 0.0, TRAIN_Y, 1.8,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            Result r = simulate(0, 1, CRUISE, limit, near, 60);
            System.out.println("[4] player on track: " + fmt(r, 1));
            check("4 stops before player", r.stopped() && !r.overlapped(), fmt(r, 1));
        }

        // ---- 5. Non-obstacles must not limit (INF) ----
        {
            double platformPlayer = ObstacleStopLogic.obstacleLimitDist(
                    0, 1, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    100, 1.65, 0.3, 0.0, TRAIN_Y, 1.8,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            check("5a player at platform edge (lat 1.65) ignored",
                    platformPlayer == Double.POSITIVE_INFINITY, "limit=" + platformPlayer);
            double carBeside = ObstacleStopLogic.obstacleLimitDist(
                    0, 1, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    100, 3.0, 2.2, 0.9, TRAIN_Y, 2.38,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            check("5b car beside track (lat 3.0) ignored",
                    carBeside == Double.POSITIVE_INFINITY, "limit=" + carBeside);
            double planeAbove = ObstacleStopLogic.obstacleLimitDist(
                    0, 1, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    100, 0.0, 4.0, 5.5, TRAIN_Y + 10, 2.7,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            check("5c plane 10 m overhead ignored",
                    planeAbove == Double.POSITIVE_INFINITY, "limit=" + planeAbove);
            double behind = ObstacleStopLogic.obstacleLimitDist(
                    100, 1, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    50, 0.0, 2.2, 0.9, TRAIN_Y, 2.38,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            check("5d obstacle behind ignored",
                    behind == Double.POSITIVE_INFINITY, "limit=" + behind);
        }

        // ---- 6. Obstacle appears inside braking distance (hard clamp) ----
        // Car near face only 15 m ahead of the front at 12 m/s:
        // braking curve alone needs ~60 m, clamp must prevent overlap.
        {
            double centre = 27.2, near = centre - 2.2; // front starts at 10
            Limit limit = (arc, dir, t) -> ObstacleStopLogic.obstacleLimitDist(
                    arc, dir, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    centre, 0.0, 2.2, 0.9, TRAIN_Y, 2.38,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            Result r = simulate(0, 1, CRUISE, limit, near, 60);
            System.out.println("[6] sudden obstacle 15 m ahead: " + fmt(r, 1));
            check("6 hard clamp: no overlap, gap kept",
                    !r.overlapped() && r.minGap() >= 2.0 - 1e-9, fmt(r, 1));
        }

        // ---- 7. Reverse running (dir = -1) toward a car ----
        {
            double centre = 100.0, near = centre + 2.2;
            Limit limit = (arc, dir, t) -> ObstacleStopLogic.obstacleLimitDist(
                    arc, dir, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                    centre, 0.0, 2.2, 0.9, TRAIN_Y, 2.38,
                    ObstacleStopLogic.OBSTACLE_GAP_M);
            Result r = simulate(200, -1, CRUISE, limit, near, 60);
            System.out.println("[7] reverse toward car: " + fmt(r, -1));
            check("7 stops behind car in reverse",
                    r.stopped() && !r.overlapped()
                            && r.minGap() > 2.0 && r.minGap() < 2.6, fmt(r, -1));
        }

        // ---- 8. Obstacle clears: train resumes ----
        {
            double centre = 100.0, near = centre - 2.2;
            Limit limit = (arc, dir, t) -> t > 25.0
                    ? Double.POSITIVE_INFINITY
                    : ObstacleStopLogic.obstacleLimitDist(
                            arc, dir, HEAD_HALF, TRAIN_HALF_W, TRAIN_Y, TRAIN_H,
                            centre, 0.0, 2.2, 0.9, TRAIN_Y, 2.38,
                            ObstacleStopLogic.OBSTACLE_GAP_M);
            // Run 40 s; after clearing at 25 s it must be moving again
            // and pass the former obstacle position.
            Result r = simulate(0, 1, CRUISE, limit, Double.NaN, 40, false);
            System.out.printf("[8] obstacle clears at 25 s: stopArc=%.2f "
                    + "finalSpeed=%.2f time=%.1f%n", r.stopArc(), r.finalSpeed(), r.stopTimeS());
            check("8 resumes and passes after clear",
                    r.stopArc() > near && r.finalSpeed() > 6.0,
                    "arc=" + r.stopArc() + " speed=" + r.finalSpeed());
        }

        // ---- 9. Following a leader moving at 6 m/s ----
        {
            double[] leaderNear = {100.0};
            Limit limit = (arc, dir, t) -> {
                leaderNear[0] = 100.0 + 6.0 * t;
                return Math.max(0.0,
                        (leaderNear[0] - ObstacleStopLogic.MIN_GAP_M - HEAD_HALF) - arc);
            };
            // nearFace moves; measure gap manually via final state:
            Result r = simulate(0, 1, CRUISE, limit, Double.NaN, 30);
            double finalGap = (100.0 + 6.0 * r.stopTimeS())
                    - (r.stopArc() + HEAD_HALF);
            System.out.printf("[9] following 6 m/s leader: arc=%.2f speed=%.2f "
                    + "finalGap=%.2f%n", r.stopArc(), r.finalSpeed(), finalGap);
            check("9 follows without overlap, gap >= MIN_GAP",
                    finalGap >= ObstacleStopLogic.MIN_GAP_M - 1e-9
                            && Math.abs(r.finalSpeed() - 6.0) < 1.0,
                    "gap=" + finalGap + " speed=" + r.finalSpeed());
        }

        System.out.printf("%n%d checks, %d failures%n", checks, failures);
        if (failures > 0) System.exit(1);
    }
}
