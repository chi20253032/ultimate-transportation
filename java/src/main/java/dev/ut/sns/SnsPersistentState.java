package dev.ut.sns;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;
import net.minecraft.world.World;

/**
 * Persists the smartphone SNS store ({@link SnsStore}) in the
 * overworld's PersistentState, so the timeline survives server
 * restarts — the same mechanism (and the same Codec-based 1.21.11
 * API) as {@code MessagePersistentState}. The state itself is a thin
 * shell: encoding reads the store, decoding restores into it.
 */
public class SnsPersistentState extends PersistentState {
    public static final String KEY = "ultimate_transportation_sns";

    private static final Codec<SnsPersistentState> CODEC = NbtCompound.CODEC.xmap(
            SnsPersistentState::createFromNbt,
            SnsPersistentState::toNbt);

    public static final PersistentStateType<SnsPersistentState> TYPE = new PersistentStateType<>(
            KEY,
            SnsPersistentState::new,
            CODEC,
            null);

    private SnsPersistentState() {
    }

    private static SnsPersistentState createFromNbt(NbtCompound nbt) {
        SnsPersistentState state = new SnsPersistentState();
        SnsStore.restoreFromNbt(nbt);
        return state;
    }

    private NbtCompound toNbt() {
        return SnsStore.writeToNbt();
    }

    public static SnsPersistentState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD).getPersistentStateManager().getOrCreate(TYPE);
    }
}
