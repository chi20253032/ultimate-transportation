# Session 4 — Team T (teleport rescue + autopilot teleport mode)

Scope delivered: (1) buried/stuck last-resort teleport in
`VehicleManager`, (2) the teleport-mode flag, command class and
drive-teleport utility for the integrator to wire into the drive
managers. No entities are used anywhere: a teleport only rewrites the
vehicle's server-side position/speed data, and riders follow through
the existing rider-follow, exactly like the session-3 push-out.

## Files changed / created

- EDITED `java/src/main/java/dev/ut/vehicle/VehicleManager.java`
  (stuck-recovery area only, plus two imports and the `resetState`
  counter clears):
  - `tickStuckRecovery`: a failed push-out / separation now calls
    `registerRecoveryFailure(...)`; successes call
    `clearStuckBookkeeping(...)`. End of the per-vehicle loop keeps a
    continuous-stuck clock (`stuckTotalTicks`) that only runs while
    the vehicle is buried or wedged right now.
  - `unstick` (U key): failed presses on a provably stuck vehicle are
    counted; the 3rd consecutive failure escalates to the teleport.
  - New methods: `registerRecoveryFailure`, `tryTeleportRescue`,
    `findTeleportLanding` (public), `landingAt`, `teleportSpotFree`,
    `applyTeleport` (public), `clearStuckBookkeeping`.
- NEW `java/src/main/java/dev/ut/vehicle/TeleportRescue.java` —
  public facade for the drive managers (see hook spec below).
- NEW `java/src/main/java/dev/ut/vehicle/TpModeSettings.java` —
  per-player teleport-mode flag, default OFF, static API
  `isEnabled(UUID)` / `setEnabled(UUID, boolean)` / `clear(UUID)`.
  Runtime-only (not persisted; resets to OFF on server restart —
  same treatment as other session-scoped settings in this mod).
- NEW `java/src/main/java/dev/ut/vehicle/TpModeCommand.java` —
  `/ut tpmode on|off` (no argument prints the current state).

## Task 1 — buried-vehicle last-resort teleport (design)

Escalation fires only when ALL of these hold (constants at the top
of the session-4 block in VehicleManager, all commented):

- `FAILED_RECOVERIES_BEFORE_TELEPORT = 3` consecutive automatic
  recovery attempts (push-out or separation) have failed, AND
- `MIN_STUCK_TICKS_BEFORE_TELEPORT = 60` ticks (3 s) of continuous
  proven stuck state (buried per the existing sample test, or deep
  vehicle overlap). Because attempts run every 15 ticks and the
  stuck clock is read before the current tick's increment, the
  effective trigger for a pure burial is ≈5 failed push-outs over
  ≈3.7 s — i.e. comfortably beyond any transient frame.
- The vehicle is NOT owned by an active autopilot drive
  (`RoadDriveManager.isDriving` / `RemoteDriveManager.isActive`):
  driven vehicles are the drive managers' responsibility (their own
  escalation + the opt-in teleport mode below), and a rescue firing
  under a running drive would fight it. While a drive owns the
  vehicle the failure counter is cleared, so escalation re-arms
  cleanly when the drive ends.

Landing search (`findTeleportLanding`, rescue mode): straight up at
the same x/z first (0.5 m steps to `RESCUE_LIFT_MAX = 16` m), then
expanding horizontal rings (radius 2 m steps to
`RESCUE_SEARCH_RADIUS = 24` m, 16 directions), each column tried at
its ground surface first, then at fixed lifts/drops. Every candidate
must pass the SAME spot test the push-out uses
(`recoverySpotFree`: no blocks inside the body box, no other vehicle
there, solid ground below for road vehicles) plus a chunk-loaded
check. Rail vehicles only ever lift straight up (their x/z belongs
to the route). On success `applyTeleport` revalidates the landing,
moves the vehicle, zeroes speed/throttle, applies the brake, clears
all stuck counters, and notifies riders via the existing
`notifyAboard` action-bar path plus the phone notice log
(`NotifyLog.push`). If no landing exists, the failure cycle restarts
so the cheap push-out keeps retrying instead of re-running the full
scan every 0.75 s.

Manual U key: same escalation with
`MANUAL_UNSTICK_FAILURES_BEFORE_TELEPORT = 3`. The player is told
how many presses remain ("あとN回押すとテレポート復旧を試みます"),
and a press on a vehicle that is not stuck resets the count, so the
escalation can only build on a provably trapped vehicle. Manual
escalation is not blocked by an active drive (the driver pressing U
is explicitly asking for help); it uses the same rescue search.

Never during normal driving: both paths are reachable only from the
stuck detection / a stuck-confirmed key press, and a moving vehicle
is by definition not buried under the sample test.

## Task 2 — autopilot teleport mode (flag + utility, wiring = integrator)

### Registration the integrator must add (one line)

In `UltimateTransportation.java`, immediately after line 363
(`CommandRegistrationCallback.EVENT.register(UtCommands::register);`):

```java
CommandRegistrationCallback.EVENT.register(TpModeCommand::register);
```

with `import dev.ut.vehicle.TpModeCommand;` at the top. Brigadier
merges the second `ut` literal's children, so `/ut tpmode` appears
alongside the existing subcommands. (Optional, not required: also
mention `/ut tpmode` in the `/ut help` text owned by Team P.)

