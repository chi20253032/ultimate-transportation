package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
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
    @Inject(method = "drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreInventory(DrawContext context, float delta, int mouseX, int mouseY,
                                 CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        int[] b = OreReflect.handledBounds(this);
        if (b == null) return;
        InventoryScreen self = (InventoryScreen) (Object) this;
        OreUi.drawContainerPanel(context, b[0], b[1], b[2], b[3], self.getScreenHandler());
        // Dark stage behind the player doll, then the doll itself with
        // the same arguments vanilla uses.
        context.fill(b[0] + 25, b[1] + 7, b[0] + 76, b[1] + 79, OreUi.SLOT_BG);
        if (MinecraftClient.getInstance().player != null) {
            InventoryScreen.drawEntity(context, b[0] + 26, b[1] + 8,
                    b[0] + 75, b[1] + 78, 30, 0.0625F, mouseX, mouseY,
                    MinecraftClient.getInstance().player);
        }
        ci.cancel();
    }
}
