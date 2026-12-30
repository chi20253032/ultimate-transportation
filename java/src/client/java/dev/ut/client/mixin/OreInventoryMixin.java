package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI player inventory (session 3, Team U): the textured inventory
 * panel is replaced by the flat OreUI panel + slot frames, and the
 * player model ("doll") is drawn with the exact call the vanilla
 * drawBackground makes, so the inventory looks OreUI but behaves —
 * recipe book button, crafting grid, item rendering — identically.
 * Panel bounds are read reflectively (see OreReflect).
 */
@Mixin(InventoryScreen.class)
public class OreInventoryMixin {
    @Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreInventory(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        int[] b = OreReflect.handledBounds(this);
        if (b == null) return;
        InventoryScreen self = (InventoryScreen) (Object) this;
        context.fill(0, 0, context.guiWidth(), context.guiHeight(), OreUi.WORLD_OVERLAY);
        OreUi.drawContainerPanel(context, b[0], b[1], b[2], b[3], self.getMenu());
        // Dark stage behind the player doll, then the doll itself with
        // the same arguments vanilla uses.
        context.fill(b[0] + 25, b[1] + 7, b[0] + 76, b[1] + 79, OreUi.SLOT_BG);
        if (Minecraft.getInstance().player != null) {
            InventoryScreen.extractEntityInInventoryFollowsMouse(context, b[0] + 26, b[1] + 8,
                    b[0] + 75, b[1] + 78, 30, 0.0625F, context.mouseX(), context.mouseY(),
                    Minecraft.getInstance().player);
        }
        ci.cancel();
    }
}
