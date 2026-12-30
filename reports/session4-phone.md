# Session 4 — Team P (smartphone) report

Scope delivered: browser app fix (Web/CEF side + a real vanilla text browser),
major smartphone improvement pass, badge-accuracy fix. All work is in Team P's
owned files only. **No new server actions were added and the phone protocol is
unchanged** (see "Protocol" below). No entities were introduced anywhere.

## Verification status (read first)

- **Type-check: PASS.** All six changed/new Java files were compiled with
  `javac --release 21` against the session-3 build classpath
  (`~/.utbuild-gfx3`: mc-named + fabric + api-named + previous classes-named),
  output to /tmp only — exit 0, zero errors. This is NOT a full build; the
  integrator's solo `manual-build.sh` run is still the authoritative check.
- **Runtime: UNVERIFIED.** A reflection harness for the text-browser engine
  (local HTTP server + fetch/parse assertions) was written to
  `/tmp/team-p-check/BrowserHarness.java` but the JVM run hung in this sandbox
  (network/class-load) and was killed without results. Parser/fetch behaviour,
  all screens, and the CEF history UI are therefore code-reviewed only, not
  executed. In-game verification is still owed, same caveat class as the other
  Web UI work.

## 1. Browser app — Web (backend/CEF) side: `WebBrowserScreen.java`

Coded strictly against `WebBackend`/`WebBrowserHandle` — no Rinku types, so
Team W's in-house backend swap needs nothing from this file.

- **No more dead end.** If `createBrowser` fails, the screen used to print a
  chat line and close. Now it hands the URL to the text browser
  (`PhoneClient.openTextBrowser`) with a chat note saying so.
- **Address bar**: unchanged mechanics (Enter loads, address listener keeps
  the field in sync when not focused), bar narrowed to make room for the
  履歴 button.
- **Back / forward / reload**: kept; all three now also mark the loading
  state. Button enablement still polled from the handle each tick.
- **Per-session history**: NEW. Every committed URL from the address listener
  is recorded (consecutive duplicates and `about:` skipped, cap 50). The
  履歴 button toggles a panel of up to 10 fixed row buttons (newest first);
  picking one navigates. The panel is re-drawn above the page texture in
  `render()` (the texture paints after widgets, so panel + buttons are drawn
  again on top) and clicks inside it are swallowed so they can't reach the
  page; clicking outside closes it.
- **Loading state**: navigation (bar Enter, back/forward/reload, history
  pick, initial load) sets `loading`; the address listener committing a URL
  clears it. While loading and the texture is live, a small 読み込み中… chip
  is drawn at the top-left of the page area.
- **Error states, honestly bounded**: `WebBrowserHandle` exposes no load
  error/finish events, so true CEF errors (DNS, TLS, HTTP errors — CEF shows
  its own error page for those) cannot be detected from this side. What is
  covered: (a) backend creation failure → text-browser fallback; (b) a load
  that hasn't committed within ~10 s (200 ticks) → loading clears and a note
  says the page is not responding / may have failed; (c) texture never ready
  for ~5 s → a テキスト版で開く button appears, opening the current URL in
  the text browser. **Integration note for Team W**: adding an optional load
  listener to `WebBrowserHandle` (default no-op) would let this screen show
  real load errors under any backend; not required for source compatibility.
- **Return to phone**: new constructor `WebBrowserScreen(url, returnTo)`;
  `close()` returns to that screen when set. `WebPhoneScreen` now passes
  itself, so closing the browser lands back on the phone instead of in-game.

## 2. Browser app — vanilla fallback: NEW text browser

