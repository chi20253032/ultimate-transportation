package dev.ut.phone;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side store for smartphone player-to-player messages
 * (improvement session 2, messaging add-on).
 *
 * Messages live in conversations keyed by the unordered pair of the
 * two players' UUIDs, so the history survives relogs. The store is
 * persisted with the world through {@link MessagePersistentState}
 * (same PersistentState mechanism the vehicle states use): sending a
 * message or marking a conversation read marks the state dirty.
 *
 * Also kept here:
 *  - a directory of every player name ever seen (so conversation
 *    partners can be named — and messaged — while offline),
 *  - per-player read markers (message id last seen per partner) that
 *    drive the unread counts,
 *  - which conversation each player currently has open on their phone
 *    (runtime only; a message arriving in the open conversation is
 *    read the moment it lands).
 */
public final class MessageStore {
    private MessageStore() {
    }

    public record StoredMessage(long id, UUID from, String fromName,
                                UUID to, String toName,
                                long timeMillis, String text) {
    }

    public record ThreadSummary(UUID partner, String partnerName,
                                StoredMessage last, int unread) {
    }

    public static final int MAX_TEXT_LENGTH = 200;
    private static final int MAX_PER_THREAD = 100;

    private static final Map<String, List<StoredMessage>> THREADS = new HashMap<>();
    private static final Map<UUID, Map<UUID, Long>> LAST_READ = new HashMap<>();
    private static final Map<UUID, String> KNOWN_NAMES = new HashMap<>();
    private static final Map<UUID, UUID> OPEN_THREAD = new HashMap<>();
    private static long nextId = 1;
    private static MessagePersistentState state;

    /** The time of today's messages, with the day for older ones. */
    public static String formatTime(long epochMillis) {
        var at = java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneId.systemDefault());
        String time = String.format(java.util.Locale.ROOT, "%d:%02d", at.getHour(), at.getMinute());
        return at.toLocalDate().equals(java.time.LocalDate.now()) ? time : at.getMonthValue() + "/" + at.getDayOfMonth() + " " + time;
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    /** Bind to the world's persistent state (server start). */
    public static void bind(MinecraftServer server) {
        state = MessagePersistentState.get(server);
    }

    /** Drop all runtime state (server stop / world switch). */
    public static void clear() {
        THREADS.clear();
        LAST_READ.clear();
        KNOWN_NAMES.clear();
        OPEN_THREAD.clear();
        nextId = 1;
        state = null;
    }

    private static void markDirty() {
        if (state != null) state.setDirty();
    }

    // ------------------------------------------------------------------
    // Player directory
    // ------------------------------------------------------------------

    /** Remember a player's current name (called for online players). */
    public static void notePlayer(UUID uuid, String name) {
        if (uuid == null || name == null || name.isEmpty()) return;
        String prev = KNOWN_NAMES.put(uuid, name);
        if (!name.equals(prev)) markDirty();
    }

    /** True when the player has been seen before (online or stored). */
    public static boolean isKnown(UUID uuid) {
        return uuid != null && KNOWN_NAMES.containsKey(uuid);
    }

    public static String nameOf(UUID uuid, String fallback) {
        return KNOWN_NAMES.getOrDefault(uuid, fallback);
    }

    // ------------------------------------------------------------------
    // Conversations
    // ------------------------------------------------------------------

    private static String pairKey(UUID a, UUID b) {
        String x = a.toString(), y = b.toString();
        return x.compareTo(y) <= 0 ? x + "|" + y : y + "|" + x;
    }

    /**
     * Store a message from one player to another. The text is trimmed
     * and capped at {@link #MAX_TEXT_LENGTH}; an empty result returns
     * null (nothing stored). If the recipient currently has this
     * conversation open, it is marked read immediately.
     */
    public static StoredMessage send(UUID from, String fromName, UUID to, String toName,
                                     String rawText) {
        if (from == null || to == null || rawText == null) return null;
        String text = rawText.trim();
        if (text.length() > MAX_TEXT_LENGTH) text = text.substring(0, MAX_TEXT_LENGTH);
        if (text.isEmpty()) return null;
        notePlayer(from, fromName);
        notePlayer(to, toName);
        StoredMessage msg = new StoredMessage(nextId++, from, fromName, to, toName,
                System.currentTimeMillis(), text);
        List<StoredMessage> thread =
                THREADS.computeIfAbsent(pairKey(from, to), k -> new ArrayList<>());
        thread.add(msg);
        while (thread.size() > MAX_PER_THREAD) thread.remove(0);
        if (from.equals(OPEN_THREAD.get(to)) || from.equals(to)) {
            markRead(to, from);
        }
        markDirty();
        return msg;
    }

    /** The conversation between two players, oldest first. */
    public static List<StoredMessage> messages(UUID a, UUID b) {
        List<StoredMessage> thread = THREADS.get(pairKey(a, b));
        return thread == null ? List.of() : List.copyOf(thread);
    }

    /** All of a player's conversations, most recently active first. */
    public static List<ThreadSummary> threadsFor(UUID player) {
        List<ThreadSummary> out = new ArrayList<>();
        for (List<StoredMessage> thread : THREADS.values()) {
            if (thread.isEmpty()) continue;
            StoredMessage any = thread.get(0);
            UUID partner;
            if (any.from().equals(player)) partner = any.to();
            else if (any.to().equals(player)) partner = any.from();
            else continue;
            StoredMessage last = thread.get(thread.size() - 1);
            String partnerName = last.from().equals(partner) ? last.fromName() : last.toName();
            out.add(new ThreadSummary(partner,
                    nameOf(partner, partnerName), last, unread(player, partner)));
        }
        out.sort(Comparator.comparingLong((ThreadSummary t) -> t.last().timeMillis()).reversed());
        return out;
    }

