package dev.ut.client.webui;

import dev.ut.phone.NaviDataPayload;

/** Latest navi snapshot received from the server (session 3, team N). */
public final class NaviClientStore {
    private static volatile NaviDataPayload latest;
    /** The newest one that came with the destinations: what follows while driving brings only the state. */
    private static volatile NaviDataPayload list;
    private static volatile long receivedAtMs;

    private NaviClientStore() {
    }

    public static void set(NaviDataPayload payload) {
        latest = payload;
        if (payload.listIncluded()) list = payload;
        receivedAtMs = System.currentTimeMillis();
    }

    public static NaviDataPayload latest() {
        return latest;
    }

    public static NaviDataPayload list() {
        return list;
    }

    /**
     * Milliseconds since the latest snapshot arrived, or -1 when none
     * has. The navi views use this to flag stale guidance: while a
     * drive is running the server pushes every 10 ticks, so a snapshot
     * several seconds old means the data stopped flowing.
     */
    public static long ageMs() {
        if (latest == null) return -1;
        return System.currentTimeMillis() - receivedAtMs;
    }

    public static void clear() {
        latest = null;
        list = null;
        receivedAtMs = 0;
    }
}
