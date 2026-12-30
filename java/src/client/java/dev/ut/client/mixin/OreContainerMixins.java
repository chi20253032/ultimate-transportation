package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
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

    static void draw(Object screen, GuiGraphics context) {
        int[] b = OreReflect.handledBounds(screen);
        if (b == null) return;
        OreUi.drawContainerPanel(context, b[0], b[1], b[2], b[3],
                ((AbstractContainerScreen<?>) screen).getMenu());
    }
}

@Mixin(ContainerScreen.class)
class OreGenericContainerMixin {
    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(GuiGraphics context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(HopperScreen.class)
class OreHopperMixin {
    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(GuiGraphics context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(DispenserScreen.class)
class OreGeneric3x3Mixin {
    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(GuiGraphics context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(ShulkerBoxScreen.class)
class OreShulkerMixin {
    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(GuiGraphics context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}

@Mixin(CraftingScreen.class)
class OreCraftingMixin {
    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$orePanel(GuiGraphics context, float delta, int mouseX, int mouseY,
                             CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        OrePanel.draw(this, context);
        ci.cancel();
    }
}
