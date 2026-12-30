package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.CheckboxWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI checkbox glyph (session 3, Team U). In this version the box
 * and check mark are drawn by CheckboxWidget.drawIcon, so that single
 * method is redrawn flat — dark box, green fill and a white check
 * when checked — while the label and toggling stay vanilla.
 */
@Mixin(CheckboxWidget.class)
public class OreCheckboxMixin {
    @Inject(method = "drawIcon(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreCheckbox(DrawContext context, int mouseX, int mouseY, float delta,
                                CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        CheckboxWidget self = (CheckboxWidget) (Object) this;
        int x = self.getX();
        int y = self.getY();
        int size = self.getHeight();
        context.fill(x, y, x + size, y + size,
                self.isFocused() ? 0xFFFFFFFF : OreUi.BTN_EDGE);
        context.fill(x + 1, y + 1, x + size - 1, y + size - 1,
                self.isChecked() ? OreUi.ACCENT : OreUi.SLOT_BG);
        if (self.isChecked()) {
            // Flat white check mark (two strokes).
            int cx = x + size / 2;
            int cy = y + size / 2;
            context.fill(cx - 4, cy, cx - 1, cy + 2, 0xFFFFFFFF);
            context.fill(cx - 2, cy + 1, cx + 1, cy + 3, 0xFFFFFFFF);
            context.fill(cx, cy - 3, cx + 2, cy + 2, 0xFFFFFFFF);
            context.fill(cx + 2, cy - 5, cx + 4, cy, 0xFFFFFFFF);
        }
        ci.cancel();
    }
}
