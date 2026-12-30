package dev.ut.client.mixin;

import dev.ut.client.oreui.OreButtonWidget;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.gui.widget.PressableWidget;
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
@Mixin(PressableWidget.class)
public class OreButtonMixin {
    @Inject(method = "renderWidget(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreButton(DrawContext context, int mouseX, int mouseY, float delta,
                              CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        // session5-oreui: CyclingButtonWidget (the options screens'
        // "Name: Value" controls) is a PressableWidget but not a
        // ButtonWidget, so it kept the vanilla texture until now. It
        // uses this same renderWidget, so the same flat face + label
        // treatment applies unchanged.
        if (!((Object) this instanceof ButtonWidget)
                && !((Object) this instanceof CyclingButtonWidget)) return;
        PressableWidget self = (PressableWidget) (Object) this;
        boolean primary = self instanceof OreButtonWidget ore && ore.isPrimary();
        OreUi.drawButtonFace(context, self.getX(), self.getY(),
                self.getWidth(), self.getHeight(),
                self.active, self.isHovered(), self.isFocused(), primary);
        int color = OreUi.buttonTextColor(self.active, self.isHovered(), primary);
        context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer,
                self.getMessage(), self.getX() + self.getWidth() / 2,
                self.getY() + (self.getHeight() - 8) / 2, color);
        ci.cancel();
    }
}
