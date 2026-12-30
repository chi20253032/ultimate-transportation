# Session 5 — Team S: smartphone SNS (in-world social feed)

Implemented a fictional in-game SNS inside the smartphone: a shared
timeline of text posts (newest first), posting, toggle likes, and
author-only deletion. It is a closed in-world network like the existing
phone message system — no bridge to any real SNS service. No entities
are used anywhere (posts are pure server-side data, like messages).

## New package: `dev.ut.sns`

| File | Role |
|---|---|
| `SnsStore.java` | Static world-bound store of posts (mirrors `MessageStore`): post / feed / toggle-like / delete, NBT (de)serialisation, dirty marking. |
| `SnsPersistentState.java` | `PersistentState` twin of `MessagePersistentState`; key `ultimate_transportation_sns`, stored on the overworld's state manager. |
| `SnsService.java` | Server-side action handling + feed projection into payload entries; per-player post rate limiting; refresh broadcast to other online players. |

Lifecycle wiring in `UltimateTransportation.java` (`// session5-sns`):
`SnsStore.bind(server)` on SERVER_STARTED (right after
`MessageStore.bind`), `SnsStore.clear()` on SERVER_STOPPED.

## Data model

`SnsStore.StoredPost` (record):

- `long id` — monotonically increasing, assigned by the server
  (`nextId`, persisted; ids are never reused).
- `UUID author` — the posting player's UUID, taken from the server-side
  connection object. **Never** read from the payload.
- `String authorName` — display-name snapshot at post time (survives
  renames/logoffs, like message history).
- `long timeMillis` — server clock at post time.
- `String text` — trimmed body.
- `Set<UUID> likedBy` — who liked; `likeCount()` = set size, so one
  like per player per post is structural, and liking again un-likes
  (toggle).

NBT layout (inside the persistent state): root keys `nextId` (long) and
`posts` (list of compounds with `id`, `author` (UUID), `authorName`,
`time`, `text`, `likes` (list of `{uuid}` compounds)). Restore is
defensive (bad UUIDs skipped, posts re-sorted by id, cap re-applied).

## Payloads / actions (exact strings)