- **New file `client/phone/PhoneBrowser.java`** — the engine. Static session
  state (current URL, title, status, lines, back/forward stacks, scroll,
  draft) so it survives PhoneScreen rebuilds, like the existing draft/coords
  statics. Fetch runs on `UtExecutors.workers()`; results are applied on the
  client thread with a generation counter so stale fetches can't overwrite
  newer navigations.
  - Plain **GET only**, no cookies, no subresource fetches; **no script
    execution ever** — `<script>/<style>/<noscript>/<svg>/<head>` blocks are
    discarded and the rest is reduced to text lines + links.
  - http/https only (other schemes refused with a clear message); redirects
    followed manually, max 5 (cross-scheme hops re-checked); response capped
    at 512 KiB (with an honest "一部のみ表示" status), 500 lines, 300 chars/line.
  - Charset from Content-Type, else `<meta charset>` sniff, else UTF-8.
  - Non-text content types are refused with the type named; HTTP errors get
    specific Japanese messages (404 ページが見つかりません, 401/403, 5xx, …);
    connection failures surface the exception message.
  - Parser: `<title>` extracted (entities decoded); block tags become line
    breaks; anchors become link lines resolved against the final URL
    (`javascript:`/`mailto:`/`tel:`/`data:`/fragment-only hrefs are rendered
    as plain text, never followed); named + numeric (dec/hex) entities
    decoded.
- **`PhoneScreen` ブラウザ tab (new tab 4)**: URL field + 開く (Enter also
  navigates), ◀ / ▶ / ↻ buttons with live enable states, page title and a
  colour-coded status line (gold = loading, red = error, grey = final URL),
  scrollable text view (mouse wheel), link lines shown in light blue with a
  » prefix and clickable across all their wrapped segments. First open loads
  https://example.com. An IDLE help text explains the no-JavaScript nature.
