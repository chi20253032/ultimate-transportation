package dev.ut.sns;

import dev.ut.phone.MessageStore;
import dev.ut.phone.PhoneActionPayload;
import dev.ut.phone.PhoneDataPayload;
import dev.ut.phone.PhoneService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server side of the smartphone SNS (improvement session 5, team S):
 * builds the feed half of the phone data and executes the SNS phone
 * actions with full server-side validation.
 *
 * Actions arrive as {@link PhoneActionPayload}s through
 * {@code PhoneService.handleAction} (the same channel as every other
 * phone action):
 *  - "sns_post"   — {@code text} is the post body. The author is the
 *                   sending player, taken from the connection, never
 *                   from the payload. Rate limited to one post per
 *                   {@link #POST_INTERVAL_MS} per player.
 *  - "sns_like"   — the target string carries the post id; toggles
 *                   the sender's like on that post.
 *  - "sns_delete" — the target string carries the post id; only the
 *                   post's own author may delete it.
 *
 * After any successful mutation, every online player gets a fresh
 * phone data payload (players whose phone is closed simply drop it,
 * exactly like an incoming message refresh), so open feeds update
 * live. The acting player is refreshed by PhoneService's own
 * trailing send, like every other phone action.
 */
public final class SnsService {
    private SnsService() {
    }

    /** How many feed entries one phone data payload carries. */
    public static final int MAX_FEED_SHOWN = 50;
    /** Minimum interval between two posts of the same player. */
    public static final long POST_INTERVAL_MS = 5000L;

    /** Last successful post time per player (runtime only). */
    private static final Map<UUID, Long> LAST_POST_AT = new HashMap<>();

    // ------------------------------------------------------------------
    // Data for the phone screen
    // ------------------------------------------------------------------

    /** The timeline as {@code viewer} should see it, newest first. */
    public static List<PhoneDataPayload.SnsPostEntry> buildEntries(ServerPlayerEntity viewer) {
        List<PhoneDataPayload.SnsPostEntry> out = new ArrayList<>();
        UUID me = viewer.getUuid();
        for (SnsStore.StoredPost p : SnsStore.feed()) {
            if (out.size() >= MAX_FEED_SHOWN) break;
            out.add(new PhoneDataPayload.SnsPostEntry(
                    p.id(), p.authorName(),
                    MessageStore.formatTime(p.timeMillis()), p.text(),
                    p.likeCount(), p.likedBy().contains(me), p.author().equals(me)));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Actions from the phone screen
    // ------------------------------------------------------------------

    public static void handleAction(MinecraftServer server, ServerPlayerEntity player,
                                    PhoneActionPayload payload) {
        switch (payload.action()) {
            case "sns_post" -> post(server, player, payload.text());
            case "sns_like" -> like(server, player, payload.vehicleUuid());
            case "sns_delete" -> delete(server, player, payload.vehicleUuid());
            default -> {
            }
        }
    }

    private static void post(MinecraftServer server, ServerPlayerEntity player, String text) {
        UUID me = player.getUuid();
        long now = System.currentTimeMillis();
        Long last = LAST_POST_AT.get(me);
        if (last != null && now - last < POST_INTERVAL_MS) {
            long waitSec = (POST_INTERVAL_MS - (now - last) + 999) / 1000;
            player.sendMessage(Text.literal(
                    "投稿が速すぎます。あと " + waitSec + " 秒待ってください。"), false);
            return;
        }
        // Keep the shared name directory current, like messaging does.
        MessageStore.notePlayer(me, player.getName().getString());
        SnsStore.StoredPost stored = SnsStore.post(
                me, player.getName().getString(), text);
        if (stored == null) {
            player.sendMessage(Text.literal("投稿できません（本文が空です）。"), false);
            return;
        }
        LAST_POST_AT.put(me, now);
        broadcastRefresh(server, player);
    }

    private static void like(MinecraftServer server, ServerPlayerEntity player, String idStr) {
        long id = parsePostId(idStr);
        if (id < 0 || !SnsStore.toggleLike(id, player.getUuid())) {
            return; // stale id (post pruned or deleted): nothing to do
        }
        broadcastRefresh(server, player);
    }

    private static void delete(MinecraftServer server, ServerPlayerEntity player, String idStr) {
        long id = parsePostId(idStr);
        if (id < 0) return;
        if (!SnsStore.delete(id, player.getUuid())) {
            // Either the post is already gone, or it is not theirs.
            if (SnsStore.byId(id) != null) {
                player.sendMessage(Text.literal("自分の投稿だけ削除できます。"), false);
            }
            return;
        }
        broadcastRefresh(server, player);
    }

    private static long parsePostId(String s) {
        if (s == null || s.isEmpty()) return -1;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Push fresh phone data to every OTHER online player, so open
     * SNS feeds follow the timeline live. The acting player is
     * refreshed by PhoneService.handleAction's trailing sendData,
     * like every other phone action.
     */
    private static void broadcastRefresh(MinecraftServer server, ServerPlayerEntity actor) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!p.getUuid().equals(actor.getUuid())) {
                PhoneService.sendData(server, p);
            }
        }
    }

    /** Drop all runtime state (world stop / switch). */
    public static void clear() {
        LAST_POST_AT.clear();
    }
}
