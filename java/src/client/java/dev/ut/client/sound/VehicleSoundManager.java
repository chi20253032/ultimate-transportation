package dev.ut.client.sound;

import dev.ut.UltimateTransportation;
import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.sound.UtSounds;
import dev.ut.vehicle.VehicleDefinition;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.random.Random;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Client-side vehicle sound director.
 *
 * Everything is inferred from the already-synced vehicle snapshots in
 * {@link ClientVehicleStore} (position / speed / doorsOpen) — no extra
 * network traffic and no entities:
 *
 * <ul>
 *   <li>Drive loops: one {@link VehicleEngineSound} per moving vehicle,
 *       timbre per category (rail hum / road EV whine / propeller /
 *       diesel), volume and pitch following speed, distance falloff.</li>
 *   <li>Door sounds: played on the doorsOpen edge of any nearby
 *       vehicle.</li>
 *   <li>Rail departure/arrival chimes: the station pattern "doors close
 *       then the train starts moving" / "train stops then doors open".
 *       Autopilot and manual station departures share this pattern.</li>
 *   <li>Road autopilot beeps: for the vehicle the local player rides,
 *       a start/stop transition that happens WITHOUT the corresponding
 *       driving key held is attributed to the autopilot (the client
 *       receives no explicit autopilot flag; see MANUAL.md).</li>
 * </ul>
 *
 * Events are logged at INFO level ([UT sound] ...) so headless test runs
 * can prove the playback path fired even though nobody can hear it.
 */
public final class VehicleSoundManager {
    public static final VehicleSoundManager INSTANCE = new VehicleSoundManager();

    private static final double LOOP_RANGE = 56.0;
    private static final double ONESHOT_RANGE = 40.0;
    private static final double CHIME_RANGE = 48.0;
    private static final double LOOP_MIN_SPEED = 0.25;
    private static final Map<String, VehicleDefinition> DEFS = new HashMap<>();

    static {
        for (VehicleDefinition def : VehicleDefinition.builtins()) {
            DEFS.put(def.id(), def);
        }
    }

    private final Map<UUID, VehicleEngineSound> loops = new HashMap<>();
    private final Map<UUID, Track> tracks = new HashMap<>();
    private long tickCount;

