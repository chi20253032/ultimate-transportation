package dev.ut.client.webui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter;
import net.minecraft.client.MinecraftClient;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.callback.CefQueryCallback;
import org.cef.callback.CefSchemeHandlerFactory;
import org.cef.callback.CefSchemeRegistrar;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.cef.handler.CefResourceHandler;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The built-in JCEF engine (improvement session 4, team W) — the
 * ONLY class (with {@link UtBrowserHandle}) that imports JCEF or
 * jcefmaven types. It is loaded by name from {@link UtWebBackend}
 * when the bootstrap runs, so nothing else in the mod can fail to
 * load because of it.
 *
 * Engine binaries come from Maven Central through the maintained
 * jcefmaven distribution (me.friwi:jcefmaven 152.0.6, Chromium
 * 152.0.7977.83): the small Java API jars ship as nested jars in
 * this mod (fabric.mod.json "jars"), while the platform natives
 * (~150 MB) are downloaded and extracted by CefAppBuilder on first
 * use into {@code <gameDir>/ultimate-transportation/jcef/} and
 * reused on later runs (its install.lock/build_meta.json check).
 * If the download or the initialisation fails, {@code start}
 * propagates the failure and the backend degrades to the vanilla
 * screens — no crash, no hang.
 *
 * Bridge design (unchanged from the Rinku era, docs/MANUAL.md):
 *  - Pages are the mod's own HTML/CSS/JS, served from
 *    assets/ultimate_transportation/html/ through a custom "mod://"
 *    scheme (registered below), so the mod controls the pages'
 *    look, layout and structure completely — CEF only rasterizes.
 *  - Java -> page: {@code browser.executeJavaScript} calls
 *    {@code window.UT.onData(<json>)} (see html/ut.js).
 *  - Page -> Java: the page calls {@code window.cefQuery} (JCEF
 *    message router, registered once here); queries are parsed and
 *    re-dispatched to the owning screen's {@link WebActionHandler}
 *    on the client thread.
 */
public final class UtCefEngine implements UtWebBackend.Engine {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI-JCEF");

    private final Map<Integer, WebActionHandler> handlers = new ConcurrentHashMap<>();
    private final Map<Integer, UtBrowserHandle> browsers = new ConcurrentHashMap<>();

    private volatile boolean ready;
    private CefApp cefApp;
    private CefClient client;

