package dev.ut.phone;

import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.minecraft.block.BlockState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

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
        Vec3d homePos;
        /** True once the return drive has actually been started. */
        boolean returnStarted;
        /** True once the return has fallen back to the home spot. */
        boolean returnTriedHome;
        /** True when the running/finished return targets the home spot. */
        boolean returnViaHome;
        /** When the return phase began (safety timeout). */
        long returnSinceMs;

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
    public String callTaxi(MinecraftServer server, ServerPlayerEntity player) {
        UUID me = player.getUuid();
        Session existing = byCaller.get(me);
        if (existing != null) {
            return switch (existing.phase) {
                case TO_PICKUP -> "タクシーはすでにあなたの場所へ向かっています。";
                case WAITING -> "タクシーはすでに到着して待っています。近くのタクシーに乗ってください。";
                case IN_SERVICE -> "タクシーに乗車中です。";
                case RETURNING -> "タクシーは帰還中です。待機状態に戻るまでお待ちください。";
            };
        }
        ServerWorld world = server.getOverworld();
        if (world == null) return "タクシーを呼べません（ワールドが見つかりません）";

        VehicleState taxi = nearestFreeTaxi(player.getEntityPos());
        boolean spawnedHere = false;
        if (taxi == null) {
            if (countTaxis() >= MAX_TAXIS) {
                return "現在対応できるタクシーがありません（すべて使用中です）。";
            }
            Vec3d spot = findSpawnSpot(world, player.getEntityPos());
            if (spot == null) {
                return "タクシーを呼べません（近くにタクシーを配置できる場所がありません）。";
            }
            double yaw = Math.toDegrees(Math.atan2(
                    -(player.getEntityPos().x - spot.x), player.getEntityPos().z - spot.z));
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
        // Try the player's exact position first, then nearby offsets —
        // the planner refuses a target the vehicle cannot physically
        // reach (e.g. the player is standing on a roof).
        List<Vec3d> targets = new ArrayList<>();
        Vec3d p = player.getEntityPos();
        targets.add(p);
        targets.add(p.add(4, 0, 0));
        targets.add(p.add(-4, 0, 0));
        targets.add(p.add(0, 0, 4));
        targets.add(p.add(0, 0, -4));
        String lastResult = "";
        for (Vec3d target : targets) {
            RoadDriveManager.Destination dest = new RoadDriveManager.Destination(
                    "タクシー呼び出し地点", target, false, false);
            final VehicleState t = taxi;
            lastResult = RemoteDriveManager.INSTANCE.start(server, taxi, dest, me,
                    (success, message) -> onPickupDone(server, t.uuid, success, message));
            if ("出発しました".equals(lastResult)) {
                byCaller.put(me, session);
                byTaxi.put(taxi.uuid, session);
                String msg = spawnedHere
                        ? "タクシーを手配しました。あなたの場所へ向かっています。"
                        : "タクシーがあなたの場所へ向かっています。";
                NotifyLog.push(me, msg);
                return msg;
            }
        }
        if (spawnedHere) {
            // The freshly spawned taxi cannot reach the player at all;
            // do not leave a stranded taxi behind.
            VehicleManager.INSTANCE.remove(taxi.uuid);
        }
        String msg = "タクシーが到着できません: " + lastResult;
        NotifyLog.push(me, msg);
        return msg;
    }

    /** Cancel this player's pending pickup (en route or waiting). */
    public String cancelTaxi(MinecraftServer server, ServerPlayerEntity player) {
        Session s = byCaller.get(player.getUuid());
        if (s == null) return "呼び出し中のタクシーはありません。";
        if (s.phase == Phase.IN_SERVICE) return "乗車中はキャンセルできません（降車してください）。";
        RemoteDriveManager.INSTANCE.cancel(s.taxiUuid, true);
        VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
        if (taxi != null) taxi.doorsOpen = false;
        removeSession(s);
        String msg = "タクシーの呼び出しをキャンセルしました。";
        NotifyLog.push(player.getUuid(), msg);
        return msg;
    }

    private void onPickupDone(MinecraftServer server, UUID taxiUuid,
                              boolean success, String message) {
        Session s = byTaxi.get(taxiUuid);
        if (s == null) return;
        VehicleState taxi = VehicleManager.INSTANCE.get(taxiUuid);
        ServerPlayerEntity caller = server.getPlayerManager().getPlayer(s.callerUuid);
        if (success) {
            s.phase = Phase.WAITING;
            s.phaseSinceMs = System.currentTimeMillis();
            if (taxi != null) {
                taxi.doorsOpen = true;
                // The ride's destination candidates are anchored on
                // where the ride starts: the pickup point.
                ServerWorld world = server.getOverworld();
                if (world != null) {
                    s.destinations = computeTaxiDestinations(world, taxi);
                }
            }
            String msg = "タクシーが到着しました。乗車してください（鍵は不要です）。";
            NotifyLog.push(s.callerUuid, msg);
            if (caller != null) caller.sendMessage(Text.literal(msg), false);
        } else {
            removeSession(s);
            if (taxi != null) taxi.doorsOpen = false;
            String msg = "タクシーが到着できませんでした: " + message;
            NotifyLog.push(s.callerUuid, msg);
            if (caller != null) caller.sendMessage(Text.literal(msg), false);
        }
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
                case TO_PICKUP -> {
                    // Transitions are driven by the remote-drive callback.
                }
                case WAITING -> {
                    if (taxi.riders.containsKey(s.callerUuid)) {
                        s.phase = Phase.IN_SERVICE;
                        s.phaseSinceMs = now;
                        taxi.doorsOpen = false;
                    } else if (now - s.phaseSinceMs > WAIT_TIMEOUT_MS) {
                        // Nobody boarded: the taxi gives up waiting
                        // and drives itself back like after a ride.
                        beginReturn(server, s, taxi, now,
                                "タクシーの待ち時間が過ぎたため、帰還します。");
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
                        ServerWorld world = server.getOverworld();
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
                        ServerWorld world = server.getOverworld();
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
                                "タクシーの帰還がタイムアウトしたため、この場所で待機します。");
                    }
                }
            }
        }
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
        ServerPlayerEntity caller = server.getPlayerManager().getPlayer(s.callerUuid);
        if (caller != null) caller.sendMessage(Text.literal(message), false);
    }

    /**
     * Start the return drive: the nearest parking destination that
     * the planner can actually reach (a couple of nearest candidates
     * are tried in order), else the dispatch spot. When the taxi is
     * already standing on a parking block, the return is complete
     * without moving.
     */
    private void startReturn(MinecraftServer server, Session s, VehicleState taxi) {
        ServerWorld world = server.getOverworld();
        if (world == null) {
            releaseInPlace(server, s, taxi,
                    "タクシーは帰還できず、この場所で待機します。");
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
                    "タクシーは帰還できず、この場所で待機します。");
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
                    "タクシーは帰還できず、この場所で待機します。");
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
                    "タクシーは帰還できず、この場所で待機します。");
        }
    }

    /** The taxi is parked: end the session, it is a free taxi again. */
    private void finishReturn(MinecraftServer server, Session s,
                              VehicleState taxi, String msg) {
        removeSession(s);
        taxi.doorsOpen = false;
        NotifyLog.push(s.callerUuid, msg);
        ServerPlayerEntity caller = server.getPlayerManager().getPlayer(s.callerUuid);
        if (caller != null) caller.sendMessage(Text.literal(msg), false);
    }

    /** Give up returning: end the session, the taxi waits where it is. */
    private void releaseInPlace(MinecraftServer server, Session s,
                                VehicleState taxi, String msg) {
        removeSession(s);
        if (taxi != null) taxi.doorsOpen = false;
        NotifyLog.push(s.callerUuid, msg);
        ServerPlayerEntity caller = server.getPlayerManager().getPlayer(s.callerUuid);
        if (caller != null) caller.sendMessage(Text.literal(msg), false);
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
            ServerWorld world, VehicleState taxi) {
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
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = cx - PARKING_SCAN_RADIUS; x <= cx + PARKING_SCAN_RADIUS; x++) {
            for (int z = cz - PARKING_SCAN_RADIUS; z <= cz + PARKING_SCAN_RADIUS; z++) {
                if (seenColumns.contains(packColumn(x, z))) continue;
                if (world.getChunk(x >> 4, z >> 4,
                        net.minecraft.world.chunk.ChunkStatus.FULL, false) == null) {
                    continue;
                }
                int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
                for (int y = top - 1; y >= top - 4 && y >= 1; y--) {
                    m.set(x, y, z);
                    if (world.getBlockState(m).isOf(dev.ut.block.UtBlocks.PARKING_BLOCK)) {
                        seenColumns.add(packColumn(x, z));
                        parking.add(new RoadDriveManager.Destination(
                                String.format("駐車ブロック (%d, %d, %d)", x, y, z),
                                new Vec3d(x + 0.5, y + 1.0, z + 0.5), true, true));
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
                d -> d.target().squaredDistanceTo(taxi.position)));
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
    private static boolean chargerNearParking(ServerWorld world, BlockPos parkingPos) {
        return dev.ut.block.UtBlocks.isChargingSpot(world, parkingPos);
    }

    // ------------------------------------------------------------------
    // Queries used by the phone UI
    // ------------------------------------------------------------------

    /** One-line taxi status for the phone screen, from this player's view. */
    public String statusFor(ServerPlayerEntity player) {
        Session s = byCaller.get(player.getUuid());
        if (s != null) {
            return switch (s.phase) {
                case TO_PICKUP -> "タクシーがあなたの場所へ向かっています";
                case WAITING -> "タクシーが到着しています（乗車してください）";
                case IN_SERVICE -> "タクシーに乗車中です";
                case RETURNING -> "タクシーが駐車ブロックへ帰還中です";
            };
        }
        int free = 0;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (isFreeTaxi(v)) free++;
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
            MinecraftServer server, ServerPlayerEntity player) {
        Session s = byCaller.get(player.getUuid());
        if (s == null) return List.of();
        if (s.destinations == null && s.phase != Phase.TO_PICKUP) {
            VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
            ServerWorld world = server.getOverworld();
            if (taxi != null && world != null) {
                s.destinations = computeTaxiDestinations(world, taxi);
            }
        }
        return s.destinations != null ? s.destinations : List.of();
    }

    /** The destination this player has chosen for the ride, or null. */
    public RoadDriveManager.Destination chosenFor(ServerPlayerEntity player) {
        Session s = byCaller.get(player.getUuid());
        return s != null ? s.chosen : null;
    }

    /** Recompute the candidate list from the taxi's current position. */
    public void refreshDestinations(MinecraftServer server, ServerPlayerEntity player) {
        Session s = byCaller.get(player.getUuid());
        if (s == null || s.phase == Phase.TO_PICKUP) return;
        VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
        ServerWorld world = server.getOverworld();
        if (taxi != null && world != null) {
            s.destinations = computeTaxiDestinations(world, taxi);
        }
    }

    /** Pick destination {@code index} from the session list. */
    public String chooseDestination(ServerPlayerEntity player, int index) {
        Session s = byCaller.get(player.getUuid());
        if (s == null) return "タクシーの呼び出しがありません。先にタクシーを呼んでください。";
        if (s.phase == Phase.RETURNING) return "タクシーは帰還中です。";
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
                                           ServerPlayerEntity player,
                                           String xStr, String zStr) {
        Session s = byCaller.get(player.getUuid());
        if (s == null) return "タクシーの呼び出しがありません。先にタクシーを呼んでください。";
        if (s.phase == Phase.TO_PICKUP) return "タクシーが到着すると行き先を設定できます。";
        if (s.phase == Phase.RETURNING) return "タクシーは帰還中です。";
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
        ServerWorld world = server.getOverworld();
        if (world == null) return "行き先を設定できません（ワールドが見つかりません）。";
        if (world.getChunk(x >> 4, z >> 4,
                net.minecraft.world.chunk.ChunkStatus.FULL, false) == null) {
            return "その座標付近はまだ読み込まれていません。近づいてから設定してください。";
        }
        int topY = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
        s.chosen = new RoadDriveManager.Destination(
                String.format("座標 (%d, %d)", x, z),
                new Vec3d(x + 0.5, topY, z + 0.5), false, false);
        return "行き先を設定しました: " + s.chosen.label();
    }

    /**
     * Start the ride to the chosen destination — the server side of
     * the 0.5 s hold-key action. Everything is re-validated here:
     * the session, the caller's seat (the autopilot's bookkeeping
     * driver must sit in seat 0), and a chosen destination. Without
     * a destination the taxi does not move.
     */
    public String startRide(MinecraftServer server, ServerPlayerEntity player) {
        Session s = byCaller.get(player.getUuid());
        if (s == null) return "タクシーを呼んでいません。スマホでタクシーを呼んでください。";
        VehicleState taxi = VehicleManager.INSTANCE.get(s.taxiUuid);
        if (taxi == null) return "タクシーが見つかりません。";
        Integer seat = taxi.riders.get(player.getUuid());
        if (seat == null) return "タクシーに乗車してください。";
        if (seat != 0) return "発進するには先頭の座席（運転席側）に座ってください。";
        if (RoadDriveManager.INSTANCE.isDriving(taxi.uuid)) return "すでに走行中です。";
        if (s.chosen == null) {
            return "行き先が指定されていません。先にスマホで行き先を選んでください。";
        }
        if (taxi.energy <= 0.0) return "タクシーのバッテリーが切れています。";
        // Boarding may not have ticked the phase over yet; being
        // aboard is what counts.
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

    private VehicleState nearestFreeTaxi(Vec3d to) {
        VehicleState best = null;
        double bestDist = Double.MAX_VALUE;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (!isFreeTaxi(v)) continue;
            double d = v.position.squaredDistanceTo(to);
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
    private Vec3d findSpawnSpot(ServerWorld world, Vec3d around) {
        int px = (int) Math.floor(around.x);
        int pz = (int) Math.floor(around.z);
        for (int r : new int[]{6, 10, 14, 20}) {
            for (int i = 0; i < 8; i++) {
                double a = Math.PI / 4.0 * i;
                int x = px + (int) Math.round(Math.cos(a) * r);
                int z = pz + (int) Math.round(Math.sin(a) * r);
                int topY = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
                if (Math.abs(topY - around.y) > 6.0) continue;
                BlockPos groundPos = new BlockPos(x, topY - 1, z);
                BlockState ground = world.getBlockState(groundPos);
                if (!ground.getFluidState().isEmpty()) continue; // water / lava surface
                BlockState above = world.getBlockState(new BlockPos(x, topY, z));
                if (!above.getFluidState().isEmpty()) continue;
                Vec3d spot = new Vec3d(x + 0.5, topY, z + 0.5);
                boolean clear = true;
                for (VehicleState other : VehicleManager.INSTANCE.all()) {
                    if (other.position.squaredDistanceTo(spot) < 12.25) {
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
