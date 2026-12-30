package dev.ut.client.mixin;

import dev.ut.client.oreui.OreReflect;
import dev.ut.client.oreui.OreUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractFurnaceScreen;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * OreUI furnace family (session 3, Team U): furnace, blast furnace
 * and smoker share AbstractFurnaceScreen.drawBackground, so one
 * injection replaces their textured panels with the flat panel +
 * slot frames, and redraws the two progress indicators the vanilla
 * texture pass draws — the flame (fuel progress, only while burning)
 * and the arrow (cook progress) — as flat OreUI bars at the same
 * positions, fed by the same handler properties. Panel bounds are
 * read reflectively (see OreReflect).
 */
@Mixin(AbstractFurnaceScreen.class)
public class OreFurnaceMixin {
    @Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreFurnace(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        int[] b = OreReflect.handledBounds(this);
        if (b == null) return;
        AbstractFurnaceScreen<?> self = (AbstractFurnaceScreen<?>) (Object) this;
        AbstractFurnaceMenu handler = self.getMenu();
        context.fill(0, 0, context.guiWidth(), context.guiHeight(), OreUi.WORLD_OVERLAY);
        OreUi.drawContainerPanel(context, b[0], b[1], b[2], b[3], handler);
        // Flame: vanilla draws it at (+56, +36), 14x14, height scaled
        // by fuel progress from the bottom.
        if (handler.isLit()) {
            int fh = Math.max(1, (int) (12 * handler.getLitProgress()));
            context.fill(b[0] + 57, b[1] + 37 + (12 - fh),
                    b[0] + 69, b[1] + 49, 0xFFE07B24);
        }
        // Progress arrow: vanilla at (+79, +34), 24 wide.
        context.fill(b[0] + 79, b[1] + 35, b[0] + 103, b[1] + 50, OreUi.SLOT_BG);
        int aw = (int) (24 * handler.getBurnProgress());
        if (aw > 0) {
            context.fill(b[0] + 79, b[1] + 35, b[0] + 79 + aw, b[1] + 50,
                    0xFFC8C8C8);
        }
        ci.cancel();
    }
}
