package dev.ut.client;

import dev.ut.network.TracksPayload;
import java.util.List;

/** The tracks as the server last sent them. */
public final class ClientTracks {
    private static volatile List<TracksPayload.Line> lines = List.of();
    private static volatile int version;

    private ClientTracks() {
    }

    public static void apply(TracksPayload payload) {
        lines = payload.lines();
        version++;
    }

    public static void clear() {
        lines = List.of();
        version++;
    }

    public static List<TracksPayload.Line> lines() {
        return lines;
    }

    public static int version() {
        return version;
    }

    /** The players' finished lines. */
    public static List<TracksPayload.Line> own() {
        return lines.stream().filter(line -> line.kind() == TracksPayload.OWN).toList();
    }

    /** Whether this player is laying a line at the moment. */
    public static boolean laying() {
        return lines.stream().anyMatch(line -> line.kind() == TracksPayload.DRAFT);
    }
}
