package dev.ut.client.webui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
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
    private TextFieldWidget urlField;
    private ButtonWidget backButton;
    private ButtonWidget forwardButton;
    private ButtonWidget historyButton;
    private ButtonWidget textButton;
    private final java.util.List<ButtonWidget> historyButtons = new java.util.ArrayList<>();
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
        super(Text.literal("ブラウザ"));
        this.initialUrl = normalize(initialUrl);
        this.returnTo = returnTo;
    }

    /** Closing returns to the phone when the browser was opened from it. */
    @Override
    public void close() {
        if (returnTo != null && client != null) {
            client.setScreen(returnTo);
        } else {
            super.close();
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
        backButton = addDrawableChild(ButtonWidget.builder(Text.literal("←"),
                        b -> { if (handle != null) { markLoading(); handle.goBack(); } })
                .dimensions(MARGIN, BAR_Y, 22, 20).build());
        forwardButton = addDrawableChild(ButtonWidget.builder(Text.literal("→"),
                        b -> { if (handle != null) { markLoading(); handle.goForward(); } })
                .dimensions(MARGIN + 24, BAR_Y, 22, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("↻"),
                        b -> { if (handle != null) { markLoading(); handle.reload(); } })
                .dimensions(MARGIN + 48, BAR_Y, 22, 20).build());
        urlField = addDrawableChild(new TextFieldWidget(this.textRenderer,
                MARGIN + 74, BAR_Y, this.width - MARGIN * 2 - 74 - 58, 20,
                Text.literal("URL")));
        urlField.setMaxLength(2048);
        urlField.setText(initialUrl);
        historyButton = addDrawableChild(ButtonWidget.builder(Text.literal("履歴"),
                        b -> toggleHistory())
                .dimensions(this.width - MARGIN - 54, BAR_Y, 54, 20).build());
        textButton = addDrawableChild(ButtonWidget.builder(Text.literal("テキスト版で開く"),
                        b -> dev.ut.client.phone.PhoneClient.openTextBrowser(
                                handle != null && !handle.getUrl().isEmpty()
                                        ? handle.getUrl() : initialUrl))
                .dimensions(this.width / 2 - 70, BROWSER_Y + browserHeight() / 2 + 18,
                        140, 20).build());
        textButton.visible = false;
        historyButtons.clear();
        for (int i = 0; i < HISTORY_ROWS; i++) {
            final int row = i;
            ButtonWidget b = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                            btn -> pickHistory(row))
                    .dimensions(MARGIN + 74, BAR_Y + 22 + i * 22,
                            Math.min(460, this.width - MARGIN * 2 - 74), 20).build());
            b.visible = false;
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
                if (client != null && client.player != null) {
                    client.player.sendMessage(Text.literal(
                            "Webブラウザを開けないため、テキストブラウザで開きます。"), false);
                }
                dev.ut.client.phone.PhoneClient.openTextBrowser(initialUrl);
                return;
            }
            markLoading();
            handle.setAddressListener(url -> {
                loading = false;
                statusNote = "";
                if (urlField != null && !urlField.isFocused()) {
                    urlField.setText(url);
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
            ButtonWidget b = historyButtons.get(i);
            int index = sessionHistory.size() - 1 - i;
            b.visible = historyOpen && index >= 0;
            if (index >= 0) {
                b.setMessage(Text.literal(this.textRenderer.trimToWidth(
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
            double s = MinecraftClient.getInstance().getWindow().getScaleFactor();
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
            textButton.visible = handle != null && ticksOpen > 100 && !lastDrawReady;
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        if (handle != null) {
            boolean ready = handle.draw(context, MARGIN, BROWSER_Y,
                    browserWidth(), browserHeight());
            lastDrawReady = ready;
            if (!ready) {
                context.drawCenteredTextWithShadow(this.textRenderer,
                        Text.literal("読み込み中…"), this.width / 2,
                        BROWSER_Y + browserHeight() / 2, 0xFFFFFFFF);
            } else if (loading) {
                context.fill(MARGIN, BROWSER_Y, MARGIN + 118, BROWSER_Y + 16, 0xC0101418);
                context.drawTextWithShadow(this.textRenderer,
                        Text.literal("読み込み中…"), MARGIN + 6, BROWSER_Y + 4, 0xFFFFD76A);
            }
            if (!statusNote.isEmpty()) {
                context.drawCenteredTextWithShadow(this.textRenderer,
                        Text.literal(statusNote), this.width / 2,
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
            for (ButtonWidget b : historyButtons) {
                if (b.visible) b.render(context, mouseX, mouseY, delta);
            }
        }
    }

    @Override
    public void removed() {
        if (handle != null) {
            handle.close();
            handle = null;
        }
        super.removed();
    }

    private double scale() {
        return MinecraftClient.getInstance().getWindow().getScaleFactor();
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
    public boolean mouseClicked(Click click, boolean doubled) {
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
            handle.mousePress(devX(click.x()), devY(click.y()), click.button());
            handle.setFocus();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (super.mouseReleased(click)) return true;
        if (handle != null && inBrowser(click.x(), click.y())) {
            handle.mouseRelease(devX(click.x()), devY(click.y()), click.button());
            handle.setFocus();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(Click click, double deltaX, double deltaY) {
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
    public boolean keyPressed(KeyInput input) {
        if (urlField != null && urlField.isFocused()) {
            if (input.key() == GLFW.GLFW_KEY_ENTER
                    || input.key() == GLFW.GLFW_KEY_KP_ENTER) {
                if (handle != null) {
                    markLoading();
                    handle.loadUrl(normalize(urlField.getText()));
                    handle.setFocus();
                }
                urlField.setFocused(false);
                return true;
            }
            if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
                urlField.setFocused(false);
                return true;
            }
            return super.keyPressed(input);
        }
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (handle == null) return super.keyPressed(input);
        handle.keyPress(input.key(), input.scancode(), input.modifiers());
        handle.setFocus();
        return true;
    }

    @Override
    public boolean keyReleased(KeyInput input) {
        if (urlField != null && urlField.isFocused()) return super.keyReleased(input);
        if (handle == null) return super.keyReleased(input);
        handle.keyRelease(input.key(), input.scancode(), input.modifiers());
        return true;
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (urlField != null && urlField.isFocused()) return super.charTyped(input);
        if (handle == null || !input.isValidChar()) return super.charTyped(input);
        handle.keyTyped((char) input.codepoint());
        handle.setFocus();
        return true;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
