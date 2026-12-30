package dev.ut.client.webui;

import dev.ut.client.input.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The smartphone's browser app (improvement session 3, team N;
 * session 4, team P): a real Chromium page view with a vanilla URL
 * bar (back / forward / reload / address field / session history)
 * on top.
 *
 * Session 4 changes, so the browser is actually usable end to end:
 *  - when the Web UI backend cannot create a browser, the screen no
 *    longer dead-ends with a chat line — it hands the URL to the
 *    phone's text browser ({@code PhoneClient.openTextBrowser});
 *  - a loading state is shown honestly: navigation marks the page
 *    as loading until the address listener reports the committed
 *    URL, and a stuck load says so after ~10 s (a true CEF load
 *    handler would be better, but that lives in RinkuWebBackend —
 *    see the session 4 report);
 *  - if the browser texture never becomes ready, a "テキスト版で開く"
 *    button offers the text browser instead of a dead spinner;
 *  - when opened from the phone, closing returns to the phone
 *    screen instead of dropping the player back into the game;
 *  - the 履歴 button lists this session's visited URLs.
 */
public class WebBrowserScreen extends Screen {
    private static final int MARGIN = 20;
    private static final int BAR_Y = 16;
    private static final int BROWSER_Y = 44;
    private static final int HISTORY_ROWS = 10;

    private final String initialUrl;
    private final Screen returnTo;
    private WebBrowserHandle handle;
    private EditBox urlField;
    private Button backButton;
    private Button forwardButton;
    private Button historyButton;
    private Button textButton;
    private final java.util.List<Button> historyButtons = new java.util.ArrayList<>();
    private final java.util.List<String> sessionHistory = new java.util.ArrayList<>();
    private boolean historyOpen;
    private boolean failed;
    private boolean loading;
    private int loadTicks;
    private int ticksOpen;
    private boolean lastDrawReady;
    private String statusNote = "";

    public WebBrowserScreen(String initialUrl) {
        this(initialUrl, null);
    }

    public WebBrowserScreen(String initialUrl, Screen returnTo) {
        super(Component.literal("ブラウザ"));
        this.initialUrl = normalize(initialUrl);
        this.returnTo = returnTo;
    }

    /** Closing returns to the phone when the browser was opened from it. */
    @Override
    public void onClose() {
        if (returnTo != null && minecraft != null) {
            minecraft.gui.setScreen(returnTo);
        } else {
            super.onClose();
        }
    }

    static String normalize(String url) {
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return "https://example.com";
        if (!u.contains("://")) u = "https://" + u;
        return u;
    }

    private int browserWidth() {
        return this.width - MARGIN * 2;
    }

    private int browserHeight() {
        return this.height - BROWSER_Y - 12;
    }