    public static int unread(UUID player, UUID partner) {
        long seen = LAST_READ.getOrDefault(player, Map.of()).getOrDefault(partner, 0L);
        int n = 0;
        for (StoredMessage m : THREADS.getOrDefault(pairKey(player, partner), List.of())) {
            if (m.to().equals(player) && m.id() > seen) n++;
        }
        return n;
    }

    public static int totalUnread(UUID player) {
        int n = 0;
        for (ThreadSummary t : threadsFor(player)) n += t.unread();
        return n;
    }

    /** Mark everything from {@code partner} as read by {@code player}. */
    public static void markRead(UUID player, UUID partner) {
        List<StoredMessage> thread = THREADS.getOrDefault(pairKey(player, partner), List.of());
        long max = 0;
        for (StoredMessage m : thread) max = Math.max(max, m.id());
        Map<UUID, Long> mine = LAST_READ.computeIfAbsent(player, k -> new HashMap<>());
        Long prev = mine.get(partner);
        if (prev == null || prev < max) {
            mine.put(partner, max);
            markDirty();
        }
    }

    // ------------------------------------------------------------------
    // Per-player open conversation (runtime only)
    // ------------------------------------------------------------------

    public static void setOpenThread(UUID player, UUID partner) {
        if (partner == null) OPEN_THREAD.remove(player);
        else OPEN_THREAD.put(player, partner);
    }

    public static UUID openThread(UUID player) {
        return OPEN_THREAD.get(player);
    }

    // ------------------------------------------------------------------
    // Persistence (driven by MessagePersistentState)
    // ------------------------------------------------------------------

    static void restoreFromNbt(CompoundTag nbt) {
        THREADS.clear();
        LAST_READ.clear();
        KNOWN_NAMES.clear();
        nextId = nbt.getLongOr("nextId", 1L);
        ListTag nameList = nbt.getListOrEmpty("names");
        for (int i = 0; i < nameList.size(); i++) {
            CompoundTag e = nameList.getCompoundOrEmpty(i);
            try {
                KNOWN_NAMES.put(UUID.fromString(e.getStringOr("uuid", "")), e.getStringOr("name", ""));
            } catch (IllegalArgumentException ignored) {
            }
        }
        ListTag messageList = nbt.getListOrEmpty("messages");
        for (int i = 0; i < messageList.size(); i++) {
            CompoundTag e = messageList.getCompoundOrEmpty(i);
            try {
                StoredMessage m = new StoredMessage(
                        e.getLongOr("id", 0L),
                        UUID.fromString(e.getStringOr("from", "")),
                        e.getStringOr("fromName", ""),
                        UUID.fromString(e.getStringOr("to", "")),
                        e.getStringOr("toName", ""),
                        e.getLongOr("time", 0L),
                        e.getStringOr("text", ""));
                THREADS.computeIfAbsent(pairKey(m.from(), m.to()), k -> new ArrayList<>()).add(m);
                nextId = Math.max(nextId, m.id() + 1);
            } catch (IllegalArgumentException ignored) {
            }
        }
        for (List<StoredMessage> thread : THREADS.values()) {
            thread.sort(Comparator.comparingLong(StoredMessage::id));
            while (thread.size() > MAX_PER_THREAD) thread.remove(0);
        }
        ListTag readList = nbt.getListOrEmpty("lastRead");
        for (int i = 0; i < readList.size(); i++) {
            CompoundTag e = readList.getCompoundOrEmpty(i);
            try {
                LAST_READ.computeIfAbsent(UUID.fromString(e.getStringOr("player", "")),
                                k -> new HashMap<>())
                        .put(UUID.fromString(e.getStringOr("partner", "")), e.getLongOr("id", 0L));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    static CompoundTag writeToNbt() {
        CompoundTag nbt = new CompoundTag();
        nbt.putLong("nextId", nextId);
        ListTag names = new ListTag();
        for (Map.Entry<UUID, String> e : KNOWN_NAMES.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putString("uuid", e.getKey().toString());
            c.putString("name", e.getValue());
            names.add(c);
        }
        nbt.put("names", names);
        ListTag messages = new ListTag();
        for (List<StoredMessage> thread : THREADS.values()) {
            for (StoredMessage m : thread) {
                CompoundTag c = new CompoundTag();
                c.putLong("id", m.id());
                c.putString("from", m.from().toString());
                c.putString("fromName", m.fromName());
                c.putString("to", m.to().toString());
                c.putString("toName", m.toName());
                c.putLong("time", m.timeMillis());
                c.putString("text", m.text());
                messages.add(c);
            }
        }
        nbt.put("messages", messages);
        ListTag reads = new ListTag();
        for (Map.Entry<UUID, Map<UUID, Long>> e : LAST_READ.entrySet()) {
            for (Map.Entry<UUID, Long> r : e.getValue().entrySet()) {
                CompoundTag c = new CompoundTag();
                c.putString("player", e.getKey().toString());
                c.putString("partner", r.getKey().toString());
                c.putLong("id", r.getValue());
                reads.add(c);
            }
        }
        nbt.put("lastRead", reads);
        return nbt;
    }
}
