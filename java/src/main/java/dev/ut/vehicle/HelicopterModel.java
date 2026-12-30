package dev.ut.vehicle;

import net.minecraft.world.phys.Vec3;

/** How a helicopter flies: straight up and down with its own keys, forward by leaning; let go, and it hovers. */
public final class HelicopterModel {
    private static final double CLIMB = 9.0, SINK = 7.0;

    private HelicopterModel() {
    }

    /** @param pilot whether somebody sits at the stick; without, it comes down by itself and lands softly */
    public static void step(VehicleState v, VehicleDefinition def, boolean pilot, double groundY, double dt) {
        double lift = pilot ? Math.max(-1, Math.min(1, v.lift)) : -0.45;
        double height = v.position.y - groundY;
        if (!v.airborne) {
            v.position = new Vec3(v.position.x, groundY, v.position.z);
            v.verticalSpeed = 0;
            v.speed = 0;
            v.pitch = 0;
            if (lift > 0.1) v.airborne = true;
            else return;
        }
        double target = lift > 0 ? lift * CLIMB : lift * SINK;
        // The last metres to the ground go slowly.
        if (target < 0) target = Math.max(target, -Math.max(0.8, height * 0.9));
        v.verticalSpeed += (target - v.verticalSpeed) * Math.min(1, 2.5 * dt);
        // Without a push it slows down until it stands in the air.
        if (v.throttle == 0) v.speed *= Math.pow(0.45, dt);
        if (Math.abs(v.speed) < 0.05) v.speed = 0;
        float lean = (float) (-10 * v.speed / def.maxSpeed() - 6 * v.throttle + 6 * v.brake * Math.min(1, v.speed / 5));
        v.pitch += (lean - v.pitch) * (float) Math.min(1, 3 * dt);
        double y = v.position.y + v.verticalSpeed * dt;
        if (y <= groundY && v.verticalSpeed <= 0) {
            y = groundY;
            v.airborne = false;
            v.verticalSpeed = 0;
            v.speed = 0;
            v.pitch = 0;
        }
        v.position = new Vec3(v.position.x, Math.max(y, groundY), v.position.z);
    }
}
