# ULTIMATE TRANSPORTATION — Horizon (Rust) parity with the Java edition

Status per feature: **ported** (same logic in ut-core, with tests),
**partial** (core logic present, platform/adapter side or a sub-case
missing), **not portable** (the feature is Java-client technology
with no counterpart in a logic core — recorded, not silently
dropped).

Last updated: session 5 (Team R). The entity-free principle holds
throughout: vehicles are data (`VehicleState`); nothing in ut-core
or the adapter spawns a game entity.

## 2.1.0 (2026-12-31)

| Java feature | Status | Rust home |
|---|---|---|
| Ring lines: a laid line that closes, with trains running round it | ported | `track::ring_curve` (checked against numbers of the Java `TrackCurve`), `network::RouteLine::into_ring`, `ring::RingService` |
| Paint and words on the signs | ported | `vehicle::VehicleState::set_paint`, `set_sign` (data only; drawing them is the renderer's) |
| Seats and drives after rejoining | ported | `rides::RideMemory` |
| Lamps that switch themselves at night, lit cabins, beams | not ported | the platform knows the light at a place; drawing is the renderer's |
| Branch lines, and crossings on the level where trains take turns | not ported | one line's trains know nothing of another's yet |
| Vehicles as items, recipes, vehicles in the Nether and the End | not portable | the platform's business; `VehicleState` has no world |
| Fixed: place on a sloping line | — | `RouteLine::arc_of` measured level distances on a line whose arc counts the slope, and ignored the height where a track crosses itself |

## 2.0.0 (2026-12-30)

| Java 2.0.0 feature | Status | Rust home |
|---|---|---|
| Lines laid point by point | ported | `track::curve`, `track::line`: checked against numbers of the Java `TrackCurve`; the result is an ordinary `RouteLine`, so signals, boards and the autopilot take it |
| Traffic lights | ported | `roadside::aspects` |
| Level crossings | ported | `roadside::TrainOnLine::closes`, `roadside::speed_to_stop_in` |
| Helicopter | ported | `flight::step_helicopter`; rotor and skids in `ut-render` |
| Panorama express, shinkansen car | ported | common definitions, colors in `ut-render` |

## Ported (session 5)

| Java feature | Rust home | Notes |
|---|---|---|
| Autopilot mistake class 1 — horizontal-only distances | `roadnav::horizontal_distance`, follower | The follower already measured horizontally; the helper now pins the rule. |
| Class 2 — corner speed caps | `roadnav::curve_speed_limit` | Coincident far points → crawl 3.5 m/s (same value). Ordinary bends: circumradius over vehicle→waypoint→next with a 2.2 m/s² lateral budget (adaptation: Java estimates from steering lookahead samples; ut-core steers waypoint-to-waypoint, so the same circumradius is taken over the follower's own triangle). |
| Class 5 — replan escalation (ban / drop-ban / retreat) | `roadnav::ReplanEscalation` + `RoadGrid::astar_ex` + `Exclusions` | Disc 2.0 m + 7×7 cell batch per ban, newest-ban lift retry, ≤6 retreats per incident. Previously the Rust road side had NO escalation at all. |
| Class 7 — exclusions clear on incident reset | `ReplanEscalation::note_progress` | >15 m of real progress clears counters AND exclusions together. |
| Class 9 — deterministic A* tie-breaking | `RoadGrid::astar_ex` | Open list ordered (f, h, insertion index); the old f-only heap order is gone. |
| Class 10 — route sanitising | `roadnav::sanitize_route` / `sanitize_points` | Non-finite dropped, consecutive <0.25 m duplicates dropped, route ends exactly at target; `RoadAutopilot::new` sanitises its road points. |
| Teleport rescue escalation (session 4 Team T) | `rescue::StuckTracker`, `rescue::find_rescue_landing` | Same thresholds: ≥3 consecutive failed recoveries AND ≥3.0 s continuously proven stuck; manual escalation after 3 failed presses on a provably stuck vehicle. Landing search: straight up 0.5 m steps to 16 m, then rings to 24 m; rail lifts only. The spot test is a platform closure (same test as push-out). |
| Autopilot teleport mode `/ut tpmode` (default OFF, per player) | `rescue::TpModeSettings`, `rescue::find_drive_landing` | Runtime-only per-player flags. Drive landing: steps toward the destination to max 48 m, lateral 0/±2/±4/±8, first fit strictly closer. Core logic only — the adapter consults it where its drives exhaust planning. |
| Vehicle chest (session 4 Team C) | `storage::ChestStore`, `VehicleChest`, `can_open_storage` | 27 slots per vehicle uuid, JSON persistence, removal returns contents for the on-the-spot drop. Open rule identical (aboard, or within length/2 + 8 m; locked road vehicle needs its key). Item stacks are (id, count, opaque tag) — ut-core has no item registry. |
| SNS (session 5 Team S design, pass-2 reconciled) | `sns::SnsStore` | Unlimited history (the Java cap was removed by user directive), per-player unique likes (a set, toggle), text trimmed + truncated to 140 chars, author-only delete, newest-first paged timeline with a newest-50 feed window, JSON persistence. Platform-side remainders are listed under divergences below. |
| Navi guidance math (session 4 Team N) | `navi::guidance`, `EtaEstimator`, `route_visibly_changed`, `drive_arrived` | Next turn = first vertex ≥4 m ahead with ≥30° bearing change; following turn only if ≥15 m later, else arrival; ETA = EMA speed (0.65/0.35) blended to 60%-of-top-speed while EMA <1.5 m/s; reroute = remaining +25 m or midpoint jump >60 m; arrival = drive ends within 20 m, not a manual stop. Favourites/recents are phone-UI state in Java and stay platform-side here too. |
| Movement smoothing (session 4 Team M) | `smoothing::PlaybackBuffer` | Arrival-stamped history (8), fixed playback delay = 1.5× EMA interval clamped [100, 300] ms, underrun extrapolation ≤45 ms and ≤40% of segment, snap segments (distance > max(24 m, speed·dt·3 + 10 m), yaw swing >120°, definition change), shortest-arc yaw. Clock-explicit so the adapter's client side can drive it deterministically. |
| Taxi service + return behaviour (session 2 + bug-fix round) | `taxi::TaxiService` | Phases Idle/ToPickup/Waiting/ToDestination/Returning; return = nearest reachable parking → home → release on spot; re-boarding during return rejoins; waiting timeout triggers the same return. The drives themselves run on `roadnav::RoadAutopilot` (already ported). |
| Parking/charging (session 3 merged block) | `roadnav::charge_step` | Updated to the session-3 rule: the parking block alone charges (verified in Java 20%→100% on parking alone). The `charger_near` parameter is retained for adapter source compatibility and no longer gates. |
| Vehicle definitions | `common/vehicle-definitions.json` via `TransportWorld` | All 11 definitions load, including `ut:taxi` (the definitions test was still asserting the pre-taxi count of 10 — fixed). |

## Partial

| Feature | State |
|---|---|
| Class 3 — planning box centred on the box centre | Platform-side: ut-core's planner works on the adapter-supplied `RoadGrid`, so there is no scan box in core to mis-centre. The adapter owns scan anchoring when it builds the grid. |
| Class 4 — heightmap-anchored scans | Same: block scanning is the adapter's job; core consumes the finished grid. |
| Class 6 — lookahead corner guard | Structurally not applicable: the Java bug was its lookahead steering snapping to a far sample; ut-core's follower steers waypoint-to-waypoint. The safety goal (don't swing wide at corners) is covered by `curve_speed_limit` + the arrival slowdowns. |
| Class 8 — escape + road composition | Building blocks ported (`astar_ex` with exclusions composes escape and road plans); the composed two-stage drive driver lives in the platform's drive management, as in Java. |
| Adapter wiring of the new core modules | `rescue`, `storage`, `sns`, `navi`, `smoothing`, `taxi` are core-complete with tests. The Horizon adapter (a prototype over a changing mod API) does not yet call them — same status the earlier ports (traffic, flight, marine) had when they landed in core first. |

## Not portable (by architecture)

| Java feature | Why |
|---|---|
| FSR 1 upscaling (F9 / `/utgfx fsr`) | A Minecraft Java client render-pipeline mod (framebuffer mixins). Horizon renders through its own engine; there is no framebuffer hook in the adapter design. |
| UT frame generation (F10 / `/utgfx fg`) | Same: Java-client frame presentation (camera reprojection between presented frames). No counterpart in a logic core. |
| Web UI backends (Rinku default, in-house JCEF, original MCEF) | Java-client CEF embedding. The phone/navi DATA the pages display is core-side and ported (navi guidance, SNS store, taxi state); the HTML/CEF presentation layer is not. |
| OreUI strengthening | Mojang's Bedrock UI framework surface; the Horizon adapter has no OreUI runtime. |
| Photoreal vehicle rendering | ut-render describes box-part models from the shared definitions (`model_parts`); texture/material pipelines are the Java client's renderer work. Model part data itself is shared and current (all 11 vehicles). |
| Iris (shadow mod) compatibility | A Java-client shader-mod interop concern; nothing to interop with on the Horizon side. |

## Assumptions / divergence risks (session 5)

* **SNS model**: reconciled with Team S's final design
  (`reports/session5-sns.md`) plus the integration change in
  pass 2. Aligned in core: history unlimited (the original
  200-post cap and Java's own `MAX_POSTS` were both removed by
  user directive, 2026-11-22), text cap 140 chars with Java's
  trim-then-truncate behaviour (not rejection), per-player
  unique toggle likes, author-only delete, and the newest-50
  feed window (`MAX_FEED_SHOWN`) as a display limit only.
  Remaining differences are platform-side by construction, not
  pending core work: (1) in Java the author identity is taken
  from the server connection object and never from the payload —
  the core cannot hold a connection, so it accepts the
  platform-supplied author id and validates only that it is
  non-empty; the adapter must pass the acting player's own id.
  (2) Java's 1-post-per-5-s rate limit lives in `SnsService` as
  a runtime map checked against the server's real-time clock —
  the core never reads a clock, so enforcement belongs to the
  platform/adapter (it can compare platform-supplied post
  timestamps if it wants the rule in core terms later).
  (3) Java broadcasts a refreshed phone payload to other online
  players after each mutation; broadcasting is transport, owned
  by the adapter.
* **Taxi waiting timeout**: 60 s (`taxi::WAITING_TIMEOUT_S`). The
  Java value was not recoverable from its reports; the ported part
  is the behaviour (timeout → same return as completion).
* **Curve lateral-acceleration budget**: 2.2 m/s²
  (`roadnav::CURVE_LAT_ACCEL_MPS2`), chosen so a 90° corner on a
  ~3 m circumradius caps at ≈2.5 m/s, in line with the Java crawl
  behaviour. The coincident-samples crawl (3.5 m/s) is the Java
  value verbatim.
