package dev.ut.vehicle;

import net.minecraft.util.math.Vec3d;

/**
 * Aviation extension: vertical flight model for "air" vehicles.
 *
 * Direct port of ut-core (Rust) flight.rs — same constants and semantics:
 * ground roll, lift-off, climb/sink, simplified stall. The base
 * {@link VehicleState#step} integrates horizontal motion only; this model
 * owns the vertical channel (position.y, pitch, airborne, verticalSpeed).
 *
 * Input adaptation: the Java input payload has no dedicated elevator
 * channel, so the manager passes the driver's throttle as the elevator
 * input (documented in reports; the Rust core takes an explicit elevator).
 */
public final class FlightModel {
    /** Speed below which lift collapses while airborne (m/s). */
    public final double stallSpeed;
    /** Minimum ground-roll speed at which lift-off is allowed (m/s). */
    public final double takeoffSpeed;
    /** Maximum climb rate at full elevator input (m/s). */
    public final double maxClimb;
    /** Sink rate in a stall (m/s, negative). */
    public final double stallSink;

    private FlightModel(double stallSpeed, double takeoffSpeed, double maxClimb, double stallSink) {
        this.stallSpeed = stallSpeed;
        this.takeoffSpeed = takeoffSpeed;
        this.maxClimb = maxClimb;
        this.stallSink = stallSink;
    }

    public static FlightModel fromDefinition(VehicleDefinition def) {
        return new FlightModel(def.maxSpeed() * 0.25, def.maxSpeed() * 0.30, 12.0, -6.0);
    }

    /**
     * Advance the vertical channel by dt seconds.
     *
     * @param elevator -1.0 (push down) .. 1.0 (pull up)
     * @param groundY  terrain/runway height under the vehicle
     */
    public void step(VehicleState v, double elevator, double groundY, double dt) {
        elevator = Math.max(-1.0, Math.min(1.0, elevator));
        if (!v.airborne) {
            v.verticalSpeed = 0.0;
            v.position = new Vec3d(v.position.x, groundY, v.position.z);
            if (v.speed >= takeoffSpeed && elevator > 0.3) {
                v.airborne = true;
            }
        }
        if (v.airborne) {
            double target = v.speed < stallSpeed ? stallSink : elevator * maxClimb;
            double rate = Math.min(1.0, 2.0 * dt);
            v.verticalSpeed += (target - v.verticalSpeed) * rate;
            double newY = v.position.y + v.verticalSpeed * dt;
            v.position = new Vec3d(v.position.x, newY, v.position.z);
            v.pitch = (float) (elevator * 15.0);
            if (v.position.y <= groundY) {
                v.position = new Vec3d(v.position.x, groundY, v.position.z);
                v.airborne = false;
                v.verticalSpeed = 0.0;
                v.pitch = 0.0f;
            }
        }
    }
}
