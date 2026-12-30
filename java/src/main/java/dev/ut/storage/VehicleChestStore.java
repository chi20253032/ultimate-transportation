package dev.ut.storage;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side store for the in-vehicle storage ("chest") of every
 * vehicle (improvement session 4, team C).
 *
 * Each vehicle owns a 27-slot storage (a single chest's worth), keyed
 * by the vehicle's UUID. The storage is pure data — ItemStacks in a
 * list — exactly like the vehicles themselves: no block entity, no
 * entity of any kind is ever created for it. It is persisted with the
 * world through {@link VehicleChestPersistentState} (the same
 * PersistentState mechanism {@code MessageStore} uses), so the
 * contents survive server restarts and travel with the vehicle.
 *
 * ItemStacks need the item registry to (de)serialise, and the
 * PersistentState codec runs without one, so entries restored from
 * disk are kept as raw NBT ({@link #PENDING}) and materialised lazily
 * on first access, once {@link #bind} has supplied the server's
 * registry lookup. Unopened entries round-trip as their original NBT.
 */
public final class VehicleChestStore {
    private VehicleChestStore() {
    }

    /** Slots per vehicle storage: one single chest. */
    public static final int SLOTS = 27;

    /** Materialised storages (vehicle uuid -> 27 stacks). */
    private static final Map<UUID, NonNullList<ItemStack>> LOADED = new HashMap<>();
    /** Restored-from-disk storages not opened since (raw NBT). */
    private static final Map<UUID, CompoundTag> PENDING = new HashMap<>();
    /** Last known position per stored vehicle (runtime only). */
    private record Place(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> world, Vec3 at) {
    }

    private static final Map<UUID, Place> LAST_POS = new HashMap<>();

    private static VehicleChestPersistentState state;
    private static HolderLookup.Provider lookup;

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    /** Bind to the world's persistent state (server start). */
    public static void bind(MinecraftServer server) {
        state = VehicleChestPersistentState.get(server);
        lookup = server.registryAccess();
    }

    /** Drop all runtime state (server stop / world switch). */
    public static void clear() {
        LOADED.clear();
        PENDING.clear();
        LAST_POS.clear();
        state = null;
        lookup = null;
    }

    static void markDirty() {
        if (state != null) state.setDirty();
    }

    // ------------------------------------------------------------------
    // Access
    // ------------------------------------------------------------------

    /**
     * The live 27-slot stack list for a vehicle, materialising it from
     * its saved NBT on first access. The returned list IS the storage:
     * mutating it mutates what gets saved (callers mark dirty through
     * the inventory wrapper).
     */
    public static NonNullList<ItemStack> inventoryFor(UUID vehicleUuid) {
        NonNullList<ItemStack> stacks = LOADED.get(vehicleUuid);
        if (stacks != null) return stacks;
        stacks = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        CompoundTag saved = PENDING.remove(vehicleUuid);
        if (saved != null && lookup != null) {
            readStacks(saved, stacks);
        }
        LOADED.put(vehicleUuid, stacks);
        return stacks;
    }

    /** Every vehicle uuid that has a storage entry (loaded or not). */
    public static Set<UUID> knownVehicles() {
        Set<UUID> out = new HashSet<>(LOADED.keySet());
        out.addAll(PENDING.keySet());
        return out;
    }

    /** Remember where a stored vehicle currently is (drop anchor). */
    public static void notePosition(dev.ut.vehicle.VehicleState v) {
        LAST_POS.put(v.uuid, new Place(v.world, v.position));
    }

    /**
     * The vehicle is gone: drop its stored items into the overworld at
     * its last known position (vanilla item-drop behaviour — the same
     * items any broken chest would spill) and forget the storage.
     * Returns how many stacks were dropped. With no known position
     * (never opened and never ticked — practically unreachable, since
     * removal only happens while the reconciler ticks) the entry is
     * still forgotten so it cannot leak into another world.
     */
    public static int dropAndForget(MinecraftServer server, UUID vehicleUuid) {
        NonNullList<ItemStack> stacks = LOADED.remove(vehicleUuid);
        if (stacks == null && PENDING.containsKey(vehicleUuid)) {
            stacks = inventoryFor(vehicleUuid);
            LOADED.remove(vehicleUuid);
        }
        PENDING.remove(vehicleUuid);
        Place place = LAST_POS.remove(vehicleUuid);
        Vec3 pos = place == null ? null : place.at;
        var level = place == null ? null : server.getLevel(place.world);
        int dropped = 0;
        if (stacks != null) {
            for (int i = 0; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (stack.isEmpty()) continue;
                if (pos != null) {
                    Containers.dropItemStack(level != null ? level : server.overworld(),
                            pos.x, pos.y + 1.0, pos.z, stack.copy());
                    dropped++;
                }
                // Clear the live list too: a screen may still be open
                // on it, and the dropped copies must not duplicate.
                stacks.set(i, ItemStack.EMPTY);
            }
        }
        markDirty();
        return dropped;
    }

    // ------------------------------------------------------------------
    // Persistence (driven by VehicleChestPersistentState)
    // ------------------------------------------------------------------

    static void restoreFromNbt(CompoundTag nbt) {
        LOADED.clear();
        PENDING.clear();
        ListTag list = nbt.getListOrEmpty("chests");
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompoundOrEmpty(i);
            try {
                UUID uuid = UUID.fromString(e.getStringOr("vehicle", ""));
                PENDING.put(uuid, e.getCompoundOrEmpty("data"));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    static CompoundTag writeToNbt() {
        CompoundTag nbt = new CompoundTag();
        ListTag list = new ListTag();
        for (Map.Entry<UUID, CompoundTag> e : PENDING.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putString("vehicle", e.getKey().toString());
            c.put("data", e.getValue());
            list.add(c);
        }
        if (lookup != null) {
            for (Map.Entry<UUID, NonNullList<ItemStack>> e : LOADED.entrySet()) {
                CompoundTag c = new CompoundTag();
                c.putString("vehicle", e.getKey().toString());
                c.put("data", writeStacks(e.getValue()));
                list.add(c);
            }
        }
        nbt.put("chests", list);
        return nbt;
    }

    // ------------------------------------------------------------------
    // Stack (de)serialisation (integration fix: 1.21.11 removed
    // Inventories.readNbt/writeNbt; ItemStack.CODEC + NbtOps is the
    // supported route. Format: "Items" list of codec compounds, each
    // tagged with its "Slot" byte; empty slots are omitted.)
    // ------------------------------------------------------------------

    private static CompoundTag writeStacks(NonNullList<ItemStack> stacks) {
        CompoundTag data = new CompoundTag();
        if (lookup == null) return data;
        ListTag items = new ListTag();
        var ops = lookup.createSerializationContext(NbtOps.INSTANCE);
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (stack.isEmpty()) continue;
            var encoded = ItemStack.CODEC.encodeStart(ops, stack).result();
            if (encoded.isPresent() && encoded.get() instanceof CompoundTag c) {
                c.putByte("Slot", (byte) i);
                items.add(c);
            }
        }
        data.put("Items", items);
        return data;
    }

    private static void readStacks(CompoundTag data, NonNullList<ItemStack> stacks) {
        if (lookup == null) return;
        var ops = lookup.createSerializationContext(NbtOps.INSTANCE);
        ListTag items = data.getListOrEmpty("Items");
        for (int i = 0; i < items.size(); i++) {
            CompoundTag c = items.getCompoundOrEmpty(i);
            int slot = c.getByteOr("Slot", (byte) 0);
            if (slot < 0 || slot >= stacks.size()) continue;
            ItemStack.CODEC.parse(ops, c).result().ifPresent(s -> stacks.set(slot, s));
        }
    }
}
