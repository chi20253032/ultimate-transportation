package dev.ut.client.webui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

// session5-webui: backend for the ORIGINAL MCEF mod (montoyo's MCEF
// and its forks, e.g. CinemaMod's), used when Rinku is absent but
// MCEF is installed. MCEF is an OPTIONAL runtime dependency: this
// class contains NO MCEF imports at all. Everything is duck-typed
// reflection against the documented public API
// (net.montoyo.mcef.api.MCEFApi#getAPI -> API#createBrowser,
// API#registerDisplayHandler / registerJSQueryHandler, and the
// IBrowser surface), so the class loads and quietly reports
// "absent" when MCEF is not there, whatever package a fork uses.
//
// Bridge differences vs the CEF-native backends, handled here:
//  - MCEF's JS query function is window.mcefQuery, not cefQuery.
//    The handle injects an alias (cefQuery -> mcefQuery) into the
//    page so the mod's pages (html/ut.js) work unchanged.
//  - IBrowser draws ITSELF (draw(x1,y1,x2,y2) in GUI coordinates)
//    and exposes only a raw GL texture id as a readiness signal.
//  - The classic IBrowser has no reload() / canGoBack() /
//    canGoForward(): reload re-loads the current URL, and the
//    can-go answers are optimistic "true" (the browser screen only
//    uses them to enable/disable its history buttons).
//  - MCEF "virtual mode" (natives failed -> no-op browsers) is
//    treated as unavailable: the vanilla fallback is strictly
//    better than a browser that silently does nothing.
public final class McefWebBackend implements WebBackend {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI-MCEF");

    /** Candidate entry-point classes, in preference order. */
    private static final String[] API_ENTRY_POINTS = {
            "net.montoyo.mcef.api.MCEFApi",
            "org.mcef.api.MCEFApi",
    };

    /** Injects window.cefQuery as an alias of window.mcefQuery. */
    private static final String CEFQUERY_ALIAS_JS =
            "if(!window.cefQuery&&window.mcefQuery){var q=window.mcefQuery;"
                    + "window.cefQuery=function(o){return q(o);};"
                    + "window.cefQueryCancel=window.mcefCancel||function(){};}";

    private final Map<Object, McefBrowserHandle> handles =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private boolean probed;
    private Object api;
    private Method createBrowserMethod;
    private Method isVirtualMethod;
    private boolean handlersRegistered;

