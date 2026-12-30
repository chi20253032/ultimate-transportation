package dev.ut.client.oreui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;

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
    private final Text deathMessage;
    private final boolean hardcore;
    private int ticksSinceDeath;
    private ButtonWidget respawnButton;
    private ButtonWidget titleButton;

    public OreDeathScreen(Text deathMessage, boolean hardcore) {
        super(Text.translatable(hardcore ? "deathScreen.title.hardcore" : "deathScreen.title"));
        this.deathMessage = deathMessage;
        this.hardcore = hardcore;
    }

    @Override
    protected void init() {
        this.ticksSinceDeath = 0;
        int bw = 230;
        int x = this.width / 2 - bw / 2;
        int y = this.height / 4 + 72;
        this.respawnButton = addDrawableChild(OreButtonWidget.primary(x, y, bw, 20,
                Text.translatable(hardcore ? "deathScreen.spectate" : "deathScreen.respawn"),
                b -> {
                    this.client.player.requestRespawn();
                    this.client.setScreen(null);
                }));
        this.titleButton = addDrawableChild(OreButtonWidget.of(x, y + 24, bw, 20,
                Text.translatable("deathScreen.titleScreen"),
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
                this.client.player.requestRespawn();
                this.client.setScreen(null);
            }
        }, Text.translatable("deathScreen.quit.confirm"), ScreenTexts.EMPTY,
                Text.translatable("deathScreen.titleScreen"),
                Text.translatable("deathScreen.respawn"));
        this.client.setScreen(confirm);
        confirm.disableButtons(20);
    }

    /** The vanilla DeathScreen quit sequence, unchanged. */
    private void quitLevel() {
        if (this.client.world != null) {
            this.client.world.disconnect(ClientWorld.QUITTING_MULTIPLAYER_TEXT);
        }
        this.client.disconnectWithSavingScreen();
        this.client.setScreen(new TitleScreen());
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fillGradient(0, 0, this.width, this.height, 0xC8481212, 0xC81A0505);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title,
                this.width / 2, this.height / 4, OreUi.TEXT_MAIN);
        if (this.deathMessage != null) {
            context.drawCenteredTextWithShadow(this.textRenderer, this.deathMessage,
                    this.width / 2, this.height / 4 + 18, OreUi.TEXT_SUB);
        }
        if (this.client.player != null) {
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.translatable("deathScreen.score.value", this.client.player.getScore()),
                    this.width / 2, this.height / 4 + 36, OreUi.TEXT_SUB);
        }
        super.render(context, mouseX, mouseY, delta);
    }
}
