package dev.ut.client.webui;

import dev.ut.phone.AdminDataPayload;

/** Latest admin snapshot received from the server (session 3, team N). */
public final class AdminClientStore {
    private static volatile AdminDataPayload latest;

    private AdminClientStore() {
    }

    public static void set(AdminDataPayload payload) {
        latest = payload;
    }

    public static AdminDataPayload latest() {
        return latest;
    }

    public static void clear() {
        latest = null;
    }
}
