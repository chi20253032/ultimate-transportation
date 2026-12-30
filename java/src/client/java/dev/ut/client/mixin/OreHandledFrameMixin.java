package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.GuiGraphics;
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
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"))
    private void ut$oreFrame(GuiGraphics context, int mouseX, int mouseY, float delta,
                             CallbackInfo ci) {
        if (!OreUi.enabled() || OreUi.isOwnScreen(this)) return;
        int[] b = OreReflect.handledBounds(this);
        if (b == null) return;
        int fx = b[0] - 3;
        int fy = b[1] - 3;
        int fw = b[2] + 6;
        int fh = b[3] + 6;
        context.fill(fx, fy, fx + fw, fy + fh, OreUi.PANEL_EDGE);
        context.fill(fx + 1, fy + 1, fx + fw - 1, fy + fh - 1, OreUi.PANEL_LINE);
        context.fill(fx + 2, fy + 2, fx + fw - 2, fy + fh - 2, OreUi.PANEL_EDGE);
    }
}
