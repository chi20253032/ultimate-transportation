package dev.ut.infra;

/**
 * Pure math for the autopilot train obstacle stop (improvement
 * 2026-12-15, item 2). No Minecraft types: {@link InfraManager} feeds
 * it arc-space geometry (route arc metres, lateral metres, world Y)
 * and applies the returned movement limit through the same braking
 * profile the session-16 block/train-ahead limits already used.
 *
 * <p>What counts as an obstacle is decided by the caller:
 * <ul>
 *   <li>another train ahead — session 16, unchanged, gap
 *       {@link #MIN_GAP_M};</li>
 *   <li>a non-rail vehicle (car/bus/truck/plane/ferry) whose body
 *       overlaps the train's lateral/vertical envelope ahead;</li>
 *   <li>a player standing with their centre inside the train's
 *       lateral envelope ahead (platform-edge bystanders, whose centre
 *       is outside the envelope, never stop the train);</li>
 *   <li>a solid block intruding into the scanned centre band of the
 *       track ahead (see InfraManager for the scan geometry and why
 *       the band is narrower than the train).</li>
 * </ul>
 *
 * <p>All limits are expressed as "metres the head centre may still
 * travel" and are enforced twice by the caller: as a braking-curve
 * speed cap ({@link #desiredSpeedForLimit}) and as a hard position
 * clamp, so even a limit that appears inside the braking distance
 * (obstacle spawning/teleporting in front of a moving train) stops
 * the train at the limit instead of letting it pass through — at the
 * price of an unrealistically abrupt final stop in that case.
 */
public final class ObstacleStopLogic {
    /** Minimum gap (m) kept to the train ahead (session 16). */
    public static final double MIN_GAP_M = 3.0;
    /** Minimum gap (m) kept to a non-train obstacle's near face. */
    public static final double OBSTACLE_GAP_M = 2.0;
    /** Braking-curve deceleration (m/s^2) for movement limits. */
    public static final double BRAKE_A = 1.2;
    /** Acceleration/deceleration slew (m/s^2) toward the desired speed. */
    public static final double SLEW_A = 1.5;
    /**
     * How far ahead (m, from the train's front face) block obstacles
     * are scanned. Must exceed the braking distance from the 12 m/s
     * autopilot cruise: 12^2 / (2 * 1.2) = 60 m, plus the gap and the
     * scan granularity, so a block first seen at the scan edge can
     * still be stopped for on the braking curve alone.
     */
    public static final double BLOCK_SCAN_AHEAD_M = 70.0;
    /** Arc step (m) of the block scan. */
    public static final double BLOCK_SCAN_STEP_M = 1.0;
    /**
     * Lateral half-width (m) of the block scan band. Deliberately
     * narrower than the train half-width (1.45 m commuter): built
     * station platforms start at lateral 1.65 m (block centres), so a
     * platform block can reach in to lateral 1.65 - sqrt(2)/2 = 0.94 m
     * at worst; scanning only |lat| <= 0.75 can therefore never
     * false-trigger on the mod's own platforms/roofs. The price,
     * documented as a limitation: a block intruding only into the
     * outer 0.7 m of the train's side is not detected.
     */
    public static final double BLOCK_SCAN_HALF_WIDTH_M = 0.75;

    private ObstacleStopLogic() {
    }

    /**
     * Braking-curve speed cap (m/s) for a movement limit
     * {@code limitDist} metres ahead of the head centre. The 0.3 m
     * offset means the curve reaches zero slightly before the limit,
     * so the train settles ~0.3 m short of it instead of creeping
     * into the hard clamp. Identical to the session-16 profile.
     */
    public static double desiredSpeedForLimit(double limitDist) {
        if (limitDist <= 0.05) return 0.0;
        return Math.sqrt(2.0 * BRAKE_A * Math.max(0.0, limitDist - 0.3));
    }

    /** One tick of speed slew toward {@code desired} (session 16). */
    public static double stepSpeed(double speed, double desired, double dt) {
        double accel = SLEW_A * dt;
        return speed < desired ? Math.min(desired, speed + accel)
                : Math.max(desired, speed - accel);
    }

    /**
     * Movement limit imposed by one obstacle, or
     * {@link Double#POSITIVE_INFINITY} when the obstacle does not
     * constrain the train.
     *
     * @param trainArc      head-centre arc position
     * @param dir           travel direction (+1 toward larger arc)
     * @param headHalf      half length of the head car
     * @param trainHalfWidth half width of the train
     * @param trainY        train base Y (world)
     * @param trainHeight   train height
     * @param obsArc        obstacle centre projected onto the route arc
     * @param obsLateral    obstacle centre lateral distance from the
     *                      route centre line (absolute)
     * @param obsHalfAlong  obstacle half extent along the route arc
     * @param obsHalfLateral obstacle half extent across the route;
     *                      pass 0 for a player, so only a centre inside
     *                      the train envelope counts
     * @param obsY          obstacle base Y (world)
     * @param obsHeight     obstacle height
     * @param gap           gap to keep to the obstacle's near face
     * @return metres the head centre may still travel (>= 0), or INF
     */
    public static double obstacleLimitDist(
            double trainArc, int dir, double headHalf,
            double trainHalfWidth, double trainY, double trainHeight,
            double obsArc, double obsLateral,
            double obsHalfAlong, double obsHalfLateral,
            double obsY, double obsHeight, double gap) {
        // Lateral envelope overlap.
        if (obsLateral >= trainHalfWidth + obsHalfLateral) {
            return Double.POSITIVE_INFINITY;
        }
        // Vertical envelope overlap (a plane overhead or a ferry in a
        // channel below the line does not block the train).
        if (obsY >= trainY + trainHeight || obsY + obsHeight <= trainY) {
            return Double.POSITIVE_INFINITY;
        }
        double front = trainArc + dir * headHalf;
        double nearFace = obsArc - dir * obsHalfAlong;
        double farFace = obsArc + dir * obsHalfAlong;
        // Entirely behind the front face: already passed / alongside
        // the consist body, never a reason to stop.
        if ((farFace - front) * dir <= 0) {
            return Double.POSITIVE_INFINITY;
        }
        // Head centre may advance until the front face is `gap` short
        // of the obstacle's near face. An obstacle already inside the
        // gap (or straddling the front) yields 0: stop now.
        return Math.max(0.0, (nearFace - dir * gap - front) * dir);
    }

    /**
     * Movement limit imposed by a solid block first sampled at arc
     * {@code hitArc}. The sample point lies inside the block; the
     * block's near face is at most one scan step behind it (the
     * previous sample on the same scan row was clear), so stopping
     * the front face {@link #OBSTACLE_GAP_M} short of the sample
     * keeps at least {@code OBSTACLE_GAP_M - BLOCK_SCAN_STEP_M}
     * metres to the actual face.
     */
    public static double blockLimitDist(double trainArc, int dir,
                                        double headHalf, double hitArc) {
        double front = trainArc + dir * headHalf;
        return Math.max(0.0, (hitArc - dir * OBSTACLE_GAP_M - front) * dir);
    }
}
