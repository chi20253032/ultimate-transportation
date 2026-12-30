package dev.ut.client.oreui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.advancement.AdvancementsScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.StatsScreen;
import net.minecraft.text.Text;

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
        super(Text.translatable("menu.game"));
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
        addDrawableChild(OreButtonWidget.primary(x, y, bw, 20,
                Text.translatable("menu.returnToGame"),
                b -> {
                    this.client.setScreen(null);
                    this.client.mouse.lockCursor();
                }));
        int half = (bw - 4) / 2;
        addDrawableChild(OreButtonWidget.of(x, y + 24, half, 20,
                Text.translatable("gui.advancements"),
                b -> this.client.setScreen(new AdvancementsScreen(
                        this.client.player.networkHandler.getAdvancementHandler(), this))));
        addDrawableChild(OreButtonWidget.of(x + half + 4, y + 24, half, 20,
                Text.translatable("gui.stats"),
                b -> this.client.setScreen(new StatsScreen(
                        this, this.client.player.getStatHandler()))));
        addDrawableChild(OreButtonWidget.of(x, y + 48, bw, 20,
                Text.translatable("menu.options"),
                b -> this.client.setScreen(new OptionsScreen(this, this.client.options))));
        addDrawableChild(OreButtonWidget.of(x, y + 96, bw, 20,
                Text.translatable(this.client.isInSingleplayer()
                        ? "menu.returnToTitle" : "menu.disconnect"),
                b -> {
                    // Identical to the vanilla game menu: an unsent
                    // abuse-report draft is offered first, then exit.
                    b.active = false;
                    this.client.getAbuseReportContext().tryShowDraftScreen(
                            this.client, this,
                            () -> OreUi.exitToTitle(this.client), true);
                }));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, OreUi.WORLD_OVERLAY);
        int pw = 228;
        int ph = 168;
        int px = this.width / 2 - pw / 2;
        int py = this.height / 2 - ph / 2;
        OreUi.drawPanel(context, px, py, pw, ph);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title,
                this.width / 2, py + 10, OreUi.TEXT_MAIN);
        super.render(context, mouseX, mouseY, delta);
    }
}
