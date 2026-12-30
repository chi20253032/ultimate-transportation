package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI frame for every container screen (session 3, Team U): a flat
 * two-tone ring drawn just outside the panel bounds at the start of
 * HandledScreen.render, so ALL handled screens — including the ones
 * whose textured interior is kept (creative, enchanting, merchant,
 * beacon, ...) — visibly belong to the OreUI theme, without touching
 * anything they draw inside the panel. Panel bounds are read
 * reflectively (see OreReflect).
 */
@Mixin(AbstractContainerScreen.class)
public class OreHandledFrameMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("HEAD"))
    private void ut$oreFrame(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (!OreUi.enabled() || OreUi.isOwnScreen(this)) return;
        int[] b = OreReflect.handledBounds(this);
        if (b == null) return;
        int fx = b[0] - 3;
        int fy = b[1] - 3;
        int fw = b[2] + 6;
        int fh = b[3] + 6;
        // Only the rim: the background of the panel is drawn before this since 26.1.
        ut$rim(context, fx, fy, fw, fh, OreUi.PANEL_EDGE);
        ut$rim(context, fx + 1, fy + 1, fw - 2, fh - 2, OreUi.PANEL_LINE);
        ut$rim(context, fx + 2, fy + 2, fw - 4, fh - 4, OreUi.PANEL_EDGE);
    }

    private static void ut$rim(GuiGraphicsExtractor context, int x, int y, int w, int h, int color) {
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h - 1, x + w, y + h, color);
        context.fill(x, y + 1, x + 1, y + h - 1, color);
        context.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }
}
