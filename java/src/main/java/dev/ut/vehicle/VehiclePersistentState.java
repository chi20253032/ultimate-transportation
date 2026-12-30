package dev.ut.vehicle;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists all vehicle states in the overworld's PersistentState.
 *
 * Minecraft 1.21.11 replaced the old NBT-callback PersistentState API with a
 * Codec-based one: the state is encoded/decoded through the Codec registered
 * in {@link #TYPE}. The on-disk payload is still the same NBT compound the
 * previous implementation wrote (a "vehicles" list), converted through
 * {@link CompoundTag#CODEC}.
 */
public class VehiclePersistentState extends SavedData {
    public static final Identifier KEY =
            Identifier.fromNamespaceAndPath("ultimate_transportation", "vehicles");

    private static final Codec<VehiclePersistentState> CODEC = CompoundTag.CODEC.xmap(
            VehiclePersistentState::createFromNbt,
            VehiclePersistentState::toNbt);

    public static final SavedDataType<VehiclePersistentState> TYPE = new SavedDataType<>(
            KEY,
            VehiclePersistentState::new,
            CODEC,
            null);

    private VehiclePersistentState() {
    }

    private static VehiclePersistentState createFromNbt(CompoundTag nbt) {
        VehiclePersistentState state = new VehiclePersistentState();
        ListTag list = nbt.getListOrEmpty("vehicles");
        for (int i = 0; i < list.size(); i++) {
            VehicleManager.INSTANCE.restore(VehicleState.fromNbt(list.getCompoundOrEmpty(i)));
        }
        RideMemory.load(nbt.getListOrEmpty("rides"));
        dev.ut.phone.NaviService.load(nbt.getListOrEmpty("navi"));
        return state;
    }

    private CompoundTag toNbt() {
        CompoundTag nbt = new CompoundTag();
        ListTag list = new ListTag();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            list.add(v.toNbt());
        }
        nbt.put("vehicles", list);
        nbt.put("rides", RideMemory.save());
        nbt.put("navi", dev.ut.phone.NaviService.save());
        return nbt;
    }

    public static VehiclePersistentState get(MinecraftServer server) {
        return server.getLevel(Level.OVERWORLD).getDataStorage().computeIfAbsent(TYPE);
    }
}
