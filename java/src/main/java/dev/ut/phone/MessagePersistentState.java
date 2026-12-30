package dev.ut.phone;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists the smartphone message store ({@link MessageStore}) in the
 * overworld's PersistentState, so player-to-player message history and
 * read markers survive server restarts — the same mechanism (and the
 * same Codec-based 1.21.11 API) as {@code VehiclePersistentState}.
 * The state itself is a thin shell: encoding reads the store,
 * decoding restores into it.
 */
public class MessagePersistentState extends SavedData {
    public static final Identifier KEY =
            Identifier.fromNamespaceAndPath("ultimate_transportation", "messages");

    private static final Codec<MessagePersistentState> CODEC = CompoundTag.CODEC.xmap(
            MessagePersistentState::createFromNbt,
            MessagePersistentState::toNbt);

    public static final SavedDataType<MessagePersistentState> TYPE = new SavedDataType<>(
            KEY,
            MessagePersistentState::new,
            CODEC,
            null);

    private MessagePersistentState() {
    }

    private static MessagePersistentState createFromNbt(CompoundTag nbt) {
        MessagePersistentState state = new MessagePersistentState();
        MessageStore.restoreFromNbt(nbt);
        return state;
    }

    private CompoundTag toNbt() {
        return MessageStore.writeToNbt();
    }

    public static MessagePersistentState get(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage().computeIfAbsent(TYPE);
    }
}
