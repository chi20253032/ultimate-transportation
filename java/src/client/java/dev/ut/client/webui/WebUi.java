package dev.ut.client.webui;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// session5-webui: backend resolution was redesigned on the user's
// order. The order is now:
//   1. Rinku (the DEFAULT again) — when the "rinku" mod is loaded,
//      {@link RinkuWebBackend} is used; Rinku initialises itself.
//   2. MCEF — when the original MCEF mod is present instead,
//      {@link McefWebBackend} (pure reflection, no hard dependency).
//   3. The mod's own JCEF engine ({@link UtWebBackend}) — ONLY after
//      the player explicitly runs /utweb builtin while neither
//      external backend is installed. Nothing downloads or starts
//      automatically any more: no prewarm, no bootstrap on screen
//      open (that was the session-4 behaviour the user reversed).
//   4. Otherwise no backend: every screen opens its vanilla
//      implementation, exactly as it always did when Rinku was
//      absent in session 3.
// /utweb vanilla forces step 4 until /utweb auto clears it.
// The resolved backend OBJECT is cached (availability is not: it is
// re-checked on every screen open, because Rinku may still be
// initialising on the first attempt and become usable later).
public final class WebUi {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI");

    private static volatile WebBackend backend;
    private static volatile String backendKind; // "rinku" | "mcef" | "builtin"
    private static volatile boolean forceVanilla;
    private static volatile boolean builtinActivated;

    private WebUi() {
    }

    /** The resolved browser backend, or null for the vanilla fallback. */
    public static synchronized WebBackend backend() {
        if (forceVanilla) return null;
        if (backend != null) return backend;
        // 1. Rinku (default).
        if (FabricLoader.getInstance().isModLoaded("rinku")) {
            WebBackend loaded = tryLoad("dev.ut.client.webui.RinkuWebBackend");
            if (loaded != null) {
                backend = loaded;
                backendKind = "rinku";
                LOGGER.info("[UT] Web UI backend: Rinku (default)");
                return backend;
            }
            LOGGER.warn("[UT] Rinku is loaded but its backend failed to initialise; "
                    + "continuing down the resolution order");
        }
        // 2. MCEF (reflection-only class, safe to touch directly).
        if (McefWebBackend.isPresent()) {
            backend = new McefWebBackend();
            backendKind = "mcef";
            LOGGER.info("[UT] Web UI backend: MCEF");
            return backend;
        }
        // 3. Built-in engine, only after /utweb builtin.
        if (builtinActivated) {
            backend = new UtWebBackend();
            backendKind = "builtin";
            LOGGER.info("[UT] Web UI backend: built-in JCEF (user-activated)");
            return backend;
        }
        return null;
    }

    /** Whether web screens can be opened right now. */
    public static boolean isAvailable() {
        WebBackend b = backend();
        if (b == null) return false;
        try {
            return b.isAvailable();
        } catch (Throwable t) {
            LOGGER.warn("[UT] Web UI availability check failed", t);
            return false;
        }
    }

    private static WebBackend tryLoad(String className) {
        try {
            return (WebBackend) Class.forName(className)
                    .getDeclaredConstructor().newInstance();
        } catch (Throwable t) {
            LOGGER.warn("[UT] Web UI backend {} failed to load", className, t);
            return null;
        }
    }

    // -- /utweb command support (session5-webui) ---------------------

    /** Human-readable one-line status for /utweb (Japanese, chat). */
    public static synchronized String statusText() {
        boolean rinku = FabricLoader.getInstance().isModLoaded("rinku");
        boolean mcef = McefWebBackend.isPresent();
        StringBuilder sb = new StringBuilder("Web UI バックエンド: ");
        if (forceVanilla) {
            sb.append("従来画面に固定中（/utweb vanilla）。/utweb auto で自動選択に戻ります。");
            return sb.toString();
        }
        WebBackend b = backend();
        if (b == null) {
            sb.append("なし（従来の画面で開きます）。");
            if (!rinku && !mcef) {
                sb.append("内蔵エンジンを使うには /utweb builtin を実行してください。");
            }
            return sb.toString();
        }
        switch (backendKind) {
            case "rinku" -> sb.append("Rinku（デフォルト）");
            case "mcef" -> sb.append("MCEF");
            case "builtin" -> sb.append("内蔵エンジン（/utweb builtin で有効化済み）");
            default -> sb.append(backendKind);
        }
        if (b instanceof UtWebBackend u) {
            sb.append(" / ").append(u.stateDescription());
        } else {
            sb.append(b.isAvailable() ? " / 利用可能" : " / 準備中または初期化待ち");
        }
        if (rinku && !"rinku".equals(backendKind)) {
            sb.append("（Rinku は検出されましたが初期化に失敗しました）");
        }
        return sb.toString();
    }

    /** Whether the built-in engine was explicitly activated this session. */
    public static boolean isBuiltinActivated() {
        return builtinActivated;
    }

    /**
     * The /utweb builtin action: start the built-in JCEF engine —
     * but only when no external backend is installed, since those
     * take priority. Returns the chat feedback line.
     */
    public static synchronized String activateBuiltin() {
        if (FabricLoader.getInstance().isModLoaded("rinku")) {
            return "Rinku がインストールされているため、そちらが優先されます"
                    + "（内蔵エンジンは起動しません）。";
        }
        if (McefWebBackend.isPresent()) {
            return "MCEF がインストールされているため、そちらが優先されます"
                    + "（内蔵エンジンは起動しません）。";
        }
        forceVanilla = false;
        builtinActivated = true;
        WebBackend b = backend();
        if (b instanceof UtWebBackend u) {
            u.activate();
            return "内蔵ブラウザエンジンの準備を開始しました"
                    + "（初回のみ約150MBのダウンロードがあります。"
                    + "終わるまでは従来の画面で開きます）。";
        }
        return "内蔵ブラウザエンジンを有効化しました。";
    }

    /** /utweb vanilla: force the vanilla screens until cleared. */
    public static void setForceVanilla(boolean force) {
        forceVanilla = force;
    }

    public static boolean isForceVanilla() {
        return forceVanilla;
    }
}
