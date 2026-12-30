package dev.ut.sns;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists the smartphone SNS store ({@link SnsStore}) in the
 * overworld's PersistentState, so the timeline survives server
 * restarts — the same mechanism (and the same Codec-based 1.21.11
 * API) as {@code MessagePersistentState}. The state itself is a thin
 * shell: encoding reads the store, decoding restores into it.
 */
public class SnsPersistentState extends SavedData {
    public static final Identifier KEY =
            Identifier.fromNamespaceAndPath("ultimate_transportation", "sns");

    private static final Codec<SnsPersistentState> CODEC = CompoundTag.CODEC.xmap(
            SnsPersistentState::createFromNbt,
            SnsPersistentState::toNbt);

    public static final SavedDataType<SnsPersistentState> TYPE = new SavedDataType<>(
            KEY,
            SnsPersistentState::new,
            CODEC,
            null);

    private SnsPersistentState() {
    }

    private static SnsPersistentState createFromNbt(CompoundTag nbt) {
        SnsPersistentState state = new SnsPersistentState();
        SnsStore.restoreFromNbt(nbt);
        return state;
    }

    private CompoundTag toNbt() {
        return SnsStore.writeToNbt();
    }

    public static SnsPersistentState get(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage().computeIfAbsent(TYPE);
    }
}
