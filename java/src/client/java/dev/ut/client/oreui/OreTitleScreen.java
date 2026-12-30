package dev.ut.client.oreui;

import net.minecraft.SharedConstants;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.LogoDrawer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screen.option.LanguageOptionsScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.realms.gui.screen.RealmsMainScreen;
import net.minecraft.text.Text;

/**
 * OreUI title screen (session 3, Team U). Replaces the vanilla
 * TitleScreen while OreUI is enabled (via the screen-swap mixin).
 * Every button performs exactly the vanilla action — it opens the
 * genuine vanilla sub-screen or quits — only the layout and drawing
 * are OreUI: flat dark background, the Minecraft logo, one wide green
 * primary button and flat light buttons that turn green on hover.
 *
 * Deliberate omissions vs vanilla: the yellow splash text and the
 * realms notification icon are not drawn (the Realms button itself is
 * present). Disabling OreUI restores the vanilla title screen fully.
 */
public class OreTitleScreen extends Screen {
    /** The vanilla logo renderer (logo + edition badge), reused as-is. */
    private final LogoDrawer logoDrawer = new LogoDrawer(false);

    public OreTitleScreen() {
        super(Text.translatable("narrator.screen.title"));
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int bw = 204;
        int x = cx - bw / 2;
        int y = this.height / 4 + 44;
        // session5-oreui: the 7-row block is 140 px tall; at small
        // logical heights (854x480 at GUI scale 2 = 427x240) the
        // vanilla position pushed the quit button into the version /
        // copyright footer texts at height-10 (the session-3 overlap
        // defect). Clamp the block so its bottom keeps a 14 px clear
        // zone above the screen bottom.
        y = Math.min(y, this.height - 154);
        addDrawableChild(OreButtonWidget.primary(x, y, bw, 20,
                Text.translatable("menu.singleplayer"),
                b -> this.client.setScreen(new SelectWorldScreen(this))));
        addDrawableChild(OreButtonWidget.of(x, y + 24, bw, 20,
                Text.translatable("menu.multiplayer"),
                b -> this.client.setScreen(new MultiplayerScreen(this))));
        addDrawableChild(OreButtonWidget.of(x, y + 48, bw, 20,
                Text.translatable("menu.online"),
                b -> this.client.setScreen(new RealmsMainScreen(this))));
        addDrawableChild(OreButtonWidget.of(x, y + 72, bw, 20,
                Text.translatable("menu.options"),
                b -> this.client.setScreen(new OptionsScreen(this, this.client.options))));
        int half = (bw - 4) / 2;
        addDrawableChild(OreButtonWidget.of(x, y + 96, half, 20,
                Text.translatable("options.language"),
                b -> this.client.setScreen(new LanguageOptionsScreen(
                        this, this.client.options, this.client.getLanguageManager()))));
        addDrawableChild(OreButtonWidget.of(x + half + 4, y + 96, half, 20,
                Text.translatable("options.accessibility.title"),
                b -> this.client.setScreen(new AccessibilityOptionsScreen(
                        this, this.client.options))));
        addDrawableChild(OreButtonWidget.of(x, y + 120, bw, 20,
                Text.translatable("menu.quit"),
                b -> this.client.scheduleStop()));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        OreUi.drawMenuBackground(context, this.width, this.height);
        // The vanilla logo + edition badge, drawn by the vanilla
        // LogoDrawer exactly like the vanilla title screen does.
        this.logoDrawer.draw(context, this.width, 1.0F, 30);
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(this.textRenderer,
                "Minecraft " + SharedConstants.getGameVersion().name(),
                2, this.height - 10, OreUi.TEXT_SUB);
        String copyright = "Copyright Mojang AB. Do not distribute!";
        context.drawTextWithShadow(this.textRenderer, copyright,
                this.width - this.textRenderer.getWidth(copyright) - 2,
                this.height - 10, OreUi.TEXT_SUB);
    }
}
