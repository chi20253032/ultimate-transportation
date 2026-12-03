package dev.ut.vehicle;

import net.minecraft.util.math.Vec3d;

/**
 * Water extension: buoyancy and wave motion for "water" vehicles.
 *
 * Direct port of ut-core (Rust) marine.rs — same constants and semantics.
 * Writes the vertical channel of {@link VehicleState}
 * (position.y = floating height, pitch = bow trim).
 */
public final class MarineModel {
    private MarineModel() {
    }

    /** Fraction of the hull height submerged at rest, by load factor 0..1. */
    public static double draftFraction(double load) {
        double clamped = Math.max(0.0, Math.min(1.0, load));
        return 0.35 + 0.40 * clamped;
    }

    /** Wave bobbing offset (metres); amplitude shrinks as speed rises. */
    public static double bobOffset(double timeS, double speedRatio) {
        double ratio = Math.max(0.0, Math.min(1.0, speedRatio));
        double amp = 0.15 * (1.0 - 0.5 * ratio);
        return amp * Math.sin(timeS * 0.9);
    }

    /**
     * Advance the floating state by one step.
     *
     * @param waterY     water surface height
     * @param load       0.0 (empty) .. 1.0 (fully loaded)
     * @param hullHeight vehicle definition height (draft fraction base)
     * @param maxSpeed   definition max speed (for the speed ratio)
     * @param timeS      world clock in seconds (drives the wave phase)
     */
    public static void step(VehicleState v, double waterY, double load,
                            double hullHeight, double maxSpeed, double timeS) {
        double ratio = maxSpeed > 0.0
                ? Math.max(0.0, Math.min(1.0, Math.abs(v.speed) / maxSpeed))
                : 0.0;
        double draft = draftFraction(load) * hullHeight;
        double y = waterY - draft + bobOffset(timeS, ratio);
        v.position = new Vec3d(v.position.x, y, v.position.z);
        // Slight bow-up trim under power, in degrees, for rendering.
        v.pitch = (float) (ratio * 2.0);
    }
}
