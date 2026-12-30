package dev.ut.client.mixin;

import dev.ut.client.oreui.OreUi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.EntryListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// session5-oreui
/**
 * OreUI list backgrounds (session 5, Team O2). Until now every
 * EntryListWidget — the world list, the multiplayer server list, the
 * options screens' option lists, pack selection lists — kept its
 * vanilla dirt-texture background and dirt header/footer separator
 * strips while the rest of the screen was already OreUI. The list
 * background becomes the flat OreUI panel and the separator strips
 * (pure decoration whose only job is to blend the dirt texture into
 * the screen background) are skipped. Entries, selection highlight,
 * scrolling and the scrollbar are drawn by the vanilla code,
 * unchanged. This mod's own screens use no EntryListWidget; the
 * current-screen guard is belt-and-braces.
 */
@Mixin(EntryListWidget.class)
public class OreListWidgetMixin {
    @Inject(method = "drawMenuListBackground(Lnet/minecraft/client/gui/DrawContext;)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreListBackground(DrawContext context, CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        if (OreUi.isOwnScreen(MinecraftClient.getInstance().currentScreen)) return;
        EntryListWidget<?> self = (EntryListWidget<?>) (Object) this;
        int x = self.getX();
        int y = self.getY();
        int w = self.getWidth();
        int h = self.getHeight();
        context.fill(x, y, x + w, y + h, OreUi.PANEL_EDGE);
        context.fill(x + 1, y + 1, x + w - 1, y + h - 1, OreUi.PANEL_BG);
        ci.cancel();
    }

    @Inject(method = "drawHeaderAndFooterSeparators(Lnet/minecraft/client/gui/DrawContext;)V",
            at = @At("HEAD"), cancellable = true)
    private void ut$oreListSeparators(DrawContext context, CallbackInfo ci) {
        if (!OreUi.enabled()) return;
        if (OreUi.isOwnScreen(MinecraftClient.getInstance().currentScreen)) return;
        ci.cancel();
    }
}
