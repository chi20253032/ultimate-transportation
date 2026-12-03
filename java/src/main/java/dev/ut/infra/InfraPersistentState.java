package dev.ut.infra;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;
import net.minecraft.world.World;

/**
 * Persists the infrastructure state (route anchor + autopilot states) in
 * the overworld's PersistentState, using the same Codec-based mechanism
 * as the vehicle states. The payload is delegated to
 * {@link InfraManager#toNbt()} / {@link InfraManager#restoreFromNbt},
 * which read/write the live manager state at save/load time.
 */
public class InfraPersistentState extends PersistentState {
    public static final String KEY = "ultimate_transportation_infra";

    private static final Codec<InfraPersistentState> CODEC = NbtCompound.CODEC.xmap(
            InfraPersistentState::createFromNbt,
            InfraPersistentState::toNbt);

    public static final PersistentStateType<InfraPersistentState> TYPE = new PersistentStateType<>(
            KEY,
            InfraPersistentState::new,
            CODEC,
            null);

    private InfraPersistentState() {
    }

    private static InfraPersistentState createFromNbt(NbtCompound nbt) {
        InfraPersistentState state = new InfraPersistentState();
        InfraManager.INSTANCE.restoreFromNbt(nbt);
        return state;
    }

    private NbtCompound toNbt() {
        return InfraManager.INSTANCE.toNbt();
    }

    public static InfraPersistentState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD).getPersistentStateManager().getOrCreate(TYPE);
    }
}
