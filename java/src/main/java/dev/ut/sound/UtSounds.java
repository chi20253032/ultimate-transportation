package dev.ut.sound;

import dev.ut.UltimateTransportation;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * Sound events for ULTIMATE TRANSPORTATION.
 *
 * All clips are original, programmatically generated waveforms bundled
 * under {@code assets/ultimate_transportation/sounds/} (see sounds.json);
 * no vanilla audio is reused. Playback is entirely client-side and driven
 * by the synced vehicle data — no entity is involved in making sound.
 */
public final class UtSounds {
    /** Electric traction-motor hum (rail vehicles). Looping. */
    public static final SoundEvent ENGINE_RAIL = register("engine_rail");
    /** Electric-vehicle inverter whine (road EVs). Looping. */
    public static final SoundEvent ENGINE_ROAD = register("engine_road");
    /** Propeller drone (aircraft). Looping. */
    public static final SoundEvent ENGINE_AIR = register("engine_air");
    /** Diesel rumble (ferry). Looping. */
    public static final SoundEvent ENGINE_WATER = register("engine_water");
    /** Pneumatic door opening. */
    public static final SoundEvent DOOR_OPEN = register("door_open");
    /** Pneumatic door closing. */
    public static final SoundEvent DOOR_CLOSE = register("door_close");
    /** Station departure melody (rail, door-linked). */
    public static final SoundEvent CHIME_DEPART = register("chime_depart");
    /** Station arrival melody (rail, door-linked). */
    public static final SoundEvent CHIME_ARRIVE = register("chime_arrive");
    /** Short double-beep (road autopilot start/end, pitch-shifted). */
    public static final SoundEvent NOTIFY = register("notify");
    /** The horns, one voice for each kind of vehicle. See {@code tools/make_horns.py}. */
    public static final SoundEvent HORN_CAR = register("horn_car");
    public static final SoundEvent HORN_BIG = register("horn_big");
    public static final SoundEvent HORN_TRAIN = register("horn_train");
    public static final SoundEvent HORN_FAST = register("horn_fast");
    public static final SoundEvent HORN_MELODY = register("horn_melody");
    public static final SoundEvent HORN_SHIP = register("horn_ship");
    public static final SoundEvent BELL_TRAM = register("bell_tram");

    private UtSounds() {
    }

    private static SoundEvent register(String name) {
        Identifier id = UltimateTransportation.id(name);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    /** Triggers static registration; called once from the mod initializer. */
    public static void register() {
        UltimateTransportation.LOGGER.info("[UT] Sound events registered");
    }
}
