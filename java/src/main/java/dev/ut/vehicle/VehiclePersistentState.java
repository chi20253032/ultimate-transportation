package dev.ut.vehicle;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;
import net.minecraft.world.World;

/**
 * Persists all vehicle states in the overworld's PersistentState.
 *
 * Minecraft 1.21.11 replaced the old NBT-callback PersistentState API with a
 * Codec-based one: the state is encoded/decoded through the Codec registered
 * in {@link #TYPE}. The on-disk payload is still the same NBT compound the
 * previous implementation wrote (a "vehicles" list), converted through
 * {@link NbtCompound#CODEC}.
 */
public class VehiclePersistentState extends PersistentState {
    public static final String KEY = "ultimate_transportation_vehicles";

    private static final Codec<VehiclePersistentState> CODEC = NbtCompound.CODEC.xmap(
            VehiclePersistentState::createFromNbt,
            VehiclePersistentState::toNbt);

    public static final PersistentStateType<VehiclePersistentState> TYPE = new PersistentStateType<>(
            KEY,
            VehiclePersistentState::new,
            CODEC,
            null);

    private VehiclePersistentState() {
    }

    private static VehiclePersistentState createFromNbt(NbtCompound nbt) {
        VehiclePersistentState state = new VehiclePersistentState();
        NbtList list = nbt.getListOrEmpty("vehicles");
        for (int i = 0; i < list.size(); i++) {
            VehicleManager.INSTANCE.restore(VehicleState.fromNbt(list.getCompoundOrEmpty(i)));
        }
        return state;
    }

    private NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        NbtList list = new NbtList();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            list.add(v.toNbt());
        }
        nbt.put("vehicles", list);
        return nbt;
    }

    public static VehiclePersistentState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD).getPersistentStateManager().getOrCreate(TYPE);
    }
}