No new payload types were registered. The SNS rides the existing phone
payload pair, which keeps `PhoneClient` (not in Team S's file list)
untouched:

- **S2C `PhoneDataPayload`** — gained a 6th component
  `List<SnsPostEntry> snsPosts` (only construction site is
  `PhoneService.buildData`, verified by grep). Nested record
  `SnsPostEntry(long id, String author, String time, String text,
  int likes, boolean liked, boolean mine)`; `time` is the existing
  `MessageStore.formatTime` HH:mm rendering; `liked`/`mine` are computed
  per receiving player server-side.
- **C2S `PhoneActionPayload(action, target, text)`** — new actions,
  dispatched in `PhoneService.handleAction`
  (`case "sns_post", "sns_like", "sns_delete" -> SnsService.handleAction`):

  | action | target | text | effect |
  |---|---|---|---|
  | `"sns_post"` | ignored (`""`) | post body | create a post as the sending player |
  | `"sns_like"` | post id (decimal string) | ignored | toggle the sender's like on that post |
  | `"sns_delete"` | post id (decimal string) | ignored | delete the post (author only) |

- Web UI: `WebPhoneScreen.buildDataJson` adds a `"sns"` array
  (`{id, author, time, text, likes, liked, mine}`); `onWebAction` maps
  `sns_post` / `sns_like` / `sns_delete` onto the same payload actions.
  `phone.html` sends them through the standard `UT.action(...)` bridge.

## Tab index (both UIs)

**SNS = tab 6** in both the vanilla `PhoneScreen` and `phone.html`.
Existing indices 0–5 are unchanged
(0 タクシー / 1 車両管理 / 2 お知らせ / 3 メッセージ / 4 ブラウザ / 5 管理）.
Appending (rather than inserting) was required for parity: `PhoneClient`
hard-codes tab 4 for the text browser and `PhoneScreen` keys admin
behaviour off tab 5, and neither file was editable by this team.

Vanilla tab (`PhoneScreen`, all edits marked `// session5-sns`):

- Tab buttons narrowed 50px → 44px (step 47px) so seven tabs fit the
  342px panel; SNS button labelled `SNS`.
- Feed: 4 rows per page with ◀ 新しい / 古い ▶ paging; each row shows
  author + HH:mm (own posts suffixed （自分）), the text wrapped to two
  lines, a `♥ N` / `♡ N` like button, and a 削除 button on own posts
  only.
- Compose: text field (max length = `SnsStore.MAX_TEXT_LENGTH`) +
  投稿 button; Enter in the field also posts. The draft survives the
  screen rebuilds that follow every data refresh (static draft, same
  pattern as the taxi destination draft).
- Entering the tab sends the existing `"refresh"` action so the feed is
  current (same mechanism the admin tab uses).

Web tab (`phone.html`): compose input (`maxlength=140`) + 投稿 button
(Enter also posts), feed rendered newest-first with like buttons
(pink when liked) and 削除 on own posts. **All** user text (author,
time, body) is rendered through the existing `E()` escaper — no raw
HTML injection from post content.

No unread badge was added (per brief: skipped to keep parity simple).

## Persistence + caps

- Posts persist with the world via `SnsPersistentState`
  (`ultimate_transportation_sns`), same as messages.
- Stored history capped at **200 posts** (`SnsStore.MAX_POSTS`); oldest
  posts are pruned on insert and on load.
- The phone payload carries the newest **50** posts
  (`SnsService.MAX_FEED_SHOWN`).
- Post body capped at **140 characters** (`SnsStore.MAX_TEXT_LENGTH`),
  enforced server-side (trim + truncate) and mirrored in both UIs.

## Validation rules (all server-side)

- Author identity always comes from the `ServerPlayerEntity` handling
  the payload; the payload carries no author/UUID fields at all.
- Empty / whitespace-only posts are rejected with a chat notice
  (「投稿が空です」); over-length bodies are truncated to 140 chars.
- Rate limit: **1 post per 5 s per player** (`SnsService.POST_INTERVAL_MS`,
  runtime-only map, cleared on server stop). Violations get
  「投稿が早すぎます。あとN秒待ってください」 and nothing is stored.
- Like/delete targets are parsed as longs; unparseable or stale ids are
  silently ignored (the trailing refresh corrects the client's view).
- Delete checks `post.author().equals(player UUID)` server-side;
  non-authors get 「自分の投稿だけ削除できます」.
- After any successful mutation, every *other* online player receives a
  fresh `PhoneDataPayload` (`SnsService.broadcastRefresh` via the public
  `PhoneService.sendData`), so open phones update live; the actor is
  refreshed by `handleAction`'s standard trailing send.

## Lang files

No keys were added: both phone UIs use hard-coded Japanese
`Text.literal` / HTML strings throughout the existing codebase, and the
SNS UI follows the same convention (タブ名 `SNS`, 投稿， 削除, ♥/♡ counts).

## Compile check

- Full-tree javac spot-check (main + client, 127 source files) against
  the real build classpath (named MC jar + Fabric API modules + Rinku
  named jar + JCEF nested jars), `--release 21`: **exit 0, zero
  errors**, 216 classes produced, including
  `dev/ut/sns/{SnsStore, SnsStore$StoredPost, SnsPersistentState,
  SnsService}` and `PhoneDataPayload$SnsPostEntry`.
  (Classpath was rebuilt with manual-build steps 1–3b only, into
  `~/workspace/.utbuild-work` — left in place as a fallback since /tmp
  proved unreliable in this environment; the prep script copy was
  removed from the project tree afterwards.)
- **Fixed during the session** (flagged by Team W2's compile check,
  confirmed and fixed in the real file): `PhoneScreen.tick()` — the SNS
  block declared a local `int pages` colliding with the taxi section's
  `int pages = destPages();` in the same method. Renamed to
  `snsPageCount`. (`renderSnsTab`'s own `pages` is a separate method and
  is fine.)
- `phone.html` inline script extracted and passed `node --check`.

## Unverified (awaits solo integration + in-game testing)

- All in-game behaviour: feed display, posting, like toggling, deletion,
  paging in the vanilla tab; the same in the Web (JCEF/Rinku/MCEF) tab.
- Live refresh of *other* players' already-open phones after a post.
- Persistence across a server restart (NBT round-trip is code-reviewed
  and mirrors the proven message store, but not yet exercised).
- Cosmetic check: 44px tab buttons with the メッセージ unread badge —
  the badge now renders on a narrower button than before.
- Interaction with Team W2's backend work: SNS actions were wired
  through `WebPhoneScreen.onWebAction`'s switch (page-local cases), so
  they work regardless of which Web backend ends up active; the Web
  phone's data JSON gained the `sns` key additively.
