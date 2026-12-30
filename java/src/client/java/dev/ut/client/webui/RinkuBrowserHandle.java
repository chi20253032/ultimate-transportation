package dev.ut.client.webui;

import de.keksuccino.rinku.RinkuBrowser;
import de.keksuccino.rinku.RinkuRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;

// session5-webui: {@link WebBrowserHandle} over a Rinku browser.
// Input semantics verified against Rinku 3.0.4's own ExampleScreen:
// mouse buttons and key codes are passed in GLFW numbering straight
// through (RinkuBrowser.sendMousePress / sendKeyPress convert
// internally), the key "scancode" travels in the long parameter, and
// typed characters use sendKeyTyped(char, 0). Drawing blits Rinku's
// own Minecraft texture with the same premultiplied-alpha pipeline
// the built-in handle uses.
final class RinkuBrowserHandle implements WebBrowserHandle {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI-Rinku");

    private RinkuBrowser browser;
    private volatile Consumer<String> addressListener;
    private volatile boolean closed;

    RinkuBrowserHandle(RinkuBrowser browser) {
        this.browser = browser;
    }

    void notifyAddress(String url) {
        Consumer<String> listener = addressListener;
        if (listener != null) {
            listener.accept(url);
        }
    }

    @Override
    public void loadUrl(String url) {
        if (browser != null && !closed) browser.loadURL(url);
    }

    @Override
    public void goBack() {
        if (browser != null && !closed) browser.goBack();
    }

    @Override
    public void goForward() {
        if (browser != null && !closed) browser.goForward();
    }

    @Override
    public void reload() {
        if (browser != null && !closed) browser.reload();
    }

    @Override
    public boolean canGoBack() {
        return browser != null && !closed && browser.canGoBack();
    }

    @Override
    public boolean canGoForward() {
        return browser != null && !closed && browser.canGoForward();
    }

    @Override
    public String getUrl() {
        String url = browser != null && !closed ? browser.getURL() : null;
        return url != null ? url : "";
    }

    @Override
    public void pushData(String json) {
        if (browser == null || closed) return;
        try {
            browser.executeJavaScript(
                    "window.UT&&window.UT.onData(" + json + ")", "", 0);
        } catch (Throwable t) {
            LOGGER.warn("[UT] Failed to push data into web page (Rinku)", t);
        }
    }

    @Override
    public void resize(int deviceWidth, int deviceHeight) {
        if (browser != null && !closed) {
            browser.resize(Math.max(1, deviceWidth), Math.max(1, deviceHeight));
        }
    }

    @Override
    public boolean draw(GuiGraphicsExtractor context, int x, int y, int width, int height) {
        if (browser == null || closed) return false;
        try {
            if (!browser.isTextureReady()) return false;
            // Asked by name: the build this compiles against still has the old names of the game in it.
            Identifier textureId = (Identifier) browser.getClass().getMethod("getTextureIdentifier").invoke(browser);
            RinkuRenderer renderer = browser.getRenderer();
            if (textureId == null || renderer == null) return false;
            int texW = renderer.getTextureWidth();
            int texH = renderer.getTextureHeight();
            if (texW <= 0 || texH <= 0) return false;
            context.blit(GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA, textureId, x, y, 0.0f, 0.0f,
                    width, height, texW, texH);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[UT] Rinku browser draw failed", t);
            return false;
        }
    }

    @Override
    public void mousePress(int deviceX, int deviceY, int button) {
        if (browser != null && !closed) browser.sendMousePress(deviceX, deviceY, button);
    }

    @Override
    public void mouseRelease(int deviceX, int deviceY, int button) {
        if (browser != null && !closed) browser.sendMouseRelease(deviceX, deviceY, button);
    }

    @Override
    public void mouseMove(int deviceX, int deviceY) {
        if (browser != null && !closed) browser.sendMouseMove(deviceX, deviceY);
    }

    @Override
    public void mouseWheel(int deviceX, int deviceY, double amount) {
        if (browser != null && !closed) browser.sendMouseWheel(deviceX, deviceY, amount, 0);
    }

    @Override
    public void keyPress(int key, int scancode, int modifiers) {
        if (browser != null && !closed) browser.sendKeyPress(key, scancode, modifiers);
    }

    @Override
    public void keyRelease(int key, int scancode, int modifiers) {
        if (browser != null && !closed) browser.sendKeyRelease(key, scancode, modifiers);
    }

    @Override
    public void keyTyped(char codepoint) {
        if (browser != null && !closed) browser.sendKeyTyped(codepoint, 0);
    }

    @Override
    public void setFocus() {
        if (browser != null && !closed) browser.setFocus(true);
    }

    @Override
    public void setAddressListener(Consumer<String> listener) {
        this.addressListener = listener;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        RinkuBrowser b = browser;
        browser = null;
        if (b != null) {
            RinkuWebBackend.unregister(b);
            try {
                b.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
