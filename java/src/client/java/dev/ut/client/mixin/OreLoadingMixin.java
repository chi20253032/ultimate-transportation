package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * OreUI loading overlay (session 3, Team U): the resource-reload
 * overlay (SplashOverlay — the boot / F3+T screen with the Mojang
 * logo) becomes the flat OreUI menu background with a green progress
 * bar fed by the overlay's own progress value. The reload itself is
 * untouched; only the drawing changes.
 *
 * The progress value is read reflectively (the overlay's only
 * non-static float field) instead of via @Shadow: this project's
 * hand-maintained refmap resolves method targets, but shadow-field
 * remapping could not be made to locate the field in the production
 * (intermediary) environment, and the reflective lookup is
 * name-independent and therefore works in both environments.
 *
 * Integration fix (2026-11-21): the injection point is RETURN and the
 * vanilla render is NOT cancelled. SplashOverlay.render also carries
 * the reload-completion / fade-out state machine, so cancelling it at
 * HEAD soft-locked the boot on the loading screen (verified at
 * integration: OreUI ON never reached the title screen, OreUI OFF
 * booted normally). Drawing after the vanilla render keeps that logic
 * intact while the opaque OreUI background covers the vanilla output.
 */
@Mixin(SplashOverlay.class)
public class OreLoadingMixin {
    private static Field ut$progressField;

    private float ut$progress() {
        try {
            if (ut$progressField == null) {
                for (Field f : SplashOverlay.class.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) && f.getType() == float.class) {
                        f.setAccessible(true);
                        ut$progressField = f;
                        break;
                    }
                }
            }
            return ut$progressField != null ? ut$progressField.getFloat(this) : 0.0F;
        } catch (Throwable ignored) {
            return 0.0F;
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("RETURN"))
    private void ut$oreLoading(DrawContext context, int mouseX, int mouseY, float delta,
                               CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        int w = context.getScaledWindowWidth();
        int h = context.getScaledWindowHeight();
        OreUi.drawMenuBackground(context, w, h);
        context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer,
                Text.literal("Minecraft"), w / 2, h / 2 - 26, OreUi.TEXT_MAIN);
        int bw = Math.min(300, w - 40);
        int x = w / 2 - bw / 2;
        int y = h / 2 + 8;
        context.fill(x - 1, y - 1, x + bw + 1, y + 7, OreUi.PANEL_EDGE);
        context.fill(x, y, x + bw, y + 6, OreUi.SLOT_BG);
        int filled = (int) (bw * Math.min(1.0F, Math.max(0.0F, ut$progress())));
        if (filled > 0) {
            context.fill(x, y, x + filled, y + 6, OreUi.ACCENT);
        }
    }
}
