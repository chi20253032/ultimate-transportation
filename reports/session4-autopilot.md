# Session 4 — Team A (autopilot calculation) report

Scope: `java/src/main/java/dev/ut/road/RoadDriveManager.java` and
`java/src/main/java/dev/ut/phone/RemoteDriveManager.java` only.
Method: full audit of the planner (road A*, terrain A*, route checker,
candidate ladder, fallback/replan machinery) and both drive controllers,
cross-checked against the road physics in VehicleManager (read-only:
its forward block check is centreline sampling, 0.75 m steps, rise
limit ROAD_MAX_STEP = 1.15 — the checker mirrors it correctly, so no
width-sampling was added to the checker; doing so would diverge from
the physics and mass-produce false refusals on walled streets).

Verification done here: both edited files compile cleanly with javac
(--release 21, -proc:none) against the named Minecraft/Fabric
classpath and the session-3 compiled classes of the other mod files
(workdir ~/.utbuild-veh3). Per instructions I did NOT run
manual-build.sh or the server test — the integrator's solo build is
the real gate, and other teams' in-flight API changes (e.g.
VehicleManager) are not reflected in the classpath I checked against.

The replan cap stays REMOVED: no MAX_REPLANS anywhere (grep-verified).
Drives still end only when planning finds no route after exclusions,
retreats and (manned) fallback retarget are exhausted, or the user
stops. The only budgets are per-incident retreat-manoeuvre counts,
which reset after >15 m of real progress — same semantics as before.

## Fixed mistake classes (root cause → fix)

### 1. Destination overshoot — remaining distance was 3D (BOTH controllers)
Root cause: the tick summed the remaining route with
`Vec3d.distanceTo` (3D), but every intermediate waypoint carries
y = 0 while the final waypoint is the destination at its real height
(~64). The last summed segment alone injected 60+ phantom metres
into "remaining" for the entire drive. The braking curve
(sqrt(2·a·s)) therefore believed it always had tens of metres left,
stayed fast until the destination became the current waypoint, and
only then collapsed — the vehicle crossed the 0.45 m parking radius
between ticks at speed and overshot, sometimes repeatedly. In
RemoteDriveManager the same bug disabled its `remaining < 10 / < 4`
approach slowdowns entirely, so taxis arrived at full cruise speed.
Fix: horizontal (hypot dx/dz) accumulation in both ticks.

### 2. Sharpest corners got NO speed limit (manned controller)
Root cause: `curveSpeedLimit` estimates bend radius from three
lookahead samples, but the fix3 lookahead CLAMPS at sharp corners —
both far samples land on the corner point itself, the circumradius
degenerates (bc ≈ 0) and the method reported "no bend". Hairpins and
gate turns — exactly the corners that need slowing — were taken at
full cruise speed, swinging the vehicle wide into whatever stood
beside the opening.
Fix: when the two far samples coincide somewhere that is not the
route end, the corner is capped to crawl speed (3.5 m/s).

### 3. Planning box threw the destination away on longer trips
Root cause: the Planner's box clamp centred the shrunken box on the
START. On trips longer than ~half the 384 cap, the destination fell
outside the scanned area: no road cells near the target existed in
the grid (goal snap found nothing), the terrain goal clamped to the
box edge, and the route degraded to "box edge + one long straight
leg" judged only by the checker.
Fix: the clamp now centres on the box centre (the box is the
start↔destination rectangle plus margin), keeping both endpoints
and the corridor between them inside for every trip up to the cap.

### 4. Roads >~10 m above/below the vehicle were invisible to the planner
Root cause: `scanRoads` anchored its y-window at the vehicle's
height (+6/−10), and the two parking-block scans (destination list,
fallback neighbours) did the same. A hilltop street or a valley road
inside the planning box was never scanned, so the road candidate
silently did not exist for that whole area (and high/low parking
blocks never appeared as destinations).
Fix: all three scans anchor the window at each column's heightmap
top (down at most 24 levels — enough for a road under a canopy or a
low bridge — never shallower than the old window where they overlap).

### 5. Remote drives replanned the identical route forever (taxi wedge loop)
Root cause: RemoteDriveManager's replan called planPreviews with an
EMPTY exclusion set. A taxi whose nose wedged somewhere the
centreline checker passes (a fence corner beside a gate, a body
clip) got the same route back every 4 s: it neither arrived nor
ever gave up — and when a plan from the wedged spot happened to
fail, the drive died at the first obstacle with no attempt to back
out. This is the likely mechanism behind the historical
"taxi parked on a charging spot cannot be picked up" failure: the
departure plan succeeds, the vehicle wedges leaving the spot, and
the remote drive has no escalation at all. (Session 3 fixed the
manned side and added planner escape candidates; the remote side
was left as-is.)
Fix: remote replans now mirror the manned tryReplan — ban the spot
ahead (2.0 m disc + 7×7 cell batch), replan through planRoute with
exclusions, retry once without the newest disc/batch, then a
reverse-out retreat (up to 6 per incident, reset by progress), and
only then finish as unreachable. `RoadDriveManager.Exclusions` was
made public (fields public) so the phone package can pass
exclusions; RemoteDriveManager duplicates the cell-pack formula
verbatim with a comment tying it to the planner's keys.
Also: remote start() now gets a planRoute second chance when
planPreviews refuses (the preview's fixed ±28 m box starves long
pickups; planRoute uses the distance-scaled margin).

