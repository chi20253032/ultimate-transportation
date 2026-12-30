package dev.ut.storage;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;
import net.minecraft.world.World;

/**
 * Persists the per-vehicle storage contents ({@link VehicleChestStore})
 * in the overworld's PersistentState, so items left in a vehicle's
 * storage survive server restarts — the same mechanism (and the same
 * Codec-based 1.21.11 API) as {@code MessagePersistentState}. The state
 * itself is a thin shell: encoding reads the store, decoding restores
 * into it (as raw NBT; ItemStacks are materialised lazily by the
 * store, which owns the registry lookup).
 */
public class VehicleChestPersistentState extends PersistentState {
    public static final String KEY = "ultimate_transportation_vehicle_chests";

    private static final Codec<VehicleChestPersistentState> CODEC = NbtCompound.CODEC.xmap(
            VehicleChestPersistentState::createFromNbt,
            VehicleChestPersistentState::toNbt);

    public static final PersistentStateType<VehicleChestPersistentState> TYPE = new PersistentStateType<>(
            KEY,
            VehicleChestPersistentState::new,
            CODEC,
            null);

    private VehicleChestPersistentState() {
    }

    private static VehicleChestPersistentState createFromNbt(NbtCompound nbt) {
        VehicleChestPersistentState state = new VehicleChestPersistentState();
        VehicleChestStore.restoreFromNbt(nbt);
        return state;
    }

    private NbtCompound toNbt() {
        return VehicleChestStore.writeToNbt();
    }

    public static VehicleChestPersistentState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD).getPersistentStateManager().getOrCreate(TYPE);
    }
}
