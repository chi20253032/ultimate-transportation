package dev.ut.client.webui;

import dev.ut.client.input.Keys;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * A game screen whose entire UI is one of the mod's own web pages
 * (improvement session 3, team N), hosted through {@link WebUi}.
 *
 * The page fills the whole window; its HTML/CSS (assets/.../html/)
 * owns the layout, this class only:
 *  - creates the browser view in init() and closes it in removed(),
 *  - forwards mouse/keyboard input (converted to device pixels),
 *  - pushes fresh game data into the page whenever
 *    {@link #buildDataJson()} changes (and once when the page signals
 *    readiness), and routes page actions to {@link #onWebAction}.
 *
 * If the browser cannot be created (built-in CEF engine still
 * downloading or failed), the screen immediately replaces itself
 * with the vanilla fallback from the factory. If the texture never
 * becomes ready, a "従来の画面で開く" button appears so the player
 * is never stuck.
 */
public abstract class WebScreen extends Screen {
    private final String pageFile;
    private WebBrowserHandle handle;
    private String lastPushedJson;
    private boolean pageReady;
    private boolean textureReady;
    private int ticksSinceOpen;
    private Button fallbackButton;

    protected WebScreen(Component title, String pageFile) {
        super(title);
        this.pageFile = pageFile;
    }

    /**
     * The vanilla screen to open when the web version cannot run.
     * Built lazily so it sees the subclass's freshest data.
     */
    protected Screen createFallback() {
        return null;
    }

    /** The current game state for the page as a JSON document, or null. */
    protected abstract String buildDataJson();

    /** One action message from the page ({"type":"action", ...}). */
    protected abstract void onWebAction(JsonObject message);

    /** The live browser handle, or null when creation failed. */
    protected final WebBrowserHandle handle() {
        return handle;
    }

    @Override
    protected void init() {
        super.init();
        // SDL sends typed characters only while someone asks for them.
        this.minecraft.onTextInputFocusChange(this, true);
        fallbackButton = addRenderableWidget(Button.builder(
                        Component.literal("従来の画面で開く"), b -> openFallback())
                .bounds(this.width - 132, this.height - 18, 128, 16).build());
        fallbackButton.setVisible(false);
        if (handle == null) {
            WebBackend backend = WebUi.backend();
            WebBrowserHandle created = null;
            if (backend != null) {
                try {
                    created = backend.createBrowser(pageUrl(), this::dispatch);
                } catch (Throwable t) {
                    created = null;
                }
            }
            if (created == null) {
                openFallback();
                return;
            }
            handle = created;
            resizeHandle();
        }
    }

    private String pageUrl() {
        return "mod://ultimate_transportation/" + pageFile;
    }

    /** Replace this screen with the vanilla fallback (or close). */
    protected final void openFallback() {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> client.gui.setScreen(createFallback()));
    }

    private void dispatch(JsonObject message) {
        String type = WebActionHandler.str(message, "type");
        if ("ready".equals(type)) {
            pageReady = true;
            pushData(true);
            return;
        }
        if ("action".equals(type)) {
            if ("close".equals(WebActionHandler.str(message, "action"))) {
                onClose();
                return;
            }
            onWebAction(message);
        }
    }

    private void pushData(boolean force) {
        if (handle == null || !pageReady) return;
        String json = buildDataJson();
        if (json == null) return;
        if (force || !json.equals(lastPushedJson)) {
            lastPushedJson = json;
            handle.pushData(json);
        }
    }

    private double scale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    private void resizeHandle() {
        if (handle != null) {
            double s = scale();
            handle.resize((int) (this.width * s), (int) (this.height * s));
        }
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        resizeHandle();
    }

    @Override
    public void tick() {
        super.tick();
        ticksSinceOpen++;
        pushData(false);
        if (fallbackButton != null) {
            fallbackButton.setVisible(handle != null && !textureReady && ticksSinceOpen > 40);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        super.extractRenderState(context);
        if (handle != null) {
            textureReady = handle.draw(context, 0, 0, this.width, this.height);
            if (!textureReady) {
                context.centeredText(this.font,
                        Component.literal("Web UI を読み込み中…"), this.width / 2,
                        this.height / 2 - 10, 0xFFFFFFFF);
                context.centeredText(this.font,
                        Component.literal("表示されない場合は右下のボタンで従来の画面を開けます"),
                        this.width / 2, this.height / 2 + 6, 0xFF9FB4C4);
            }
        }
    }

    @Override
    public void removed() {
        if (handle != null) {
            handle.close();
            handle = null;
        }
        this.minecraft.onTextInputFocusChange(this, false);
        super.removed();
    }

    // -- input forwarding (GUI coords -> device pixels) -------------

    private int devX(double guiX) {
        return (int) (guiX * scale());
    }

    private int devY(double guiY) {
        return (int) (guiY * scale());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (handle == null) return false;
        handle.mousePress(devX(click.x()), devY(click.y()), Keys.button(click.button()));
        handle.setFocus();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (super.mouseReleased(click)) return true;
        if (handle == null) return false;
        handle.mouseRelease(devX(click.x()), devY(click.y()), Keys.button(click.button()));
        handle.setFocus();
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (handle != null) {
            handle.mouseMove(devX(click.x()), devY(click.y()));
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (handle != null) {
            handle.mouseMove(devX(mouseX), devY(mouseY));
        }
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY,
                                 double horizontalAmount, double verticalAmount) {
        if (super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)) {
            return true;
        }
        if (handle == null) return false;
        handle.mouseWheel(devX(mouseX), devY(mouseY), verticalAmount);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (Keys.key(input.key()) == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (handle == null) return super.keyPressed(input);
        handle.keyPress(Keys.key(input.key()), input.keycode(), Keys.mods(input.modifiers()));
        handle.setFocus();
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent input) {
        if (handle == null) return super.keyReleased(input);
        handle.keyRelease(Keys.key(input.key()), input.keycode(), Keys.mods(input.modifiers()));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent input) {
        if (handle == null || !input.isAllowedChatCharacter()) return super.charTyped(input);
        handle.keyTyped((char) input.codepoint());
        handle.setFocus();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
