package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TabButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// session5-oreui
/**
 * OreUI tab buttons (session 5, Team O2). TabButtonWidget (the
 * Create World screen's Game / World / More tabs and any other
 * tabbed screen) is a ClickableWidget, not a ButtonWidget, so the
 * OreUI button mixin never reached it and the tabs kept their
 * vanilla tab texture. The tab becomes the shared OreUI button face
 * — the current tab in the always-green primary treatment — with
 * the tab's label centred, exactly like an OreUI button. Tab
 * switching, narration and keyboard handling stay vanilla.
 *
 * Known simplification: the vanilla widget dims itself while its
 * screen is inactive (InactivityIndicatingWidget); the flat face
 * does not reproduce that dimming.
 */
@Mixin(TabButtonWidget.class)
public class OreTabButtonMixin {
    @Inject(method = "renderWidget(Lnet/minecraft/client/gui/DrawContext;IIF)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreTab(DrawContext context, int mouseX, int mouseY, float delta,
                           CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        TabButtonWidget self = (TabButtonWidget) (Object) this;
        boolean current = self.isCurrentTab();
        OreUi.drawButtonFace(context, self.getX(), self.getY(),
                self.getWidth(), self.getHeight(),
                self.active, self.isHovered(), self.isFocused(), current);
        int color = OreUi.buttonTextColor(self.active, self.isHovered(), current);
        context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer,
                self.getMessage(), self.getX() + self.getWidth() / 2,
                self.getY() + (self.getHeight() - 8) / 2, color);
        ci.cancel();
    }
}
