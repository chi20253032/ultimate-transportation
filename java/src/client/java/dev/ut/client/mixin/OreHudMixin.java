package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI HUD (session 3, Team U): the hotbar and the crosshair are
 * redrawn flat while OreUI is enabled. Items are rendered through the
 * vanilla renderHotbarItem invoker at the vanilla positions (18 px
 * slots on a 20 px pitch, offhand slot mirrored by main arm like
 * vanilla), the selected slot gets a white outline, and the HOTBAR
 * attack indicator becomes a thin progress strip. Hearts, hunger,
 * armour and air keep their vanilla sprites (they are information
 * icons, not chrome), the held-item tooltip, titles, chat and the
 * player list are untouched, and the 3D debug crosshair (F3) is left
 * to vanilla.
 */
@Mixin(Gui.class)
public abstract class OreHudMixin {
    @Invoker("renderHotbarItem(Lnet/minecraft/client/gui/DrawContext;IILnet/minecraft/client/render/RenderTickCounter;Lnet/minecraft/entity/player/PlayerEntity;Lnet/minecraft/item/ItemStack;I)V")
    abstract void ut$renderHotbarItem(GuiGraphics context, int x, int y,
                                               DeltaTracker tickCounter, Player player,
                                               ItemStack stack, int seed);

    @Inject(method = "renderItemHotbar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreHotbar(GuiGraphics context, DeltaTracker tickCounter,
                              CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        Minecraft client = Minecraft.getInstance();
        Player player = client.player;
        if (player == null) return;
        int width = context.guiWidth();
        int height = context.guiHeight();
        int x0 = width / 2 - 91;
        int y = height - 22;
        // Bar background
        context.fill(x0 - 1, y - 1, x0 + 183, y + 21, OreUi.PANEL_EDGE);
        context.fill(x0, y, x0 + 182, y + 20, OreUi.PANEL_BG);
        for (int i = 0; i < 9; i++) {
            int sx = x0 + 1 + i * 20;
            OreUi.drawSlot(context, sx, y + 1);
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                ut$renderHotbarItem(context, sx + 1, y + 2, tickCounter, player, stack, i + 1);
            }
        }
        // Selected slot outline
        int sel = player.getInventory().getSelectedSlot();
        int sx = x0 + 1 + sel * 20;
        context.fill(sx - 1, y, sx + 19, y + 1, 0xFFFFFFFF);
        context.fill(sx - 1, y + 21, sx + 19, y + 22, 0xFFFFFFFF);
        context.fill(sx - 1, y + 1, sx, y + 21, 0xFFFFFFFF);
        context.fill(sx + 18, y + 1, sx + 19, y + 21, 0xFFFFFFFF);
        // Offhand slot (mirrored by main arm, like vanilla)
        ItemStack offhand = player.getOffhandItem();
        if (!offhand.isEmpty()) {
            int ox = player.getMainArm() == HumanoidArm.LEFT ? x0 + 183 : x0 - 23;
            context.fill(ox - 1, y - 1, ox + 21, y + 21, OreUi.PANEL_EDGE);
            context.fill(ox, y, ox + 20, y + 20, OreUi.PANEL_BG);
            OreUi.drawSlot(context, ox + 1, y + 1);
            ut$renderHotbarItem(context, ox + 2, y + 2, tickCounter, player, offhand, 10);
        }
        // Attack indicator (HOTBAR mode): thin strip under the bar.
        if (client.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR) {
            float progress = player.getAttackStrengthScale(0.0F);
            if (progress < 1.0F) {
                context.fill(x0, y + 23, x0 + 182, y + 25, OreUi.SLOT_BG);
                context.fill(x0, y + 23, x0 + (int) (182 * progress), y + 25,
                        OreUi.XP_GREEN);
            }
        }
        ci.cancel();
    }

    @Inject(method = "renderCrosshair(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreCrosshair(GuiGraphics context, DeltaTracker tickCounter,
                                 CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        Minecraft client = Minecraft.getInstance();
        // The F3 debug crosshair (3D axes) stays vanilla.
        if (client.getDebugOverlay().showDebugScreen()) return;
        int cx = context.guiWidth() / 2;
        int cy = context.guiHeight() / 2;
        context.fill(cx - 5, cy - 1, cx + 6, cy + 1, 0xBFFFFFFF);
        context.fill(cx - 1, cy - 5, cx + 1, cy + 6, 0xBFFFFFFF);
        ci.cancel();
    }
}
