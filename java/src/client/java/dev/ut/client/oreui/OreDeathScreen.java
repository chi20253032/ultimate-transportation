package dev.ut.client.oreui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * OreUI death screen (session 3, Team U). Replaces the vanilla
 * DeathScreen while OreUI is enabled; the cause-of-death message and
 * the hardcore flag are carried over from the vanilla screen it
 * replaces (read through an accessor mixin).
 *
 * The actions replicate the vanilla screen exactly (verified against
 * the 1.21.11 DeathScreen bytecode): respawn calls
 * {@code requestRespawn()} and closes the screen (in hardcore it
 * respawns as a spectator, as vanilla does); the title button quits
 * the level directly in hardcore, and otherwise opens the vanilla
 * confirmation screen with the same texts, whose "yes" quits the
 * level and whose "no" respawns. Buttons stay disabled for the first
 * 20 ticks, like vanilla, to prevent accidental clicks. The
 * quit-level sequence is the vanilla one: disconnect the world,
 * show the saving screen, open the title screen.
 */
public class OreDeathScreen extends Screen {
    private final Component deathMessage;
    private final boolean hardcore;
    private int ticksSinceDeath;
    private Button respawnButton;
    private Button titleButton;

    public OreDeathScreen(Component deathMessage, boolean hardcore) {
        super(Component.translatable(hardcore ? "deathScreen.title.hardcore" : "deathScreen.title"));
        this.deathMessage = deathMessage;
        this.hardcore = hardcore;
    }

    @Override
    protected void init() {
        this.ticksSinceDeath = 0;
        int bw = 230;
        int x = this.width / 2 - bw / 2;
        int y = this.height / 4 + 72;
        this.respawnButton = addRenderableWidget(OreButtonWidget.primary(x, y, bw, 20,
                Component.translatable(hardcore ? "deathScreen.spectate" : "deathScreen.respawn"),
                b -> {
                    this.minecraft.player.respawn();
                    this.minecraft.gui.setScreen(null);
                }));
        this.titleButton = addRenderableWidget(OreButtonWidget.of(x, y + 24, bw, 20,
                Component.translatable("deathScreen.titleScreen"),
                b -> onTitleButtonClicked()));
        this.respawnButton.active = false;
        this.titleButton.active = false;
    }

    @Override
    public void tick() {
        super.tick();
        if (++this.ticksSinceDeath >= 20 && this.respawnButton != null) {
            this.respawnButton.active = true;
            this.titleButton.active = true;
        }
    }

    private void onTitleButtonClicked() {
        if (this.hardcore) {
            quitLevel();
            return;
        }
        ConfirmScreen confirm = new ConfirmScreen(confirmed -> {
            if (confirmed) {
                quitLevel();
            } else {
                this.minecraft.player.respawn();
                this.minecraft.gui.setScreen(null);
            }
        }, Component.translatable("deathScreen.quit.confirm"), CommonComponents.EMPTY,
                Component.translatable("deathScreen.titleScreen"),
                Component.translatable("deathScreen.respawn"));
        this.minecraft.gui.setScreen(confirm);
        confirm.setDelay(20);
    }

    /** The vanilla DeathScreen quit sequence, unchanged. */
    private void quitLevel() {
        if (this.minecraft.level != null) {
            this.minecraft.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
        }
        this.minecraft.disconnectWithSavingScreen();
        this.minecraft.gui.setScreen(new TitleScreen());
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        context.fillGradient(0, 0, this.width, this.height, 0xC8481212, 0xC81A0505);
        context.centeredText(this.font, this.title,
                this.width / 2, this.height / 4, OreUi.TEXT_MAIN);
        if (this.deathMessage != null) {
            context.centeredText(this.font, this.deathMessage,
                    this.width / 2, this.height / 4 + 18, OreUi.TEXT_SUB);
        }
        if (this.minecraft.player != null) {
            context.centeredText(this.font,
                    Component.translatable("deathScreen.score.value", this.minecraft.player.getScore()),
                    this.width / 2, this.height / 4 + 36, OreUi.TEXT_SUB);
        }
        super.extractRenderState(context);
    }
}
