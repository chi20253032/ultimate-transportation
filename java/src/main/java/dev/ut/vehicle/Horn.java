package dev.ut.vehicle;

import dev.ut.network.HornPayload;
import dev.ut.sound.UtSounds;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;

/** The horn of a vehicle: whoever drives sounds it, and everybody near enough hears it from where the vehicle is. */
public final class Horn {
    /** How far (m) it is heard. */
    public static final double RANGE = 72;
    private static final Map<UUID, Long> SOUNDED = new HashMap<>();

    private Horn() {
    }

    /** What this kind of vehicle sounds like, or null when it has no horn: aircraft have none. */
    public static SoundEvent of(String definitionId) {
        return switch (definitionId) {
            case "ut:city_car" -> UtSounds.HORN_CAR;
            case "ut:city_bus", "ut:freight_truck" -> UtSounds.HORN_BIG;
            case "ut:commuter_train_front", "ut:commuter_train_car" -> UtSounds.HORN_TRAIN;
            case "ut:shinkansen_front", "ut:shinkansen_car", "ut:maglev_shinkansen" -> UtSounds.HORN_FAST;
            case "ut:express_front", "ut:express_car" -> UtSounds.HORN_MELODY;
            case "ut:tram" -> UtSounds.BELL_TRAM;
            case "ut:ferry" -> UtSounds.HORN_SHIP;
            default -> null;
        };
    }

    /** Ticks until the same vehicle can be heard again: a melody is not started over in the middle. */
    private static long pause(SoundEvent horn) {
        return horn == UtSounds.HORN_CAR ? 8 : horn == UtSounds.HORN_MELODY || horn == UtSounds.HORN_SHIP ? 48 : 24;
    }

    /** Null when it sounded, otherwise why it did not; empty when there is nothing to say about it. */
    public static String sound(ServerPlayer player) {
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (v == null) return "";
        Integer seat = v.riders.get(player.getUUID());
        if (seat == null || seat != 0) return "警笛は運転席で鳴らせます。";
        VehicleState head = VehicleManager.INSTANCE.consistHead(v);
        SoundEvent horn = of(head.definitionId);
        if (horn == null) return "この乗り物には警笛がありません。";
        long now = player.level().getGameTime();
        Long last = SOUNDED.get(head.uuid);
        if (last != null && now >= last && now - last < pause(horn)) return "";
        SOUNDED.keySet().removeIf(uuid -> VehicleManager.INSTANCE.get(uuid) == null);
        SOUNDED.put(head.uuid, now);
        HornPayload payload = new HornPayload(head.uuid);
        for (ServerPlayer near : player.level().getServer().getPlayerList().getPlayers()) {
            if (near.level().dimension() == head.world && near.position().distanceTo(head.position) < RANGE) ServerPlayNetworking.send(near, payload);
        }
        return null;
    }
}
