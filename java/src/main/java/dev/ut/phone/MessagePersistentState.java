package dev.ut.phone;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;
import net.minecraft.world.World;

/**
 * Persists the smartphone message store ({@link MessageStore}) in the
 * overworld's PersistentState, so player-to-player message history and
 * read markers survive server restarts — the same mechanism (and the
 * same Codec-based 1.21.11 API) as {@code VehiclePersistentState}.
 * The state itself is a thin shell: encoding reads the store,
 * decoding restores into it.
 */
public class MessagePersistentState extends PersistentState {
    public static final String KEY = "ultimate_transportation_messages";

    private static final Codec<MessagePersistentState> CODEC = NbtCompound.CODEC.xmap(
            MessagePersistentState::createFromNbt,
            MessagePersistentState::toNbt);

    public static final PersistentStateType<MessagePersistentState> TYPE = new PersistentStateType<>(
            KEY,
            MessagePersistentState::new,
            CODEC,
            null);

    private MessagePersistentState() {
    }

    private static MessagePersistentState createFromNbt(NbtCompound nbt) {
        MessagePersistentState state = new MessagePersistentState();
        MessageStore.restoreFromNbt(nbt);
        return state;
    }

    private NbtCompound toNbt() {
        return MessageStore.writeToNbt();
    }

    public static MessagePersistentState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD).getPersistentStateManager().getOrCreate(TYPE);
    }
}
