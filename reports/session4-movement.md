# Session 4 — Team M (movement smoothness) report

Scope: vehicle movement looking かくかく (stuttery), both for watchers and riders.
Files owned: ClientVehicleStore, VehicleRenderer, RiderViewSmoother,
VehicleSyncPipeline, VehicleSyncPayload. Only ClientVehicleStore was changed;
the others were diagnosed and deliberately left alone (reasons below).

## Root causes found (in the old ClientVehicleStore)

The old scheme kept exactly two snapshots (previous/current) and a playback
clock that advanced in real time, capped at the newest snapshot's arrival:

1. **Speed pulsing.** The lerp denominator was the RAW last arrival interval.
   A snapshot arriving 30 ms late stretched the next segment to 130 ms; the
   following one (cadence catching up) compressed it to 70 ms. Vehicles
   visibly surged and sagged at the 10 Hz cadence.
2. **Forward jumps.** When a snapshot arrived while the clock was still
   mid-segment (the normal case right after a late one), the rendered
   position jumped straight to the new snapshot point, skipping the unplayed
   remainder of the old segment. Alternating lag → jump is the classic
   かくかく pattern and matches the user report.
3. **Freeze on late snapshots.** The clock was capped at the newest arrival
   with no extrapolation, so any lateness froze the vehicle in place until
   the next snapshot landed.
4. **In-place map mutation race.** `apply()` did `previous.clear()` +
   `putAll()` on maps the render thread reads concurrently. A render frame
   landing mid-replacement saw no previous entry and stepped that vehicle
   directly to its newest position for one frame — an intermittent
   single-frame jump.
5. **Teleports were interpolated.** Nothing distinguished travel from
   relocation: an unstuck recovery / admin TP segment was lerped like any
   other, sweeping the vehicle across the intervening space. (Session 4
   adds more teleports — Team T — so this mattered now.)
6. **Clock drift at low FPS.** The old clock accumulated per-frame dt
   (clamped to 100 ms), so below ~10 FPS playback fell behind real time
   and then snapped forward via the floor clamp.

Checked and NOT a problem: the payload carries full double positions
(no quantization/rounding anywhere in VehicleSyncPayload's codec), yaw
already interpolated on the shortest arc, and the server broadcast
cadence is a steady every-2-ticks (10 Hz).

## The fix (ClientVehicleStore rewritten)

Per-vehicle, arrival-stamped snapshot history (last 8, ~0.8 s) and a
**fixed playback delay**: render time = `now − delay`, where delay is
1.5× an EMA-smoothed estimate of the snapshot interval, clamped to
[100, 300] ms (nominal: ~150 ms).

- Playback time is a pure function of the wall clock, computed once per
  frame in `advanceFrameClock()` and shared by the renderer, the RT
  bridge and the rider smoother, so all consumers sample the same
  instant. Snapshot arrivals never disturb it — they only append
  future segments — and adjacent segments share an endpoint, so
  segment boundaries are continuous by construction. Causes 1, 2, 6
  are eliminated structurally, not tuned around.
- **Underrun extrapolation:** if playback runs past the newest entry,
  the last segment's velocity is extrapolated for at most 45 ms (and
  at most 40% of that segment's duration) instead of freezing
  (cause 3). Braking is already reflected in the last segment's
  velocity, so overshoot on a stop is second-order small.
- **Snap segments:** on arrival, a segment is flagged as a teleport
  when the distance exceeds plausible travel for the reported speeds
  (`max(24 m, speed × dt × 3 + 10 m)` — a full-speed maglev segment
  thresholds near 50 m), when the heading swings >120°, or when the
  definition changes. Flagged segments render as an instant snap,
  never a sweep (cause 5). This is exactly the hook Team T's
  teleport-to-safety needs: nothing else has to change for teleports
  to look correct.
- **Atomic publication:** current/previous maps are built fresh and
  swapped by reference, never mutated in place (cause 4). Despawned
  vehicles lose their history in the same apply, so a UUID can never
  resurrect a stale segment.
- Discrete state (doors, lights, speed, riders…) is now taken from
  the active segment's NEWER endpoint instead of the global newest
  snapshot, so it changes in step with the rendered motion.
- Public API is unchanged (`apply / advanceFrameClock / clear / all /
  get / previous / interpolated`); no caller needed edits.

### Behaviour preserved (do not regress)

- Rider camera placement (RiderViewSmoother) consumes the same
  `interpolated()` transform, so rider and vehicle stay glued — now
  with the same smoothing as external viewers. The seat-offset math
  and its pitch/yaw rotation conventions were re-verified against the
  renderer's matrices and left untouched, as was the server-side
  yaw-follow (vehicle yaw delta over mouse-look offset).
- Shortest-arc yaw interpolation retained, including under
  extrapolation.

### Trade-off, stated honestly

Everything now renders ~150 ms behind the server's true state (the
standard source-engine-style interpolation delay). Rider and vehicle
share the delay, so riding feels identical in relative terms; the
cost is a small input-to-visual latency when driving manually. This
is the accepted price for jitter-free motion at a 10 Hz sync rate.

## Files diagnosed, not changed

- **RiderViewSmoother.java** — its per-frame seat placement was sound;
  the jitter it showed came from the store clock it consumed. Seat
  transform conventions re-verified against VehicleRenderer's matrix
  composition (road pitch rotation and yaw rotation both match).
- **VehicleRenderer.java** — consumes `interpolated()` per vehicle;
  door/prop animations use their own dt and were not a stutter
  source. No change needed.
- **VehicleSyncPayload.java** — full-double positions, no
  quantization. No change.
- **VehicleSyncPipeline.java** — pure capture/build split is correct
  as-is. No change.

## Integration needs (files NOT owned by Team M)

- **VehicleManager.broadcastAll (async path, ≥32 vehicles):** a
  worker-built snapshot is only delivered on the NEXT broadcastAll
  call, adding up to one full broadcast cycle (~100 ms) of extra,
  variable latency, and a not-yet-done build skips the cycle
  entirely (a ~200 ms gap). The client's new buffer absorbs most of
  this, but the integrator may want to deliver the async build via
  `server.execute(...)` as soon as its future completes, or raise
  SYNC_ASYNC_MIN_VEHICLES. Not changed here (file not owned).

## Verification

- Targeted javac (build classpath, --release 21) of all five owned
  files: **zero errors in Team M files**; all five class outputs
  produced. (The same compile surfaced in-progress errors in Team N's
  NaviService and Team C's storage classes — other teams' files,
  mid-edit, not Team M's concern.)
- Per instructions, the full build and server test are the
  integrator's solo step and were NOT run by Team M.

## Honest unverified items

- Visual smoothness is not directly measurable in this headless
  environment: the fix is verified by construction and compilation,
  not by an in-world side-by-side recording. A client boot + world
  join screenshot pass by the integrator would confirm no regression
  in the render path (the store's public API is unchanged, so risk
  is low).
- The ~150 ms playback delay's feel while manually driving (vs. the
  old ~100 ms one-interval delay) can only be judged by playing.
- Known minor, pre-existing, not fixed: for the first snapshot cycle
  after boarding (≤100 ms) the rider list may not yet include the
  player, so the camera follows the server's raw 20 Hz teleports for
  a few frames before the smoother takes over.
