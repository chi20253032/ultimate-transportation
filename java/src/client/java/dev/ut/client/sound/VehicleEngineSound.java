package dev.ut.client.sound;

import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.AbstractSoundInstance;
import net.minecraft.client.sound.TickableSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.random.Random;

import java.util.UUID;

/**
 * Looping drive sound for one vehicle. The instance is NOT attached to
 * any game entity (there are none): every tick it re-reads the vehicle's
 * synced data object from {@link ClientVehicleStore} and updates its
 * position, volume and pitch from the vehicle's speed and the listener's
 * distance. Attenuation is computed here (AttenuationType.NONE) so the
 * falloff curve is explicit and identical for riders and bystanders.
 */
public class VehicleEngineSound extends AbstractSoundInstance implements TickableSoundInstance {
    private final UUID vehicleUuid;
    private final String category;
    private final double maxSpeed;
    private int silentTicks;
    private boolean done;

    public VehicleEngineSound(SoundEvent event, UUID vehicleUuid, String category, double maxSpeed) {
        super(event, SoundCategory.NEUTRAL, Random.create());
        this.vehicleUuid = vehicleUuid;
        this.category = category;
        this.maxSpeed = maxSpeed;
        this.repeat = true;
        this.repeatDelay = 0;
        this.attenuationType = AttenuationType.NONE;
        this.volume = 0.0f;
        this.pitch = 1.0f;
    }

    public UUID vehicleUuid() {
        return vehicleUuid;
    }

    @Override
    public void tick() {
        VehicleSyncPayload.Entry e = ClientVehicleStore.INSTANCE.get(vehicleUuid);
        MinecraftClient client = MinecraftClient.getInstance();
        if (e == null || client.player == null) {
            done = true;
            return;
        }
        this.x = e.x();
        this.y = e.y();
        this.z = e.z();
        double dx = e.x() - client.player.getX();
        double dy = e.y() - client.player.getY();
        double dz = e.z() - client.player.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float v = VehicleSoundManager.engineVolume(category, e.speed(), maxSpeed, dist);
        if (v <= 0.001f) {
            // Fade-out grace: stop after ~1 s of effective silence so a
            // vehicle that halted does not leave a zombie loop behind.
            if (++silentTicks > 20) {
                done = true;
            }
        } else {
            silentTicks = 0;
        }
        this.volume = v;
        this.pitch = VehicleSoundManager.enginePitch(category, e.speed(), maxSpeed);
    }

    @Override
    public boolean isDone() {
        return done;
    }
}
