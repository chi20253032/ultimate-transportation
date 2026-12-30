package dev.ut.client.oreui;

import com.mojang.realmsclient.RealmsMainScreen;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;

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
    private final LogoRenderer logoDrawer = new LogoRenderer(false);

    public OreTitleScreen() {
        super(Component.translatable("narrator.screen.title"));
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
        addRenderableWidget(OreButtonWidget.primary(x, y, bw, 20,
                Component.translatable("menu.singleplayer"),
                b -> this.minecraft.gui.setScreen(new SelectWorldScreen(this))));
        addRenderableWidget(OreButtonWidget.of(x, y + 24, bw, 20,
                Component.translatable("menu.multiplayer"),
                b -> this.minecraft.gui.setScreen(new JoinMultiplayerScreen(this))));
        addRenderableWidget(OreButtonWidget.of(x, y + 48, bw, 20,
                Component.translatable("menu.online"),
                b -> this.minecraft.gui.setScreen(new RealmsMainScreen(this))));
        addRenderableWidget(OreButtonWidget.of(x, y + 72, bw, 20,
                Component.translatable("menu.options"),
                b -> this.minecraft.gui.setScreen(new OptionsScreen(this, this.minecraft.options))));
        int half = (bw - 4) / 2;
        addRenderableWidget(OreButtonWidget.of(x, y + 96, half, 20,
                Component.translatable("options.language"),
                b -> this.minecraft.gui.setScreen(new LanguageSelectScreen(
                        this, this.minecraft.options, this.minecraft.getLanguageManager()))));
        addRenderableWidget(OreButtonWidget.of(x + half + 4, y + 96, half, 20,
                Component.translatable("options.accessibility.title"),
                b -> this.minecraft.gui.setScreen(new AccessibilityOptionsScreen(
                        this, this.minecraft.options))));
        addRenderableWidget(OreButtonWidget.of(x, y + 120, bw, 20,
                Component.translatable("menu.quit"),
                b -> this.minecraft.stop()));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        OreUi.drawMenuBackground(context, this.width, this.height);
        // The vanilla logo + edition badge, drawn by the vanilla
        // LogoDrawer exactly like the vanilla title screen does.
        this.logoDrawer.extractRenderState(context, this.width, 1.0F, 30);
        super.extractRenderState(context);
        context.text(this.font,
                "Minecraft " + SharedConstants.getCurrentVersion().name(),
                2, this.height - 10, OreUi.TEXT_SUB);
        String copyright = "Copyright Mojang AB. Do not distribute!";
        context.text(this.font, copyright,
                this.width - this.font.width(copyright) - 2,
                this.height - 10, OreUi.TEXT_SUB);
    }
}
