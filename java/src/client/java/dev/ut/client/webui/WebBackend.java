package dev.ut.client.webui;

/**
 * Factory for embedded browser views (improvement session 3, team N).
 * Kept separate from {@link WebUi} so each implementation can live
 * in its own classes that are only loaded when that backend is
 * actually selected.
 *
 * session5-webui: implementations are now {@link RinkuWebBackend}
 * (the default when Rinku is installed), {@link McefWebBackend}
 * (when the original MCEF is installed) and {@link UtWebBackend}
 * (the mod's own JCEF engine — only after the player explicitly
 * runs /utweb builtin with neither external backend present).
 * {@link WebUi} owns the resolution order.
 */
public interface WebBackend {
    /**
     * Whether the backend can create browsers RIGHT NOW. For the
     * built-in engine this means its Chromium runtime finished
     * downloading (first run) and initialising; a failed or
     * still-running bootstrap reports false and the caller uses the
     * vanilla fallback screens.
     */
    boolean isAvailable();

    /**
     * Create a browser showing {@code url} and route its page actions
     * to {@code handler}.
     *
     * @return the handle, or null when creation failed (the caller
     *         falls back to the vanilla screen)
     */
    WebBrowserHandle createBrowser(String url, WebActionHandler handler);
}
