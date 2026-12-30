package dev.ut.sns;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side store for the smartphone SNS (improvement session 5,
 * team S): a single shared timeline of short text posts for every
 * player on the server — a fictional in-world network living inside
 * the phone, in the same spirit as the phone's player-to-player
 * messages ({@code MessageStore}). It is NOT connected to any real
 * SNS service.
 *
 * Modelled directly on {@code MessageStore}: posts are plain data in
 * static maps, persisted with the world through
 * {@link SnsPersistentState}, and every mutation marks the state
 * dirty. The author of a post is always the posting player as seen
 * by the server — nothing about authorship is ever taken from the
 * client.
 *
 * Caps: a post's text is capped at {@link #MAX_TEXT_LENGTH}
 * characters. Post history itself is unlimited — all posts are
 * kept (session5-integration: history cap removed per user
 * directive 2026-11-22). Likes are a set of player UUIDs per post, so one
 * player can like a post at most once; liking again removes the
 * like (toggle).
 */
public final class SnsStore {
    private SnsStore() {
    }

    public record StoredPost(long id, UUID author, String authorName,
                             long timeMillis, String text, Set<UUID> likedBy) {
        public int likeCount() {
            return likedBy.size();
        }
    }

    public static final int MAX_TEXT_LENGTH = 140;
    // session5-integration: no MAX_POSTS — history is unlimited
    // (user directive 2026-11-22).

    private static final List<StoredPost> POSTS = new ArrayList<>();
    private static long nextId = 1;
    private static SnsPersistentState state;

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    /** Bind to the world's persistent state (server start). */
    public static void bind(MinecraftServer server) {
        state = SnsPersistentState.get(server);
    }

    /** Drop all runtime state (server stop / world switch). */
    public static void clear() {
        POSTS.clear();
        nextId = 1;
        state = null;
    }

    private static void markDirty() {
        if (state != null) state.markDirty();
    }

    // ------------------------------------------------------------------
    // Posts
    // ------------------------------------------------------------------

    /**
     * Store a post by {@code author}. The text is trimmed and capped
     * at {@link #MAX_TEXT_LENGTH}; an empty result returns null
     * (nothing stored). The author's display name is captured now so
     * the feed stays readable after they log off.
     */
    public static StoredPost post(UUID author, String authorName, String rawText) {
        if (author == null || rawText == null) return null;
        String text = rawText.trim();
        if (text.length() > MAX_TEXT_LENGTH) text = text.substring(0, MAX_TEXT_LENGTH);
        if (text.isEmpty()) return null;
        StoredPost post = new StoredPost(nextId++, author,
                authorName == null ? "" : authorName,
                System.currentTimeMillis(), text, new HashSet<>());
        POSTS.add(post);
        markDirty();
        return post;
    }

    /** The whole timeline, newest first. */
    public static List<StoredPost> feed() {
        List<StoredPost> out = new ArrayList<>(POSTS);
        out.sort(Comparator.comparingLong(StoredPost::id).reversed());
        return out;
    }

    public static StoredPost byId(long id) {
        for (StoredPost p : POSTS) {
            if (p.id() == id) return p;
        }
        return null;
    }

    /**
     * Toggle {@code player}'s like on the post: liked posts get
     * un-liked, un-liked posts get liked (one like per player is
     * enforced by the set). Returns false when the post is gone.
     */
    public static boolean toggleLike(long postId, UUID player) {
        StoredPost post = byId(postId);
        if (post == null || player == null) return false;
        if (!post.likedBy().remove(player)) {
            post.likedBy().add(player);
        }
        markDirty();
        return true;
    }

    /**
     * Delete a post, but only for its own author. Returns false when
     * the post is gone or belongs to someone else.
     */
    public static boolean delete(long postId, UUID player) {
        StoredPost post = byId(postId);
        if (post == null || player == null || !post.author().equals(player)) return false;
        POSTS.remove(post);
        markDirty();
        return true;
    }

    // ------------------------------------------------------------------
    // Persistence (driven by SnsPersistentState)
    // ------------------------------------------------------------------

    static void restoreFromNbt(NbtCompound nbt) {
        POSTS.clear();
        nextId = nbt.getLong("nextId", 1L);
        NbtList postList = nbt.getListOrEmpty("posts");
        for (int i = 0; i < postList.size(); i++) {
            NbtCompound e = postList.getCompoundOrEmpty(i);
            try {
                Set<UUID> likes = new HashSet<>();
                NbtList likeList = e.getListOrEmpty("likes");
                for (int j = 0; j < likeList.size(); j++) {
                    NbtCompound l = likeList.getCompoundOrEmpty(j);
                    likes.add(UUID.fromString(l.getString("uuid", "")));
                }
                StoredPost p = new StoredPost(
                        e.getLong("id", 0L),
                        UUID.fromString(e.getString("author", "")),
                        e.getString("authorName", ""),
                        e.getLong("time", 0L),
                        e.getString("text", ""),
                        likes);
                POSTS.add(p);
                nextId = Math.max(nextId, p.id() + 1);
            } catch (IllegalArgumentException ignored) {
            }
        }
        POSTS.sort(Comparator.comparingLong(StoredPost::id));
    }

    static NbtCompound writeToNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putLong("nextId", nextId);
        NbtList posts = new NbtList();
        for (StoredPost p : POSTS) {
            NbtCompound c = new NbtCompound();
            c.putLong("id", p.id());
            c.putString("author", p.author().toString());
            c.putString("authorName", p.authorName());
            c.putLong("time", p.timeMillis());
            c.putString("text", p.text());
            NbtList likes = new NbtList();
            for (UUID u : p.likedBy()) {
                NbtCompound l = new NbtCompound();
                l.putString("uuid", u.toString());
                likes.add(l);
            }
            c.put("likes", likes);
            posts.add(c);
        }
        nbt.put("posts", posts);
        return nbt;
    }
}
