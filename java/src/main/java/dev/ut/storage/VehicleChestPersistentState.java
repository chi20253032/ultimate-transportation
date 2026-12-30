package dev.ut.storage;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists the per-vehicle storage contents ({@link VehicleChestStore})
 * in the overworld's PersistentState, so items left in a vehicle's
 * storage survive server restarts — the same mechanism (and the same
 * Codec-based 1.21.11 API) as {@code MessagePersistentState}. The state
 * itself is a thin shell: encoding reads the store, decoding restores
 * into it (as raw NBT; ItemStacks are materialised lazily by the
 * store, which owns the registry lookup).
 */
public class VehicleChestPersistentState extends SavedData {
    public static final Identifier KEY =
            Identifier.fromNamespaceAndPath("ultimate_transportation", "vehicle_chests");

    private static final Codec<VehicleChestPersistentState> CODEC = CompoundTag.CODEC.xmap(
            VehicleChestPersistentState::createFromNbt,
            VehicleChestPersistentState::toNbt);

    public static final SavedDataType<VehicleChestPersistentState> TYPE = new SavedDataType<>(
            KEY,
            VehicleChestPersistentState::new,
            CODEC,
            null);

    private VehicleChestPersistentState() {
    }

    private static VehicleChestPersistentState createFromNbt(CompoundTag nbt) {
        VehicleChestPersistentState state = new VehicleChestPersistentState();
        VehicleChestStore.restoreFromNbt(nbt);
        return state;
    }

    private CompoundTag toNbt() {
        return VehicleChestStore.writeToNbt();
    }

    public static VehicleChestPersistentState get(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage().computeIfAbsent(TYPE);
    }
}
