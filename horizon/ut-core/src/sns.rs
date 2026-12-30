//! In-world SNS data model for the smartphone (Java edition,
//! session 5, Team S design, reconciled with the final integrated
//! Java semantics in pass 2 — see horizon/PARITY.md).
//!
//! The store is pure data: posts with authors, an unlimited
//! history (the Java history cap was removed by user directive,
//! 2026-11-22), and per-player unique likes. Identity is the
//! platform's player id string; the platform supplies display
//! names and timestamps (the core never reads a clock, so
//! behaviour is deterministic and testable). No entities are
//! involved — the feed lives in the phone UI, not in the world.

use serde::{Deserialize, Serialize};
use std::collections::HashSet;

/// Post text length cap, in characters (Java:
/// `SnsStore.MAX_TEXT_LENGTH`). Over-long text is trimmed and
/// then truncated to this length, exactly as the Java store does
/// — it is not rejected.
pub const MAX_TEXT_CHARS: usize = 140;
/// How many of the newest posts one feed payload carries (Java:
/// `SnsService.MAX_FEED_SHOWN`). This is a display window only;
/// storage itself is unlimited.
pub const MAX_FEED_SHOWN: usize = 50;

/// One SNS post.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Post {
    /// Store-unique, monotonically increasing id.
    pub id: u64,
    /// Author's player id (platform identity).
    pub author_id: String,
    /// Author's display name at post time.
    pub author_name: String,
    pub text: String,
    /// Creation time, seconds — supplied by the platform (the Java
    /// edition stamps posts server-side).
    pub created_s: i64,
    /// Player ids that liked this post; a player appears at most
    /// once (like uniqueness is structural, not a counted flag).
    pub likes: HashSet<String>,
}

impl Post {
    pub fn like_count(&self) -> usize {
        self.likes.len()
    }

    pub fn liked_by(&self, player_id: &str) -> bool {
        self.likes.contains(player_id)
    }
}

/// Why a post was refused.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PostError {
    /// No author identity (the platform must attribute every post).
    MissingAuthor,
    /// Empty or whitespace-only text.
    EmptyText,
}

/// The SNS store: posts in creation order (oldest first), with no
/// history limit.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct SnsStore {
    posts: Vec<Post>,
    next_id: u64,
}

impl SnsStore {
    pub fn new() -> Self {
        Self { posts: Vec::new(), next_id: 1 }
    }

    pub fn len(&self) -> usize {
        self.posts.len()
    }

    pub fn is_empty(&self) -> bool {
        self.posts.is_empty()
    }

    /// Publish a post. Validates the author and the text (Java:
    /// author validation server-side — the client cannot forge
    /// authorship because the platform passes the posting player's
    /// own id). The text is trimmed and truncated to
    /// [`MAX_TEXT_CHARS`] characters, as in Java. Returns the new
    /// post's id. History is unlimited: nothing is ever evicted.
    pub fn post(
        &mut self,
        author_id: &str,
        author_name: &str,
        text: &str,
        created_s: i64,
    ) -> Result<u64, PostError> {
        if author_id.is_empty() {
            return Err(PostError::MissingAuthor);
        }
        let text = text.trim();
        if text.is_empty() {
            return Err(PostError::EmptyText);
        }
        let text: String = text.chars().take(MAX_TEXT_CHARS).collect();
        let id = self.next_id;
        self.next_id += 1;
        self.posts.push(Post {
            id,
            author_id: author_id.to_string(),
            author_name: author_name.to_string(),
            text,
            created_s,
            likes: HashSet::new(),
        });
        Ok(id)
    }

    pub fn get(&self, post_id: u64) -> Option<&Post> {
        self.posts.iter().find(|p| p.id == post_id)
    }

    /// Toggle `player_id`'s like on a post: liking twice un-likes.
    /// Returns the new liked state, or `None` for an unknown post.
    /// A player can never like the same post twice — the set makes
    /// duplicates impossible.
    pub fn toggle_like(&mut self, post_id: u64, player_id: &str) -> Option<bool> {
        let post = self.posts.iter_mut().find(|p| p.id == post_id)?;
        if post.likes.remove(player_id) {
            Some(false)
        } else {
            post.likes.insert(player_id.to_string());
            Some(true)
        }
    }

    /// Delete a post. Only the post's own author may delete it
    /// (Java checks `post.author().equals(player)` server-side and
    /// refuses everyone else). Returns `true` when a post was
    /// actually removed; `false` for an unknown id or a requester
    /// who is not the author.
    pub fn delete(&mut self, post_id: u64, requester_id: &str) -> bool {
        let Some(pos) = self.posts.iter().position(|p| p.id == post_id) else {
            return false;
        };
        if self.posts[pos].author_id != requester_id {
            return false;
        }
        self.posts.remove(pos);
        true
    }

