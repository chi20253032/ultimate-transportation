package dev.ut.client.mixin;

import dev.ut.client.oreui.OreButtonWidget;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI buttons everywhere (session 3, Team U). In this version the
 * button face is drawn by PressableWidget.renderWidget (final, shared
 * by every ButtonWidget), so the OreUI face is drawn from this
 * injection instead of an override: flat light face, green on hover,
 * always-green for OreButtonWidget primaries, dark label (white on
 * green). Only drawing changes — press actions, narration and
 * keyboard handling stay vanilla.
 */
@Mixin(AbstractButton.class)
public class OreButtonMixin {
    @Inject(method = "extractWidgetRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreButton(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        // session5-oreui: CyclingButtonWidget (the options screens'
        // "Name: Value" controls) is a PressableWidget but not a
        // ButtonWidget, so it kept the vanilla texture until now. It
        // uses this same renderWidget, so the same flat face + label
        // treatment applies unchanged.
        if (!((Object) this instanceof Button)
                && !((Object) this instanceof CycleButton)) return;
        AbstractButton self = (AbstractButton) (Object) this;
        boolean primary = self instanceof OreButtonWidget ore && ore.isPrimary();
        OreUi.drawButtonFace(context, self.getX(), self.getY(),
                self.getWidth(), self.getHeight(),
                self.active, self.isHovered(), self.isFocused(), primary);
        int color = OreUi.buttonTextColor(self.active, self.isHovered(), primary);
        // Dark letters on a light face are read best without a shadow.
        boolean dark = (color >> 16 & 255) + (color >> 8 & 255) + (color & 255) < 300;
        var font = Minecraft.getInstance().font;
        context.text(font, self.getMessage(), self.getX() + (self.getWidth() - font.width(self.getMessage())) / 2,
                self.getY() + (self.getHeight() - 8) / 2, color, !dark);
        ci.cancel();
    }
}
