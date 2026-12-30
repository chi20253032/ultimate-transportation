package dev.ut.client.webui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.keksuccino.rinku.Rinku;
import de.keksuccino.rinku.RinkuBrowser;
import net.minecraft.client.MinecraftClient;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// session5-webui: Rinku is the DEFAULT Web UI backend again (the user
// reversed the session-4 replacement). This class is the ONLY one
// (with {@link RinkuBrowserHandle}) that imports Rinku or JCEF types,
// and {@link WebUi} loads it by name only when Fabric reports the
// "rinku" mod as loaded, so a missing Rinku can never break class
// loading anywhere else.
//
// Rinku serves the mod's own pages itself through its standard
// "mod://" scheme (mod://ultimate_transportation/<page>.html reads
// assets/ultimate_transportation/html/), so this backend only has to
// create browsers and wire the two bridge directions:
//  - page -> Java: ONE shared cefQuery message router added to
//    Rinku's CefClient; queries are routed by browser identifier to
//    the owning screen's WebActionHandler on the client thread.
//  - Java -> page: executeJavaScript("window.UT.onData(...)") in the
//    handle (same contract as every other backend).
//  - address changes: ONE shared display handler registered on
//    Rinku's client wrapper, routed the same way.
// Any failure (Rinku not initialised yet, bridge registration or
// browser creation throwing) degrades to "not available" and the
// screens open their vanilla implementations — never a hang.
public final class RinkuWebBackend implements WebBackend {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI-Rinku");

    private static final Map<Integer, WebActionHandler> HANDLERS = new ConcurrentHashMap<>();
    private static final Map<Integer, RinkuBrowserHandle> HANDLES = new ConcurrentHashMap<>();

    private static volatile boolean bridgeRegistered;

    @Override
    public boolean isAvailable() {
        try {
            return Rinku.isInitialized();
        } catch (Throwable t) {
            LOGGER.warn("[UT] Rinku availability check failed", t);
            return false;
        }
    }

    @Override
    public WebBrowserHandle createBrowser(String url, WebActionHandler handler) {
        if (!isAvailable()) return null;
        if (!ensureBridge()) return null;
        RinkuBrowser browser = null;
        try {
            browser = Rinku.createBrowser(url, true);
            if (browser == null) return null;
            RinkuBrowserHandle handle = new RinkuBrowserHandle(browser);
            HANDLES.put(browser.getIdentifier(), handle);
            HANDLERS.put(browser.getIdentifier(), handler);
            browser.createImmediately();
            return handle;
        } catch (Throwable t) {
            LOGGER.warn("[UT] Rinku browser creation failed; falling back", t);
            if (browser != null) {
                HANDLES.remove(browser.getIdentifier());
                HANDLERS.remove(browser.getIdentifier());
                try {
                    browser.close(true);
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    /** Remove a closed browser from the routing tables. */
    static void unregister(RinkuBrowser browser) {
        HANDLES.remove(browser.getIdentifier());
        HANDLERS.remove(browser.getIdentifier());
    }

    /**
     * Register the shared cefQuery router and display handler on
     * Rinku's client, once. Returns false when registration failed
     * (the caller then falls back to the vanilla screens); a later
     * createBrowser call retries, since Rinku's client may simply
     * not have been ready yet.
     */
    private static synchronized boolean ensureBridge() {
        if (bridgeRegistered) return true;
        try {
            CefClient client = Rinku.getClient().getHandle();
            CefMessageRouter router = CefMessageRouter.create(
                    new CefMessageRouter.CefMessageRouterConfig("cefQuery", "cefQueryCancel"));
            router.addHandler(new CefMessageRouterHandlerAdapter() {
                @Override
                public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId,
                                       String request, boolean persistent,
                                       CefQueryCallback callback) {
                    WebActionHandler handler = HANDLERS.get(browser.getIdentifier());
                    if (handler != null && request != null) {
                        try {
                            JsonObject json = JsonParser.parseString(request).getAsJsonObject();
                            // onQuery runs on a CEF thread; game code
                            // must run on the client thread.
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
            Rinku.getClient().addDisplayHandler(new CefDisplayHandlerAdapter() {
                @Override
                public void onAddressChange(CefBrowser browser, CefFrame frame, String url) {
                    if (frame == null || !frame.isMain() || url == null) return;
                    RinkuBrowserHandle handle = HANDLES.get(browser.getIdentifier());
                    if (handle != null) {
                        runOnClientThread(() -> handle.notifyAddress(url));
                    }
                }
            });
            bridgeRegistered = true;
            LOGGER.info("[UT] cefQuery bridge registered on the Rinku client");
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[UT] Failed to register the cefQuery bridge on Rinku; "
                    + "web screens will use the vanilla fallback", t);
            return false;
        }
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
}
