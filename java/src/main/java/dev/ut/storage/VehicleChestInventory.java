package dev.ut.storage;

import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.UUID;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The {@link Container} view of one vehicle's storage, handed to the
 * vanilla generic-container screen handler (improvement session 4,
 * team C). It wraps the store's live stack list, so every slot change
 * the (server-authoritative) handler makes is already the saved data —
 * closing the screen needs no copy-back, and nothing can duplicate:
 * there is exactly one list per vehicle, shared by every open screen.
 *
 * {@link #stillValid} re-runs the full access validation (vehicle
 * still exists, player aboard or in reach, lock rules), so the server
 * closes the screen by itself when the vehicle drives off without the
 * player or is removed.
 */
public class VehicleChestInventory implements Container {
    private final UUID vehicleUuid;
    private final NonNullList<ItemStack> stacks;

    public VehicleChestInventory(UUID vehicleUuid, NonNullList<ItemStack> stacks) {
        this.vehicleUuid = vehicleUuid;
        this.stacks = stacks;
    }

    @Override
    public int getContainerSize() {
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
    public ItemStack getItem(int slot) {
        return stacks.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack result = net.minecraft.world.ContainerHelper.removeItem(stacks, slot, amount);
        if (!result.isEmpty()) setChanged();
        return result;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack result = net.minecraft.world.ContainerHelper.takeItem(stacks, slot);
        if (!result.isEmpty()) setChanged();
        return result;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        stacks.set(slot, stack);
        stack.limitSize(getMaxStackSize(stack));
        setChanged();
    }

    @Override
    public void setChanged() {
        VehicleChestStore.markDirty();
    }

    @Override
    public boolean stillValid(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return false;
        VehicleState v = VehicleManager.INSTANCE.get(vehicleUuid);
        return v != null && VehicleChestService.accessRefusal(serverPlayer, v) == null;
    }

    @Override
    public void clearContent() {
        stacks.clear();
        setChanged();
    }
}
