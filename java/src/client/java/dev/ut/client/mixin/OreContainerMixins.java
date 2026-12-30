package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.CraftingScreen;
import net.minecraft.client.gui.screen.ingame.Generic3x3ContainerScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.HopperScreen;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI flat panels for the plain container screens (session 3,
 * Team U): chest / ender chest / barrel (GenericContainerScreen),
 * hopper, dispenser / dropper (Generic3x3), shulker box and the
 * crafting table. Their vanilla drawBackground only draws the panel
 * texture, so it is replaced 1:1 by the flat OreUI panel + slot
 * frames; items, tooltips and interactions are drawn by the rest of
 * the vanilla render path, unchanged. Panel bounds are read
 * reflectively (see OreReflect).
 */
final class OrePanel {
    private OrePanel() {
    }

    static void draw(Object screen, DrawContext context) {
        int[] b = OreReflect.handledBounds(screen);
        if (b == null) return;
        OreUi.drawContainerPanel(context, b[0], b[1], b[2], b[3],
                ((HandledScreen<?>) screen).getScreenHandler());
    }
}

@Mixin(GenericContainerScreen.class)
class OreGenericContainerMixin {
    @Inject(method = "drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(DrawContext context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(HopperScreen.class)
class OreHopperMixin {
    @Inject(method = "drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(DrawContext context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(Generic3x3ContainerScreen.class)
class OreGeneric3x3Mixin {
    @Inject(method = "drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(DrawContext context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(ShulkerBoxScreen.class)
class OreShulkerMixin {
    @Inject(method = "drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(DrawContext context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(CraftingScreen.class)
class OreCraftingMixin {
    @Inject(method = "drawBackground(Lnet/minecraft/client/gui/DrawContext;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(DrawContext context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}
