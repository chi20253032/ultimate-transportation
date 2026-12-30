package dev.ut.storage;

import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.collection.DefaultedList;

import java.util.UUID;

/**
 * The {@link Inventory} view of one vehicle's storage, handed to the
 * vanilla generic-container screen handler (improvement session 4,
 * team C). It wraps the store's live stack list, so every slot change
 * the (server-authoritative) handler makes is already the saved data —
 * closing the screen needs no copy-back, and nothing can duplicate:
 * there is exactly one list per vehicle, shared by every open screen.
 *
 * {@link #canPlayerUse} re-runs the full access validation (vehicle
 * still exists, player aboard or in reach, lock rules), so the server
 * closes the screen by itself when the vehicle drives off without the
 * player or is removed.
 */
public class VehicleChestInventory implements Inventory {
    private final UUID vehicleUuid;
    private final DefaultedList<ItemStack> stacks;

    public VehicleChestInventory(UUID vehicleUuid, DefaultedList<ItemStack> stacks) {
        this.vehicleUuid = vehicleUuid;
        this.stacks = stacks;
    }

    @Override
    public int size() {
        return stacks.size();
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) return false;
        }
        return true;
    }

    @Override
    public ItemStack getStack(int slot) {
        return stacks.get(slot);
    }

    @Override
    public ItemStack removeStack(int slot, int amount) {
        ItemStack result = net.minecraft.inventory.Inventories.splitStack(stacks, slot, amount);
        if (!result.isEmpty()) markDirty();
        return result;
    }

    @Override
    public ItemStack removeStack(int slot) {
        ItemStack result = net.minecraft.inventory.Inventories.removeStack(stacks, slot);
        if (!result.isEmpty()) markDirty();
        return result;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        stacks.set(slot, stack);
        stack.capCount(getMaxCount(stack));
        markDirty();
    }

    @Override
    public void markDirty() {
        VehicleChestStore.markDirty();
    }

    @Override
    public boolean canPlayerUse(PlayerEntity player) {
        if (!(player instanceof ServerPlayerEntity serverPlayer)) return false;
        VehicleState v = VehicleManager.INSTANCE.get(vehicleUuid);
        return v != null && VehicleChestService.accessRefusal(serverPlayer, v) == null;
    }

    @Override
    public void clear() {
        stacks.clear();
        markDirty();
    }
}
