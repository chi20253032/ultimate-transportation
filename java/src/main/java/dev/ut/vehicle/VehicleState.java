package dev.ut.vehicle;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Runtime state of one vehicle. This object is the ONLY representation of a
 * vehicle: there is no backing game entity of any kind.
 */
public class VehicleState {
    public final UUID uuid;
    public final String definitionId;
    public Vec3d position;
    public float yaw;
    public float pitch;
    public double speed;
    public double throttle; // -1..1
    public double brake;    // 0..1
    /**
     * Server-side brake hold set by /ut stop (runtime only, not saved).
     * While set, client input payloads cannot overwrite throttle/brake:
     * the hold is what guarantees the stop command actually stops the
     * vehicle even if the driver keeps a key held. Cleared once the
     * vehicle is fully stopped and a neutral (no-throttle) payload has
     * been seen, or when the vehicle stops with no driver aboard.
     */
    public boolean stopHold;
    public boolean doorsOpen;
    public boolean lightsOn;
    /**
     * Lock state for road vehicles (vehicle-key feature). While locked,
     * only a driver holding this vehicle's key item may drive it. Saved.
     * Older saves have no entry and load as unlocked.
     */
    public boolean locked;
    public boolean airborne;
    public double verticalSpeed;
    public UUID consistId;  // nullable
    public int consistIndex;
    public String routeId;  // nullable
    public double energy = 1.0;
    /** player uuid -> seat index */
    public final Map<UUID, Integer> riders = new HashMap<>();

    public VehicleState(UUID uuid, String definitionId, Vec3d position, float yaw) {
        this.uuid = uuid;
        this.definitionId = definitionId;
        this.position = position;
        this.yaw = yaw;
    }

    /** Advance physics by dt seconds. Mirrors ut-core (Rust) step(). */
    public void step(VehicleDefinition def, double dt) {
        // Drag is calibrated per vehicle so that the full-throttle
        // terminal velocity is 1.25x the definition's max speed:
        //   drag = acceleration * |v| * v / (1.25 * maxSpeed)^2
        // Calibrating the terminal velocity to exactly maxSpeed made
        // maxSpeed an asymptote that is never reached in finite time
        // (the maglev measured 109.3 m/s against its 138.9 m/s design
        // speed, and reaching even 99% would need ~37.8 km at its old
        // 1.0 m/s^2 acceleration). With the 1.25 factor the clamp at
        // maxSpeed is reached in finite time/distance.
        // The previous fixed coefficient (0.02) capped every vehicle far
        // below its max speed — e.g. the plane plateaued at
        // sqrt(2.5/0.02) = 11.2 m/s, below its 21 m/s takeoff speed, which
        // made takeoff impossible (found in session-6 in-world testing).
        // Road EVs (powerType "battery") run on the energy field as their
        // battery charge: a flat battery produces no drive at all, and
        // driving drains the charge at a rate that makes range and
        // charging observable (full throttle empties a full battery in
        // ~200 s). Other categories keep the historical behaviour
        // (rail "electric" is catenary-powered in practice: the token
        // drain below never reaches zero in normal operation, and the
        // charge never gates the throttle).
        boolean batteryRoad = "road".equals(def.category()) && "battery".equals(def.powerType());
        double drive = (batteryRoad && energy <= 0.0) ? 0.0 : throttle;
        double drag = def.maxSpeed() > 0
                ? def.acceleration() * Math.abs(speed) * speed
                        / Math.pow(1.25 * def.maxSpeed(), 2)
                : 0.0;
        double accel = 0.0;
        if (drive > 0) {
            accel += def.acceleration() * drive;
        } else if (drive < 0) {
            accel += def.brakeDeceleration() * drive;
        }
        if (brake > 0) {
            double decel = def.brakeDeceleration() * brake;
            if (speed > 0) accel -= decel;
            else if (speed < 0) accel += decel;
        }
        accel -= drag;
        speed += accel * dt;
        if (brake > 0 && drive == 0) {
            if (accel < 0 && speed < 0) speed = 0;
            if (accel > 0 && speed > 0) speed = 0;
        }
        speed = Math.max(-def.maxSpeed() * 0.3, Math.min(def.maxSpeed(), speed));
        if (Math.abs(speed) < 0.001 && drive == 0) speed = 0;
        if (drive > 0 && energy > 0) {
            double rate = batteryRoad ? 0.005 : 0.0005;
            energy = Math.max(0.0, energy - dt * rate * drive);
        }
        double rad = Math.toRadians(yaw);
        Vec3d dir = new Vec3d(-Math.sin(rad), 0, Math.cos(rad));
        position = position.add(dir.multiply(speed * dt));
    }