    @Override
    public synchronized void start(File installDir, UtWebBackend.EngineEvents events)
            throws Exception {
        if (ready) {
            events.onReady();
            return;
        }
        CefAppBuilder builder = new CefAppBuilder();
        builder.setInstallDir(installDir);
        builder.setProgressHandler((phase, percent) ->
                events.onProgress(phase.name(), percent < 0 ? -1 : Math.round(percent)));
        builder.setAppHandler(new UtAppHandler());
        // OSR embedding staples: the Chromium sandbox helper cannot
        // run inside most game launchers, OSR uses software
        // rasterisation anyway, and /dev/shm is tiny in containers.
        builder.addJcefArgs("--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage");
        CefSettings settings = builder.getCefSettings();
        settings.windowless_rendering_enabled = true;
        settings.cache_path = new File(installDir, "cache").getAbsolutePath();
        settings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_WARNING;

        cefApp = builder.build();
        // This JCEF fork finishes initialising asynchronously on the
        // AWT EDT: wait until the outcome is known so a dead engine
        // (e.g. the CEF browser process cannot start on this machine)
        // is reported as a bootstrap failure — with the chat message
        // and the retry that follows — instead of looking "ready".
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            CefApp.CefAppState s = CefApp.getState();
            if (s == CefApp.CefAppState.INITIALIZED) break;
            if (s == CefApp.CefAppState.INITIALIZATION_FAILED
                    || s == CefApp.CefAppState.TERMINATED) {
                throw new IllegalStateException("CEF initialisation failed (state=" + s + ")");
            }
            Thread.sleep(100);
        }
        if (CefApp.getState() != CefApp.CefAppState.INITIALIZED) {
            throw new IllegalStateException(
                    "CEF initialisation did not complete (state=" + CefApp.getState() + ")");
        }
        cefApp.registerSchemeHandlerFactory(
                "mod", "ultimate_transportation", new ModSchemeHandlerFactory());
        client = cefApp.createClient();
        ensureMessageRouter();
        ensureDisplayHandler();
        // Start the self-perpetuating message-loop pump (it reschedules
        // itself on the AWT EDT at up to 30 fps from here on).
        cefApp.doMessageLoopWork(0);
        ready = true;
        LOGGER.info("[UT] Built-in JCEF engine initialised (install dir: {})", installDir);
        events.onReady();
    }

    @Override
    public boolean ready() {
        return ready && cefApp != null && CefApp.getState() == CefApp.CefAppState.INITIALIZED;
    }

    @Override
    public WebBrowserHandle createBrowser(String url, WebActionHandler handler) {
        if (!ready()) return null;
        CefBrowser browser = null;
        try {
            browser = client.createBrowser(url, true, true);
            if (browser == null) return null;
            UtBrowserHandle handle = new UtBrowserHandle(this, browser);
            browsers.put(browser.getIdentifier(), handle);
            handlers.put(browser.getIdentifier(), handler);
            handle.attach();
            browser.createImmediately();
            return handle;
        } catch (Throwable t) {
            LOGGER.warn("[UT] JCEF browser creation failed; falling back", t);
            if (browser != null) {
                browsers.remove(browser.getIdentifier());
                handlers.remove(browser.getIdentifier());
                try {
                    browser.close(true);
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    /** Remove a closed browser from the routing tables. */
    void unregister(CefBrowser browser) {
        browsers.remove(browser.getIdentifier());
        handlers.remove(browser.getIdentifier());
    }

    /** The handle owning a browser, for paint routing. */
    UtBrowserHandle handleFor(CefBrowser browser) {
        return browsers.get(browser.getIdentifier());
    }

    /**
     * Register the shared cefQuery router once. Queries carry the
     * JSON action documents the pages build in html/ut.js; the router
     * hands them to the handler of the browser they came from.
     */
    private void ensureMessageRouter() {
        CefMessageRouter router = CefMessageRouter.create(
                new CefMessageRouter.CefMessageRouterConfig("cefQuery", "cefQueryCancel"));
        router.addHandler(new CefMessageRouterHandlerAdapter() {
            @Override
            public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId,
                                   String request, boolean persistent,
                                   CefQueryCallback callback) {
                WebActionHandler handler = handlers.get(browser.getIdentifier());
                if (handler != null && request != null) {
                    try {
                        JsonObject json = JsonParser.parseString(request).getAsJsonObject();
                        // onQuery runs on a CEF thread; game code must
                        // run on the client thread.
                        runOnClientThread(() -> handler.onAction(json));
                    } catch (RuntimeException e) {
                        LOGGER.warn("[UT] Ignoring malformed web action: {}", request, e);
                    }
                }
                callback.success("");
                return true;
            }
        }, true);
        client.addMessageRouter(router);
        LOGGER.info("[UT] cefQuery bridge registered for Web UI pages");
    }

    /**
     * One shared display handler for all browsers: address changes
     * are routed to the owning handle's address listener (the raw
     * CefClient supports only one display handler, so per-browser
     * handlers would clobber each other).
     */
    private void ensureDisplayHandler() {
        client.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override
            public void onAddressChange(CefBrowser browser, CefFrame frame, String url) {
                if (frame == null || !frame.isMain() || url == null) return;
                UtBrowserHandle handle = browsers.get(browser.getIdentifier());
                if (handle != null) {
                    runOnClientThread(() -> handle.notifyAddress(url));
                }
            }
        });
    }

    /** Run on the Minecraft client thread when a game is running. */
    static void runOnClientThread(Runnable task) {
        MinecraftClient mc = null;
        try {
            mc = MinecraftClient.getInstance();
        } catch (Throwable ignored) {
        }
        if (mc != null) {
            mc.execute(task);
        } else {
            task.run();
        }
    }

    /** Registers the "mod" scheme as a standard, secure scheme. */
    private static final class UtAppHandler extends MavenCefAppHandlerAdapter {
        @Override
        public void onRegisterCustomSchemes(CefSchemeRegistrar registrar) {
            // standard=true: proper URL parsing and relative asset
            // resolution (ut.js / ut.css load relative to the page);
            // secure=true: treated as a trustworthy local origin.
            registrar.addCustomScheme("mod", true, false, false, true, false, false, false);
        }
    }

    /**
     * Serves the mod's own pages: mod://ultimate_transportation/&lt;file&gt;
     * maps to the classpath resource
     * /assets/ultimate_transportation/html/&lt;file&gt;.
     */
    private static final class ModSchemeHandlerFactory implements CefSchemeHandlerFactory {
        @Override
        public CefResourceHandler create(CefBrowser browser, CefFrame frame,
                                         String schemeName, CefRequest request) {
            String url = request.getURL();
            String path = url;
            int schemeEnd = path.indexOf("://");
            if (schemeEnd >= 0) path = path.substring(schemeEnd + 3);
            int slash = path.indexOf('/');
            path = slash >= 0 ? path.substring(slash + 1) : "";
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            int frag = path.indexOf('#');
            if (frag >= 0) path = path.substring(0, frag);
            path = percentDecode(path);
            // Never escape the html asset folder.
            if (path.isEmpty() || path.contains("..") || path.contains("\\")) {
                return BytesResourceHandler.notFound();
            }
            byte[] data = null;
            try (InputStream in = UtCefEngine.class.getResourceAsStream(
                    "/assets/ultimate_transportation/html/" + path)) {
                if (in != null) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    in.transferTo(out);
                    data = out.toByteArray();
                }
            } catch (Exception e) {
                LOGGER.warn("[UT] Failed to read web page asset {}", path, e);
            }
            if (data == null) {
                LOGGER.warn("[UT] Web page asset not found: {}", path);
                return BytesResourceHandler.notFound();
            }
            return new BytesResourceHandler(data, mimeOf(path), 200);
        }

        private static String percentDecode(String s) {
            if (!s.contains("%")) return s;
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '%' && i + 2 < s.length()) {
                    int hi = Character.digit(s.charAt(i + 1), 16);
                    int lo = Character.digit(s.charAt(i + 2), 16);
                    if (hi >= 0 && lo >= 0) {
                        sb.append((char) (hi * 16 + lo));
                        i += 2;
                        continue;
                    }
                }
                sb.append(c);
            }
            return sb.toString();
        }

        private static String mimeOf(String path) {
            if (path.endsWith(".html")) return "text/html; charset=utf-8";
            if (path.endsWith(".js")) return "text/javascript; charset=utf-8";
            if (path.endsWith(".css")) return "text/css; charset=utf-8";
            if (path.endsWith(".png")) return "image/png";
            if (path.endsWith(".jpg") || path.endsWith(".jpeg")) return "image/jpeg";
            if (path.endsWith(".svg")) return "image/svg+xml";
            if (path.endsWith(".json")) return "application/json; charset=utf-8";
            if (path.endsWith(".txt")) return "text/plain; charset=utf-8";
            return "application/octet-stream";
        }
    }

    /** Serves one in-memory byte array to CEF. */
    private static final class BytesResourceHandler extends CefResourceHandlerAdapter {
        private final byte[] data;
        private final String mime;
        private final int status;
        private int offset;

        BytesResourceHandler(byte[] data, String mime, int status) {
            this.data = data;
            this.mime = mime;
            this.status = status;
        }

        static BytesResourceHandler notFound() {
            return new BytesResourceHandler(
                    "404 Not Found".getBytes(StandardCharsets.UTF_8),
                    "text/plain; charset=utf-8", 404);
        }

        @Override
        public boolean processRequest(CefRequest request,
                                      org.cef.callback.CefCallback callback) {
            callback.Continue();
            return true;
        }

        @Override
        public void getResponseHeaders(CefResponse response, IntRef responseLength,
                                       StringRef redirectUrl) {
            response.setStatus(status);
            response.setMimeType(mime);
            responseLength.set(data.length);
        }

        @Override
        public boolean readResponse(byte[] dataOut, int bytesToRead,
                                    IntRef bytesRead, org.cef.callback.CefCallback callback) {
            if (offset >= data.length) {
                bytesRead.set(0);
                return false;
            }
            int n = Math.min(bytesToRead, data.length - offset);
            System.arraycopy(data, offset, dataOut, 0, n);
            offset += n;
            bytesRead.set(n);
            return true;
        }
    }
}