### 6. Remote drives cut corners into obstacles (lookahead never got fix3)
Root cause: the manned lookaheadPoint stops at sharp corners since
fix3; the RemoteDriveManager copy was the old plain version, so a
taxi's pursuit arc cut across gate corners and hairpins, sweeping
its nose over the obstacle cell beside the opening.
Fix: ported the corner guard verbatim.

### 7. Stale replan exclusions poisoned later legs of the same drive (manned)
Root cause: bannedCells/bannedDiscs accumulated for the WHOLE drive
while only the counters reset per incident. A long drive that later
returned through the same street or gate was planned around keep-out
discs and banned cells from an old incident — the stale bans
themselves produced spurious detours and "unreachable" results.
Fix: when an incident resets (>15 m of new ground covered), the
exclusions clear together with the counters.
Companion fix: the drop-newest retry in tryReplan only dropped the
newest DISC; the newest 7×7 cell batch — which covers a gate's road
cell just as easily — stayed banned, so those retries kept failing.
The Drive now tracks lastBanCells and the retry lifts it too.

### 8. Escape candidates ended in a straight line (boxed-in starts)
Root cause: tryEscape composed [escape point, destination] as a
straight two-leg route. For a vehicle boxed in by a fence band,
the straight line from ANY nearby escape point crosses the same
band — the gate is the only way through and it is not on a straight
line — so all 8 directions failed even when a road route out
existed. (This is the planner half of the charging-spot start
problem; the remote half is #5.)
Fix: after the straight attempts, each escape direction is also
composed with a real road route from the escape point (nearestCell
→ A* → pathToWaypoints → destination), fully checker-validated.
tryEscape now takes the plan's Exclusions to build the right grid.

### 9. Non-deterministic A* tie-breaking (both searches)
Root cause: both priority queues ordered by f alone; among equal-f
states, heap/insertion artefacts decided which of several equal-cost
routes came back, so the same world state could yield different
routes between runs/plans.
Fix: deterministic (f, then h, then index) ordering in
astarDirAware and terrainAstar — same input, same route, and the
search expands goal-ward on ties.

### 10. No sanity check on routes handed to the steering
Root cause: path simplification can emit the same point twice
(zero-length segments make the lookahead aim at the vehicle's own
position for a tick, producing a spurious turn), and nothing
validated a plan before a drive adopted it.
Fix: new public `RoadDriveManager.sanitizeRoute(wps, target)` —
drops non-finite points (with a log warning) and consecutive
near-duplicates (<0.25 m), guarantees the route ends exactly at the
target. Applied at every adoption point: manned startDrive (normal
+ fallback), tryReplan, retargetFallback, remote start and replan.

## Deliberately NOT changed
- checkRoute stays centreline-only: it mirrors the physics' own
  forward block check exactly (verified in VehicleManager). Adding
  body-width sampling would reject legitimate routes down walled
  streets en masse — the session-2 false-refusal failure mode.
- LEGACY_ASTAR measurement switch left in place (not mine to retire).
- Corridor chunk trimming on very long trips (MAX_TICKET_CHUNKS)
  still drops mid-trip chunks; replans re-centre the corridor on the
  current position, so coverage follows the vehicle. Noted as a
  known limitation, not silently "fixed".

## Integration needs
- None for registration/init. One API visibility change to note:
  `RoadDriveManager.Exclusions` is now `public` with public fields
  (was package-private) — source-compatible for all existing users.
- RemoteDriveManager's failure message for exhausted escalation is
  unchanged ("障害物を避ける迂回路がなく到達できません"), so
  TaxiService wording/logs stay consistent.

## Honest unverified items
- Compile-checked only (see header). NOTHING here was run in-game:
  the overshoot fix, corner crawl cap, box-centre clamp, heightmap
  scan windows, remote exclusion/retreat escalation, escape+road
  composition and sanitizeRoute all need the integrator's build +
  server regression + an in-world pass, ideally re-running the known
  historical repro cases: (a) taxi pickup FROM a parking/charging
  block, (b) fence-with-gate yard, (c) parking arrival overshoot on
  a long road approach, (d) a >200 m trip to a hilltop/valley road
  destination.
- The claim in #5 that the remote wedge loop is the mechanism of
  the historical charging-spot pickup failure is a code-level
  diagnosis, not a reproduced one — the failure string in the field
  report is RemoteDriveManager's, and its old replan had no other
  way to terminate there, but the exact historical world state was
  not replayed.
