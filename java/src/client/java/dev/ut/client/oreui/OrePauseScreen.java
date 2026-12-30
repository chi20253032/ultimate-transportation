package dev.ut.client.oreui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;

/**
 * OreUI pause (game menu) screen (session 3, Team U). Replaces the
 * vanilla GameMenuScreen (the ESC menu, showMenu=true variant) while
 * OreUI is enabled. All actions are the vanilla ones: return to game,
 * advancements, statistics, options, and save-and-exit to the title
 * screen (single player) / disconnect (multiplayer), using the same
 * client calls the vanilla screen makes.
 *
 * Deliberate omissions vs vanilla: the feedback / bug-report link
 * buttons and the player-reporting button are not replicated (they
 * open Mojang web pages / report flows unrelated to gameplay); the
 * vanilla menu returns when OreUI is disabled.
 */
public class OrePauseScreen extends Screen {
    public OrePauseScreen() {
        super(Component.translatable("menu.game"));
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int bw = 204;
        int x = cx - bw / 2;
        // session5-oreui: was height/2 - 76, which put the first
        // button's top edge at panelTop+8 — underneath the panel
        // title text drawn at panelTop+10, so the button face covered
        // the lower half of the title. Starting at panelTop+24 gives
        // the title a clear band; the exit row still ends 28 px above
        // the panel bottom.
        int y = this.height / 2 - 60;
        addRenderableWidget(OreButtonWidget.primary(x, y, bw, 20,
                Component.translatable("menu.returnToGame"),
                b -> {
                    this.minecraft.gui.setScreen(null);
                    this.minecraft.mouseHandler.grabMouse();
                }));
        int half = (bw - 4) / 2;
        addRenderableWidget(OreButtonWidget.of(x, y + 24, half, 20,
                Component.translatable("gui.advancements"),
                b -> this.minecraft.gui.setScreen(new AdvancementsScreen(
                        this.minecraft.player.connection.getAdvancements(), this))));
        addRenderableWidget(OreButtonWidget.of(x + half + 4, y + 24, half, 20,
                Component.translatable("gui.stats"),
                b -> this.minecraft.gui.setScreen(new StatsScreen(
                        this, this.minecraft.player.getStats()))));
        addRenderableWidget(OreButtonWidget.of(x, y + 48, bw, 20,
                Component.translatable("menu.options"),
                b -> this.minecraft.gui.setScreen(new OptionsScreen(this, this.minecraft.options))));
        addRenderableWidget(OreButtonWidget.of(x, y + 96, bw, 20,
                Component.translatable(this.minecraft.isLocalServer()
                        ? "menu.returnToTitle" : "menu.disconnect"),
                b -> {
                    // Identical to the vanilla game menu: an unsent
                    // abuse-report draft is offered first, then exit.
                    b.active = false;
                    this.minecraft.getReportingContext().draftReportHandled(
                            this.minecraft, this,
                            () -> OreUi.exitToTitle(this.minecraft), true);
                }));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        context.fill(0, 0, this.width, this.height, OreUi.WORLD_OVERLAY);
        int pw = 228;
        int ph = 168;
        int px = this.width / 2 - pw / 2;
        int py = this.height / 2 - ph / 2;
        OreUi.drawPanel(context, px, py, pw, ph);
        context.centeredText(this.font, this.title,
                this.width / 2, py + 10, OreUi.TEXT_MAIN);
        super.extractRenderState(context);
    }
}
