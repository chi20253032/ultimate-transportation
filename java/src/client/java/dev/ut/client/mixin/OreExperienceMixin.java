package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.bar.ExperienceBar;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI experience bar (session 3, Team U): in this version the XP
 * bar is a pluggable HUD bar (ExperienceBar.renderBar), replaced here
 * by a flat dark track with a bright green fill at the vanilla
 * position (182 px wide, directly above the hotbar). The level number
 * (renderAddons) is vanilla text and is kept.
 */
@Mixin(ExperienceBar.class)
public class OreExperienceMixin {
    @Inject(method = "renderBar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V", at = @At("HEAD"), cancellable = true)
    private void ut$oreXpBar(DrawContext context, RenderTickCounter tickCounter,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        int x = context.getScaledWindowWidth() / 2 - 91;
        int y = context.getScaledWindowHeight() - 29;
        context.fill(x - 1, y - 1, x + 183, y + 6, OreUi.PANEL_EDGE);
        context.fill(x, y, x + 182, y + 5, OreUi.SLOT_BG);
        int filled = (int) (182 * client.player.experienceProgress);
        if (filled > 0) {
            context.fill(x, y, x + filled, y + 5, OreUi.XP_GREEN);
        }
        ci.cancel();
    }
}
