# Session 4 — Team N (car navigation) report

Scope: strengthen the car navi (guidance quality, destination handling,
map, robustness) across the server service, both payloads, the web page
(React + @react-facet), the plain-JS page variant, and the vanilla
fallback screen. Bridge protocol kept compatible; all changes additive.

## What changed

### Guidance quality (server: `NaviService`)
- **Next turn is now geometric, not a 12 m lookahead guess.** The old
  code compared the bearing of the point ~12 m ahead with the vehicle
  yaw. Now the remaining polyline's segment bearings are computed and
  the next turn is the first route vertex with a >= 30° bearing change
  (>= 4 m ahead, so the vertex being turned on right now is skipped).
  Classification keeps the existing sign convention (diff > 0 = 右折).
- **Following instruction added** (`thenTurn` / `thenTurnM`): the next
  turn vertex after the next one (>= 15 m later, so double-turns read
  as one manoeuvre), or "到着" with the remaining distance when no
  further turn exists. Shown as 「その先: …」 on all three UIs.
- **Remaining distance** was already along-route; kept, and the
  cumulative-distance table now also drives turn distances, so the
  countdown is along the route everywhere (never straight-line).
- **ETA now uses the driver's actual recent average speed**: an EMA
  (0.65/0.35 per snapshot, snapshots are 2 Hz) of |speed| while
  driving, blended toward the old 60 %-of-top-speed cruise estimate
  only while the EMA is under 1.5 m/s (just departed / stuck). ETA no
  longer jumps with every instantaneous speed wobble.
- **Arrival detection**: while driving, the service remembers the
  target point and last remaining distance. When the drive ends, the
  vehicle is "arrived" if it is within 20 m of the target (and the end
  was not a manual navi stop). New `driveState` field:
  `driving` / `arrived` / `ended` / `idle`; the end state stays in
  every snapshot until the next drive starts, so the arrival
  announcement (「目的地「…」に到着しました」 message + banner on all
  UIs) does not flash past in one 0.5 s snapshot.
- **Reroute flag** (`rerouted`, one snapshot only): set when the
  remaining route visibly changed between snapshots — remaining
  distance grew by > 25 m, or the route's middle point jumped > 60 m.
  That is the observable signature of an autopilot replan from the
  public API (RoadDriveManager exposes no replan state). All UIs show
  「ルートを再計算しました」 for that snapshot.
- **Turn markers**: the downsampled route in the snapshot now always
  includes the exact turn vertices, and `turnRouteIndex` /
  `thenRouteIndex` index into it, so both maps draw the next turn
  (orange) and the following turn (pale) at the true positions.

### Destination handling
- **Favourites + recents** (server-side, per player, session scope):
  new `fav` request action toggles a favourite on the most recent
  list; successful navi departures are recorded as recents (max 3,
  most recent first). List building now merges favourites, recents,
  then the freshly computed candidates, deduplicated by label +
  target proximity (flags OR-ed on merge). `lastDestinations` holds
  the merged list, so `go`/`fav` indices always match what the player
  sees. List order is therefore: ★ favourites, recents, nearest-first
  candidates.
- **Failure reasons**: `Dest.failReason` carries the planner's
  `PlanResult.failReason()` for unreachable entries; all UIs render
  「到達不可（理由）」 instead of a bare red label. Reachable /
  route-known semantics unchanged.
- **Search / filter**: text filter over labels on the web page, the
  JS page and the vanilla screen. Filtering preserves the ORIGINAL
  list indices for go/fav (verified in the smoke test design and the
  vanilla row mapping).

### Map (web page + JS page; vanilla got markers)
- **Heading-up / north-up toggle** (default heading-up): world is
  rotated by -yaw around the vehicle; vehicle triangle points up.
- **Auto-zoom / full-route toggle** (default auto): auto span =
  clamp(max(90 m, nextTurnM x 2.4, speedKmh x 1.6), 90, 900) m, window
  shifted 22 % ahead of the vehicle in heading-up mode so more of the
  road ahead is visible.
- Clearer drawing: route gets a dark casing under the blue line,
  destination is a ringed green dot, turn markers as above.
- Vanilla `NaviScreen` map: same turn markers (orange/pale squares),
  destination/vehicle markers unchanged otherwise.

### Robustness
- **Stale-data warning**: `NaviClientStore` now timestamps snapshots
  (`ageMs()`). While a drive is running the server pushes every
  10 ticks, so the web/JS pages show 「データが止まっています」 after
  5 s of silence and the vanilla screen shows 「（データが古くなって
  います）」. No warning while parked (pushes are change-driven then,
  silence is normal — WebScreen only forwards changed JSON).
- **No-route states are honest**: unreachable entries say why;
  `go` on a stale/absent list still answers with a fresh list instead
  of departing; a drive with an empty remaining route shows no fake
  guidance (nextTurn empty -> UIs fall back to plain state display).

### Vanilla fallback parity (`NaviScreen`)
Same core improvements as the web page: next + following turn lines,
along-route remaining and EMA-based ETA (server-side, so automatic),
arrival / ended / reroute / stale lines with colours, search field
(TextFieldWidget), ★/☆ favourite toggle buttons, recent tags, failure
reasons, turn markers on the schematic map. Row buttons are now a
fixed set refreshed in place (labels/visibility/active) — the screen
no longer rebuilds itself when a new list lands, so typing in the
search field is never interrupted. Rows are capped at 6 as before.

