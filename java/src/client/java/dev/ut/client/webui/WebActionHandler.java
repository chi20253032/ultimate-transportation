package dev.ut.client.webui;

import com.google.gson.JsonObject;

/**
 * Receives one action message from a web page (improvement session 3,
 * team N). Pages send JSON like
 * {@code {"type":"action","action":"call_taxi","target":"","text":"","index":-1}}
 * through the JCEF message router; the backend ({@link UtCefEngine})
 * parses it and calls this handler ON THE CLIENT THREAD. Implementations translate the
 * action into the mod's normal client->server payloads — the server
 * re-validates everything, exactly as with the vanilla screens.
 */
@FunctionalInterface
public interface WebActionHandler {
    void onAction(JsonObject message);

    /** The string field of a message, or "" when absent. */
    static String str(JsonObject msg, String key) {
        return msg.has(key) && msg.get(key).isJsonPrimitive()
                ? msg.get(key).getAsString() : "";
    }

    /** The int field of a message, or -1 when absent. */
    static int num(JsonObject msg, String key) {
        try {
            return msg.has(key) ? msg.get(key).getAsInt() : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }
}
