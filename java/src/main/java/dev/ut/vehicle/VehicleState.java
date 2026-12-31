package dev.ut.vehicle;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Runtime state of one vehicle. This object is the ONLY representation of a
 * vehicle: there is no backing game entity of any kind.
 */
public class VehicleState {
    public final UUID uuid;
    public final String definitionId;
    public Vec3 position;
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
    /** Whether it was last found on its way in the dark, which switches the lamps; by hand they can be switched in between. Not saved. */
    boolean inTheDark;
    /**
     * Lock state for road vehicles (vehicle-key feature). While locked,
     * only a driver holding this vehicle's key item may drive it. Saved.
     * Older saves have no entry and load as unlocked.
     */
    public boolean locked;
    /** Who put it there, and may ask for its key again; null in older saves. */
    public UUID owner;
    public boolean airborne;
    public double verticalSpeed;
    public UUID consistId;  // nullable
    public int consistIndex;
    public String routeId;  // nullable
    public double energy = 1.0;
    /** Paint as RGB, or -1 for the colour it came in. */
    public int paint = -1;
    /** Words for the destination signs; empty: they show by themselves where it is going. */
    public String sign = "";
    /** The pilot's up (1) and down (-1) of a helicopter. Not saved. */
    public double lift;
    /** player uuid -> seat index */
    public final Map<UUID, Integer> riders = new HashMap<>();
    /** The world it is in: the overworld, the Nether, the End or one of a data pack. */
    public ResourceKey<Level> world = Level.OVERWORLD;
    /** Where it last stood on the ground, for when it falls out of the world. Not saved. */
    Vec3 ground;

    public VehicleState(UUID uuid, String definitionId, Vec3 position, float yaw) {
        this.uuid = uuid;
        this.definitionId = definitionId;
        this.position = position;
        this.yaw = yaw;
    }

    /** How long the brake has been held with the vehicle at a stand, in inputs of the driver (one a tick). Not saved. */
    private int heldAtStand;

    /**
     * The driver's two pedals. The brake held on at a stand backs up, as in any driving game: a car
     * that has met a wall, or a ferry at its pier, gets away again. Trains and what flies only brake.
     */
    public void pedals(VehicleDefinition def, double forward, double braking) {
        throttle = forward;
        brake = Math.max(0, braking);
        boolean backs = def != null && ("road".equals(def.category()) || "water".equals(def.category()));
        if (!backs || forward != 0 || brake == 0) {
            heldAtStand = 0;
            return;
        }
        if (speed > 0) heldAtStand = 0;
        else if (heldAtStand < BACKS_AFTER) heldAtStand++;
        if (heldAtStand < BACKS_AFTER) return;
        brake = 0;
        throttle = speed > -BACKS_AT ? ("water".equals(def.category()) ? -0.8 : -0.35) : 0;
    }

    /** Eight ticks: whoever only stops has let go by then. */
    private static final int BACKS_AFTER = 8;
    /** Metres a second. */
    private static final double BACKS_AT = 3.5;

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
        if (drive != 0 && energy > 0) {
            double rate = batteryRoad ? 0.005 : 0.0005;
            energy = Math.max(0.0, energy - dt * rate * Math.abs(drive));
        }
        double rad = Math.toRadians(yaw);
        Vec3 dir = new Vec3(-Math.sin(rad), 0, Math.cos(rad));
        position = position.add(dir.scale(speed * dt));
    }

    /** World position of a seat (used by the rider-follow system). */
    public Vec3 seatWorldPosition(VehicleDefinition def, int seatIndex) {
        VehicleDefinition.Seat seat = def.seats().get(seatIndex);
        double sx = seat.x(), sy = seat.y(), sz = seat.z();
        if (("road".equals(def.category()) || "rail".equals(def.category())) && pitch != 0.0f) {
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

    public CompoundTag toNbt() {
        CompoundTag nbt = new CompoundTag();
        nbt.store("uuid", UUIDUtil.CODEC, uuid);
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
        if (owner != null) nbt.store("owner", UUIDUtil.CODEC, owner);
        if (world != Level.OVERWORLD) nbt.putString("world", world.identifier().toString());
        if (paint >= 0) nbt.putInt("paint", paint);
        if (!sign.isEmpty()) nbt.putString("sign", sign);
        nbt.putBoolean("airborne", airborne);
        nbt.putDouble("verticalSpeed", verticalSpeed);
        if (consistId != null) nbt.store("consistId", UUIDUtil.CODEC, consistId);
        nbt.putInt("consistIndex", consistIndex);
        if (routeId != null) nbt.putString("routeId", routeId);
        return nbt;
    }

    public static VehicleState fromNbt(CompoundTag nbt) {
        VehicleState s = new VehicleState(
                nbt.read("uuid", UUIDUtil.CODEC).orElse(new UUID(0L, 0L)),
                nbt.getStringOr("definitionId", ""),
                new Vec3(nbt.getDoubleOr("x", 0.0), nbt.getDoubleOr("y", 0.0), nbt.getDoubleOr("z", 0.0)),
                nbt.getFloatOr("yaw", 0.0f));
        s.pitch = nbt.getFloatOr("pitch", 0.0f);
        s.speed = nbt.getDoubleOr("speed", 0.0);
        s.doorsOpen = nbt.getBooleanOr("doorsOpen", false);
        s.lightsOn = nbt.getBooleanOr("lightsOn", false);
        s.locked = nbt.getBooleanOr("locked", false);
        s.energy = nbt.getDoubleOr("energy", 0.0);
        nbt.read("owner", UUIDUtil.CODEC).ifPresent(id -> s.owner = id);
        Identifier world = Identifier.tryParse(nbt.getStringOr("world", "minecraft:overworld"));
        if (world != null) s.world = ResourceKey.create(Registries.DIMENSION, world);
        s.paint = nbt.getIntOr("paint", -1);
        s.sign = nbt.getStringOr("sign", "");
        s.airborne = nbt.getBooleanOr("airborne", false);
        s.verticalSpeed = nbt.getDoubleOr("verticalSpeed", 0.0);
        nbt.read("consistId", UUIDUtil.CODEC).ifPresent(id -> s.consistId = id);
        s.consistIndex = nbt.getIntOr("consistIndex", 0);
        if (nbt.contains("routeId")) s.routeId = nbt.getStringOr("routeId", "");
        return s;
    }
}