    /// The timeline: newest first, `limit` posts after skipping
    /// `offset` (the phone pages through history this way).
    pub fn timeline(&self, offset: usize, limit: usize) -> Vec<&Post> {
        self.posts.iter().rev().skip(offset).take(limit).collect()
    }

    /// The phone feed: the newest [`MAX_FEED_SHOWN`] posts, newest
    /// first — the same window the Java payload carries.
    pub fn latest_feed(&self) -> Vec<&Post> {
        self.timeline(0, MAX_FEED_SHOWN)
    }

    pub fn save_json(&self) -> Result<String, serde_json::Error> {
        serde_json::to_string(self)
    }

    pub fn load_json(&mut self, json: &str) -> Result<usize, serde_json::Error> {
        let other: SnsStore = serde_json::from_str(json)?;
        let n = other.posts.len();
        self.posts = other.posts;
        self.next_id = other.next_id;
        Ok(n)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn posting_validates_author_and_text() {
        let mut s = SnsStore::new();
        assert_eq!(s.post("", "Anon", "hello", 1), Err(PostError::MissingAuthor));
        assert_eq!(s.post("p1", "Alice", "   ", 1), Err(PostError::EmptyText));
        let id = s.post("p1", "Alice", "  first post  ", 100).unwrap();
        let post = s.get(id).unwrap();
        assert_eq!(post.text, "first post", "text is trimmed");
        assert_eq!(post.author_name, "Alice");
        assert_eq!(post.created_s, 100);
        assert_eq!(post.like_count(), 0);
        // Over-long text is truncated to the cap, not rejected
        // (the Java store trims + truncates server-side).
        let long = "x".repeat(MAX_TEXT_CHARS + 25);
        let id = s.post("p1", "Alice", &long, 101).unwrap();
        assert_eq!(s.get(id).unwrap().text.chars().count(), MAX_TEXT_CHARS);
    }

    #[test]
    fn likes_are_unique_per_player_and_toggle() {
        let mut s = SnsStore::new();
        let id = s.post("p1", "Alice", "hi", 1).unwrap();
        assert_eq!(s.toggle_like(id, "p2"), Some(true));
        assert_eq!(s.toggle_like(id, "p3"), Some(true));
        assert_eq!(s.get(id).unwrap().like_count(), 2);
        // The same player again: this is an un-like, never a
        // second like.
        assert_eq!(s.toggle_like(id, "p2"), Some(false));
        assert_eq!(s.get(id).unwrap().like_count(), 1);
        assert!(s.get(id).unwrap().liked_by("p3"));
        assert_eq!(s.toggle_like(9999, "p2"), None);
    }

    #[test]
    fn timeline_is_newest_first_paged_and_history_is_unlimited() {
        let mut s = SnsStore::new();
        for i in 0..5 {
            s.post("p1", "Alice", &format!("post {i}"), i).unwrap();
        }
        let page: Vec<u64> = s.timeline(0, 2).iter().map(|p| p.id).collect();
        assert_eq!(page, vec![5, 4]);
        let page: Vec<u64> = s.timeline(2, 2).iter().map(|p| p.id).collect();
        assert_eq!(page, vec![3, 2]);
        // No history cap (removed by user directive, as in Java):
        // posting well past the old 200-post cap evicts nothing.
        for i in 0..250 {
            s.post("p1", "Alice", &format!("flood {i}"), 100 + i as i64).unwrap();
        }
        assert_eq!(s.len(), 255);
        assert!(s.get(1).is_some(), "the oldest posts are retained");
        assert_eq!(s.timeline(0, 1)[0].text, "flood 249");
        // The feed window is separate from storage: newest 50 only.
        assert_eq!(s.latest_feed().len(), MAX_FEED_SHOWN);
        assert_eq!(s.latest_feed()[0].text, "flood 249");
    }

    #[test]
    fn delete_is_author_only() {
        let mut s = SnsStore::new();
        let id = s.post("p1", "Alice", "mine", 1).unwrap();
        // Another player cannot delete Alice's post.
        assert!(!s.delete(id, "p2"));
        assert!(s.get(id).is_some());
        // Unknown ids delete nothing.
        assert!(!s.delete(9999, "p1"));
        // The author can.
        assert!(s.delete(id, "p1"));
        assert!(s.get(id).is_none());
        assert_eq!(s.len(), 0);
    }

    #[test]
    fn store_roundtrips_through_json_with_likes() {
        let mut s = SnsStore::new();
        let id = s.post("p1", "Alice", "saved", 7).unwrap();
        s.toggle_like(id, "p2");
        let json = s.save_json().unwrap();
        let mut back = SnsStore::new();
        assert_eq!(back.load_json(&json).unwrap(), 1);
        assert_eq!(back.get(id).unwrap().like_count(), 1);
        // Ids keep increasing after a load (no collisions).
        let id2 = back.post("p2", "Bob", "next", 8).unwrap();
        assert!(id2 > id);
    }
}