    @Override
    protected void init() {
        super.init();
        // SDL sends typed characters only while someone asks for them.
        this.minecraft.onTextInputFocusChange(this, true);
        backButton = addRenderableWidget(Button.builder(Component.literal("←"),
                        b -> { if (handle != null) { markLoading(); handle.goBack(); } })
                .bounds(MARGIN, BAR_Y, 22, 20).build());
        forwardButton = addRenderableWidget(Button.builder(Component.literal("→"),
                        b -> { if (handle != null) { markLoading(); handle.goForward(); } })
                .bounds(MARGIN + 24, BAR_Y, 22, 20).build());
        addRenderableWidget(Button.builder(Component.literal("↻"),
                        b -> { if (handle != null) { markLoading(); handle.reload(); } })
                .bounds(MARGIN + 48, BAR_Y, 22, 20).build());
        urlField = addRenderableWidget(new EditBox(this.font,
                MARGIN + 74, BAR_Y, this.width - MARGIN * 2 - 74 - 58, 20,
                Component.literal("URL")));
        urlField.setMaxLength(2048);
        urlField.setValue(initialUrl);
        historyButton = addRenderableWidget(Button.builder(Component.literal("履歴"),
                        b -> toggleHistory())
                .bounds(this.width - MARGIN - 54, BAR_Y, 54, 20).build());
        textButton = addRenderableWidget(Button.builder(Component.literal("テキスト版で開く"),
                        b -> dev.ut.client.phone.PhoneClient.openTextBrowser(
                                handle != null && !handle.getUrl().isEmpty()
                                        ? handle.getUrl() : initialUrl))
                .bounds(this.width / 2 - 70, BROWSER_Y + browserHeight() / 2 + 18,
                        140, 20).build());
        textButton.setVisible(false);
        historyButtons.clear();
        for (int i = 0; i < HISTORY_ROWS; i++) {
            final int row = i;
            Button b = addRenderableWidget(Button.builder(Component.literal(""),
                            btn -> pickHistory(row))
                    .bounds(MARGIN + 74, BAR_Y + 22 + i * 22,
                            Math.min(460, this.width - MARGIN * 2 - 74), 20).build());
            b.setVisible(false);
            historyButtons.add(b);
        }

        if (handle == null && !failed) {
            WebBackend backend = WebUi.backend();
            if (backend != null) {
                try {
                    handle = backend.createBrowser(initialUrl, message -> { });
                } catch (Throwable t) {
                    handle = null;
                }
            }
            if (handle == null) {
                // No dead end: the phone's text browser takes over.
                failed = true;
                if (minecraft != null && minecraft.player != null) {
                    minecraft.player.sendSystemMessage(Component.literal(
                            "Webブラウザを開けないため、テキストブラウザで開きます。"));
                }
                dev.ut.client.phone.PhoneClient.openTextBrowser(initialUrl);
                return;
            }
            markLoading();
            handle.setAddressListener(url -> {
                loading = false;
                statusNote = "";
                if (urlField != null && !urlField.isFocused()) {
                    urlField.setValue(url);
                }
                recordHistory(url);
            });
            resizeHandle();
        }
    }

    private void markLoading() {
        loading = true;
        loadTicks = 0;
        statusNote = "";
    }

    private void recordHistory(String url) {
        if (url == null || url.isEmpty() || url.startsWith("about:")) return;
        if (!sessionHistory.isEmpty()
                && sessionHistory.get(sessionHistory.size() - 1).equals(url)) return;
        sessionHistory.add(url);
        while (sessionHistory.size() > 50) sessionHistory.remove(0);
        if (historyOpen) refreshHistoryButtons();
    }

    private void toggleHistory() {
        historyOpen = !historyOpen;
        refreshHistoryButtons();
    }

    private void refreshHistoryButtons() {
        for (int i = 0; i < historyButtons.size(); i++) {
            Button b = historyButtons.get(i);
            int index = sessionHistory.size() - 1 - i;
            b.setVisible(historyOpen && index >= 0);
            if (index >= 0) {
                b.setMessage(Component.literal(this.font.plainSubstrByWidth(
                        sessionHistory.get(index), 440)));
            }
        }
    }

    private void pickHistory(int row) {
        int index = sessionHistory.size() - 1 - row;
        if (index < 0 || handle == null) return;
        historyOpen = false;
        refreshHistoryButtons();
        markLoading();
        handle.loadUrl(sessionHistory.get(index));
    }