    /** Presence check that is safe to run when MCEF is absent. */
    public static boolean isPresent() {
        try {
            if (FabricLoader.getInstance().isModLoaded("mcef")) return true;
        } catch (Throwable ignored) {
        }
        for (String name : API_ENTRY_POINTS) {
            try {
                Class.forName(name, false, McefWebBackend.class.getClassLoader());
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    @Override
    public boolean isAvailable() {
        if (!probe()) return false;
        if (isVirtualMethod == null) return true; // fork without the check
        try {
            return !Boolean.TRUE.equals(isVirtualMethod.invoke(api));
        } catch (Throwable t) {
            LOGGER.warn("[UT] MCEF virtual-mode check failed", t);
            return false;
        }
    }

    @Override
    public WebBrowserHandle createBrowser(String url, WebActionHandler handler) {
        if (!isAvailable()) return null;
        if (!ensureHandlers()) return null;
        Object browser;
        try {
            browser = createBrowserMethod.invoke(api, url, true);
        } catch (Throwable t) {
            LOGGER.warn("[UT] MCEF browser creation failed; falling back", t);
            return null;
        }
        if (browser == null) return null;
        McefBrowserHandle handle = new McefBrowserHandle(browser, handler);
        handles.put(browser, handle);
        return handle;
    }

    /** Resolve the API object and its methods, once. */
    private synchronized boolean probe() {
        if (probed) return api != null;
        probed = true;
        for (String name : API_ENTRY_POINTS) {
            try {
                Class<?> entry = Class.forName(name);
                Object instance = entry.getMethod("getAPI").invoke(null);
                if (instance == null) continue;
                Method create = findMethod(instance.getClass(), "createBrowser",
                        String.class, boolean.class);
                Method isVirtual = findMethod(instance.getClass(), "isVirtual");
                if (create == null) continue;
                api = instance;
                createBrowserMethod = create;
                isVirtualMethod = isVirtual;
                LOGGER.info("[UT] MCEF backend bound via {}", name);
                return true;
            } catch (Throwable t) {
                LOGGER.debug("[UT] MCEF entry point {} not usable: {}", name, t.toString());
            }
        }
        return false;
    }

    /**
     * Register the shared display + JS-query handlers (dynamic
     * proxies over MCEF's handler interfaces, whose Class objects
     * are taken from the API methods' own parameter types, so no
     * MCEF type is ever named here). Failure is not fatal for the
     * session: createBrowser reports null and screens fall back.
     */
    private synchronized boolean ensureHandlers() {
        if (handlersRegistered) return true;
        try {
            Method regDisplay = findMethod(api.getClass(), "registerDisplayHandler",
                    (Class<?>[]) null);
            if (regDisplay != null) {
                Class<?> iface = regDisplay.getParameterTypes()[0];
                Object proxy = Proxy.newProxyInstance(iface.getClassLoader(),
                        new Class<?>[]{iface}, (InvocationHandler) (p, method, args) -> {
                            if ("onAddressChange".equals(method.getName())
                                    && args != null && args.length == 2) {
                                McefBrowserHandle handle = handles.get(args[0]);
                                if (handle != null && args[1] instanceof String u) {
                                    runOnClientThread(() -> handle.notifyAddress(u));
                                }
                            }
                            return defaultValue(method.getReturnType());
                        });
                regDisplay.invoke(api, proxy);
            }
            Method regQuery = findMethod(api.getClass(), "registerJSQueryHandler",
                    (Class<?>[]) null);
            if (regQuery != null) {
                Class<?> iface = regQuery.getParameterTypes()[0];
                Object proxy = Proxy.newProxyInstance(iface.getClassLoader(),
                        new Class<?>[]{iface}, (InvocationHandler) (p, method, args) -> {
                            if ("handleQuery".equals(method.getName())
                                    && args != null && args.length == 5) {
                                return onQuery(args[0], args[2], args[4]);
                            }
                            return defaultValue(method.getReturnType());
                        });
                regQuery.invoke(api, proxy);
            }
            handlersRegistered = true;
            LOGGER.info("[UT] MCEF display/query handlers registered");
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[UT] MCEF handler registration failed; "
                    + "web screens will use the vanilla fallback", t);
            return false;
        }
    }

    /** One mcefQuery from a page: route it to the owning screen. */
    private boolean onQuery(Object browser, Object request, Object callback) {
        McefBrowserHandle handle = handles.get(browser);
        if (handle == null || !(request instanceof String text)) return false;
        try {
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            WebActionHandler handler = handle.actionHandler();
            if (handler != null) {
                runOnClientThread(() -> handler.onAction(json));
            }
            if (callback != null) {
                try {
                    callback.getClass().getMethod("success", String.class)
                            .invoke(callback, "");
                } catch (Throwable ignored) {
                }
            }
            return true;
        } catch (RuntimeException e) {
            LOGGER.warn("[UT] Ignoring malformed web action (MCEF): {}", text, e);
            return false;
        }
    }

    private void unregister(Object browser) {
        handles.remove(browser);
    }

    /** Find a public method by name (and exact params when given). */
    private static Method findMethod(Class<?> type, String name, Class<?>... params) {
        for (Method m : type.getMethods()) {
            if (!m.getName().equals(name)) continue;
            if (params == null) return m;
            if (java.util.Arrays.equals(m.getParameterTypes(), params)) return m;
        }
        return null;
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class || type == long.class || type == short.class
                || type == byte.class || type == char.class) return 0;
        if (type == float.class || type == double.class) return 0.0;
        return null;
    }

    /** Run on the Minecraft client thread when a game is running. */
    static void runOnClientThread(Runnable task) {
        Minecraft mc = null;
        try {
            mc = Minecraft.getInstance();
        } catch (Throwable ignored) {
        }
        if (mc != null) {
            mc.execute(task);
        } else {
            task.run();
        }
    }

    // -- handle ------------------------------------------------------

    private final class McefBrowserHandle implements WebBrowserHandle {
        private final Object browser; // duck-typed IBrowser
        private final WebActionHandler actionHandler;
        private volatile Consumer<String> addressListener;
        private volatile boolean closed;
        private int drawCount;

        McefBrowserHandle(Object browser, WebActionHandler actionHandler) {
            this.browser = browser;
            this.actionHandler = actionHandler;
        }

        WebActionHandler actionHandler() {
            return actionHandler;
        }

        void notifyAddress(String url) {
            Consumer<String> listener = addressListener;
            if (listener != null) {
                listener.accept(url);
            }
        }

        /** Reflective no-throw call; returns null on any failure. */
        private Object call(String name, Class<?>[] types, Object... args) {
            if (browser == null || closed) return null;
            try {
                Method m = findMethod(browser.getClass(), name, types);
                if (m == null) return null;
                return m.invoke(browser, args);
            } catch (Throwable t) {
                LOGGER.debug("[UT] MCEF call {} failed: {}", name, t.toString());
                return null;
            }
        }

        @Override
        public void loadUrl(String url) {
            call("loadURL", new Class<?>[]{String.class}, url);
        }

        @Override
        public void goBack() {
            call("goBack", new Class<?>[0]);
        }

        @Override
        public void goForward() {
            call("goForward", new Class<?>[0]);
        }

        @Override
        public void reload() {
            // The classic IBrowser has no reload(): re-load the URL.
            String url = getUrl();
            if (!url.isEmpty()) loadUrl(url);
        }

        @Override
        public boolean canGoBack() {
            return !closed; // not exposed by IBrowser; optimistic
        }

        @Override
        public boolean canGoForward() {
            return !closed; // not exposed by IBrowser; optimistic
        }

        @Override
        public String getUrl() {
            Object url = call("getURL", new Class<?>[0]);
            return url instanceof String s ? s : "";
        }

        @Override
        public void pushData(String json) {
            // Alias first: the pages speak cefQuery, MCEF mcefQuery.
            call("runJS", new Class<?>[]{String.class, String.class},
                    CEFQUERY_ALIAS_JS + "window.UT&&window.UT.onData(" + json + ")", "");
        }

        @Override
        public void resize(int deviceWidth, int deviceHeight) {
            call("resize", new Class<?>[]{int.class, int.class},
                    Math.max(1, deviceWidth), Math.max(1, deviceHeight));
        }

        @Override
        public boolean draw(GuiGraphicsExtractor context, int x, int y, int width, int height) {
            if (closed) return false;
            // Keep the cefQuery alias alive across page navigations
            // (each fresh page loses it); throttled and idempotent.
            if ((drawCount++ & 31) == 0) {
                call("runJS", new Class<?>[]{String.class, String.class},
                        CEFQUERY_ALIAS_JS, "");
            }
            Object tex = call("getTextureID", new Class<?>[0]);
            boolean ready = tex instanceof Number n && n.intValue() != 0;
            call("draw", new Class<?>[]{double.class, double.class, double.class, double.class},
                    (double) x, (double) y, (double) (x + width), (double) (y + height));
            return ready;
        }

        @Override
        public void mousePress(int deviceX, int deviceY, int button) {
            call("injectMouseButton", new Class<?>[]{int.class, int.class, int.class,
                    int.class, boolean.class, int.class},
                    deviceX, deviceY, 0, awtButton(button), true, 1);
        }

        @Override
        public void mouseRelease(int deviceX, int deviceY, int button) {
            call("injectMouseButton", new Class<?>[]{int.class, int.class, int.class,
                    int.class, boolean.class, int.class},
                    deviceX, deviceY, 0, awtButton(button), false, 1);
        }

        @Override
        public void mouseMove(int deviceX, int deviceY) {
            call("injectMouseMove", new Class<?>[]{int.class, int.class, int.class,
                    boolean.class}, deviceX, deviceY, 0, false);
        }

        @Override
        public void mouseWheel(int deviceX, int deviceY, double amount) {
            int rot = (int) Math.signum(amount);
            call("injectMouseWheel", new Class<?>[]{int.class, int.class, int.class,
                    int.class, int.class},
                    deviceX, deviceY, 0, (int) (amount * 100), rot);
        }

        @Override
        public void keyPress(int key, int scancode, int modifiers) {
            call("injectKeyPressedByKeyCode", new Class<?>[]{int.class, char.class,
                    int.class}, key, (char) 0, modifiers);
        }

        @Override
        public void keyRelease(int key, int scancode, int modifiers) {
            call("injectKeyReleasedByKeyCode", new Class<?>[]{int.class, char.class,
                    int.class}, key, (char) 0, modifiers);
        }

        @Override
        public void keyTyped(char codepoint) {
            call("injectKeyTyped", new Class<?>[]{char.class, int.class}, codepoint, 0);
        }

        @Override
        public void setFocus() {
            // Not part of the classic IBrowser; some forks add it.
            call("setFocus", new Class<?>[]{boolean.class}, true);
        }

        @Override
        public void setAddressListener(Consumer<String> listener) {
            this.addressListener = listener;
        }

        @Override
        public void close() {
            if (closed) return;
            unregister(browser);
            // Not via call(): that helper refuses to run once closed.
            try {
                Method m = findMethod(browser.getClass(), "close", new Class<?>[0]);
                if (m != null) m.invoke(browser);
            } catch (Throwable ignored) {
            }
            closed = true;
        }

        /** GLFW button (0 left, 1 right, 2 middle) -> AWT MouseEvent button. */
        private static int awtButton(int glfwButton) {
            return switch (glfwButton) {
                case 1 -> 3; // BUTTON3 (right)
                case 2 -> 2; // BUTTON2 (middle)
                default -> 1; // BUTTON1 (left)
            };
        }
    }
}
