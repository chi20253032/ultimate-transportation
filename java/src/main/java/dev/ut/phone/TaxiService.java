package dev.ut.phone;

import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Taxi dispatch (improvement session 2, team C).
 *
 * A taxi is an ordinary road vehicle (definition {@code ut:taxi}) that
 * exists only as server-side data and is drawn by the client renderer,
 * like every other vehicle in this mod. Calling one works as follows:
 *
 *  1. The nearest free taxi (no riders, not driving) is sent to the
 *     caller with {@link RemoteDriveManager} — the shared route
 *     planner computes the route, the taxi drives itself over.
 *  2. If no taxi exists in the world yet, one is spawned on reachable
 *     ground near the caller (up to {@link #MAX_TAXIS} taxis total)
 *     and then sent the same way. This spawn fallback is deliberate:
 *     it keeps /ut taxi and the phone useful in a fresh world.
 *  3. On arrival the taxi waits with its doors open. The caller boards
 *     it — taxis are never locked, so no key is needed. The ride
 *     destination is picked in the smartphone's taxi tab (the session
 *     holds the destination list and the chosen entry), and holding
 *     the taxi-start key for 0.5 s starts the ride: the server runs
 *     the normal road autopilot to the chosen destination with the
 *     passenger as its bookkeeping driver. While aboard a taxi the
 *     passenger cannot drive or reconfigure the vehicle (enforced
 *     server-side in the input/action receivers).
 *  Pickup-leg robustness (2026-12-15 improvement, item 6): the
 *  pickup target is not frozen at call time. If the caller moves
 *  more than {@link #RETARGET_MIN_MOVE_M} from the target while the
 *  taxi is en route (or walks far away from a waiting taxi), the
 *  taxi is re-dispatched to the caller's current position. Boarding
 *  while the taxi is still approaching completes the pickup instead
 *  of cancelling the session, and a progress watchdog re-dispatches
 *  a pickup whose drive ended without a callback or made no
 *  progress, so a session can no longer sit in TO_PICKUP forever.
 *  The phone status line shows the live distance / rough ETA.
 *
 *  4. When the caller gets out (after a ride or mid-ride), the
 *     session ends and the taxi drives ITSELF back: to the nearest
 *     reachable parking block, or — when no parking block can be
 *     reached — to the spot it was dispatched from, and only when
 *     that fails too does it stay where it is. A taxi whose caller
 *     never boards within the wait timeout returns the same way.
 *     Once parked, it is a free taxi again and can be called anew.
 *
 * Sessions are runtime-only state (like autopilot drives): a server
 * restart forgets who called which taxi, but the taxis themselves are
 * ordinary persisted vehicles.
 */
public class TaxiService {
    public static final TaxiService INSTANCE = new TaxiService();

    public static final String TAXI_DEF = "ut:taxi";
    /** Cap on taxis that dispatch will spawn into a world. */
    private static final int MAX_TAXIS = 3;
    /** How long an arrived taxi waits for its caller before giving up. */
    private static final long WAIT_TIMEOUT_MS = 300_000;
    /** Safety net: a return trip that takes longer is abandoned. */
    private static final long RETURN_TIMEOUT_MS = 300_000;
    /** Radius of the supplementary parking-block scan (see below). */
    private static final int PARKING_SCAN_RADIUS = 160;
    /** Caller moved this far from the pickup target: re-dispatch. */
    static final double RETARGET_MIN_MOVE_M = 12.0;
    /** Do not re-plan the pickup more often than this. */
    static final long RETARGET_COOLDOWN_MS = 5_000;
    /** Caller this far from a waiting taxi: it follows (re-dispatch). */
    static final double WAITING_FOLLOW_DIST_M = 24.0;
    /** No pickup progress (taxi moved < 2 m) for this long: restart. */
    static final long PICKUP_STUCK_MS = 120_000;
    /** Watchdog re-dispatch budget before the taxi gives up/returns. */
    static final int MAX_PICKUP_RESTARTS = 3;

    private enum Phase {TO_PICKUP, WAITING, IN_SERVICE, RETURNING}

    private static final class Session {
        final UUID taxiUuid;
        final UUID callerUuid;
        Phase phase = Phase.TO_PICKUP;
        long phaseSinceMs = System.currentTimeMillis();
        /**
         * Destination candidates for the ride (parking blocks, stations,
         * structures), computed from the taxi's position when it arrives
         * at the pickup point and again after each ride. Null until the
         * taxi has arrived somewhere.
         */
        List<RoadDriveManager.Destination> destinations;
        /** The caller's chosen ride destination, picked in the phone. */
        RoadDriveManager.Destination chosen;
        /** True while a passenger ride (road autopilot) is running. */
        boolean rideDriving;
        /**
         * Where this taxi was when it was dispatched (its spawn spot
         * when dispatch created it): the return trip's fallback
         * target when no parking block can be reached.
         */
        Vec3 homePos;
        /** True once the return drive has actually been started. */
        boolean returnStarted;
        /** True once the return has fallen back to the home spot. */
        boolean returnTriedHome;
        /** True when the running/finished return targets the home spot. */
        boolean returnViaHome;
        /** When the return phase began (safety timeout). */
        long returnSinceMs;
        /** Current pickup target (updated when re-dispatched). */
        Vec3 pickupTarget;
        /** Last pickup (re)dispatch time, for the cooldown. */
        long lastDispatchMs;
        /** How many times the pickup was re-targeted to a moved caller. */
        int retargets;
        /** Watchdog: where the taxi last demonstrably made progress. */
        Vec3 progressPos;
        /** Watchdog: when it last made progress. */
        long progressSinceMs;
        /** Watchdog re-dispatches used for this pickup. */
        int pickupRestarts;
        /** True once the caller was told a stranger boarded. */
        boolean strangerNotified;

        Session(UUID taxiUuid, UUID callerUuid) {
            this.taxiUuid = taxiUuid;
            this.callerUuid = callerUuid;
        }
    }

    /** Sessions by caller. */
    private final Map<UUID, Session> byCaller = new HashMap<>();
    /** Sessions by taxi vehicle. */
    private final Map<UUID, Session> byTaxi = new HashMap<>();

    private TaxiService() {
    }

    // ------------------------------------------------------------------
    // Calling a taxi
    // ------------------------------------------------------------------

    /**
     * Dispatch a taxi to the player. Returns the user-facing result
     * message (also recorded in the player's phone notifications).
     */
    public String callTaxi(MinecraftServer server, ServerPlayer player) {
        UUID me = player.getUUID();
        Session existing = byCaller.get(me);
        if (existing != null) {
            return switch (existing.phase) {
                case TO_PICKUP -> "タクシーはすでにあなたの場所へ向かっています。";
                case WAITING -> "タクシーはすでに到着して待っています。近くのタクシーに乗ってください。";
                case IN_SERVICE -> "タクシーに乗車中です。";
                case RETURNING -> "タクシーは駐車場へ帰る途中です。着くまで待ってください。";
            };
        }
        ServerLevel world = server.overworld();
        if (world == null) return "タクシーを呼べません（ワールドが見つかりません）";
        if (player.level() != world) {
            // Taxis drive in the overworld; dispatching to the same
            // coordinates in another dimension would send the taxi
            // to a place the caller is not.
            return "タクシーはオーバーワールドでのみ呼べます。";
        }

        VehicleState taxi = nearestFreeTaxi(player.position());
        boolean spawnedHere = false;
        if (taxi == null) {
            if (countTaxis() >= MAX_TAXIS) {
                return "現在対応できるタクシーがありません（すべて使用中です）。";
            }
            Vec3 spot = findSpawnSpot(world, player.position());
            if (spot == null) {
                return "タクシーを呼べません（近くにタクシーを配置できる場所がありません）。";
            }
            double yaw = Math.toDegrees(Math.atan2(
                    -(player.position().x - spot.x), player.position().z - spot.z));
            taxi = VehicleManager.INSTANCE.spawn(TAXI_DEF, spot, (float) yaw);
            if (taxi == null) return "タクシーを呼べません（車両定義が見つかりません）。";
            VehicleManager.INSTANCE.broadcastAll();
            spawnedHere = true;
        }
        // Taxis are public vehicles: never locked, no key needed.
        taxi.locked = false;

        Session session = new Session(taxi.uuid, me);
        // The return trip's fallback target: where this taxi was
        // when it was dispatched (for a fresh spawn, the spawn spot).
        session.homePos = taxi.position;
        session.progressPos = taxi.position;
        session.progressSinceMs = System.currentTimeMillis();
        // Register before dispatching so the completion callback
        // (and the tick watchdog) can always find the session.
        byCaller.put(me, session);
        byTaxi.put(taxi.uuid, session);
        String lastResult = tryDispatchPickup(server, session, taxi,
                player.position());
        if (lastResult == null) {
            double dist = taxi.position.distanceTo(player.position());
            String msg = (spawnedHere
                    ? "タクシーを手配しました。あなたの場所へ向かっています。"
                    : "タクシーがあなたの場所へ向かっています。")
                    + String.format("（距離 約%.0fm、到着まで約%d秒）",
                            dist, etaSeconds(dist));
            NotifyLog.push(me, msg);
            return msg;
        }
        removeSession(session);
        if (spawnedHere) {
            // The freshly spawned taxi cannot reach the player at all;
            // do not leave a stranded taxi behind.
            VehicleManager.INSTANCE.remove(taxi.uuid);
        }
        String msg = "タクシーが到着できません: " + lastResult;
        NotifyLog.push(me, msg);
        return msg;
    }

    /**
     * Start (or restart) the pickup drive toward {@code around}:
     * the exact spot first, then nearby offsets — the planner
     * refuses a target the vehicle cannot physically reach (e.g.
     * the player is standing on a roof). Returns null on success,
     * else the planner's last refusal message. Caller must have
     * cancelled any previous remote drive for this taxi.
     */
    private String tryDispatchPickup(MinecraftServer server, Session s,
                                     VehicleState taxi, Vec3 around) {
        List<Vec3> targets = new ArrayList<>();
        targets.add(around);
        targets.add(around.add(4, 0, 0));
        targets.add(around.add(-4, 0, 0));
        targets.add(around.add(0, 0, 4));
        targets.add(around.add(0, 0, -4));
        String lastResult = "";
        for (Vec3 target : targets) {
            RoadDriveManager.Destination dest = new RoadDriveManager.Destination(
                    "タクシー呼び出し地点", target, false, false);
            final UUID taxiUuid = taxi.uuid;
            lastResult = RemoteDriveManager.INSTANCE.start(server, taxi, dest,
                    s.callerUuid,
                    (success, message) -> onPickupDone(server, taxiUuid, success, message));
            if ("出発しました".equals(lastResult)) {
                s.pickupTarget = target;
                s.lastDispatchMs = System.currentTimeMillis();
                s.phase = Phase.TO_PICKUP;
                s.phaseSinceMs = s.lastDispatchMs;
                taxi.doorsOpen = false;
                return null;
            }
        }
        return lastResult;
    }

    /** Rough pickup ETA. Remote cruise is 9 m/s on roads, 6.5 off,
     *  but measured end-to-end pickup average (2026-12-15 E2E:
     *  60.1 m in 23.9 s incl. turn-around and approach slowdown)
     *  was ~2.5 m/s, so 3 m/s is the honest divisor shown to the
     *  caller. Pure, for the numeric harness. */
    static int etaSeconds(double distanceM) {
        return Math.max(1, (int) Math.ceil(distanceM / 3.0));
    }

    /** Pure re-target decision (numeric harness): the caller moved
     *  far enough from the frozen target, the taxi is not already
     *  about to arrive, and the re-plan cooldown has elapsed. */
    static boolean shouldRetarget(double callerMovedM, double taxiToCallerM,
                                  long sinceLastDispatchMs) {
        return callerMovedM > RETARGET_MIN_MOVE_M
                && taxiToCallerM > 8.0
                && sinceLastDispatchMs >= RETARGET_COOLDOWN_MS;
    }

    static double horizontalDist(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    /** Cancel this player's pending pickup (en route or waiting). */
    public String cancelTaxi(MinecraftServer server, ServerPlayer player) {
        Session s = byCaller.get(player.getUUID());
        if (s == null) return "呼び出し中のタクシーはありません。";
        if (s.phase == Phase.IN_SERVICE) return "乗車中はキャンセルできません（降車してください）。";
        RemoteDriveManager.INSTANCE.cancel(s.taxiUuid, true);
        VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
        if (taxi != null) taxi.doorsOpen = false;
        removeSession(s);
        String msg = "タクシーの呼び出しをキャンセルしました。";
        NotifyLog.push(player.getUUID(), msg);
        return msg;
    }

    private void onPickupDone(MinecraftServer server, UUID taxiUuid,
                              boolean success, String message) {
        Session s = byTaxi.get(taxiUuid);
        if (s == null) return;
        // A stale callback (e.g. from a drive superseded by a
        // re-target) must not disturb a later phase.
        if (s.phase != Phase.TO_PICKUP) return;
        VehicleState taxi = VehicleManager.INSTANCE.get(taxiUuid);
        ServerPlayer caller = server.getPlayerList().getPlayer(s.callerUuid);
        if (taxi != null && taxi.riders.containsKey(s.callerUuid)) {
            // The caller boarded while the taxi was still
            // approaching (the remote drive ends on any boarding).
            // That IS the pickup completing — previously this fell
            // into the failure branch and deleted the session, so
            // the destination list / H-key start stopped working.
            completePickupBoarded(server, s, taxi);
            return;
        }
        if (!success && taxi != null && !taxi.riders.isEmpty()) {
            // A stranger boarded the approaching taxi. Keep the
            // session: the tick watchdog re-dispatches the pickup
            // once the taxi is empty again.
            if (!s.strangerNotified) {
                s.strangerNotified = true;
                String msg = "別のプレイヤーがタクシーに乗車したため、空き次第あなたの場所へ向かいます。";
                NotifyLog.push(s.callerUuid, msg);
                if (caller != null) caller.sendSystemMessage(Component.literal(msg));
            }
            s.progressSinceMs = System.currentTimeMillis();
            return;
        }
        if (success) {
            s.phase = Phase.WAITING;
            s.phaseSinceMs = System.currentTimeMillis();
            if (taxi != null) {
                taxi.doorsOpen = true;
                // The ride's destination candidates are anchored on
                // where the ride starts: the pickup point.
                ServerLevel world = server.overworld();
                if (world != null) {
                    s.destinations = computeTaxiDestinations(world, taxi);
                }
            }
            String msg = "タクシーが到着しました。乗車してください（鍵は不要です）。";
            NotifyLog.push(s.callerUuid, msg);
            if (caller != null) caller.sendSystemMessage(Component.literal(msg));
        } else {
            removeSession(s);
            if (taxi != null) taxi.doorsOpen = false;
            String msg = "タクシーが到着できませんでした: " + message;
            NotifyLog.push(s.callerUuid, msg);
            if (caller != null) caller.sendSystemMessage(Component.literal(msg));
        }
    }

    /** Pickup completed by the caller boarding (en route or waiting). */
    private void completePickupBoarded(MinecraftServer server, Session s,
                                       VehicleState taxi) {
        s.phase = Phase.IN_SERVICE;
        s.phaseSinceMs = System.currentTimeMillis();
        taxi.doorsOpen = false;
        if (RoadDriveManager.INSTANCE.isDriving(taxi.uuid)) {
            // Ride already started (H key raced the tick): do not
            // recompute destinations under a running ride.
            s.rideDriving = true;
            return;
        }
        ServerLevel world = server.overworld();
        if (world != null) {
            s.destinations = computeTaxiDestinations(world, taxi);
        }
        String msg = s.chosen != null
                ? "乗車を確認しました。Hキー長押しで発進します（行き先: "
                        + s.chosen.label() + "）。"
                : "乗車を確認しました。スマホで行き先を選んで、Hキー長押しで発進してください。";
        NotifyLog.push(s.callerUuid, msg);
        ServerPlayer caller =
                server.getPlayerList().getPlayer(s.callerUuid);
        if (caller != null) caller.sendSystemMessage(Component.literal(msg));
    }

    // ------------------------------------------------------------------
    // Per-tick session upkeep
    // ------------------------------------------------------------------

    public void tick(MinecraftServer server) {
        if (byCaller.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Session s : new ArrayList<>(byCaller.values())) {
            VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
            if (taxi == null) {
                removeSession(s);
                continue;
            }
            switch (s.phase) {
                case TO_PICKUP -> tickPickup(server, s, taxi, now);
                case WAITING -> {
                    if (taxi.riders.containsKey(s.callerUuid)) {
                        completePickupBoarded(server, s, taxi);
                    } else if (callerMovedAway(server, s, taxi, now)) {
                        // Caller walked far from the waiting taxi:
                        // follow to their current position instead
                        // of waiting out the timeout at an empty spot.
                    } else if (now - s.phaseSinceMs > WAIT_TIMEOUT_MS) {
                        // Nobody boarded: the taxi gives up waiting
                        // and drives itself back like after a ride.
                        beginReturn(server, s, taxi, now,
                                "待ち時間が過ぎたので、タクシーは駐車場へ帰ります。");
                    }
                }
                case IN_SERVICE -> {
                    if (!taxi.riders.containsKey(s.callerUuid)) {
                        // The caller got out — after a completed ride
                        // or mid-ride, the session ends here and the
                        // taxi drives itself back (nearest reachable
                        // parking block, else its dispatch spot).
                        beginReturn(server, s, taxi, now,
                                "タクシーは最寄りの駐車ブロックへ帰ります。");
                    } else if (RoadDriveManager.INSTANCE.isDriving(taxi.uuid)) {
                        s.rideDriving = true;
                    } else if (s.rideDriving) {
                        // The ride just ended (arrival, the stop key,
                        // a flat battery...): open the doors, forget
                        // the spent destination and offer the next
                        // leg's candidates from here.
                        s.rideDriving = false;
                        s.chosen = null;
                        taxi.doorsOpen = true;
                        ServerLevel world = server.overworld();
                        if (world != null) {
                            s.destinations = computeTaxiDestinations(world, taxi);
                        }
                    }
                }
                case RETURNING -> {
                    if (taxi.riders.containsKey(s.callerUuid)) {
                        // The caller climbed back in while the taxi
                        // was heading back: the ride resumes as a
                        // fresh in-service session from here.
                        RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
                        s.phase = Phase.IN_SERVICE;
                        s.phaseSinceMs = now;
                        s.returnStarted = false;
                        s.chosen = null;
                        taxi.doorsOpen = false;
                        ServerLevel world = server.overworld();
                        if (world != null) {
                            s.destinations = computeTaxiDestinations(world, taxi);
                        }
                    } else if (!s.returnStarted
                            && !RemoteDriveManager.INSTANCE.isActive(taxi.uuid)
                            && !RoadDriveManager.INSTANCE.isDriving(taxi.uuid)
                            && Math.abs(taxi.speed) < 0.5) {
                        // The vehicle has fully stopped (a mid-ride
                        // disembark first cancels the ride and brakes
                        // to a halt): start the return drive now.
                        startReturn(server, s, taxi);
                    }
                    if (s.phase == Phase.RETURNING
                            && now - s.returnSinceMs > RETURN_TIMEOUT_MS) {
                        RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
                        releaseInPlace(server, s, taxi,
                                "タクシーは駐車場へ帰れなかったので、ここで待ちます。");
                    }
                }
            }
        }
    }

    /**
     * TO_PICKUP upkeep: boarding completion, re-targeting to a
     * moved caller, and the progress watchdog. The remote-drive
     * callback alone used to own this phase, which froze the pickup
     * point at call time and left the session stuck forever if the
     * drive ended without a callback (admin cancel, stranger
     * boarding) or wedged in unlimited replans.
     */
    private void tickPickup(MinecraftServer server, Session s,
                            VehicleState taxi, long now) {
        if (taxi.riders.containsKey(s.callerUuid)) {
            RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
            completePickupBoarded(server, s, taxi);
            return;
        }
        // Progress tracking for the watchdog.
        if (s.progressPos == null
                || horizontalDist(taxi.position, s.progressPos) >= 2.0) {
            s.progressPos = taxi.position;
            s.progressSinceMs = now;
        }
        ServerPlayer caller =
                server.getPlayerList().getPlayer(s.callerUuid);
        boolean callerHere = caller != null
                && caller.level() == server.overworld();
        Vec3 target = callerHere ? caller.position() : s.pickupTarget;
        boolean driveActive = RemoteDriveManager.INSTANCE.isActive(taxi.uuid)
                || RoadDriveManager.INSTANCE.isDriving(taxi.uuid);

        // Caller moved: re-dispatch to where they actually are.
        if (callerHere && driveActive && s.pickupTarget != null
                && shouldRetarget(horizontalDist(caller.position(), s.pickupTarget),
                        horizontalDist(taxi.position, caller.position()),
                        now - s.lastDispatchMs)) {
            Vec3 oldTarget = s.pickupTarget;
            RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
            if (tryDispatchPickup(server, s, taxi, caller.position()) == null) {
                s.retargets++;
                s.progressPos = taxi.position;
                s.progressSinceMs = now;
                NotifyLog.push(s.callerUuid,
                        "呼び出し地点が変わったため、タクシーはあなたの現在地へ向かいます。");
            } else if (tryDispatchPickup(server, s, taxi, oldTarget) != null) {
                // Neither spot is reachable right now; the watchdog
                // below retries, then gives up honestly.
                s.lastDispatchMs = now;
            }
            return;
        }

        // Watchdog: drive gone without a callback (and taxi empty
        // and stopped), or active but making no progress.
        boolean orphaned = !driveActive && taxi.riders.isEmpty()
                && Math.abs(taxi.speed) < 0.5
                && now - s.lastDispatchMs >= RETARGET_COOLDOWN_MS;
        boolean wedged = driveActive && taxi.riders.isEmpty()
                && now - s.progressSinceMs > PICKUP_STUCK_MS;
        if (!orphaned && !wedged) return;
        if (target == null || s.pickupRestarts >= MAX_PICKUP_RESTARTS) {
            RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
            beginReturn(server, s, taxi, now,
                    "タクシーがあなたの所まで行けなかったので、駐車場へ帰ります。別の場所からもう一度呼んでください。");
            return;
        }
        s.pickupRestarts++;
        RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
        if (tryDispatchPickup(server, s, taxi, target) == null) {
            s.progressPos = taxi.position;
            s.progressSinceMs = now;
        } else {
            s.lastDispatchMs = now;
            if (s.pickupRestarts >= MAX_PICKUP_RESTARTS) {
                beginReturn(server, s, taxi, now,
                        "タクシーがあなたの所まで行けなかったので、駐車場へ帰ります。別の場所からもう一度呼んでください。");
            }
        }
    }

    /** WAITING follow: true when a follow dispatch was started. */
    private boolean callerMovedAway(MinecraftServer server, Session s,
                                    VehicleState taxi, long now) {
        if (!taxi.riders.isEmpty()) return false;
        if (now - s.phaseSinceMs < 10_000
                || now - s.lastDispatchMs < RETARGET_COOLDOWN_MS) return false;
        ServerPlayer caller =
                server.getPlayerList().getPlayer(s.callerUuid);
        if (caller == null
                || caller.level() != server.overworld()) return false;
        if (horizontalDist(taxi.position, caller.position())
                <= WAITING_FOLLOW_DIST_M) return false;
        if (tryDispatchPickup(server, s, taxi, caller.position()) != null) {
            s.lastDispatchMs = now; // unreachable: retry after cooldown
            return false;
        }
        s.retargets++;
        s.progressPos = taxi.position;
        s.progressSinceMs = now;
        String msg = "呼び出し地点が変わったため、タクシーはあなたの現在地へ移動します。";
        NotifyLog.push(s.callerUuid, msg);
        caller.sendSystemMessage(Component.literal(msg));
        return true;
    }

    // ------------------------------------------------------------------
    // Return trip (taxi drives itself back after the ride)
    // ------------------------------------------------------------------

    /**
     * End the passenger phase and start sending the taxi back. The
     * actual drive starts from {@link #tick} once the vehicle has
     * fully stopped (a mid-ride disembark first cancels the ride and
     * brakes), so this only flips the phase and tells the caller.
     */
    private void beginReturn(MinecraftServer server, Session s,
                             VehicleState taxi, long now, String message) {
        s.phase = Phase.RETURNING;
        s.phaseSinceMs = now;
        s.returnSinceMs = now;
        s.returnStarted = false;
        s.returnTriedHome = false;
        s.returnViaHome = false;
        s.rideDriving = false;
        s.chosen = null;
        NotifyLog.push(s.callerUuid, message);
        ServerPlayer caller = server.getPlayerList().getPlayer(s.callerUuid);
        if (caller != null) caller.sendSystemMessage(Component.literal(message));
    }

    /**
     * Start the return drive: the nearest parking destination that
     * the planner can actually reach (a couple of nearest candidates
     * are tried in order), else the dispatch spot. When the taxi is
     * already standing on a parking block, the return is complete
     * without moving.
     */
    private void startReturn(MinecraftServer server, Session s, VehicleState taxi) {
        ServerLevel world = server.overworld();
        if (world == null) {
            releaseInPlace(server, s, taxi,
                    "タクシーは駐車場へ帰れないので、ここで待ちます。");
            return;
        }
        List<RoadDriveManager.Destination> dests = computeTaxiDestinations(world, taxi);
        int tried = 0;
        for (RoadDriveManager.Destination d : dests) {
            if (!d.parking()) continue;
            if (d.target().distanceTo(taxi.position) <= 2.0) {
                // Already parked on a parking block: nothing to drive.
                finishReturn(server, s, taxi, "タクシーが駐車ブロックに帰りました。");
                return;
            }
            if (++tried > 3) break;
            final UUID taxiUuid = taxi.uuid;
            String res = RemoteDriveManager.INSTANCE.start(server, taxi, d,
                    s.callerUuid, (ok, msg) -> onReturnDone(server, taxiUuid, ok, msg));
            if ("出発しました".equals(res)) {
                s.returnStarted = true;
                taxi.doorsOpen = false;
                return;
            }
            // Unreachable parking block: try the next nearest one.
        }
        tryReturnHome(server, s, taxi);
    }

    /** Return fallback: drive back to where the taxi was dispatched from. */
    private void tryReturnHome(MinecraftServer server, Session s, VehicleState taxi) {
        s.returnTriedHome = true;
        if (s.homePos == null || s.homePos.distanceTo(taxi.position) <= 2.0) {
            releaseInPlace(server, s, taxi,
                    "タクシーは駐車場へ帰れないので、ここで待ちます。");
            return;
        }
        RoadDriveManager.Destination home = new RoadDriveManager.Destination(
                "タクシー帰還地点", s.homePos, false, false);
        final UUID taxiUuid = taxi.uuid;
        String res = RemoteDriveManager.INSTANCE.start(server, taxi, home,
                s.callerUuid, (ok, msg) -> onReturnDone(server, taxiUuid, ok, msg));
        if ("出発しました".equals(res)) {
            s.returnStarted = true;
            s.returnViaHome = true;
            taxi.doorsOpen = false;
        } else {
            releaseInPlace(server, s, taxi,
                    "タクシーは駐車場へ帰れないので、ここで待ちます。");
        }
    }

    /** Remote-drive completion for the return trip. */
    private void onReturnDone(MinecraftServer server, UUID taxiUuid,
                              boolean success, String message) {
        Session s = byTaxi.get(taxiUuid);
        if (s == null || s.phase != Phase.RETURNING) return;
        VehicleState taxi = VehicleManager.INSTANCE.get(taxiUuid);
        if (taxi == null) {
            removeSession(s);
            return;
        }
        if (taxi.riders.containsKey(s.callerUuid)) {
            // The caller climbed back in during the return; the tick
            // loop notices the rider and resumes the session.
            s.returnStarted = false;
            return;
        }
        if (success) {
            finishReturn(server, s, taxi, s.returnViaHome
                    ? "タクシーが元の待機地点に帰りました。"
                    : "タクシーが駐車ブロックに帰りました。");
        } else if (!s.returnTriedHome) {
            s.returnStarted = false;
            tryReturnHome(server, s, taxi);
        } else {
            releaseInPlace(server, s, taxi,
                    "タクシーは駐車場へ帰れないので、ここで待ちます。");
        }
    }

    /** The taxi is parked: end the session, it is a free taxi again. */
    private void finishReturn(MinecraftServer server, Session s,
                              VehicleState taxi, String msg) {
        removeSession(s);
        taxi.doorsOpen = false;
        NotifyLog.push(s.callerUuid, msg);
        ServerPlayer caller = server.getPlayerList().getPlayer(s.callerUuid);
        if (caller != null) caller.sendSystemMessage(Component.literal(msg));
    }

    /** Give up returning: end the session, the taxi waits where it is. */
    private void releaseInPlace(MinecraftServer server, Session s,
                                VehicleState taxi, String msg) {
        removeSession(s);
        if (taxi != null) taxi.doorsOpen = false;
        NotifyLog.push(s.callerUuid, msg);
        ServerPlayer caller = server.getPlayerList().getPlayer(s.callerUuid);
        if (caller != null) caller.sendSystemMessage(Component.literal(msg));
    }

    // ------------------------------------------------------------------
    // Ride destinations for taxis
    // ------------------------------------------------------------------

    /**
     * The destination list offered for a taxi ride: the shared road
     * autopilot candidates (parking blocks, stations, structures),
     * post-processed for the taxi tab —
     *
     *  - parking blocks are relabelled 充電スポット (since the
     *    session-3 merge every parking block charges by itself, so
     *    every parking destination is a charging stop a passenger
     *    can pick on purpose);
     *  - a supplementary direct scan (wider radius, surface-based)
     *    adds parking blocks the shared scan can miss (its radius is
     *    96 m and its height window is ±10 around the vehicle), so a
     *    parking block near the ride reliably shows up;
     *  - parking entries (incl. charging spots) come first, sorted
     *    by distance, the rest keeps the shared order.
     */
    private List<RoadDriveManager.Destination> computeTaxiDestinations(
            ServerLevel world, VehicleState taxi) {
        List<RoadDriveManager.Destination> base =
                RoadDriveManager.INSTANCE.computeDestinations(world, taxi);
        List<RoadDriveManager.Destination> parking = new ArrayList<>();
        List<RoadDriveManager.Destination> others = new ArrayList<>();
        java.util.Set<Long> seenColumns = new java.util.HashSet<>();
        for (RoadDriveManager.Destination d : base) {
            if (d.parking()) {
                int bx = (int) Math.floor(d.target().x);
                int bz = (int) Math.floor(d.target().z);
                seenColumns.add(packColumn(bx, bz));
                parking.add(d);
            } else {
                others.add(d);
            }
        }
        // Supplementary parking scan over loaded chunks only.
        int cx = (int) Math.floor(taxi.position.x);
        int cz = (int) Math.floor(taxi.position.z);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = cx - PARKING_SCAN_RADIUS; x <= cx + PARKING_SCAN_RADIUS; x++) {
            for (int z = cz - PARKING_SCAN_RADIUS; z <= cz + PARKING_SCAN_RADIUS; z++) {
                if (seenColumns.contains(packColumn(x, z))) continue;
                if (world.getChunk(x >> 4, z >> 4,
                        net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) {
                    continue;
                }
                int top = world.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                for (int y = top - 1; y >= top - 4 && y >= world.getMinY(); y--) {
                    m.set(x, y, z);
                    if (world.getBlockState(m).is(dev.ut.block.UtBlocks.PARKING_BLOCK)) {
                        seenColumns.add(packColumn(x, z));
                        parking.add(new RoadDriveManager.Destination(
                                String.format("駐車ブロック (%d, %d, %d)", x, y, z),
                                new Vec3(x + 0.5, y + 1.0, z + 0.5), true, true));
                        break;
                    }
                }
            }
        }
        // Relabel charging spots under the canonical merged rule
        // (UtBlocks.isChargingSpot — since the session-3 block merge a
        // parking block charges by itself, so every parking destination
        // is a charging spot; a legacy charger nearby also counted
        // before and still does).
        List<RoadDriveManager.Destination> labelled = new ArrayList<>();
        for (RoadDriveManager.Destination d : parking) {
            BlockPos block = new BlockPos(
                    (int) Math.floor(d.target().x),
                    (int) Math.floor(d.target().y) - 1,
                    (int) Math.floor(d.target().z));
            if (chargerNearParking(world, block)) {
                labelled.add(new RoadDriveManager.Destination(
                        String.format("充電スポット (%d, %d, %d)",
                                block.getX(), block.getY(), block.getZ()),
                        d.target(), true, true));
            } else {
                labelled.add(d);
            }
        }
        labelled.sort(java.util.Comparator.comparingDouble(
                d -> d.target().distanceToSqr(taxi.position)));
        List<RoadDriveManager.Destination> out = new ArrayList<>(labelled);
        out.addAll(others);
        return out;
    }

    private static long packColumn(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    /**
     * Charging-spot test, delegated to the canonical merged rule in
     * UtBlocks (the same rule VehicleManager.tryCharge applies through
     * its chargerNear): a parking block is a charging spot by itself
     * since the session-3 merge; a legacy charger within ±2 / ±1 also
     * marks the spot, exactly as before the merge.
     */
    private static boolean chargerNearParking(ServerLevel world, BlockPos parkingPos) {
        return dev.ut.block.UtBlocks.isChargingSpot(world, parkingPos);
    }

    // ------------------------------------------------------------------
    // Queries used by the phone UI
    // ------------------------------------------------------------------

    /** One-line taxi status for the phone screen, from this player's view. */
    public String statusFor(ServerPlayer player) {
        Session s = byCaller.get(player.getUUID());
        if (s != null) {
            VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
            double dist = taxi != null
                    ? taxi.position.distanceTo(player.position()) : -1;
            return switch (s.phase) {
                case TO_PICKUP -> dist >= 0
                        ? String.format("タクシーが向かっています（距離 約%.0fm、到着まで約%d秒）",
                                dist, etaSeconds(dist))
                        : "タクシーがあなたの場所へ向かっています";
                case WAITING -> dist >= 0
                        ? String.format("タクシーが到着しています（約%.0fm先、乗車してください）", dist)
                        : "タクシーが到着しています（乗車してください）";
                case IN_SERVICE -> "タクシーに乗車中です";
                case RETURNING -> "タクシーは駐車場へ帰る途中です";
            };
        }
        int free = 0;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (isFreeTaxi(v) && v.world == net.minecraft.world.level.Level.OVERWORLD) free++;
        }
        if (free > 0) return "待機中のタクシー: " + free + "台";
        if (countTaxis() < MAX_TAXIS) return "タクシーを呼べます（新しいタクシーを手配します）";
        return "対応できるタクシーがありません";
    }

    /** True when this vehicle is a taxi not bound to any session. */
    public boolean isTaxiBusy(UUID vehicleUuid) {
        return byTaxi.containsKey(vehicleUuid);
    }

    // ------------------------------------------------------------------
    // Ride destinations + ride start (phone taxi tab / hold key)
    // ------------------------------------------------------------------

    /** The taxi bound to this player's session, or null. */
    public VehicleState sessionTaxi(UUID callerUuid) {
        Session s = byCaller.get(callerUuid);
        return s == null ? null : VehicleManager.INSTANCE.get(s.taxiUuid);
    }

    /**
     * Destination candidates for this player's ride. Computed lazily
     * from the taxi's position once it has arrived (during TO_PICKUP
     * the taxi is still moving, so its surroundings are not the
     * ride's surroundings yet and the list stays empty).
     */
    public List<RoadDriveManager.Destination> destinationsFor(
            MinecraftServer server, ServerPlayer player) {
        Session s = byCaller.get(player.getUUID());
        if (s == null) return List.of();
        if (s.destinations == null && s.phase != Phase.TO_PICKUP) {
            VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
            ServerLevel world = server.overworld();
            if (taxi != null && world != null) {
                s.destinations = computeTaxiDestinations(world, taxi);
            }
        }
        return s.destinations != null ? s.destinations : List.of();
    }

    /** The destination this player has chosen for the ride, or null. */
    public RoadDriveManager.Destination chosenFor(ServerPlayer player) {
        Session s = byCaller.get(player.getUUID());
        return s != null ? s.chosen : null;
    }

    /** Recompute the candidate list from the taxi's current position. */
    public void refreshDestinations(MinecraftServer server, ServerPlayer player) {
        Session s = byCaller.get(player.getUUID());
        if (s == null || s.phase == Phase.TO_PICKUP) return;
        VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
        ServerLevel world = server.overworld();
        if (taxi != null && world != null) {
            s.destinations = computeTaxiDestinations(world, taxi);
        }
    }

    /** Pick destination {@code index} from the session list. */
    public String chooseDestination(ServerPlayer player, int index) {
        Session s = byCaller.get(player.getUUID());
        if (s == null) return "タクシーの呼び出しがありません。先にタクシーを呼んでください。";
        if (s.phase == Phase.RETURNING) return "タクシーは駐車場へ帰る途中です。";
        if (s.destinations == null || index < 0 || index >= s.destinations.size()) {
            return "行き先を選べませんでした（行き先一覧が古い可能性があります）。";
        }
        if (RoadDriveManager.INSTANCE.isDriving(s.taxiUuid)) {
            return "走行中は行き先を変更できません。";
        }
        s.chosen = s.destinations.get(index);
        return "行き先を設定しました: " + s.chosen.label();
    }

    /**
     * Set the ride destination by raw coordinates (taxi tab's X/Z
     * input). The destination is a plain coordinate target, exactly
     * like the manned autopilot's coordinate mode: reachability is
     * judged when the ride starts (the shared planner computes the
     * full route up front and refuses with its reason), never here.
     */
    public String setCoordinateDestination(MinecraftServer server,
                                           ServerPlayer player,
                                           String xStr, String zStr) {
        Session s = byCaller.get(player.getUUID());
        if (s == null) return "タクシーの呼び出しがありません。先にタクシーを呼んでください。";
        // TO_PICKUP is allowed: pre-choosing the destination while
        // the taxi approaches makes board -> H-key depart immediate.
        // The choice survives arrival (onPickupDone keeps it).
        if (s.phase == Phase.RETURNING) return "タクシーは駐車場へ帰る途中です。";
        if (RoadDriveManager.INSTANCE.isDriving(s.taxiUuid)) {
            return "走行中は行き先を変更できません。";
        }
        int x, z;
        try {
            x = Integer.parseInt(xStr.trim());
            z = Integer.parseInt(zStr.trim());
        } catch (NumberFormatException | NullPointerException e) {
            return "座標は整数で入力してください（例: X=120, Z=-45）。";
        }
        if (Math.abs(x) > 29_999_900 || Math.abs(z) > 29_999_900) {
            return "座標が遠すぎます。";
        }
        ServerLevel world = server.overworld();
        if (world == null) return "行き先を設定できません（ワールドが見つかりません）。";
        if (world.getChunk(x >> 4, z >> 4,
                net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) {
            return "その座標付近はまだ読み込まれていません。近づいてから設定してください。";
        }
        int topY = world.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        s.chosen = new RoadDriveManager.Destination(
                String.format("座標 (%d, %d)", x, z),
                new Vec3(x + 0.5, topY, z + 0.5), false, false);
        return "行き先を設定しました: " + s.chosen.label();
    }

    /**
     * Start the ride to the chosen destination — the server side of
     * the 0.5 s hold-key action. Everything is re-validated here:
     * the session, the caller's seat (the autopilot's bookkeeping
     * driver must sit in seat 0), and a chosen destination. Without
     * a destination the taxi does not move.
     */
    public String startRide(MinecraftServer server, ServerPlayer player) {
        Session s = byCaller.get(player.getUUID());
        if (s == null) return "タクシーを呼んでいません。スマホでタクシーを呼んでください。";
        VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
        if (taxi == null) return "タクシーが見つかりません。";
        Integer seat = taxi.riders.get(player.getUUID());
        if (seat == null) return "タクシーに乗車してください。";
        if (seat != 0) return "発進するには先頭の座席（運転席側）に座ってください。";
        if (RoadDriveManager.INSTANCE.isDriving(taxi.uuid)) return "すでに走行中です。";
        if (s.chosen == null) {
            return "行き先が指定されていません。先にスマホで行き先を選んでください。";
        }
        if (taxi.energy <= 0.0) return "タクシーのバッテリーが切れています。";
        // Boarding may not have ticked the phase over yet; being
        // aboard is what counts. A still-running pickup drive must
        // not fight the ride (its callback would also be stale).
        RemoteDriveManager.INSTANCE.cancel(taxi.uuid, true);
        s.phase = Phase.IN_SERVICE;
        s.phaseSinceMs = System.currentTimeMillis();
        taxi.doorsOpen = false;
        String msg = RoadDriveManager.INSTANCE.startDrive(server, player, taxi, s.chosen);
        if (msg.startsWith("自動運転を開始しました")
                || msg.startsWith("目的地には到達できないため")) {
            s.rideDriving = true;
        }
        // Same notification feed as the /ut drive commands.
        PhoneService.recordDriveStart(player, msg);
        return msg;
    }

    private boolean isFreeTaxi(VehicleState v) {
        if (!TAXI_DEF.equals(v.definitionId)) return false;
        if (!v.riders.isEmpty()) return false;
        if (v.energy <= 0.05) return false;
        if (RemoteDriveManager.INSTANCE.isActive(v.uuid)) return false;
        if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) return false;
        return !byTaxi.containsKey(v.uuid);
    }

    private VehicleState nearestFreeTaxi(Vec3 to) {
        VehicleState best = null;
        double bestDist = Double.MAX_VALUE;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (!isFreeTaxi(v) || v.world != net.minecraft.world.level.Level.OVERWORLD) continue;
            double d = v.position.distanceToSqr(to);
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        return best;
    }

    private int countTaxis() {
        int n = 0;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (TAXI_DEF.equals(v.definitionId)) n++;
        }
        return n;
    }

    /**
     * A reachable ground spot near the player for a freshly spawned
     * taxi: solid dry ground at a similar height, not on top of another
     * vehicle. Rings of increasing radius are tried.
     */
    private Vec3 findSpawnSpot(ServerLevel world, Vec3 around) {
        int px = (int) Math.floor(around.x);
        int pz = (int) Math.floor(around.z);
        for (int r : new int[]{6, 10, 14, 20}) {
            for (int i = 0; i < 8; i++) {
                double a = Math.PI / 4.0 * i;
                int x = px + (int) Math.round(Math.cos(a) * r);
                int z = pz + (int) Math.round(Math.sin(a) * r);
                int topY = world.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                if (Math.abs(topY - around.y) > 6.0) continue;
                BlockPos groundPos = new BlockPos(x, topY - 1, z);
                BlockState ground = world.getBlockState(groundPos);
                if (!ground.getFluidState().isEmpty()) continue; // water / lava surface
                BlockState above = world.getBlockState(new BlockPos(x, topY, z));
                if (!above.getFluidState().isEmpty()) continue;
                Vec3 spot = new Vec3(x + 0.5, topY, z + 0.5);
                boolean clear = true;
                for (VehicleState other : VehicleManager.INSTANCE.all()) {
                    if (other.world == world.dimension() && other.position.distanceToSqr(spot) < 12.25) {
                        clear = false;
                        break;
                    }
                }
                if (clear) return spot;
            }
        }
        return null;
    }

    private void removeSession(Session s) {
        byCaller.remove(s.callerUuid);
        byTaxi.remove(s.taxiUuid);
    }

    /** Drop all runtime state (world stop / switch). */
    public void clear() {
        byCaller.clear();
        byTaxi.clear();
    }
}