    private void resizeHandle() {
        if (handle != null) {
            double s = Minecraft.getInstance().getWindow().getGuiScale();
            handle.resize((int) (browserWidth() * s), (int) (browserHeight() * s));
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
        ticksOpen++;
        if (handle != null && backButton != null) {
            backButton.active = handle.canGoBack();
            forwardButton.active = handle.canGoForward();
        }
        if (loading) {
            loadTicks++;
            if (loadTicks > 200) {
                // ~10 s without the address committing: say so
                // instead of spinning forever.
                loading = false;
                statusNote = "読み込みに時間がかかっています（ページが応答しないか、失敗した可能性があります）";
            }
        }
        if (textButton != null) {
            // Offer the text browser when the Chromium view has
            // produced nothing for ~5 s.
            textButton.setVisible(handle != null && ticksOpen > 100 && !lastDrawReady);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        super.extractRenderState(context);
        if (handle != null) {
            boolean ready = handle.draw(context, MARGIN, BROWSER_Y,
                    browserWidth(), browserHeight());
            lastDrawReady = ready;
            if (!ready) {
                context.centeredText(this.font,
                        Component.literal("読み込み中…"), this.width / 2,
                        BROWSER_Y + browserHeight() / 2, 0xFFFFFFFF);
            } else if (loading) {
                context.fill(MARGIN, BROWSER_Y, MARGIN + 118, BROWSER_Y + 16, 0xC0101418);
                context.text(this.font,
                        Component.literal("読み込み中…"), MARGIN + 6, BROWSER_Y + 4, 0xFFFFD76A);
            }
            if (!statusNote.isEmpty()) {
                context.centeredText(this.font,
                        Component.literal(statusNote), this.width / 2,
                        BROWSER_Y + 6, 0xFFFFD76A);
            }
        }
        if (historyOpen) {
            // The panel floats over the page texture, which is drawn
            // after the widgets — so the panel and its buttons are
            // re-drawn here, above the texture.
            int panelW = Math.min(460, this.width - MARGIN * 2 - 74) + 8;
            context.fill(MARGIN + 70, BAR_Y + 20, MARGIN + 70 + panelW,
                    BAR_Y + 22 + HISTORY_ROWS * 22 + 2, 0xF01C2733);
            for (Button b : historyButtons) {
                if (b.isVisible()) b.extractRenderState(context);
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

    private double scale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    private boolean inBrowser(double x, double y) {
        return x >= MARGIN && x < MARGIN + browserWidth()
                && y >= BROWSER_Y && y < BROWSER_Y + browserHeight();
    }

    private int devX(double guiX) {
        return (int) ((guiX - MARGIN) * scale());
    }

    private int devY(double guiY) {
        return (int) ((guiY - BROWSER_Y) * scale());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (historyOpen) {
            // The history panel floats over the page: swallow clicks
            // inside it so they cannot reach the page underneath.
            int panelW = Math.min(460, this.width - MARGIN * 2 - 74) + 8;
            if (click.x() >= MARGIN + 70 && click.x() < MARGIN + 70 + panelW
                    && click.y() >= BAR_Y + 20
                    && click.y() < BAR_Y + 22 + HISTORY_ROWS * 22 + 2) {
                return true;
            }
            historyOpen = false;
            refreshHistoryButtons();
        }
        if (handle != null && inBrowser(click.x(), click.y())) {
            handle.mousePress(devX(click.x()), devY(click.y()), Keys.button(click.button()));
            handle.setFocus();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (super.mouseReleased(click)) return true;
        if (handle != null && inBrowser(click.x(), click.y())) {
            handle.mouseRelease(devX(click.x()), devY(click.y()), Keys.button(click.button()));
            handle.setFocus();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (handle != null && inBrowser(click.x(), click.y())) {
            handle.mouseMove(devX(click.x()), devY(click.y()));
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (handle != null && inBrowser(mouseX, mouseY)) {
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
        if (handle != null && inBrowser(mouseX, mouseY)) {
            handle.mouseWheel(devX(mouseX), devY(mouseY), verticalAmount);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (urlField != null && urlField.isFocused()) {
            if (Keys.key(input.key()) == GLFW.GLFW_KEY_ENTER
                    || Keys.key(input.key()) == GLFW.GLFW_KEY_KP_ENTER) {
                if (handle != null) {
                    markLoading();
                    handle.loadUrl(normalize(urlField.getValue()));
                    handle.setFocus();
                }
                urlField.setFocused(false);
                return true;
            }
            if (Keys.key(input.key()) == GLFW.GLFW_KEY_ESCAPE) {
                urlField.setFocused(false);
                return true;
            }
            return super.keyPressed(input);
        }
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
        if (urlField != null && urlField.isFocused()) return super.keyReleased(input);
        if (handle == null) return super.keyReleased(input);
        handle.keyRelease(Keys.key(input.key()), input.keycode(), Keys.mods(input.modifiers()));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent input) {
        if (urlField != null && urlField.isFocused()) return super.charTyped(input);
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