### Utility API (TeleportRescue)

```java
public static Vec3d findDriveLanding(ServerWorld world, VehicleState v, Vec3d destination)
public static boolean applyDriveTeleport(MinecraftServer server, VehicleState v, Vec3d landing)
public static final double MAX_DRIVE_TELEPORT_DISTANCE = 48.0
```

`findDriveLanding` steps from the vehicle toward the destination
(3 m, then every 2 m, up to 48 m; lateral offsets 0, ±2, ±4, ±8 m),
validates each candidate with the same footprint/ground/vehicle/
chunk checks as the rescue, and returns the FIRST fit that is
strictly closer to the destination than the current position — by
construction "just past the impassable section". Returns null when
nothing sane exists. `applyDriveTeleport` revalidates, moves the
vehicle (speed/throttle zeroed, brake on, stuck counters cleared)
and notifies riders (action bar + phone notice log). The mode check
itself is `TpModeSettings.isEnabled(playerUuid)`.

### Hook specification for Team A's files (exact decision points)

General rule for both managers: call the hook ONLY at the points
where the drive is about to end in failure because planning is
exhausted — never earlier, never on a successful replan/fallback —
and ONLY when the drive's requesting player has teleport mode ON
(RoadDriveManager: the driver who started the drive; RemoteDrive:
the player who requested the pickup/drive — use the UUID the Drive
already stores for its completion notifications). On a successful
teleport the drive must: set waypoints by replanning from the
landing point (call the manager's existing replan entry with the
vehicle at its new position; if that replan somehow still fails,
end the drive with the usual failure message), reset
`stuckSeconds`/stuck bookkeeping, and notify the player that a
teleport hop was used. On `findDriveLanding == null` or
`applyDriveTeleport == false`, fall through to the existing failure
ending unchanged.

1. `road/RoadDriveManager.java` — the two stuck-drive endings
   (line numbers as of session-4 start; match by the notify text):
   - Site A (≈ line 2521–2526): `if (tryReplan(...)) { ... } else if
     (d.fallbacksUsed < 2 && retargetFallback(server, d, v)) { ... }
     else { notify(server, d, "自動運転を終了しました（障害物を避ける迂回路がなく到達できません）: " + d.label); ... }`
   - Site B (≈ line 2695–2711): the same tryReplan →
     retargetFallback → failure-notify chain in the second stuck
     handler.
   At both sites, insert the teleport attempt between the
   retargetFallback branch and the failure ending:
   `else if (tryTeleportHop(server, d, v)) { /* drive continues */ }`
   where `tryTeleportHop` (new private helper in RoadDriveManager)
   does: mode check → `TeleportRescue.findDriveLanding(world, v,
   d.dest.target())` → `TeleportRescue.applyDriveTeleport(server, v,
   landing)` → replan from the new position into `d.waypoints`
   (reuse `planRouteInternal(world, v.position, d.dest, v.uuid,
   new Exclusions(), 0)`; on `!reachable()` return false) → reset
   `d.wpIndex = 0; d.stuckSeconds = 0; d.verticalWaitSeconds = 0;`
   → notify the driver "通行できない区間をテレポートで通過しました".
   Also apply the same insertion at any start-of-drive refusal that
   ends with 到達できません for an already-seated driver drive, if
   Team A's session-4 rework keeps such a path (start failures have
   no stuck state, so this is optional and was not present as a
   distinct site in the current code).
2. `phone/RemoteDriveManager.java` — the stuck branch (≈ line
   228–240): `if (replan(server, d, v)) { ... } else { v.throttle =
   0; v.brake = 1.0; finish(d, false, "障害物を避ける迂回路がなく到達できません"); ... }`.
   Insert before the failure ending: if teleport mode is ON for the
   requesting player and `TeleportRescue.findDriveLanding(world, v,
   <the drive's destination Vec3d>)` returns a landing and
   `applyDriveTeleport` succeeds, then replan from the landing
   (the manager's existing `replan(server, d, v)` reads the vehicle
   position fresh, so calling it once more after the teleport is
   sufficient), reset `d.stuckSeconds = 0`, and continue the drive
   instead of finishing it.

## Honest unverified / limitations

- NOT compiled or run by Team T (per session rules the integrator
  builds solo). The code was written against the exact existing
  signatures in this tree (`recoverySpotFree`, `sampleGround`,
  `RoadDriveManager.isDriving`, `RemoteDriveManager.isActive`,
  `NotifyLog.push`, Brigadier patterns copied from UtCommands) and
  re-read for consistency, but the first real compile is the
  integrator's.
- The in-game behaviour (burial deep enough to defeat the push-out,
  teleport firing, riders carried) is unverified until the
  integrator's client test.
- Known edge: in the overlap path, failures are counted on the
  separation "mover"; if the mover is a consist follower, its own
  stuck clock never advances (followers are skipped by the recovery
  loop), so that specific pair shape escalates only via the head's
  counters or a manual U press. Safe (no false teleports), just
  slower.
- `TpModeSettings` is runtime-only; persisting it per player across
  restarts would need a PersistentState and is left as future work.
- Taxi/remote drives have no seated driver; whose mode flag governs
  them is the requesting player's, as specified above — the
  integrator/Team A make the final call at wiring time.
