package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI screen backgrounds (session 3, Team U). Replaces the vanilla
 * background pass of every screen while OreUI is enabled:
 * out-of-world screens (title flow, options, world lists, ...) get the
 * flat OreUI menu gradient instead of the dirt/panorama background;
 * in-world screens get a flat translucent dark backdrop instead of
 * the blurred world view. Handled (container) screens keep the
 * vanilla call — their panel is replaced separately and the vanilla
 * darkening under it is harmless — and this mod's own screens are
 * never touched.
 */
@Mixin(Screen.class)
public class OreBackgroundMixin {
    @Inject(method = "renderBackground(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreBackground(GuiGraphics context, int mouseX, int mouseY, float delta,
                                  CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        Screen self = (Screen) (Object) this;
        if (OreUi.isOwnScreen(self) || self instanceof AbstractContainerScreen) return;
        if (Minecraft.getInstance().level == null) {
            OreUi.drawMenuBackground(context, self.width, self.height);
        } else {
            context.fill(0, 0, self.width, self.height, OreUi.WORLD_OVERLAY);
        }
        ci.cancel();
    }
}
