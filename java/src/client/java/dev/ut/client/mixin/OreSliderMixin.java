package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI sliders (session 3, Team U): dark flat track with a green
 * filled portion and a light handle, replacing the textured vanilla
 * slider while OreUI is enabled. Drag behaviour and value semantics
 * are untouched (vanilla SliderWidget logic; only renderWidget is
 * redrawn). The current value is read reflectively (see OreReflect).
 */
@Mixin(AbstractSliderButton.class)
public class OreSliderMixin {
    @Inject(method = "renderWidget(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreSlider(GuiGraphics context, int mouseX, int mouseY, float delta,
                              CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        AbstractSliderButton self = (AbstractSliderButton) (Object) this;
        double value = OreReflect.getDouble(self, AbstractSliderButton.class, "value", "field_22753");
        int x = self.getX();
        int y = self.getY();
        int w = self.getWidth();
        int h = self.getHeight();
        // Track
        context.fill(x, y, x + w, y + h, OreUi.BTN_EDGE);
        context.fill(x + 1, y + 1, x + w - 1, y + h - 1, OreUi.SLOT_BG);
        // Filled portion + handle (8 px wide, like vanilla)
        int handleX = x + (int) (value * (w - 8));
        context.fill(x + 1, y + 1, handleX + 4, y + h - 1, OreUi.ACCENT);
        context.fill(handleX, y, handleX + 8, y + h, OreUi.BTN_EDGE);
        context.fill(handleX + 1, y + 1, handleX + 7, y + h - 1,
                self.isHovered() || self.isFocused() ? OreUi.BTN_FACE_HOVER : OreUi.BTN_FACE);
        int color = self.active ? OreUi.BTN_TEXT_LIGHT : OreUi.BTN_TEXT_DISABLED;
        context.drawCenteredString(Minecraft.getInstance().font,
                self.getMessage(), x + w / 2, y + (h - 8) / 2, color);
        ci.cancel();
    }
}
