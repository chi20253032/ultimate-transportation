package dev.ut.client.webui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefPaintEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * {@link WebBrowserHandle} backed by one raw-JCEF OSR browser
 * (improvement session 4, team W).
 *
 * Rendering path: this JCEF build's CefBrowserOsr delivers frames
 * only while its JOGL canvas has a live GL context, so each browser
 * canvas is hosted in a tiny off-screen AWT frame (utility type,
 * non-focusable, parked far outside the visible desktop). Paint
 * events (BGRA buffers) are captured from the browser's paint
 * listener, copied, and uploaded into a NativeImage texture that
 * {@link #draw} blits — the same final step the Rinku backend used.
 * CEF popups (native &lt;select&gt; dropdowns etc.) are not
 * composited; the mod's own pages do not use them.
 *
 * Input path: WebScreen speaks GLFW key codes and device pixels;
 * JCEF speaks AWT events on the canvas. Mouse/keyboard events are
 * synthesised as AWT events and dispatched to the canvas on the AWT
 * EDT, whose listeners forward them into CEF — the exact route a
 * real user's input would take in a Swing embedding.
 *
 * The paint listener and UI component live on the package-private
 * CefBrowserOsr class, so they are reached reflectively (public
 * methods of the runtime class; the mod runs in the unnamed module).
 * If reflection ever fails, the handle simply never paints and the
 * screens offer their vanilla fallback button, as designed.
 */
public final class UtBrowserHandle implements WebBrowserHandle {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI-JCEF");
    private static final AtomicInteger SEQ = new AtomicInteger();

    private static volatile Method getUiComponentMethod;
    private static volatile Method addPaintListenerMethod;

    private final UtCefEngine engine;
    private CefBrowser browser;
    private Component canvas;
    private Frame hostFrame;

    /** View size in device pixels, as last told by the screen. */
    private volatile int viewWidth = 800;
    private volatile int viewHeight = 600;

    // Latest captured frame (CEF thread -> render thread handoff).
    // The CEF buffer is always a complete frame; the dirty list
    // accumulates every rect painted since the last texture upload,
    // so regions changed by a frame that was replaced before upload
    // are still written.
    private final Object frameLock = new Object();
    private byte[] pendingFrame;
    private int pendingWidth;
    private int pendingHeight;
    private final java.util.List<Rectangle> pendingDirty = new java.util.ArrayList<>();
    private boolean pendingFull;

    private Identifier textureId;
    private NativeImageBackedTexture texture;
    private NativeImage image;

    private volatile Consumer<String> addressListener;
    private volatile boolean closed;

    UtBrowserHandle(UtCefEngine engine, CefBrowser browser) {
        this.engine = engine;
        this.browser = browser;
    }

    /** Register the paint listener and host the canvas. Called once. */
    void attach() {
        CefBrowser b = browser;
        if (b == null) return;
        try {
            Method m = addPaintListenerMethod;
            if (m == null) {
                m = b.getClass().getMethod("addOnPaintListener", Consumer.class);
                m.setAccessible(true);
                addPaintListenerMethod = m;
            }
            m.invoke(b, (Consumer<CefPaintEvent>) this::onPaint);
        } catch (Throwable t) {
            LOGGER.warn("[UT] Could not register JCEF paint listener; "
                    + "web pages will not render", t);
        }
        try {
            Method m = getUiComponentMethod;
            if (m == null) {
                m = b.getClass().getMethod("getUIComponent");
                m.setAccessible(true);
                getUiComponentMethod = m;
            }
            canvas = (Component) m.invoke(b);
        } catch (Throwable t) {
            LOGGER.warn("[UT] Could not obtain JCEF browser component", t);
        }
        if (canvas != null) {
            hostCanvasOnEdt();
        }
    }

    /**
     * Realise the browser canvas inside an off-screen AWT frame so
     * JOGL creates its GL context and CEF starts painting. Runs on
     * the EDT; called synchronously from browser creation so the
     * canvas is hosted before the browser goes live.
     */
    private void hostCanvasOnEdt() {
        Runnable task = () -> {
            try {
                Frame frame = new Frame("UT WebUI");
                frame.setUndecorated(true);
                frame.setType(Frame.Type.UTILITY);
                frame.setFocusableWindowState(false);
                frame.setLocation(-32000, -32000);
                frame.add(canvas);
                frame.setSize(Math.max(1, viewWidth), Math.max(1, viewHeight));
                canvas.setSize(Math.max(1, viewWidth), Math.max(1, viewHeight));
                frame.setVisible(true);
                hostFrame = frame;
            } catch (Throwable t) {
                LOGGER.warn("[UT] Could not host JCEF canvas off-screen", t);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(task);
            } catch (Throwable t) {
                LOGGER.warn("[UT] Hosting the JCEF canvas was interrupted", t);
            }
        }
    }

    // -- frame capture (CEF threads) --------------------------------

    private void onPaint(CefPaintEvent event) {
        if (closed || event.getPopup()) {
            // Popups are not composited (see class javadoc).
            return;
        }
        ByteBuffer buffer = event.getRenderedFrame();
        if (buffer == null) return;
        int w = event.getWidth();
        int h = event.getHeight();
        if (w <= 0 || h <= 0) return;
        ByteBuffer dup = buffer.duplicate();
        dup.clear();
        int need = w * h * 4;
        if (dup.remaining() < need) return;
        byte[] bytes = new byte[need];
        dup.get(bytes);
        synchronized (frameLock) {
            if (pendingFrame == null || pendingWidth != w || pendingHeight != h) {
                pendingDirty.clear();
                pendingFull = true;
            }
            pendingFrame = bytes;
            pendingWidth = w;
            pendingHeight = h;
            Rectangle[] rects = event.getDirtyRects();
            if (rects == null || rects.length == 0) {
                pendingFull = true;
            } else if (!pendingFull) {
                for (Rectangle r : rects) pendingDirty.add(new Rectangle(r));
            }
        }
    }

    /** Address change routed in by the engine's display handler. */
    void notifyAddress(String url) {
        Consumer<String> listener = addressListener;
        if (listener != null) {
            listener.accept(url);
        }
    }

    // -- WebBrowserHandle --------------------------------------------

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
            LOGGER.warn("[UT] Failed to push data into web page", t);
        }
    }

    @Override
    public void resize(int deviceWidth, int deviceHeight) {
        viewWidth = Math.max(1, deviceWidth);
        viewHeight = Math.max(1, deviceHeight);
        Component c = canvas;
        if (c == null || closed) return;
        int w = viewWidth;
        int h = viewHeight;
        SwingUtilities.invokeLater(() -> {
            try {
                c.setSize(w, h);
                Frame f = hostFrame;
                if (f != null) f.setSize(w, h);
            } catch (Throwable ignored) {
            }
        });
    }

    @Override
    public boolean draw(DrawContext context, int x, int y, int width, int height) {
        uploadPendingFrame();
        if (texture == null || textureId == null || closed) return false;
        RenderPipeline pipeline = RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA;
        context.drawTexture(pipeline, textureId, x, y, 0.0f, 0.0f,
                width, height, image.getWidth(), image.getHeight());
        return true;
    }

    /** Move the newest captured frame into the GL texture. */
    private void uploadPendingFrame() {
        byte[] frame;
        int w;
        int h;
        java.util.List<Rectangle> dirty;
        boolean full;
        synchronized (frameLock) {
            frame = pendingFrame;
            w = pendingWidth;
            h = pendingHeight;
            full = pendingFull;
            dirty = new java.util.ArrayList<>(pendingDirty);
            pendingFrame = null;
            pendingDirty.clear();
            pendingFull = false;
        }
        if (frame == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        try {
            if (image == null || image.getWidth() != w || image.getHeight() != h) {
                NativeImage newImage = new NativeImage(NativeImage.Format.RGBA, w, h, false);
                if (texture == null) {
                    textureId = Identifier.of("ultimate_transportation",
                            "webui/browser_" + SEQ.incrementAndGet());
                    texture = new NativeImageBackedTexture(() -> "ut-webui", newImage);
                    mc.getTextureManager().registerTexture(textureId, texture);
                } else {
                    texture.setImage(newImage);
                }
                image = newImage;
                full = true; // size changed: repaint everything
            }
            if (full) {
                copyRegion(frame, w, h, 0, 0, w, h);
            } else {
                for (Rectangle r : dirty) {
                    int x0 = Math.max(0, r.x);
                    int y0 = Math.max(0, r.y);
                    int x1 = Math.min(w, r.x + r.width);
                    int y1 = Math.min(h, r.y + r.height);
                    if (x1 > x0 && y1 > y0) copyRegion(frame, w, h, x0, y0, x1, y1);
                }
            }
            texture.upload();
        } catch (Throwable t) {
            LOGGER.warn("[UT] Failed to upload browser frame", t);
        }
    }

    /** Copy a BGRA region of the CEF frame into the NativeImage. */
    private void copyRegion(byte[] frame, int frameW, int frameH,
                            int x0, int y0, int x1, int y1) {
        for (int yy = y0; yy < y1; yy++) {
            int row = yy * frameW;
            for (int xx = x0; xx < x1; xx++) {
                int i = (row + xx) * 4;
                int argb = (frame[i + 3] & 0xFF) << 24
                        | (frame[i + 2] & 0xFF) << 16
                        | (frame[i + 1] & 0xFF) << 8
                        | (frame[i] & 0xFF);
                image.setColorArgb(xx, yy, argb);
            }
        }
    }

    // -- input forwarding (device pixels, GLFW codes) ----------------

    private void dispatchAwt(java.awt.AWTEvent event) {
        Component c = canvas;
        if (c == null || closed) return;
        SwingUtilities.invokeLater(() -> {
            try {
                c.dispatchEvent(event);
            } catch (Throwable ignored) {
            }
        });
    }

    private static int awtModifiers(int glfwMods, int mouseButtonMask) {
        int m = mouseButtonMask;
        if ((glfwMods & GLFW.GLFW_MOD_SHIFT) != 0) m |= java.awt.event.InputEvent.SHIFT_DOWN_MASK;
        if ((glfwMods & GLFW.GLFW_MOD_CONTROL) != 0) m |= java.awt.event.InputEvent.CTRL_DOWN_MASK;
        if ((glfwMods & GLFW.GLFW_MOD_ALT) != 0) m |= java.awt.event.InputEvent.ALT_DOWN_MASK;
        if ((glfwMods & GLFW.GLFW_MOD_SUPER) != 0) m |= java.awt.event.InputEvent.META_DOWN_MASK;
        return m;
    }

    private static int awtButton(int glfwButton) {
        return switch (glfwButton) {
            case 1 -> MouseEvent.BUTTON3; // GLFW right
            case 2 -> MouseEvent.BUTTON2; // GLFW middle
            default -> MouseEvent.BUTTON1;
        };
    }

    private static int awtButtonMask(int glfwButton) {
        return switch (glfwButton) {
            case 1 -> java.awt.event.InputEvent.BUTTON3_DOWN_MASK;
            case 2 -> java.awt.event.InputEvent.BUTTON2_DOWN_MASK;
            default -> java.awt.event.InputEvent.BUTTON1_DOWN_MASK;
        };
    }

    @Override
    public void mousePress(int deviceX, int deviceY, int button) {
        if (canvas == null) return;
        dispatchAwt(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), awtButtonMask(button),
                deviceX, deviceY, 1, false, awtButton(button)));
    }

    @Override
    public void mouseRelease(int deviceX, int deviceY, int button) {
        if (canvas == null) return;
        long now = System.currentTimeMillis();
        dispatchAwt(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, now, 0,
                deviceX, deviceY, 1, false, awtButton(button)));
        dispatchAwt(new MouseEvent(canvas, MouseEvent.MOUSE_CLICKED, now, 0,
                deviceX, deviceY, 1, false, awtButton(button)));
    }

    @Override
    public void mouseMove(int deviceX, int deviceY) {
        if (canvas == null) return;
        dispatchAwt(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, deviceX, deviceY, 0, false,
                MouseEvent.NOBUTTON));
    }

    @Override
    public void mouseWheel(int deviceX, int deviceY, double amount) {
        if (canvas == null || amount == 0) return;
        int rotation = (int) Math.round(-amount);
        if (rotation == 0) rotation = amount > 0 ? -1 : 1;
        dispatchAwt(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL,
                System.currentTimeMillis(), 0, deviceX, deviceY, 0, false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
    }

    @Override
    public void keyPress(int key, int scancode, int modifiers) {
        if (canvas == null) return;
        int vk = glfwToVk(key);
        if (vk == KeyEvent.VK_UNDEFINED) return;
        dispatchAwt(new KeyEvent(canvas, KeyEvent.KEY_PRESSED,
                System.currentTimeMillis(), awtModifiers(modifiers, 0),
                vk, keyCharFor(key, modifiers)));
    }

    @Override
    public void keyRelease(int key, int scancode, int modifiers) {
        if (canvas == null) return;
        int vk = glfwToVk(key);
        if (vk == KeyEvent.VK_UNDEFINED) return;
        dispatchAwt(new KeyEvent(canvas, KeyEvent.KEY_RELEASED,
                System.currentTimeMillis(), awtModifiers(modifiers, 0),
                vk, keyCharFor(key, modifiers)));
    }

    @Override
    public void keyTyped(char codepoint) {
        if (canvas == null) return;
        dispatchAwt(new KeyEvent(canvas, KeyEvent.KEY_TYPED,
                System.currentTimeMillis(), 0,
                KeyEvent.VK_UNDEFINED, codepoint));
    }

    /** The character a GLFW key produces (US layout approximation). */
    private static char keyCharFor(int glfwKey, int glfwMods) {
        boolean shift = (glfwMods & GLFW.GLFW_MOD_SHIFT) != 0;
        if (glfwKey >= GLFW.GLFW_KEY_A && glfwKey <= GLFW.GLFW_KEY_Z) {
            char c = (char) ('a' + (glfwKey - GLFW.GLFW_KEY_A));
            return shift ? Character.toUpperCase(c) : c;
        }
        if (glfwKey >= GLFW.GLFW_KEY_0 && glfwKey <= GLFW.GLFW_KEY_9) {
            if (!shift) return (char) ('0' + (glfwKey - GLFW.GLFW_KEY_0));
            return ")!@#$%^&*(".charAt(glfwKey - GLFW.GLFW_KEY_0);
        }
        return switch (glfwKey) {
            case GLFW.GLFW_KEY_SPACE -> ' ';
            case GLFW.GLFW_KEY_MINUS -> shift ? '_' : '-';
            case GLFW.GLFW_KEY_EQUAL -> shift ? '+' : '=';
            case GLFW.GLFW_KEY_COMMA -> shift ? '<' : ',';
            case GLFW.GLFW_KEY_PERIOD -> shift ? '>' : '.';
            case GLFW.GLFW_KEY_SLASH -> shift ? '?' : '/';
            case GLFW.GLFW_KEY_SEMICOLON -> shift ? ':' : ';';
            case GLFW.GLFW_KEY_APOSTROPHE -> shift ? '"' : '\'';
            case GLFW.GLFW_KEY_LEFT_BRACKET -> shift ? '{' : '[';
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> shift ? '}' : ']';
            case GLFW.GLFW_KEY_BACKSLASH -> shift ? '|' : '\\';
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> shift ? '~' : '`';
            default -> KeyEvent.CHAR_UNDEFINED;
        };
    }

    /** GLFW key code -> AWT virtual key code (0 = unmapped). */
    private static int glfwToVk(int glfwKey) {
        if (glfwKey >= GLFW.GLFW_KEY_A && glfwKey <= GLFW.GLFW_KEY_Z) return glfwKey;
        if (glfwKey >= GLFW.GLFW_KEY_0 && glfwKey <= GLFW.GLFW_KEY_9) return glfwKey;
        if (glfwKey >= GLFW.GLFW_KEY_F1 && glfwKey <= GLFW.GLFW_KEY_F12) {
            return KeyEvent.VK_F1 + (glfwKey - GLFW.GLFW_KEY_F1);
        }
        if (glfwKey >= GLFW.GLFW_KEY_KP_0 && glfwKey <= GLFW.GLFW_KEY_KP_9) {
            return KeyEvent.VK_NUMPAD0 + (glfwKey - GLFW.GLFW_KEY_KP_0);
        }
        return switch (glfwKey) {
            case GLFW.GLFW_KEY_SPACE -> KeyEvent.VK_SPACE;
            case GLFW.GLFW_KEY_ESCAPE -> KeyEvent.VK_ESCAPE;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> KeyEvent.VK_ENTER;
            case GLFW.GLFW_KEY_TAB -> KeyEvent.VK_TAB;
            case GLFW.GLFW_KEY_BACKSPACE -> KeyEvent.VK_BACK_SPACE;
            case GLFW.GLFW_KEY_INSERT -> KeyEvent.VK_INSERT;
            case GLFW.GLFW_KEY_DELETE -> KeyEvent.VK_DELETE;
            case GLFW.GLFW_KEY_RIGHT -> KeyEvent.VK_RIGHT;
            case GLFW.GLFW_KEY_LEFT -> KeyEvent.VK_LEFT;
            case GLFW.GLFW_KEY_DOWN -> KeyEvent.VK_DOWN;
            case GLFW.GLFW_KEY_UP -> KeyEvent.VK_UP;
            case GLFW.GLFW_KEY_PAGE_UP -> KeyEvent.VK_PAGE_UP;
            case GLFW.GLFW_KEY_PAGE_DOWN -> KeyEvent.VK_PAGE_DOWN;
            case GLFW.GLFW_KEY_HOME -> KeyEvent.VK_HOME;
            case GLFW.GLFW_KEY_END -> KeyEvent.VK_END;
            case GLFW.GLFW_KEY_CAPS_LOCK -> KeyEvent.VK_CAPS_LOCK;
            case GLFW.GLFW_KEY_SCROLL_LOCK -> KeyEvent.VK_SCROLL_LOCK;
            case GLFW.GLFW_KEY_NUM_LOCK -> KeyEvent.VK_NUM_LOCK;
            case GLFW.GLFW_KEY_PRINT_SCREEN -> KeyEvent.VK_PRINTSCREEN;
            case GLFW.GLFW_KEY_PAUSE -> KeyEvent.VK_PAUSE;
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> KeyEvent.VK_SHIFT;
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> KeyEvent.VK_CONTROL;
            case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> KeyEvent.VK_ALT;
            case GLFW.GLFW_KEY_LEFT_SUPER, GLFW.GLFW_KEY_RIGHT_SUPER -> KeyEvent.VK_WINDOWS;
            case GLFW.GLFW_KEY_MENU -> KeyEvent.VK_CONTEXT_MENU;
            case GLFW.GLFW_KEY_APOSTROPHE -> KeyEvent.VK_QUOTE;
            case GLFW.GLFW_KEY_COMMA -> KeyEvent.VK_COMMA;
            case GLFW.GLFW_KEY_MINUS -> KeyEvent.VK_MINUS;
            case GLFW.GLFW_KEY_PERIOD -> KeyEvent.VK_PERIOD;
            case GLFW.GLFW_KEY_SLASH -> KeyEvent.VK_SLASH;
            case GLFW.GLFW_KEY_SEMICOLON -> KeyEvent.VK_SEMICOLON;
            case GLFW.GLFW_KEY_EQUAL -> KeyEvent.VK_EQUALS;
            case GLFW.GLFW_KEY_LEFT_BRACKET -> KeyEvent.VK_OPEN_BRACKET;
            case GLFW.GLFW_KEY_BACKSLASH -> KeyEvent.VK_BACK_SLASH;
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> KeyEvent.VK_CLOSE_BRACKET;
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> KeyEvent.VK_BACK_QUOTE;
            case GLFW.GLFW_KEY_KP_DECIMAL -> KeyEvent.VK_DECIMAL;
            case GLFW.GLFW_KEY_KP_DIVIDE -> KeyEvent.VK_DIVIDE;
            case GLFW.GLFW_KEY_KP_MULTIPLY -> KeyEvent.VK_MULTIPLY;
            case GLFW.GLFW_KEY_KP_SUBTRACT -> KeyEvent.VK_SUBTRACT;
            case GLFW.GLFW_KEY_KP_ADD -> KeyEvent.VK_ADD;
            case GLFW.GLFW_KEY_KP_EQUAL -> KeyEvent.VK_EQUALS;
            default -> KeyEvent.VK_UNDEFINED;
        };
    }

    @Override
    public void setFocus() {
        if (browser != null && !closed) {
            try {
                browser.setFocus(true);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void setAddressListener(Consumer<String> listener) {
        this.addressListener = listener;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        CefBrowser b = browser;
        browser = null;
        if (b != null) {
            engine.unregister(b);
            try {
                b.close(true);
            } catch (Throwable ignored) {
            }
        }
        Component c = canvas;
        canvas = null;
        SwingUtilities.invokeLater(() -> {
            Frame f = hostFrame;
            hostFrame = null;
            if (f != null) {
                try {
                    if (c != null) f.remove(c);
                    f.dispose();
                } catch (Throwable ignored) {
                }
            }
        });
        Identifier id = textureId;
        NativeImageBackedTexture tex = texture;
        texture = null;
        textureId = null;
        image = null;
        if (id != null && tex != null) {
            UtCefEngine.runOnClientThread(() -> {
                try {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc != null) mc.getTextureManager().destroyTexture(id);
                } catch (Throwable ignored) {
                }
                try {
                    tex.close();
                } catch (Throwable ignored) {
                }
            });
        }
    }
}