    private VehicleSoundManager() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(INSTANCE::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> INSTANCE.reset());
    }

    private void reset() {
        loops.clear();
        tracks.clear();
    }

    /** Per-vehicle edge-detection state (client only, never synced). */
    private static final class Track {
        boolean doorsOpen;
        boolean moving;       // |speed| > 1.0
        boolean stoppedOpen;  // stopped with doors open (station dwell)
        boolean wasStopped = true;
        int departWindow;     // ticks left to confirm a departure
        int arriveWindow;     // ticks left to confirm an arrival
        long lastFastTick;    // last tick with |speed| > 3

        Track(boolean doorsOpen) {
            this.doorsOpen = doorsOpen;
        }
    }

    private void tick(MinecraftClient client) {
        if (client.player == null || client.world == null) return;
        tickCount++;

        // The vehicle the local player rides (same nearest-within-20 m
        // heuristic the driving input uses; the server is authoritative
        // about who actually rides, this only gates the beeps).
        VehicleSyncPayload.Entry riding = null;
        double bestDistSq = 400;
        for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
            double dx = e.x() - client.player.getX();
            double dy = e.y() - client.player.getY();
            double dz = e.z() - client.player.getZ();
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                riding = e;
            }
        }

        Set<UUID> seen = new HashSet<>();
        for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
            VehicleDefinition def = DEFS.get(e.definitionId());
            if (def == null) continue;
            seen.add(e.uuid());
            String category = def.category();
            double dx = e.x() - client.player.getX();
            double dy = e.y() - client.player.getY();
            double dz = e.z() - client.player.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double speed = Math.abs(e.speed());

            Track tr = tracks.computeIfAbsent(e.uuid(), k -> new Track(e.doorsOpen()));

            // --- door edge -> door sound (+ rail chime arming) --------
            if (tr.doorsOpen != e.doorsOpen()) {
                if (dist <= ONESHOT_RANGE) {
                    playOneShot(client, e.doorsOpen() ? UtSounds.DOOR_OPEN : UtSounds.DOOR_CLOSE,
                            e.x(), e.y(), e.z(), 1.0f, 1.0f);
                    UltimateTransportation.LOGGER.info("[UT sound] {} for {} at {},{},{}",
                            e.doorsOpen() ? "door_open" : "door_close", e.definitionId(),
                            (int) e.x(), (int) e.y(), (int) e.z());
                }
                if ("rail".equals(category) && !e.doorsOpen() && tr.stoppedOpen) {
                    tr.departWindow = 100; // 5 s to start moving
                }
                tr.doorsOpen = e.doorsOpen();
            }
            if (speed < 0.1 && e.doorsOpen()) tr.stoppedOpen = true;
            if (speed > 1.0) tr.stoppedOpen = false;

            // --- rail departure / arrival chimes ----------------------
            if ("rail".equals(category)) {
                if (tr.departWindow > 0) {
                    tr.departWindow--;
                    if (speed > 1.0) {
                        tr.departWindow = 0;
                        if (dist <= CHIME_RANGE) {
                            playOneShot(client, UtSounds.CHIME_DEPART, e.x(), e.y(), e.z(), 0.9f, 1.0f);
                            UltimateTransportation.LOGGER.info("[UT sound] chime_depart for {}", e.definitionId());
                        }
                    }
                }
                if (tr.moving && speed < 0.1) tr.arriveWindow = 80; // 4 s for doors
                if (tr.arriveWindow > 0) {
                    tr.arriveWindow--;
                    if (e.doorsOpen()) {
                        tr.arriveWindow = 0;
                        if (dist <= CHIME_RANGE) {
                            playOneShot(client, UtSounds.CHIME_ARRIVE, e.x(), e.y(), e.z(), 0.9f, 1.0f);
                            UltimateTransportation.LOGGER.info("[UT sound] chime_arrive for {}", e.definitionId());
                        }
                    }
                }
            }
            tr.moving = speed > 1.0;

            // --- road autopilot beeps (ridden vehicle only) -----------
            if ("road".equals(category) && riding != null && riding.uuid().equals(e.uuid())) {
                if (speed > 3.0) tr.lastFastTick = tickCount;
                if (tr.wasStopped && speed > 0.5 && !client.options.forwardKey.isPressed()) {
                    playOneShot(client, UtSounds.NOTIFY, e.x(), e.y(), e.z(), 0.9f, 1.0f);
                    UltimateTransportation.LOGGER.info("[UT sound] notify (autopilot start inferred) for {}", e.definitionId());
                }
                if (!tr.wasStopped && speed < 0.1
                        && tickCount - tr.lastFastTick <= 60
                        && !client.options.backKey.isPressed()) {
                    playOneShot(client, UtSounds.NOTIFY, e.x(), e.y(), e.z(), 0.9f, 0.75f);
                    UltimateTransportation.LOGGER.info("[UT sound] notify (autopilot arrival inferred) for {}", e.definitionId());
                }
            }
            tr.wasStopped = speed < 0.1;

            // --- engine loop lifecycle --------------------------------
            VehicleEngineSound loop = loops.get(e.uuid());
            if (loop != null && loop.isDone()) {
                loops.remove(e.uuid());
                loop = null;
            }
            boolean want = speed > LOOP_MIN_SPEED && dist <= LOOP_RANGE;
            if (want && loop == null) {
                VehicleEngineSound inst = new VehicleEngineSound(
                        engineEvent(category), e.uuid(), category, def.maxSpeed());
                // Prime position so the first tick is not at the origin.
                inst.tick();
                client.getSoundManager().play(inst);
                loops.put(e.uuid(), inst);
                UltimateTransportation.LOGGER.info("[UT sound] engine loop start {} ({})", e.definitionId(), category);
            } else if (!want && loop != null) {
                client.getSoundManager().stop(loop);
                loops.remove(e.uuid());
                UltimateTransportation.LOGGER.info("[UT sound] engine loop stop {}", e.definitionId());
            }
        }

        // Vehicles that left the snapshot: drop their state and loops.
        tracks.keySet().retainAll(seen);
        loops.entrySet().removeIf(en -> {
            if (!seen.contains(en.getKey())) {
                client.getSoundManager().stop(en.getValue());
                return true;
            }
            return false;
        });
    }

    private void playOneShot(MinecraftClient client, SoundEvent event,
                             double x, double y, double z, float volume, float pitch) {
        client.getSoundManager().play(new PositionedSoundInstance(
                event, SoundCategory.NEUTRAL, volume, pitch, Random.create(), x, y, z));
    }

    static SoundEvent engineEvent(String category) {
        return switch (category) {
            case "rail" -> UtSounds.ENGINE_RAIL;
            case "air" -> UtSounds.ENGINE_AIR;
            case "water" -> UtSounds.ENGINE_WATER;
            default -> UtSounds.ENGINE_ROAD;
        };
    }

    /** Volume for a drive loop: speed-shaped, with distance falloff. */
    static float engineVolume(String category, double speed, double maxSpeed, double dist) {
        double frac = maxSpeed > 0 ? Math.min(1.0, Math.abs(speed) / maxSpeed) : 0.0;
        double base = switch (category) {
            case "rail" -> 0.9;
            case "road" -> 0.5;
            case "air" -> 0.85;
            case "water" -> 0.65;
            default -> 0.6;
        };
        double fall = Math.max(0.0, 1.0 - dist / LOOP_RANGE);
        fall = Math.pow(fall, 1.4);
        return (float) (base * (0.2 + 0.8 * frac) * fall);
    }

    /** Pitch for a drive loop: rises with the speed fraction. */
    static float enginePitch(String category, double speed, double maxSpeed) {
        double frac = maxSpeed > 0 ? Math.min(1.0, Math.abs(speed) / maxSpeed) : 0.0;
        double p = switch (category) {
            case "rail" -> 0.75 + 0.65 * frac;
            case "road" -> 0.8 + 0.7 * frac;
            case "air" -> 0.9 + 0.35 * frac;
            case "water" -> 0.85 + 0.3 * frac;
            default -> 0.8 + 0.5 * frac;
        };
        return (float) Math.max(0.5, Math.min(2.0, p));
    }
}
