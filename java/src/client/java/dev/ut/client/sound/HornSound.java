package dev.ut.client.sound;

import dev.ut.UltimateTransportation;
import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.vehicle.Horn;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** A horn that goes along with its vehicle: from a fast train it does not stay behind. */
public final class HornSound extends AbstractSoundInstance implements TickableSoundInstance {
    private static int heard;
    private final UUID vehicle;

    private HornSound(SoundEvent event, UUID vehicle) {
        super(event, SoundSource.NEUTRAL, RandomSource.create());
        this.vehicle = vehicle;
        this.attenuation = Attenuation.NONE;
        tick();
    }

    public static void play(UUID vehicle) {
        VehicleSyncPayload.Entry e = ClientVehicleStore.INSTANCE.get(vehicle);
        SoundEvent event = e == null ? null : Horn.of(e.definitionId());
        if (event == null) return;
        Minecraft.getInstance().getSoundManager().play(new HornSound(event, vehicle));
        heard++;
        UltimateTransportation.LOGGER.info("[UT sound] horn of {}", e.definitionId());
    }

    /** How many were played since the game began. */
    public static int heard() {
        return heard;
    }

    @Override
    public void tick() {
        VehicleSyncPayload.Entry e = ClientVehicleStore.INSTANCE.get(vehicle);
        var player = Minecraft.getInstance().player;
        if (e == null || player == null) return;
        x = e.x();
        y = e.y() + 1.5;
        z = e.z();
        double near = 1 - Math.sqrt(player.distanceToSqr(x, y, z)) / Horn.RANGE;
        volume = (float) Math.pow(Math.max(0, near), 1.3);
    }

    @Override
    public boolean isStopped() {
        return false;
    }
}
