package dev.ut.infra;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists the infrastructure state (route anchor + autopilot states) in
 * the overworld's PersistentState, using the same Codec-based mechanism
 * as the vehicle states. The payload is delegated to
 * {@link InfraManager#toNbt()} / {@link InfraManager#restoreFromNbt},
 * which read/write the live manager state at save/load time.
 */
public class InfraPersistentState extends SavedData {
    public static final Identifier KEY =
            Identifier.fromNamespaceAndPath("ultimate_transportation", "infra");

    private static final Codec<InfraPersistentState> CODEC = CompoundTag.CODEC.xmap(
            InfraPersistentState::createFromNbt,
            InfraPersistentState::toNbt);

    public static final SavedDataType<InfraPersistentState> TYPE = new SavedDataType<>(
            KEY,
            InfraPersistentState::new,
            CODEC,
            null);

    private InfraPersistentState() {
    }

    private static InfraPersistentState createFromNbt(CompoundTag nbt) {
        InfraPersistentState state = new InfraPersistentState();
        InfraManager.INSTANCE.restoreFromNbt(nbt);
        return state;
    }

    private CompoundTag toNbt() {
        return InfraManager.INSTANCE.toNbt();
    }

    public static InfraPersistentState get(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage().computeIfAbsent(TYPE);
    }
}