    /** World position of a seat (used by the rider-follow system). */
    public Vec3d seatWorldPosition(VehicleDefinition def, int seatIndex) {
        VehicleDefinition.Seat seat = def.seats().get(seatIndex);
        double sx = seat.x(), sy = seat.y(), sz = seat.z();
        if ("road".equals(def.category()) && pitch != 0.0f) {
            // Road vehicles pitch with the terrain (session 15): rotate the
            // seat offset around the local X axis (nose-up positive, front
            // is +Z) so riders stay on their seats on a slope. Other
            // categories keep the historical yaw-only behaviour.
            double pr = Math.toRadians(pitch);
            double cosP = Math.cos(pr), sinP = Math.sin(pr);
            double ny = sy * cosP + sz * sinP;
            double nz = -sy * sinP + sz * cosP;
            sy = ny;
            sz = nz;
        }
        double rad = Math.toRadians(yaw);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double rx = sx * cos - sz * sin;
        double rz = sx * sin + sz * cos;
        return position.add(rx, sy, rz);
    }

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.put("uuid", Uuids.INT_STREAM_CODEC, uuid);
        nbt.putString("definitionId", definitionId);
        nbt.putDouble("x", position.x);
        nbt.putDouble("y", position.y);
        nbt.putDouble("z", position.z);
        nbt.putFloat("yaw", yaw);
        nbt.putFloat("pitch", pitch);
        nbt.putDouble("speed", speed);
        nbt.putBoolean("doorsOpen", doorsOpen);
        nbt.putBoolean("lightsOn", lightsOn);
        nbt.putBoolean("locked", locked);
        nbt.putDouble("energy", energy);
        nbt.putBoolean("airborne", airborne);
        nbt.putDouble("verticalSpeed", verticalSpeed);
        if (consistId != null) nbt.put("consistId", Uuids.INT_STREAM_CODEC, consistId);
        nbt.putInt("consistIndex", consistIndex);
        if (routeId != null) nbt.putString("routeId", routeId);
        return nbt;
    }

    public static VehicleState fromNbt(NbtCompound nbt) {
        VehicleState s = new VehicleState(
                nbt.get("uuid", Uuids.INT_STREAM_CODEC).orElse(new UUID(0L, 0L)),
                nbt.getString("definitionId", ""),
                new Vec3d(nbt.getDouble("x", 0.0), nbt.getDouble("y", 0.0), nbt.getDouble("z", 0.0)),
                nbt.getFloat("yaw", 0.0f));
        s.pitch = nbt.getFloat("pitch", 0.0f);
        s.speed = nbt.getDouble("speed", 0.0);
        s.doorsOpen = nbt.getBoolean("doorsOpen", false);
        s.lightsOn = nbt.getBoolean("lightsOn", false);
        s.locked = nbt.getBoolean("locked", false);
        s.energy = nbt.getDouble("energy", 0.0);
        s.airborne = nbt.getBoolean("airborne", false);
        s.verticalSpeed = nbt.getDouble("verticalSpeed", 0.0);
        nbt.get("consistId", Uuids.INT_STREAM_CODEC).ifPresent(id -> s.consistId = id);
        s.consistIndex = nbt.getInt("consistIndex", 0);
        if (nbt.contains("routeId")) s.routeId = nbt.getString("routeId", "");
        return s;
    }
}
