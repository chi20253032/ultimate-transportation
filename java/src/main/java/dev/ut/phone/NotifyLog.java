package dev.ut.phone;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player notification history shown in the smartphone's お知らせ tab
 * (improvement session 2, team C). Server-side and runtime-only: entries
 * are produced by the taxi / summon features themselves and by
 * {@link PhoneService}'s watchers, which observe the existing autopilot
 * and charging behaviour (drive start/refusal messages, arrival
 * transitions, charge completion) without modifying those systems.
 *
 * Entries are stored newest-first, capped so the history stays small.
 */
public final class NotifyLog {
    private NotifyLog() {
    }

    private static final int MAX_ENTRIES = 30;
    private static final Map<UUID, Deque<String>> LOG = new HashMap<>();
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm");

    /** Append one entry for a player (timestamped "HH:mm message"). */
    public static void push(UUID playerUuid, String message) {
        Deque<String> deque = LOG.computeIfAbsent(playerUuid, k -> new ArrayDeque<>());
        String entry = TIME.format(new Date()) + " " + message;
        // Avoid consecutive duplicates (watchers can re-fire).
        if (!entry.equals(deque.peekFirst())) {
            deque.addFirst(entry);
            while (deque.size() > MAX_ENTRIES) deque.removeLast();
        }
    }

    /** Newest-first snapshot, at most {@code limit} entries. */
    public static List<String> list(UUID playerUuid, int limit) {
        Deque<String> deque = LOG.get(playerUuid);
        if (deque == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String s : deque) {
            if (out.size() >= limit) break;
            out.add(s);
        }
        return out;
    }

    /** Drop all runtime state (world stop / switch). */
    public static void clear() {
        LOG.clear();
    }
}