### Files changed
- `java/src/main/java/dev/ut/phone/NaviService.java` — guidance
  rewrite, ETA EMA, arrival/reroute detection, favourites/recents,
  fail reasons, list merge; see bugs below.
- `java/src/main/java/dev/ut/phone/NaviDataPayload.java` — appended
  fields `thenTurn`, `thenTurnM`, `turnRouteIndex`, `thenRouteIndex`,
  `driveState`, `rerouted`; `Dest` gained `failReason`, `favorite`,
  `recent`. `Dest.CODEC` converted from `PacketCodec.tuple` to a
  hand-written codec (12 components — beyond the arity this codebase
  has ever relied on tuple for; the outer payload was already
  hand-written for the same reason).
- `java/src/main/java/dev/ut/phone/NaviRequestPayload.java` —
  javadoc for the additive `fav` action (codec unchanged).
- `java/src/client/java/dev/ut/client/webui/NaviClientStore.java` —
  receive timestamp + `ageMs()`.
- `java/src/client/java/dev/ut/client/webui/WebNaviScreen.java` —
  JSON exposes all new fields (incl. per-dest failReason/favorite/
  recent) in both the null and live branches; `fav` web action.
- `java/src/client/java/dev/ut/client/screen/NaviScreen.java` —
  parity rewrite described above.
- `webui-facet/src/navi-facet.tsx` + rebuilt bundle
  `html/navi-facet.js` (345,561 bytes, esbuild production) +
  `html/navi-facet.html` styles — all web features above, facet
  architecture kept (one data facet, derived facets per leaf).
- `html/navi.html` — plain-JS variant brought to feature parity.
- `webui-facet/smoke-test.mjs` — extended to 29 checks (below).

## Bugs found and fixed along the way
1. **dom-fiber has no `onChange`/`onInput`** (found via smoke test):
   @react-facet/dom-fiber's host config wires only click/auxclick/
   focus/blur/mouse/touch/keydown/keypress/keyup. A React-style
   controlled search input would silently never update. The facet
   page's search now follows `onKeyUp` (value is final by then).
   Worth remembering for any future text input on facet pages.
2. **NaviService state leak**: on dismount, `driveLabels` was never
   removed in `tick`'s no-vehicle branch; also `lastDestinations`
   survived `close`, so a later `go` could act on a list the player
   could no longer see. Both cleaned up (favourites/recents/stats are
   intentionally session-kept).
3. **NaviScreen stale-row risk**: rows were built from one snapshot
   while render read the newest; a shorter new list could have
   indexed out of bounds. New code guards every row access, and rows
   refresh from the same payload they render.

## Verification (what I actually ran)
- **jsdom smoke test: 29 checks, ALL PASS** (3 consecutive full runs;
  one earlier invocation printed 28 PASS lines with no FAIL captured —
  not reproduced since). Covers: initial render, guidance + following
  turn display, facet-driven updates, destination rows, unreachable
  disabled + failure reason text, recent tag, ★ rendering, fav click
  -> cefQuery `fav`, search filter (2 -> 1 rows) and clear, go click,
  reroute banner, arrival banner + label, stale warning appears only
  after silence while driving. The bundle under test is the exact
  `html/navi-facet.js` shipped in the resources.
- **Java parse check**: javac (JDK 21) over all six changed Java
  files — no syntax errors (only the expected missing-classpath
  symbol errors; /tmp/utbuild is gone, so a full type-check was not
  possible from my side — integration's manual build is the real
  gate, as instructed).
- **navi.html inline script**: extracted and `node --check` clean.

## Honest unverified items
- No in-game run: CEF/Rinku rendering of the new facet page, canvas
  map drawing (jsdom has no canvas — draw code is exercised only for
  exceptions via the null-context guard), and the vanilla screen's
  visuals are all unverified in a real client, same as before.
- Guidance math (turn vertices, EMA ETA, arrival radius, reroute
  thresholds: 30° / 25 m growth / 60 m mid-jump / 20 m arrival) is
  code-reviewed but not field-driven; thresholds may want tuning
  after real drives. A route whose waypoints are very sparse could
  merge two close turns into one vertex reading; the 15 m gap rule
  is the mitigation.
- Favourites/recents are session-scoped (in-memory in NaviService,
  cleared by `NaviService.clear()` on world stop). They do NOT
  persist across server restarts — making them persistent would need
  a PersistentState, which is outside my file ownership.
- Reroute detection is heuristic (public-API observables only). A
  replan that only shortens the route without moving its middle is
  not flagged; a false flag is possible if waypoint consumption ever
  shifts the middle point by > 60 m between two snapshots (shouldn't
  happen at road speeds: ~14 m per snapshot at 100 km/h).

## Integration needs
- **None in shared files.** Payload registration is unchanged (same
  IDs; codec is internal to my files). `NaviService.handleAction /
  tick / clear / buildSnapshot` signatures unchanged, so
  UltimateTransportation + PhoneService wiring is untouched.
- Just rebuild: the resources already contain the new
  `navi-facet.js` bundle and both HTML pages; sources for the bundle
  live in `webui-facet/` (rebuild command in the file header of the
  trial report: esbuild, iife, jsx automatic, NODE_ENV production).
- Note for Team P (phone): the phone's navi-adjacent UI, if it reads
  NaviDataPayload, gains the new fields for free; the `fav` action is
  available to any client that can send NaviRequestPayload.
