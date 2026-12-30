package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI text fields (session 3, Team U): the vanilla field rendering
 * (dark box, text, cursor) is kept, and a flat 1 px outline is added
 * around it — grey normally, OreUI green while focused — drawn after
 * the vanilla pass so editing behaviour is completely untouched.
 */
@Mixin(TextFieldWidget.class)
public class OreTextFieldMixin {
    @Inject(method = "renderWidget(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("TAIL"))
    private void ut$oreTextField(DrawContext context, int mouseX, int mouseY, float delta,
                                 CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        TextFieldWidget self = (TextFieldWidget) (Object) this;
        int x = self.getX() - 1;
        int y = self.getY() - 1;
        int w = self.getWidth() + 2;
        int h = self.getHeight() + 2;
        int color = self.isFocused() ? OreUi.ACCENT : OreUi.FIELD_EDGE;
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h - 1, x + w, y + h, color);
        context.fill(x, y, x + 1, y + h, color);
        context.fill(x + w - 1, y, x + w, y + h, color);
    }
}
