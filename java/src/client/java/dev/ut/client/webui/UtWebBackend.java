package dev.ut.client.webui;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;

/**
 * The mod's own Web UI backend (improvement session 4, team W):
 * replaces the former Rinku dependency with a raw-JCEF engine that
 * ships inside this mod (see {@link UtCefEngine}), so the Web UI
 * works out of the box — no separate mod to install.
 *
 * Isolation discipline (the same one the Rinku backend used): this
 * class imports NO JCEF or jcefmaven types. The engine class is
 * loaded by name only when the bootstrap actually runs, so a missing
 * or broken engine can never break class loading anywhere else; and
 * every engine failure degrades to "not available", in which case
 * all screens open their vanilla implementations, exactly as they
 * did when Rinku was absent.
 *
 * Lifecycle (session5-webui): NOTHING starts automatically. The
 * bootstrap thread — which downloads the Chromium binaries on first
 * use (~150 MB, into
 * {@code <gameDir>/ultimate-transportation/jcef/}), extracts them and
 * initialises CEF. While that runs, screens use the vanilla fallback;
 * once the engine is READY the web screens open. A failed bootstrap
 * is retried at most once a minute (e.g. the player was offline).
 * Progress and the final outcome are surfaced as chat messages —
 * never a silent hang.
 */
public final class UtWebBackend implements WebBackend {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-WebUI");

    /** The JCEF-touching engine, loaded lazily by name. */
    public interface Engine {
        /** Download (first use) + initialise. Blocking; call off-thread. */
        void start(File installDir, EngineEvents events) throws Exception;

        WebBrowserHandle createBrowser(String url, WebActionHandler handler);

        boolean ready();
    }

    /** Bootstrap progress/outcome callbacks (engine thread). */
    public interface EngineEvents {
        /** phase is a jcefmaven EnumProgress name; percent may be -1. */
        void onProgress(String phase, int percent);

        void onReady();

        void onFailed(String reason);
    }

    private enum State { NOT_STARTED, STARTING, READY, FAILED }

    private static final long RETRY_COOLDOWN_MS = 60_000;

    private volatile State state = State.NOT_STARTED;
    private volatile Engine engine;
    private volatile long lastAttemptMs;
    private volatile boolean downloadAnnounced;

    // session5-webui: availability checks and browser creation no
    // longer start the bootstrap as a side effect. The engine starts
    // ONLY through activate(), which WebUi calls from the explicit
    // /utweb builtin command (and only when Rinku/MCEF are absent).
    @Override
    public boolean isAvailable() {
        if (state != State.READY) return false;
        Engine e = engine;
        try {
            return e != null && e.ready();
        } catch (Throwable t) {
            LOGGER.warn("[UT] Web UI engine readiness check failed", t);
            return false;
        }
    }

    @Override
    public WebBrowserHandle createBrowser(String url, WebActionHandler handler) {
        // session5-webui: no implicit bootstrap here either (see above).
        if (state != State.READY) return null;
        Engine e = engine;
        if (e == null) return null;
        try {
            return e.createBrowser(url, handler);
        } catch (Throwable t) {
            LOGGER.warn("[UT] Web UI browser creation failed; falling back", t);
            return null;
        }
    }

    /**
     * session5-webui: the ONLY entry point that may start the
     * engine. Called by {@link WebUi#activateBuiltin()} when the
     * player runs /utweb builtin.
     */
    public void activate() {
        ensureBootstrap();
    }

    /** Short state label for /utweb status. */
    public String stateDescription() {
        return switch (state) {
            case NOT_STARTED -> "未起動（/utweb builtin で起動）";
            case STARTING -> "準備中（ダウンロード/初期化）";
            case READY -> "利用可能";
            case FAILED -> "準備に失敗（従来の画面で開きます）";
        };
    }

    /** Kick off the background bootstrap if it is not running yet. */
    public void ensureBootstrap() {
        State s = state;
        if (s == State.STARTING || s == State.READY) return;
        if (s == State.FAILED
                && System.currentTimeMillis() - lastAttemptMs < RETRY_COOLDOWN_MS) {
            return;
        }
        synchronized (this) {
            s = state;
            if (s == State.STARTING || s == State.READY) return;
            if (s == State.FAILED
                    && System.currentTimeMillis() - lastAttemptMs < RETRY_COOLDOWN_MS) {
                return;
            }
            state = State.STARTING;
            lastAttemptMs = System.currentTimeMillis();
        }
        Thread t = new Thread(this::bootstrap, "UT-WebUI-Bootstrap");
        t.setDaemon(true);
        t.start();
    }

    private void bootstrap() {
        Engine loaded;
        try {
            Class<?> cls = Class.forName("dev.ut.client.webui.UtCefEngine");
            loaded = (Engine) cls.getDeclaredConstructor().newInstance();
        } catch (Throwable t) {
            LOGGER.warn("[UT] Web UI engine class failed to load; Web UI disabled", t);
            state = State.FAILED;
            return;
        }
        try {
            File installDir = FabricLoader.getInstance().getGameDir()
                    .resolve("ultimate-transportation").resolve("jcef").toFile();
            loaded.start(installDir, new EngineEvents() {
                @Override
                public void onProgress(String phase, int percent) {
                    LOGGER.info("[UT] Web UI engine: {} {}", phase,
                            percent >= 0 ? percent + "%" : "");
                    if ("DOWNLOADING".equals(phase) && !downloadAnnounced) {
                        downloadAnnounced = true;
                        tellPlayer("Web UI 用ブラウザエンジンをダウンロードしています…"
                                + "（初回のみ・約150MB、終わるまで従来の画面で開きます）");
                    }
                }

                @Override
                public void onReady() {
                    engine = loaded;
                    state = State.READY;
                    LOGGER.info("[UT] Web UI engine ready");
                    tellPlayer("Web UI の準備ができました");
                }

                @Override
                public void onFailed(String reason) {
                    LOGGER.warn("[UT] Web UI engine failed: {}", reason);
                    state = State.FAILED;
                    tellPlayer("ブラウザエンジンの準備に失敗したため、従来の画面で開きます");
                }
            });
        } catch (Throwable t) {
            LOGGER.warn("[UT] Web UI engine bootstrap failed; Web UI disabled", t);
            if (state != State.FAILED) {
                state = State.FAILED;
                tellPlayer("ブラウザエンジンの準備に失敗したため、従来の画面で開きます");
            }
        }
    }

    /** Chat message to the local player, when one exists. */
    private static void tellPlayer(String message) {
        try {
            Minecraft client = Minecraft.getInstance();
            if (client == null) return;
            client.execute(() -> {
                if (client.player != null) {
                    client.player.displayClientMessage(Component.literal(message), false);
                }
            });
        } catch (Throwable ignored) {
            // No game running (or already stopping): the log has it.
        }
    }
}
