package dev.ut.client.webui;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * One embedded browser view, abstracted over the rendering backend
 * (improvement session 3, team N). Implementations:
 * {@link UtBrowserHandle} (built-in JCEF engine),
 * {@link RinkuBrowserHandle} (Rinku) and the reflective handle
 * inside {@link McefWebBackend} (MCEF) — session5-webui. Nothing
 * outside the backend classes references engine types, so the rest
 * of the mod compiles and runs unchanged when no engine is
 * available (the screens then fall back to the vanilla
 * implementations). Method signatures are unchanged since
 * session 3; phone/navi screens depend on them.
 *
 * All coordinates are DEVICE pixels (GUI coordinates multiplied by
 * the window scale factor), matching CEF's expectations; callers do
 * the conversion. Drawing takes GUI coordinates like DrawContext.
 */
public interface WebBrowserHandle {
    void loadUrl(String url);

    void goBack();

    void goForward();

    void reload();

    boolean canGoBack();

    boolean canGoForward();

    /** The current page URL, or "" when unknown. */
    String getUrl();

    /** Push a JSON document into the page: calls window.UT.onData(json). */
    void pushData(String json);

    void resize(int deviceWidth, int deviceHeight);

    /**
     * Draw the browser texture into the given GUI rectangle.
     *
     * @return false when the texture is not ready yet (page loading or
     *         the backend failed to produce frames)
     */
    boolean draw(GuiGraphicsExtractor context, int x, int y, int width, int height);

    void mousePress(int deviceX, int deviceY, int button);

    void mouseRelease(int deviceX, int deviceY, int button);

    void mouseMove(int deviceX, int deviceY);

    void mouseWheel(int deviceX, int deviceY, double amount);

    void keyPress(int key, int scancode, int modifiers);

    void keyRelease(int key, int scancode, int modifiers);

    void keyTyped(char codepoint);

    void setFocus();

    /** Notified (on the client thread) when the main frame's URL changes. */
    void setAddressListener(Consumer<String> listener);

    void close();
}