- **`PhoneClient.openTextBrowser(url)`** (new): opens the vanilla phone
  directly on tab 4 (never routes through the Web screen, so a failing
  backend can't loop). Used by `WebBrowserScreen`'s failure path and its
  テキスト版で開く button, and by the Web phone's new テキスト版で開く
  button (page-local action `open_text_browser` in `WebPhoneScreen`).

## 3. Smartphone improvement pass

- **Tab parity / launcher organisation**: the vanilla phone now has the same
  six tabs with the same indices as the Web phone （タクシー/車両管理/
  お知らせ/メッセージ/ブラウザ/管理）, so Web→vanilla fallback lands on the
  tab you were on. Previously the web indices 4/5 leaked into a 4-tab screen
  and rendered a broken messages view (bug, fixed). Active tab is shown by a
  gold label (the old "▶ " prefix didn't fit six tabs). Constructor clamps
  tab to 0..5 defensively.
- **Admin tab (vanilla, new tab 5)**: read-only summary from
  `AdminClientStore` (vehicle totals etc.), with OP-required messaging for
  non-OPs and an explicit note that stop/lock/remove live in the Web admin
  tab and `/ut admin` — honest absence instead of fake buttons. Refresh via
  switch-in and a 管理データを更新 button; `tick()` rebuilds when a fresher
  snapshot lands. Deliberately NO auto-refresh on init: the snapshot embeds
  live speeds, so refresh-on-init + rebuild-on-change would loop while any
  vehicle moves.
- **Taxi flow, fewer steps**: destination rows are now full-width buttons
  whose label is the whole destination line (was: small 選択 button at the
  row's right edge); chosen row shows ✓ …（選択中） and disables. Number keys
  1–4 pick a row directly when no text field is focused. Header hints both.
- **Notifications badge (new)**: お知らせ tab shows a (N) badge for notices
  that arrived since the tab was last viewed — vanilla label and Web tab
  badge (`noticesUnseen` in the phone JSON). The server's `NotifyLog` has no
  read markers, so this is tracked client-side in `PhoneClient`
  (last-seen head entry; entries above it count as unseen; first-ever open
  shows no badge). Viewing the tab marks seen (vanilla: `switchTab`/landing;
  Web: page-local `notices_seen` action handled in `WebPhoneScreen`).
- **Message unread badges — accuracy bug fixed**: `MessageStore.send`
  auto-marks a message read when the recipient's conversation is "open"
  server-side, but nothing cleared that state when the phone closed without
  pressing 戻る — later messages were silently read and badges under-reported
  forever. Both phone screens now send the existing `open_thread` action with
  an empty target when they are REALLY removed (`PhoneScreen.removed()`,
  `WebPhoneScreen.removed()`), closing the server-side conversation.
  `PhoneClient` gained a `rebuilding` flag set around its data-refresh
  `setScreen` swaps (and `PhoneScreen`'s admin rebuild) so rebuilds don't
  trigger it. Sends are guarded by a live network handler + try/catch.
  Side effect to know: returning from the browser to the Web phone can show
  the thread view from local state until the next data refresh — the server
  state is correct, and sending re-opens the thread server-side as before.
- **Web phone freshness**: `WebPhoneScreen.init()` now adopts
  `PhoneClient.lastData()/lastChat()` (new accessors) so returning from the
  browser doesn't reopen one payload stale.
- **Messages polish**: behaviour kept (draft persistence, Enter to send,
  per-thread unread in the partner list); the fixes above are what changed —
  badges now reflect reality and the tab label counts match the Web phone.
- **Dead ends removed**: the only true dead end found was the browser's
  fail-and-close (fixed in §1). The Web phone's browser tab text now also
  states the automatic text fallback.

## 4. Protocol / payload audit (for the integrator)

- `PhoneActionPayload` carries **string** actions — there are no int
  constants in it to keep sequential (that rule bites `VehicleActionPayload`,
  not this one). **Session 4 added zero new server actions**: the text
  browser is client-local, the notices badge is client-local, and the
  thread-close reuses the existing `open_thread` action with an empty
  target, exactly as its contract already specified.
- New page-local Web actions (handled inside `WebPhoneScreen`, never sent to
  the server): `notices_seen`, `open_text_browser`. (`tab` was already
  page-local.)
- `PhoneActionPayload`'s javadoc was completed: it now also documents
  `taxi_coord` and the `admin_*` actions that `PhoneService` already handled
  but the doc omitted, plus the session-4 notes above. No code change there.
- `PhoneService.java`, `PhoneDataPayload.java`, `PhoneItems.java`: reviewed,
  **no functional change needed** — no bug found in them within this scope
  (buildData/handleAction validation, chat-before-data send order, and the
  watchers all checked out). The badge bug's root cause was client-side
  state (the never-cleared open thread), fixed in the client as above.
- Team C (chest): no wiring was needed from Team P — nothing in the phone
  references vehicle chests, and no phone-side hook was requested in my
  brief. If a "open vehicle chest from phone" action is wanted later, it
  would be one new string action in `PhoneService.handleAction` + one button
  per vehicle row in both phone UIs; not implemented (out of brief).

## 5. Files changed

- NEW `java/src/client/java/dev/ut/client/phone/PhoneBrowser.java`
- `java/src/client/java/dev/ut/client/phone/PhoneClient.java` — rebuilding
  flag, pendingTab, notices tracker, `lastData()/lastChat()`, `openTextBrowser`
- `java/src/client/java/dev/ut/client/phone/PhoneScreen.java` — six tabs,
  full-width taxi destination rows + number keys, browser tab UI, admin tab,
  notices badge, `removed()` thread-close, mouse wheel/click for the browser
- `java/src/client/java/dev/ut/client/webui/WebBrowserScreen.java` — history,
  loading state, text-browser fallback + button, return-to-phone
- `java/src/client/java/dev/ut/client/webui/WebPhoneScreen.java` —
  `noticesUnseen` JSON, `notices_seen` / `open_text_browser` actions,
  browser opens with return screen, `removed()` thread-close, init freshness
- `java/src/main/resources/assets/ultimate_transportation/html/phone.html` —
  notices badge, `notices_seen` on tab switch, text-browser button + note
- `java/src/main/java/dev/ut/phone/PhoneActionPayload.java` — javadoc only

## 6. Unfinished / unverified (honest list)

1. **Everything runtime is unverified** (see Verification status): screens
   were never opened in a client. Specific visual risks to check at
   integration: six 50px tab buttons — メッセージ + (N) badge may slightly
   overflow its button when unread > 0 (cosmetic only); browser-tab layout
   coordinates were computed, not seen.
2. The text-browser engine's fetch/parse has a written-but-unrun harness
   (`/tmp/team-p-check/BrowserHarness.java`, 20 assertions against a local
   HTTP server). Worth running on a machine where JVM networking works
   before shipping; in this sandbox the run hung and was killed.
3. CEF load-error reporting is heuristic (timeout note + texture watchdog),
   bounded by the current `WebBrowserHandle` interface — see the Team W
   integration note in §1.
4. `PhoneBrowser` fetches from the client machine directly (like CEF does);
   URLs are only ever the ones the player typed/tapped. No SSRF guard beyond
   scheme restriction — deliberate, since the "server" here is the player's
   own client, but noting it for the record.
