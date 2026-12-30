package dev.ut.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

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
    /** Only the texture is replaced: what vanilla puts on it, the turning figure above all, stays its own. */
    @WrapOperation(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
            at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V"),
            require = 0)
    private void ut$oreInventory(GuiGraphicsExtractor context, GuiPipeline pipeline, Identifier texture, int x, int y,
                                 float u, float v, int width, int height, int textureWidth, int textureHeight,
                                 Operation<Void> vanilla) {
        int[] b = OreUi.enabled() ? OreReflect.handledBounds(this) : null;
        if (b == null) {
            vanilla.call(context, pipeline, texture, x, y, u, v, width, height, textureWidth, textureHeight);
            return;
        }
        OreUi.drawContainerPanel(context, b[0], b[1], b[2], b[3], ((InventoryScreen) (Object) this).getMenu());
        // A dark stage for the figure.
        context.fill(b[0] + 25, b[1] + 7, b[0] + 76, b[1] + 79, OreUi.SLOT_BG);
    }
}
