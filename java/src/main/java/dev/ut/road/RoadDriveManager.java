package dev.ut.road;

import dev.ut.block.UtBlocks;
import dev.ut.infra.InfraManager;
import dev.ut.vehicle.TeleportRescue;
import dev.ut.vehicle.TpModeSettings;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Road-vehicle autopilot: drive a road vehicle to a chosen destination.
 *
 * Destinations are parking blocks (found by scanning the world around the
 * vehicle), rail stations (from the infra network, when anchored),
 * structures located with the vanilla structure locator (villages and a
 * few others), or raw coordinates via /ut drive point.
 *
 * Routing is FULLY PRECOMPUTED before departure (item 10): starting a
 * drive first builds the complete route, and the vehicle only starts
 * moving once a reachable plan exists. The planner is obstacle-aware
 * from the start (items 11 + 15, primary behaviour): road cells blocked
 * by walls, water or other obstacles are excluded before A*, other
 * vehicles are treated as keep-out discs, and every candidate route is
 * walked with the same ground rules the session-15 road physics uses
 * (water blocks entry, a rise of more than 1.15 m is a wall). If no
 * candidate passes, the drive is refused with the reason instead of
 * departing and getting stuck. The route prefers the road-block network
 * (A* over the passable road cells, offset to the LEFT of the direction
 * of travel for left-hand traffic); where roads do not reach, the
 * vehicle drives directly over the terrain. As a fallback only (item
 * 15), an obstacle that appears or moves into the way WHILE driving
 * triggers a replan around the blocked spot; the drive ends with an
 * "unreachable" message only when even the replan finds no way through.
 *
 * Control writes throttle/brake/yaw straight into the VehicleState each
 * tick, exactly like a driver's input payload would; the session-15 road
 * physics (terrain following, wall/water/vehicle stops) therefore
 * applies unchanged. Any manual driving input from the driver cancels
 * the autopilot (see the input receiver in the main mod class), as does
 * /ut stop's brake hold.
 *
 * Improvement session 2 (team A) changes: the speed control cruises at
 * the vehicle's own top speed and only slows for bends, the final
 * approach, nearby vehicles or a large heading error (item 1); the
 * route checker models the physics' falling behaviour instead of
 * refusing every drop over 16 m, and a coarse terrain-grid route joins
 * the candidate list so a blocked straight line no longer ends the
 * search (item 2); when a destination is unreachable, a reachable
 * point near it is driven to instead, with a plain message (item 3);
 * the road A* is direction-aware with eight directions, a turn
 * penalty and line-of-sight shortcutting (item 4).
 *
 * Post-session-2 fix (fix3, false fallback activation): a fenced yard
 * with a gate defeated every candidate — the terrain grid priced a
 * 1.5 m fence as a cheap slope (its 2.4 m step allowance) so the A*
 * never routed through the gate and the exact checker rejected the
 * one path it produced; the single-point detour sat ON the obstacle
 * line, so its approach segment clipped the obstacle's edge cell and
 * was rejected too; the fallback then fired for a reachable
 * destination, the driven car wedged at the fence, and the replan's
 * own exclusion disc covered the gate and every exit, so the drive
 * died a few metres from the start. Fixes: the terrain A* samples
 * each step's midpoint and blocks steps whose either half rises more
 * than the checker's 1.15 m (fences and walls become grid obstacles,
 * gates are found); detours step aside BEFORE the obstacle and cross
 * its line at the offset instead of ending on it; the route checker
 * lets a route drive OUT of a keep-out disc it starts inside (the
 * discs carry a +0.7 m margin over the physical boxes); the replan
 * exclusion disc shrinks to 2.0 m; and a fallback stand-in is only
 * accepted near the destination — never a token few-blocks drive
 * next to the start, never farther away than the destination itself.
 * Two driving-side companions: the pure-pursuit lookahead stops at
 * sharp corners (&gt;40°) instead of cutting across them (the cut
 * swept the nose over the obstacle cell beside a gate and wedged the
 * vehicle there), and a failed replan is retried once without the
 * disc it just placed (that disc, centred on the obstacle ahead,
 * also vetoed the only opening beside it).
 *
 * Improvement session 3 (team A) changes: (1) a stuck drive no
 * longer gives up after a handful of replans — the replan budget is
 * large, the planning box grows with every attempt, a physically
 * wedged vehicle backs out in a retreat manoeuvre and replans from
 * the backed-out position, and the counters reset when the vehicle
 * demonstrably covers ground again (a new incident); only a target
 * that stays unreachable through all of that ends the drive, with
 * the reason. (2) The candidate set is wider so obstacle paths are
 * excluded before departure, not discovered on the road: a road
 * route whose exact check fails is retried once with the failed
 * cell banned, detours are tried around the best failure point of
 * ANY candidate (not only the direct line) with more offsets plus
 * laterally offset trip midpoints, terrain-grid cells with no
 * ground in range are classified by a landing probe instead of
 * being passable blindly, parking destinations get per-direction
 * final-approach candidates, and when every candidate fails within
 * a few metres of the start (a vehicle boxed in where it stands —
 * the charging-spot pickup failure), escape routes that first
 * drive a few metres out of the trap are tried. (3) Starting a
 * drive now LOADS the chunks along the travel corridor with chunk
 * tickets and force-loads them synchronously (ensureCorridorLoaded,
 * called by the drive lifecycle before planning), so an unloaded
 * destination area is generated and judged on real terrain instead
 * of being refused or crossed blind; the tickets are released when
 * the drive ends, is cancelled, is refused, or the vehicle goes
 * idle. (4) Fallback stand-ins for a parking destination must now
 * be genuinely near it (another parking block, or ground within
 * 12 m) so a return drive no longer "completes" far short of the
 * parking block it was sent to.
 *
 * Improvement session 4 (team A) changes — calculation-program
 * fixes, each found by auditing the planner/controller math:
 * (1) the remaining-distance sum in the tick used 3D Vec3d distances
 * over waypoints whose y is 0 (destination at real height), inflating
 * "remaining" by 60+ phantom metres and defeating the braking curve
 * until the last moment — the destination overshoot; now horizontal.
 * (2) The curve speed limit degenerated at exactly the sharpest
 * corners (the fix3 lookahead clamps there, two samples coincide,
 * circumradius = "no bend") — hairpins and gates were taken at full
 * speed; a clamped lookahead now caps speed to a crawl. (3) The
 * planning-box clamp centred on the start and threw the destination
 * out of the scanned area on longer trips; it centres on the box
 * centre now. (4) The road/parking scans anchored their y-window at
 * the vehicle's height and missed roads more than ~10 m above or
 * below it; the window is anchored at each column's heightmap. (5)
 * Replan exclusions accumulated for a whole drive and poisoned later
 * legs; they reset with the incident counters, and the drop-newest
 * retry also lifts the newest banned cell batch, not only the disc.
 * (6) Both A* searches got deterministic (f, h, index) tie-breaking.
 * (7) Escape candidates compose the escape leg with a road route
 * instead of only a straight shot at the destination. (8) Adopted
 * routes pass a sanitizeRoute sanity check (finite points, no
 * near-duplicate consecutive points, ends at the target).
 *
 * Threading contract (session 3, for team U's multicore work): the
 * planning entry points — planRoute, planPreviews and the Planner
 * machinery under them — are REENTRANT. Each call builds its own
 * Planner and WorldView, reads only chunks that are already loaded
 * (an unloaded sample is "unknown", never a load), and writes no
 * shared state; the shared maps are concurrent. Two caveats remain:
 * planning reads a snapshot of other vehicles' positions from
 * VehicleManager (a vehicle that moves mid-plan is seen where it
 * was, exactly like a tick boundary), and chunk LOADING is a world
 * mutation kept outside planning — ensureCorridorLoaded is
 * server-thread-only, invoked by startDrive / tryReplan / the
 * server-thread single-destination planPreviews path.
 */
public class RoadDriveManager {
    public static final RoadDriveManager INSTANCE = new RoadDriveManager();
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("UT-RoadDrive");

    /**
     * A selectable destination for /ut drive list + go. heightSensitive
     * destinations (parking blocks, stations) have a well-defined target
     * height and arrival requires matching it; raw coordinate and
     * structure targets do not (their ground height is whatever the
     * terrain does).
     */
    public record Destination(String label, Vec3 target, boolean parking, boolean heightSensitive) {
    }

    /**
     * The result of precomputing a full route to a destination.
     * waypoints includes the destination itself as the last point;
     * roadPointCount counts the leading waypoints that lie on the road
     * network. Timings break the planning cost down for the log.
     */
    public record PlanResult(boolean reachable, String failReason, List<Vec3> waypoints,
                             int roadPointCount, long scanMs, long astarMs, long checkMs,
                             long totalMs, int roadCells) {
    }

    /** Outcome of walking a candidate route with the physics ground rules. */
    private record CheckResult(boolean ok, String reason, double failX, double failZ,
                               boolean discFail) {
        static CheckResult pass() {
            return new CheckResult(true, "", 0, 0, false);
        }

        static CheckResult fail(String reason, double x, double z) {
            return new CheckResult(false, reason, x, z, false);
        }

        static CheckResult failDisc(String reason, double x, double z) {
            return new CheckResult(false, reason, x, z, true);
        }
    }

    /**
     * Spots a (re)plan must avoid: banned road cells and keep-out
     * discs {x, z, r}. Public since session 4 so the remote-drive
     * manager (dev.ut.phone) can replan with exclusions too — before
     * that it could only call planPreviews with an empty set, so a
     * wedged taxi replanned the identical route it was stuck on.
     * Cell keys use this class's pack(x, z) scheme.
     */
    public static final class Exclusions {
        public final Set<Long> cells = new HashSet<>();
        public final List<double[]> discs = new ArrayList<>();
    }

    private static final class Drive {
        final UUID vehicleUuid;
        final UUID driverUuid;
        // Destination fields are mutable: the round-2 item-3 fallback
        // can retarget an active drive to a reachable point near the
        // original destination.
        Destination dest;
        String label;
        Vec3 target;
        boolean parkingTarget;
        boolean heightSensitive;
        List<Vec3> waypoints;
        /** Number of leading waypoints that lie on the road network. */
        int roadPointCount;
        int wpIndex;
        double stuckSeconds;
        /** Time spent horizontally at the target but at the wrong height. */
        double verticalWaitSeconds;
        /** Obstacles banned by fallback replans (item 15) during this drive. */
        final Set<Long> bannedCells = new HashSet<>();
        final List<double[]> bannedDiscs = new ArrayList<>();
        /** Session 4: the road-cell batch banned by the MOST RECENT
         *  tryReplan (a subset of bannedCells), kept separately so
         *  the drop-newest retry can lift exactly that batch — the
         *  batch is a 7x7 square around the obstacle ahead and can
         *  cover the gate cell the retry is looking for. */
        final Set<Long> lastBanCells = new HashSet<>();
        int replans;
        /** Round-2 item-3 mid-drive retargets used (capped, anti-loop). */
        int fallbacksUsed;
        /**
         * Session 3: retreat manoeuvre state. While retreatTicks > 0
         * the tick drives the vehicle backwards along its own heading
         * (retreatYaw, captured when the retreat started) from
         * retreatFrom, then replans from the backed-out position.
         */
        int retreatTicks;
        int retreatsUsed;
        Vec3 retreatFrom;
        float retreatYaw;
        double retreatBlockSeconds;
        /** Distance travelled at the last stuck incident (session 3:
         *  covering real ground since then means a NEW incident and
         *  the escalation counters reset). */
        double distanceAtStuck;
        /** Drive statistics for the end-of-drive summary log (item 1 evidence). */
        final long startMillis = System.currentTimeMillis();
        double distanceTravelled;
        double maxSpeedSeen;

        Drive(UUID vehicleUuid, UUID driverUuid, Destination dest,
              List<Vec3> waypoints, int roadPointCount) {
            this.vehicleUuid = vehicleUuid;
            this.driverUuid = driverUuid;
            this.dest = dest;
            this.label = dest.label();
            this.target = dest.target();
            this.parkingTarget = dest.parking();
            this.heightSensitive = dest.heightSensitive();
            this.waypoints = waypoints;
            this.roadPointCount = roadPointCount;
        }
    }

    /**
     * There is intentionally NO cap on replans (user instruction,
     * 2026-11-21: remove the give-up limit itself). A stuck drive
     * replans whenever a new route exists, escalates to a retreat
     * manoeuvre when planning from the wedged position finds nothing,
     * and ends only when planning itself finds no route even after
     * retreats and the fallback retarget are exhausted. The replans
     * counter still drives the growing planning box (see tryReplan)
     * and resets per incident (see Drive.distanceAtStuck).
     */
    /** Max retreat (reverse-out) manoeuvres per stuck incident. */
    private static final int MAX_RETREATS = 6;
    /**
     * Temporary A/B switch for the round-2 item-4 measurements: with
     * -Dut.legacyAstar=true the road A* falls back to the round-1
     * 4-direction algorithm so route lengths can be compared on the
     * same course. (Measurement scaffolding, not a user feature.)
     */
    private static final boolean LEGACY_ASTAR = Boolean.getBoolean("ut.legacyAstar");
    /** Structure types offered as destinations: {registry id or "tag:village", label}. */
    private static final String[][] STRUCTURE_TYPES = {
            {"tag:village", "村"},
            {"minecraft:stronghold", "要塞"},
            {"minecraft:mineshaft", "廃坑"},
            {"minecraft:pillager_outpost", "ピリジャーの前哨基地"},
            {"minecraft:ocean_monument", "海底神殿"},
            {"minecraft:woodland_mansion", "森の洋館"},
            {"minecraft:ancient_city", "古代都市"},
            {"minecraft:trial_chambers", "試練の間"},
    };
    /** Chunk radius for the structure locator (bounded; results are cached). */
    private static final int STRUCTURE_SEARCH_RADIUS = 50;

    // Session 3 (multicore groundwork, team U coordination): the
    // shared maps are concurrent so the planning APIs below stay
    // reentrant when called in parallel from worker threads. The
    // planning core itself (Planner / WorldView) is created per call
    // and never writes to these maps; only the drive lifecycle
    // (startDrive / cancel / tick, all server-thread) mutates
    // `drives`, and the corridor ticket bookkeeping is serialized
    // on ticketLock and restricted to the server thread.
    private final Map<UUID, Drive> drives = new ConcurrentHashMap<>();
    /** Last destination list computed per player (for /ut drive go <n>). */
    private final Map<UUID, List<Destination>> lastDestinations = new ConcurrentHashMap<>();
    /** Located structures, cached per type, world and region (empty = searched, not found). */
    private final Map<String, Optional<Destination>> structureCache = new ConcurrentHashMap<>();

    private RoadDriveManager() {
    }

    /** Forgets everything of a world that is closed. */
    public void clear() {
        drives.clear();
        lastDestinations.clear();
        structureCache.clear();
        chunkHolds.clear();
    }

    public boolean isDriving(UUID vehicleUuid) {
        return drives.containsKey(vehicleUuid);
    }

    /** Where a car that drives itself is going, or null. */
    public Destination destinationOf(UUID vehicleUuid) {
        Drive d = drives.get(vehicleUuid);
        return d == null ? null : d.dest;
    }

    public String goalOf(UUID vehicleUuid) {
        Drive d = drives.get(vehicleUuid);
        return d == null ? null : d.label;
    }

    public void cancel(UUID vehicleUuid, boolean stopVehicle) {
        Drive d = drives.remove(vehicleUuid);
        if (d != null && stopVehicle) {
            VehicleState v = VehicleManager.INSTANCE.get(vehicleUuid);
            if (v != null) {
                v.throttle = 0;
                v.brake = 1.0;
            }
        }
        releaseCorridor(vehicleUuid);
    }

    private void notify(MinecraftServer server, Drive d, String msg) {
        ServerPlayer p = server.getPlayerList().getPlayer(d.driverUuid);
        if (p != null) p.sendSystemMessage(Component.literal(msg));
    }

    // ------------------------------------------------------------------
    // Chunk loading for drives (session 3, team A item 3)
    // ------------------------------------------------------------------

    /**
     * Ticket type for drive corridors: loads and simulates, never
     * expires on its own (the holds below manage the lifetime
     * explicitly) and — unlike FORCED — is not serialized, so a
     * server stop can never leave stale forced chunks behind.
     */
    private static final TicketType UT_TICKET = new TicketType(
            TicketType.NO_TIMEOUT,
            TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION);
    /** Ticket level that brings a chunk to FULL (entity-processing) status. */
    private static final int UT_TICKET_LEVEL = 31;
    /** Hard cap on corridor tickets per vehicle (bounds the load burst). */
    private static final int MAX_TICKET_CHUNKS = 256;
    /** A hold whose vehicle sits idle (no drive, no riders, stopped)
     *  for this long is released by the tick sweep. */
    private static final long STALE_HOLD_MS = 120_000;

    /** Chunks currently ticketed for one vehicle, with their world. */
    private static final class TicketHold {
        final ServerLevel world;
        final Set<Long> chunks = new HashSet<>();
        long lastRefreshMs = System.currentTimeMillis();

        TicketHold(ServerLevel world) {
            this.world = world;
        }
    }

    private final Map<UUID, TicketHold> chunkHolds = new ConcurrentHashMap<>();
    /** Serializes all corridor ticket bookkeeping (holds are only
     *  ever mutated on the server thread; the lock keeps that true
     *  even if a future caller strays). */
    private final Object ticketLock = new Object();

    /**
     * The chunks a drive between two points needs judged and driven
     * through: a band three chunks wide along the straight corridor,
     * in travel order. Trips too long for the cap fall back to the
     * centre line, then to a truncated band that still always
     * includes the destination's own chunks.
     */
    private LinkedHashSet<Long> corridorChunks(Vec3 from, Vec3 to) {
        double dx = to.x - from.x, dz = to.z - from.z;
        double len = Math.hypot(dx, dz);
        int steps = Math.max(1, (int) Math.ceil(len / 8.0));
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (int radius = 1; radius >= 0; radius--) {
            out.clear();
            for (int s = 0; s <= steps; s++) {
                double t = (double) s / steps;
                int cx = (int) Math.floor((from.x + dx * t) / 16.0);
                int cz = (int) Math.floor((from.z + dz * t) / 16.0);
                for (int ox = -radius; ox <= radius; ox++) {
                    for (int oz = -radius; oz <= radius; oz++) {
                        out.add(pack(cx + ox, cz + oz));
                    }
                }
            }
            if (out.size() <= MAX_TICKET_CHUNKS) return out;
        }
        LinkedHashSet<Long> trimmed = new LinkedHashSet<>();
        for (Long c : out) {
            if (trimmed.size() >= MAX_TICKET_CHUNKS) break;
            trimmed.add(c);
        }
        int tcx = (int) Math.floor(to.x / 16.0), tcz = (int) Math.floor(to.z / 16.0);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                trimmed.add(pack(tcx + ox, tcz + oz));
            }
        }
        return trimmed;
    }

    /** How many of the given chunks are not at FULL status yet. */
    private int countUnloaded(ServerLevel world, Set<Long> chunks) {
        int n = 0;
        for (Long c : chunks) {
            if (world.getChunk(cellX(c), cellZ(c), ChunkStatus.FULL, false) == null) n++;
        }
        return n;
    }

    /**
     * Ticket the corridor for a vehicle and force every chunk in it
     * to FULL synchronously, so planning reads real terrain and the
     * road physics can run there. Replaces the vehicle's previous
     * hold (stale chunks are unticketed). Returns how many chunks
     * were not loaded before this call. SERVER THREAD ONLY: this
     * mutates chunk tickets and loads chunks synchronously, which is
     * exactly why it is NOT part of the (reentrant) planning calls —
     * the drive lifecycle performs it via ensureCorridorLoaded
     * before planning.
     */
    private int holdCorridor(ServerLevel world, UUID vehicle, Vec3 from, Vec3 to) {
        synchronized (ticketLock) {
            LinkedHashSet<Long> want = corridorChunks(from, to);
            TicketHold hold = chunkHolds.get(vehicle);
            if (hold != null && hold.world != world) {
                releaseCorridor(vehicle);
                hold = null;
            }
            if (hold == null) {
                hold = new TicketHold(world);
                chunkHolds.put(vehicle, hold);
            }
            var cm = world.getChunkSource();
            for (Long c : new ArrayList<>(hold.chunks)) {
                if (!want.contains(c)) {
                    cm.removeTicketWithRadius(UT_TICKET, new ChunkPos(cellX(c), cellZ(c)), UT_TICKET_LEVEL);
                    hold.chunks.remove(c);
                }
            }
            long t0 = System.nanoTime();
            int newly = 0;
            for (Long c : want) {
                int cx = cellX(c), cz = cellZ(c);
                boolean wasLoaded = world.getChunk(cx, cz, ChunkStatus.FULL, false) != null;
                if (!hold.chunks.contains(c)) {
                    cm.addTicketWithRadius(UT_TICKET, new ChunkPos(cx, cz), UT_TICKET_LEVEL);
                    hold.chunks.add(c);
                }
                // Synchronous load/generate: the planner that follows
                // must see the real terrain, not "unknown" cells.
                world.getChunk(cx, cz);
                if (!wasLoaded) newly++;
            }
            hold.lastRefreshMs = System.currentTimeMillis();
            if (newly > 0) {
                LOGGER.info("[UT] chunk load: vehicle={} corridor={} newlyLoaded={} ms={}",
                        vehicle, want.size(), newly, (System.nanoTime() - t0) / 1_000_000);
            }
            return newly;
        }
    }

    /** Drop every corridor ticket held for a vehicle. */
    private void releaseCorridor(UUID vehicle) {
        synchronized (ticketLock) {
            TicketHold hold = chunkHolds.remove(vehicle);
            if (hold == null) return;
            var cm = hold.world.getChunkSource();
            for (Long c : hold.chunks) {
                cm.removeTicketWithRadius(UT_TICKET, new ChunkPos(cellX(c), cellZ(c)), UT_TICKET_LEVEL);
            }
            LOGGER.info("[UT] chunk release: vehicle={} chunks={}", vehicle, hold.chunks.size());
        }
    }

    /** True when running on the given world's server thread. */
    private static boolean onServerThread(ServerLevel world) {
        MinecraftServer server = world.getServer();
        return server != null && server.getRunningThread() == Thread.currentThread();
    }

    /**
     * Public corridor-loading step for drive starts (session 3,
     * item 3 + multicore groundwork): tickets and force-loads the
     * chunks along the from→destination corridor so a following
     * planRoute / planPreviews call judges real terrain. SERVER
     * THREAD ONLY (chunk tickets + synchronous loads are world
     * mutations). Returns how many chunks were not loaded before.
     * Parallel planners (team U) should call this on the server
     * thread before dispatching the pure planning calls to workers.
     */
    public int ensureCorridorLoaded(ServerLevel world, Vec3 from, Destination dest,
                                    UUID vehicleUuid) {
        return holdCorridor(world, vehicleUuid, from, dest.target());
    }

    /**
     * How many corridor chunks are not at FULL status yet (read-only;
     * used for the "loading chunks" status message before a drive
     * start blocks on the synchronous load).
     */
    public int countUnloadedCorridor(ServerLevel world, Vec3 from, Destination dest) {
        return countUnloaded(world, corridorChunks(from, dest.target()));
    }

    /**
     * Per-tick hold housekeeping: holds of active drives stay
     * refreshed; a hold whose vehicle has vanished is dropped, and
     * one whose vehicle sits idle (a finished remote drive, a refused
     * start nobody cleaned up) is released after the stale window.
     * A remote drive in progress refreshes its hold at every replan
     * and moves (speed != 0) while travelling, so it is never swept
     * from under a moving vehicle.
     */
    private void sweepChunkHolds() {
        if (chunkHolds.isEmpty()) return;
        synchronized (ticketLock) {
            long now = System.currentTimeMillis();
            List<UUID> drop = new ArrayList<>();
            for (Map.Entry<UUID, TicketHold> e : chunkHolds.entrySet()) {
                UUID id = e.getKey();
                if (drives.containsKey(id)) {
                    e.getValue().lastRefreshMs = now;
                    continue;
                }
                VehicleState v = VehicleManager.INSTANCE.get(id);
                if (v == null) {
                    drop.add(id);
                    continue;
                }
                if (v.riders.isEmpty() && v.speed == 0.0
                        && now - e.getValue().lastRefreshMs > STALE_HOLD_MS) {
                    drop.add(id);
                }
            }
            for (UUID id : drop) releaseCorridor(id);
        }
    }

    // ------------------------------------------------------------------
    // World access with a per-plan chunk cache
    // ------------------------------------------------------------------

    /**
     * Block reads for one planning operation, caching chunk objects so a
     * column scan costs one chunk lookup per chunk instead of one per
     * block (the pre-optimisation scans called world.getChunk for every
     * single column and world.getBlockState for every level).
     */
    private static final class WorldView {
        final ServerLevel world;
        final Map<Long, ChunkAccess> chunks = new HashMap<>();
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        WorldView(ServerLevel world) {
            this.world = world;
        }

        ChunkAccess chunk(int cx, int cz) {
            long key = pack(cx, cz);
            ChunkAccess c = chunks.get(key);
            if (c == null && !chunks.containsKey(key)) {
                c = world.getChunk(cx, cz, ChunkStatus.FULL, false);
                chunks.put(key, c);
            }
            return c;
        }

        boolean loaded(int x, int z) {
            return chunk(x >> 4, z >> 4) != null;
        }

        /** Block state at a position, or null when the chunk is not loaded. */
        BlockState state(int x, int y, int z) {
            ChunkAccess c = chunk(x >> 4, z >> 4);
            if (c == null) return null;
            return c.getBlockState(pos.set(x, y, z));
        }

        /**
         * MOTION_BLOCKING heightmap value for a column (the y just above
         * the highest motion-blocking block), or Integer.MIN_VALUE when
         * the chunk is not loaded. Used as the starting height for
         * downward scans: checking at most one extra air block keeps the
         * result identical to scanning the full window.
         */
        int heightTop(int x, int z) {
            ChunkAccess c = chunk(x >> 4, z >> 4);
            if (c == null) return Integer.MIN_VALUE;
            return c.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING).getFirstAvailable(x & 15, z & 15);
        }
    }

    private static long pack(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFF_FFFFL);
    }

    private static int cellX(long key) {
        return (int) (key >> 32);
    }

    private static int cellZ(long key) {
        return (int) key;
    }

    // ------------------------------------------------------------------
    // Destinations
    // ------------------------------------------------------------------

    /** Parking blocks, stations and structures reachable as destinations. */
    public List<Destination> computeDestinations(ServerLevel world, VehicleState v) {
        List<Destination> out = new ArrayList<>();
        WorldView view = new WorldView(world);
        int cx = (int) Math.floor(v.position.x);
        int cz = (int) Math.floor(v.position.z);
        int cy = (int) Math.floor(v.position.y);
        int radius = 96;
        Set<Long> seen = new HashSet<>();
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                int top = view.heightTop(x, z);
                if (top == Integer.MIN_VALUE) continue;
                // Session 4: same heightmap anchoring as scanRoads —
                // a parking block more than 10 m above/below the
                // vehicle was invisible as a destination.
                int startY = top;
                int yBot = Math.max(top - 24, Math.min(cy - 10, top - 1));
                for (int y = startY; y >= yBot; y--) {
                    BlockState st = view.state(x, y, z);
                    if (st != null && st.is(UtBlocks.PARKING_BLOCK)) {
                        if (seen.add(pack(x, z))) {
                            out.add(new Destination(
                                    String.format("駐車ブロック (%d, %d, %d)", x, y, z),
                                    new Vec3(x + 0.5, y + 1.0, z + 0.5), true, true));
                        }
                        break; // one parking block per column is enough
                    }
                }
            }
        }
        out.sort(Comparator.comparingDouble(d -> d.target().distanceToSqr(v.position)));
        if (v.world == net.minecraft.world.level.Level.OVERWORLD) for (Map.Entry<String, Vec3> station : InfraManager.INSTANCE.stationPlaces().entrySet()) {
            Vec3 w = station.getValue();
            out.add(new Destination("駅: " + station.getKey()
                    + String.format(" (%.0f, %.0f, %.0f)", w.x, w.y, w.z), w, false, true));
        }
        addStructureDestinations(world, v, out);
        lastDestinations.put(lastPlayerKey(v), out);
        return out;
    }

    /**
     * Item 17: vanilla structures as destinations. Each supported type
     * is located once with the vanilla structure locator (the /locate
     * mechanism) and cached for the rest of the server run, hit or miss,
     * for each part of each world, because a locator sweep is far too expensive to repeat per menu
     * open. The target is the located position; arrival is horizontal
     * (the vehicle stops next to the structure's centre coordinates).
     */
    private void addStructureDestinations(ServerLevel world, VehicleState v, List<Destination> out) {
        BlockPos origin = BlockPos.containing(v.position);
        for (String[] type : STRUCTURE_TYPES) {
            // The nearest one of here: another world, or a place far away, has others.
            String key = type[0] + " " + world.dimension().identifier() + " " + (origin.getX() >> 11) + " " + (origin.getZ() >> 11);
            Optional<Destination> cached = structureCache.get(key);
            if (cached == null) {
                cached = locateStructure(world, type[0], type[1], origin);
                structureCache.put(key, cached);
            }
            cached.ifPresent(out::add);
        }
    }

    private Optional<Destination> locateStructure(ServerLevel world, String id,
                                                  String label, BlockPos origin) {
        try {
            var registry = world.registryAccess().lookupOrThrow(Registries.STRUCTURE);
            HolderSet<Structure> entries;
            if (id.equals("tag:village")) {
                List<net.minecraft.core.Holder<Structure>> refs = new ArrayList<>();
                registry.getTagOrEmpty(StructureTags.VILLAGE).forEach(refs::add);
                if (refs.isEmpty()) return Optional.empty();
                entries = HolderSet.direct(refs);
            } else {
                var entry = registry.get(Identifier.parse(id));
                if (entry.isEmpty()) return Optional.empty();
                entries = HolderSet.direct(entry.get());
            }
            var found = world.getChunkSource().getGenerator()
                    .findNearestMapStructure(world, entries, origin, STRUCTURE_SEARCH_RADIUS, false);
            if (found == null) return Optional.empty();
            BlockPos p = found.getFirst();
            return Optional.of(new Destination(
                    String.format("構造物: %s (%d, %d)", label, p.getX(), p.getZ()),
                    new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5), false, false));
        } catch (RuntimeException e) {
            LOGGER.warn("[UT] structure locate failed for {}: {}", id, e.toString());
            return Optional.empty();
        }
    }

    // Destinations are remembered per driver; the key is resolved through
    // the vehicle's current driver seat.
    private UUID lastPlayerKey(VehicleState v) {
        for (Map.Entry<UUID, Integer> e : v.riders.entrySet()) {
            if (e.getValue() == 0) return e.getKey();
        }
        return v.uuid;
    }

    public List<Destination> lastDestinations(UUID playerUuid) {
        return lastDestinations.getOrDefault(playerUuid, List.of());
    }

    public void rememberDestinations(UUID playerUuid, List<Destination> list) {
        lastDestinations.put(playerUuid, list);
    }

    // ------------------------------------------------------------------
    // Route planning (items 9, 10, 11, 15-primary, 17)
    // ------------------------------------------------------------------

    /**
     * Precompute the full route from a position to a destination. The
     * vehicle never departs on a partial plan: either this returns a
     * reachable plan, or the drive is refused (item 10 + 11).
     */
    /** Planning-box margin around the start↔destination rectangle.
     *  A flat ±28 m box starved the off-road route candidate: a
     *  60 m-wide pond fills the whole box width, so no detour around
     *  it exists inside the box even though the vehicle can simply
     *  drive around (field test, round 2). The margin now grows with
     *  trip distance; the Planner still clamps the box to 384. */
    private static int planMargin(Vec3 a, Vec3 b) {
        double d = Math.hypot(a.x - b.x, a.z - b.z);
        return (int) Math.min(160.0, 28.0 + d * 0.35);
    }

    /**
     * Full route planning for one destination. REENTRANT (session 3,
     * multicore groundwork): creates its own Planner/WorldView, reads
     * only already-loaded chunks, and writes NO shared state, so
     * worker threads may call it in parallel. It deliberately does
     * NOT load chunks — call ensureCorridorLoaded on the server
     * thread first when the destination area may be ungenerated
     * (startDrive and the replan path already do).
     */
    public PlanResult planRoute(ServerLevel world, Vec3 from, Destination dest,
                                UUID selfVehicle, Exclusions ex) {
        return planRouteInternal(world, from, dest, selfVehicle, ex, 0);
    }

    /**
     * marginBonus widens the planning box for escalated replans
     * (session 3 item 1 — the search area grows with every attempt
     * instead of repeating the same failing search). Same
     * reentrancy contract as planRoute.
     */
    private PlanResult planRouteInternal(ServerLevel world, Vec3 from, Destination dest,
                                         UUID selfVehicle, Exclusions ex, int marginBonus) {
        long t0 = System.nanoTime();
        int m = planMargin(from, dest.target()) + marginBonus;
        Planner planner = new Planner(world,
                (int) Math.floor(Math.min(from.x, dest.target().x)) - m,
                (int) Math.floor(Math.max(from.x, dest.target().x)) + m,
                (int) Math.floor(Math.min(from.z, dest.target().z)) - m,
                (int) Math.floor(Math.max(from.z, dest.target().z)) + m,
                from, selfVehicle, 384 + marginBonus * 2);
        PlanResult r = planner.plan(from, dest, ex);
        return withTotal(r, t0);
    }

    /**
     * Route previews for the destination map (item 12): one shared road
     * scan over the union of all destinations, then a plan per
     * destination (capped, nearest first as listed). Entries beyond the
     * cap come back null (= no preview available).
     */
    public List<PlanResult> planPreviews(ServerLevel world, VehicleState v,
                                         List<Destination> dests) {
        long t0 = System.nanoTime();
        List<PlanResult> out = new ArrayList<>();
        if (dests.isEmpty()) return out;
        // Session 3: a single-destination preview IS a drive plan
        // (the remote-drive path plans through here), so on the
        // server thread it gets the same corridor loading as a
        // manned start — a vehicle parked in an unloaded chunk (e.g.
        // a taxi left at a charging spot) can now be planned for,
        // and can physically move, instead of sitting frozen while
        // its replans repeat the same blind plan. The load is
        // guarded to the server thread so this method stays
        // reentrant for parallel planners: off-thread callers get a
        // pure plan over whatever chunks are loaded (and can call
        // ensureCorridorLoaded on the server thread beforehand).
        // Multi-destination previews (the destination map) never
        // load: opening a menu must not generate terrain.
        if (dests.size() == 1 && onServerThread(world)) {
            holdCorridor(world, v.uuid, v.position, dests.get(0).target());
        }
        int minX = (int) Math.floor(v.position.x), maxX = minX;
        int minZ = (int) Math.floor(v.position.z), maxZ = minZ;
        // One scan serves all that are near. A village a kilometre away would pull its box off the vehicle.
        for (Destination d : dests) {
            if (dests.size() > 1 && !near(v, d, 160)) continue;
            minX = Math.min(minX, (int) Math.floor(d.target().x));
            maxX = Math.max(maxX, (int) Math.floor(d.target().x));
            minZ = Math.min(minZ, (int) Math.floor(d.target().z));
            maxZ = Math.max(maxZ, (int) Math.floor(d.target().z));
        }
        Planner planner = new Planner(world, minX - 28, maxX + 28, minZ - 28, maxZ + 28,
                v.position, v.uuid);
        int cap = Math.min(dests.size(), 16), apart = 0;
        for (int i = 0; i < dests.size(); i++) {
            if (i < cap && (dests.size() == 1 || near(v, dests.get(i), 160))) {
                out.add(withTotal(planner.plan(v.position, dests.get(i), new Exclusions()), t0));
            } else if (near(v, dests.get(i), 320) && apart++ < 4) {
                out.add(planRoute(world, v.position, dests.get(i), v.uuid, new Exclusions()));
            } else {
                out.add(null);
            }
        }
        return out;
    }

    private static boolean near(VehicleState v, Destination d, double within) {
        return Math.max(Math.abs(d.target().x - v.position.x), Math.abs(d.target().z - v.position.z)) <= within;
    }

    /** Remaining route of an active drive (for the map's live route line). */
    public List<Vec3> activeRoutePoints(UUID vehicleUuid) {
        Drive d = drives.get(vehicleUuid);
        if (d == null) return List.of();
        return new ArrayList<>(d.waypoints.subList(d.wpIndex, d.waypoints.size()));
    }

    /**
     * Session 4: final sanity pass over a route about to be DRIVEN
     * (the planner's own candidates are already checker-validated;
     * this guards the hand-off). Drops non-finite points (a corrupt
     * point makes the pursuit steering compute atan2 of NaN and the
     * vehicle spins or freezes) and consecutive near-duplicates
     * (path simplification can emit the same point twice; a
     * zero-length segment makes the lookahead aim at the vehicle's
     * own position for a tick), and guarantees the route ends
     * exactly at the target. Returns a fresh list.
     */
    public static List<Vec3> sanitizeRoute(List<Vec3> wps, Vec3 target) {
        List<Vec3> out = new ArrayList<>(wps.size());
        for (Vec3 p : wps) {
            if (p == null || !Double.isFinite(p.x) || !Double.isFinite(p.y)
                    || !Double.isFinite(p.z)) {
                LOGGER.warn("[UT] route sanitize: dropped a non-finite waypoint");
                continue;
            }
            if (!out.isEmpty()) {
                Vec3 q = out.get(out.size() - 1);
                if (Math.hypot(p.x - q.x, p.z - q.z) < 0.25) continue;
            }
            out.add(p);
        }
        if (out.isEmpty()) {
            out.add(target);
        } else {
            Vec3 lastP = out.get(out.size() - 1);
            if (Math.hypot(lastP.x - target.x, lastP.z - target.z) > 0.01) {
                out.add(target);
            }
        }
        return out;
    }

    private static PlanResult withTotal(PlanResult r, long t0) {
        return new PlanResult(r.reachable(), r.failReason(), r.waypoints(), r.roadPointCount(),
                r.scanMs(), r.astarMs(), r.checkMs(),
                (System.nanoTime() - t0) / 1_000_000, r.roadCells());
    }

    /**
     * One planning context: a road scan over a fixed box with obstacle
     * filtering applied, plus the keep-out discs of all other vehicles.
     * Planning several destinations against one Planner shares the scan.
     */
    private final class Planner {
        final WorldView view;
        final Map<Long, Integer> roads;
        final List<double[]> vehicleDiscs = new ArrayList<>();
        final long scanMs;
        final int roadCellsRaw;
        /** Effective planning box (after the 384-cell clamp). */
        final int minX, maxX, minZ, maxZ;
        // Terrain-grid cache for the off-road route candidate
        // (round-2 item 2): built lazily, shared by all plans of this
        // Planner. terrKind: 0 = unknown/unloaded, 1 = solid (terrGround
        // holds the surface y), 2 = water surface, 3 = no ground within
        // probe range (impassable; session 3 — used to be lumped with 0).
        double[] terrGround;
        byte[] terrKind;
        int terrNx, terrNz, terrCell;
        /** Step-midpoint ground samples for the terrain A*, cached per
         *  midpoint column (fix3: fence/wall detection inside a step). */
        final Map<Long, Ground> edgeMidCache = new HashMap<>();
        /** Session 3: whether each terrain cell's surface was found by
         *  the deep landing probe (a cliff foot / valley floor cell the
         *  vehicle reaches by falling, not by driving). */
        boolean[] terrFall;
        /** Session 3: the terrain candidate's exact-check failure, kept
         *  so detours can be tried around ITS failure point too. */
        CheckResult lastTerrainFail;

        Planner(ServerLevel world, int minX, int maxX, int minZ, int maxZ,
                Vec3 from, UUID selfVehicle) {
            this(world, minX, maxX, minZ, maxZ, from, selfVehicle, 384);
        }

        Planner(ServerLevel world, int minX, int maxX, int minZ, int maxZ,
                Vec3 from, UUID selfVehicle, int boxCap) {
            // Same box clamp as the original startDrive: at most
            // boxCap cells per axis (384 normally; escalated replans
            // widen it, session 3). Session 4 fix: the clamp used to
            // centre the shrunken box on the START, which threw the
            // DESTINATION out of the scanned area on any trip longer
            // than about half the cap — the road scan and terrain
            // grid then covered only the departure half, the goal
            // cell snap found nothing near the target, and the route
            // degraded to "box edge, then one long straight leg".
            // The box passed in is the start↔destination rectangle
            // plus margin, so centring the clamp on the BOX CENTRE
            // keeps both endpoints (and the corridor between them)
            // inside for every trip up to the cap length.
            if (maxX - minX > boxCap) {
                int cx = (minX + maxX) / 2;
                minX = cx - boxCap / 2;
                maxX = cx + boxCap / 2;
            }
            if (maxZ - minZ > boxCap) {
                int cz = (minZ + maxZ) / 2;
                minZ = cz - boxCap / 2;
                maxZ = cz + boxCap / 2;
            }
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.view = new WorldView(world);
            long tS0 = System.nanoTime();
            this.roads = scanRoads(view, minX, maxX, minZ, maxZ, (int) Math.floor(from.y));
            this.roadCellsRaw = roads.size();
            // Other vehicles are plan-time obstacles (snapshot): two
            // keep-out discs per vehicle, centred on its front and rear
            // halves, so even a long truck is covered along its whole
            // length — a route threading the discs would physically
            // clip the vehicle.
            for (VehicleState u : VehicleManager.INSTANCE.all()) {
                if (u.uuid.equals(selfVehicle) || u.world != world.dimension()) continue;
                if (u.position.x < minX - 10 || u.position.x > maxX + 10
                        || u.position.z < minZ - 10 || u.position.z > maxZ + 10) continue;
                VehicleDefinition def = VehicleManager.INSTANCE.definition(u.definitionId);
                double w = def != null ? def.width() : 2.0;
                double len = def != null ? def.length() : 4.0;
                double r = Math.max(w, 1.6) / 2.0 + 0.7;
                double[] f = forwardOf(u.yaw);
                double off = len / 4.0;
                vehicleDiscs.add(new double[]{
                        u.position.x + f[0] * off, u.position.z + f[1] * off, r});
                vehicleDiscs.add(new double[]{
                        u.position.x - f[0] * off, u.position.z - f[1] * off, r});
            }
            this.scanMs = (System.nanoTime() - tS0) / 1_000_000;
        }

        PlanResult plan(Vec3 from, Destination dest, Exclusions ex) {
            // One Planner serves many plans (menu previews): per-plan
            // scratch state must not leak between destinations.
            lastTerrainFail = null;
            // Road map with the static obstacle filter applied (walls /
            // water ON roads, other vehicles), plus this plan's own
            // exclusions. The static part is computed once per Planner
            // and shared by all its plans (menu previews plan many
            // destinations against one scan).
            Map<Long, Integer> grid = gridFor(ex);
            List<double[]> discs = new ArrayList<>(vehicleDiscs);
            discs.addAll(ex.discs);

            long astarMs = 0;
            long checkMs = 0;
            CheckResult firstFail = null;

            // Candidate 1: the road network (preferred when it reaches).
            Long startCell = nearestCell(grid, from.x, from.z, 64);
            Long goalCell = nearestCell(grid, dest.target().x, dest.target().z, 64);
            if (startCell != null && goalCell != null) {
                long tA0 = System.nanoTime();
                List<Long> path = astar(grid, startCell, goalCell);
                astarMs = (System.nanoTime() - tA0) / 1_000_000;
                if (path != null && !path.isEmpty()) {
                    List<Vec3> wps = pathToWaypoints(path, grid);
                    int rpc = wps.size();
                    wps.add(dest.target());
                    long tC0 = System.nanoTime();
                    CheckResult cr = checkRoute(view, from, wps, dest, discs);
                    checkMs += (System.nanoTime() - tC0) / 1_000_000;
                    if (cr.ok()) {
                        return new PlanResult(true, "", wps, rpc, scanMs, astarMs, checkMs, 0, grid.size());
                    }
                    firstFail = preferReason(firstFail, cr);
                    // Session 3: the road path failed its exact check
                    // at one spot — ban that cell and run the road A*
                    // once more before giving up on the network. The
                    // network usually has another street; the first
                    // search had no reason to avoid the blocked cell.
                    Exclusions exR = new Exclusions();
                    exR.cells.addAll(ex.cells);
                    exR.cells.add(pack((int) Math.floor(cr.failX()),
                            (int) Math.floor(cr.failZ())));
                    exR.discs.addAll(ex.discs);
                    Map<Long, Integer> gridR = gridFor(exR);
                    Long startR = nearestCell(gridR, from.x, from.z, 64);
                    Long goalR = nearestCell(gridR, dest.target().x, dest.target().z, 64);
                    if (startR != null && goalR != null) {
                        List<Long> pathR = astar(gridR, startR, goalR);
                        if (pathR != null && !pathR.isEmpty()) {
                            List<Vec3> wpsR = pathToWaypoints(pathR, gridR);
                            int rpcR = wpsR.size();
                            wpsR.add(dest.target());
                            long tC1 = System.nanoTime();
                            CheckResult crR = checkRoute(view, from, wpsR, dest, discs);
                            checkMs += (System.nanoTime() - tC1) / 1_000_000;
                            if (crR.ok()) {
                                return new PlanResult(true, "", wpsR, rpcR,
                                        scanMs, astarMs, checkMs, 0, grid.size());
                            }
                            firstFail = preferReason(firstFail, crR);
                        }
                    }
                }
            }
            // Candidate 2: straight over the terrain.
            List<Vec3> direct = new ArrayList<>(List.of(dest.target()));
            long tC0 = System.nanoTime();
            CheckResult cr = checkRoute(view, from, direct, dest, discs);
            checkMs += (System.nanoTime() - tC0) / 1_000_000;
            if (cr.ok()) {
                return new PlanResult(true, "", direct, 0, scanMs, astarMs, checkMs, 0, grid.size());
            }
            firstFail = preferReason(firstFail, cr);
            // Candidate 3 (round-2 item 2): a routed path over a coarse
            // terrain grid. The straight line is not the only way
            // off-road — a pond, a river bend or a cliff band crossing
            // the direct line used to end the search here even though
            // the vehicle can simply drive around it.
            PlanResult terr = tryTerrainRoute(from, dest, discs, scanMs, astarMs, checkMs, grid.size());
            if (terr != null) return terr;
            // Candidate 4: side-step detours around the point where a
            // route failed (a pond edge, a short wall, a vehicle) —
            // tried shortest first. Session 3: detours are tried
            // around the BEST failure point of any candidate so far
            // (not only the direct line's), and around the terrain
            // route's own failure point when it differs.
            PlanResult detour = tryDetours(from, dest, firstFail, discs, scanMs, astarMs, checkMs, grid.size());
            if (detour != null) return detour;
            if (lastTerrainFail != null
                    && Math.hypot(lastTerrainFail.failX() - firstFail.failX(),
                    lastTerrainFail.failZ() - firstFail.failZ()) > 2.0) {
                detour = tryDetours(from, dest, lastTerrainFail, discs,
                        scanMs, astarMs, checkMs, grid.size());
                if (detour != null) return detour;
            }
            // Candidate 5 (session 3): via a laterally offset trip
            // midpoint — for obstacle BANDS too wide for a local
            // side-step (a long wall, a river bend), where the way
            // around is a genuinely different line, not a hop.
            PlanResult via = tryViaMidpoints(from, dest, discs, scanMs, astarMs, checkMs, grid.size());
            if (via != null) return via;
            // Candidate 6 (session 3): parking destinations get a
            // per-direction final approach (staging point 3 m out,
            // then the block centre). The long legs can all pass
            // while the last metres fail from one side only — a step
            // at the block's edge, a charger block beside it — and
            // completing SHORT of the block is exactly what a return
            // drive must not do (fix-round leftover b).
            if (dest.parking()) {
                PlanResult appr = tryParkingApproach(from, dest, discs,
                        scanMs, astarMs, checkMs, grid.size());
                if (appr != null) return appr;
            }
            // Candidate 7 (session 3): escape routes. When every
            // candidate fails within a few metres of the START, the
            // vehicle is boxed in where it stands (nose against a
            // fence, a charger block ahead, another vehicle alongside
            // — the charging-spot pickup failure, fix-round leftover
            // a). Try routes whose first leg drives a few metres OUT
            // of the trap in each compass direction, then on to the
            // destination; the checker validates both legs.
            PlanResult esc = tryEscape(from, dest, firstFail, discs, ex,
                    scanMs, astarMs, checkMs, grid.size());
            if (esc != null) return esc;
            return new PlanResult(false, firstFail.reason(), List.of(), 0,
                    scanMs, astarMs, checkMs, 0, grid.size());
        }

        /**
         * Session 3: routes via a laterally offset trip midpoint
         * (both sides, offset ~30% of the trip length, capped). Each
         * candidate is the two-leg polyline [midpoint, target],
         * fully validated by the exact checker.
         */
        private PlanResult tryViaMidpoints(Vec3 from, Destination dest, List<double[]> discs,
                                           long scanMs, long astarMs, long checkMs, int cells) {
            double dx = dest.target().x - from.x, dz = dest.target().z - from.z;
            double len = Math.hypot(dx, dz);
            if (len < 30.0) return null;
            double off = Math.min(40.0, len * 0.3);
            double px = dz / len, pz = -dx / len;
            long tC = checkMs;
            for (double side : new double[]{1.0, -1.0}) {
                Vec3 mid = new Vec3(from.x + dx * 0.5 + px * off * side, from.y,
                        from.z + dz * 0.5 + pz * off * side);
                List<Vec3> wps = new ArrayList<>(List.of(mid, dest.target()));
                long tC0 = System.nanoTime();
                CheckResult cr = checkRoute(view, from, wps, dest, discs);
                tC += (System.nanoTime() - tC0) / 1_000_000;
                if (cr.ok()) {
                    return new PlanResult(true, "", wps, 0, scanMs, astarMs, tC, 0, cells);
                }
            }
            return null;
        }

        /**
         * Session 3: final-approach candidates for a parking target:
         * a staging point 3 m from the block centre in each of the
         * eight compass directions, then the centre itself. Only the
         * approach direction differs from the plain candidates; that
         * is precisely what fails when the last metres are blocked
         * from one side.
         */
        private PlanResult tryParkingApproach(Vec3 from, Destination dest, List<double[]> discs,
                                              long scanMs, long astarMs, long checkMs, int cells) {
            long tC = checkMs;
            Vec3 c = dest.target();
            for (int k = 0; k < 8; k++) {
                double ang = Math.PI / 4.0 * k;
                Vec3 staging = new Vec3(c.x + Math.cos(ang) * 3.0, c.y,
                        c.z + Math.sin(ang) * 3.0);
                if (Math.hypot(staging.x - from.x, staging.z - from.z) < 1.0) continue;
                List<Vec3> wps = new ArrayList<>(List.of(staging, c));
                long tC0 = System.nanoTime();
                CheckResult cr = checkRoute(view, from, wps, dest, discs);
                tC += (System.nanoTime() - tC0) / 1_000_000;
                if (cr.ok()) {
                    return new PlanResult(true, "", wps, 0, scanMs, astarMs, tC, 0, cells);
                }
            }
            return null;
        }

        /**
         * Session 3: escape candidates for a vehicle boxed in at its
         * start position. Only attempted when the best failure so far
         * sits within 6 m of the start and the start itself is solid
         * ground (a vehicle floating in water cannot drive out at
         * all). The first leg is 4 m in one compass direction; the
         * driver turns in place toward it (the tick steers yaw even
         * at standstill), so side and rear escapes are driveable.
         */
        private PlanResult tryEscape(Vec3 from, Destination dest, CheckResult firstFail,
                                     List<double[]> discs, Exclusions ex, long scanMs,
                                     long astarMs, long checkMs, int cells) {
            if (firstFail == null) return null;
            if (Math.hypot(firstFail.failX() - from.x, firstFail.failZ() - from.z) > 6.0) {
                return null;
            }
            Ground g0 = sampleGround(view, from.x, from.z, from.y);
            if (g0.kind() != 1) return null;
            long tC = checkMs;
            for (int k = 0; k < 8; k++) {
                double ang = Math.PI / 4.0 * k;
                Vec3 out = new Vec3(from.x + Math.cos(ang) * 4.0, from.y,
                        from.z + Math.sin(ang) * 4.0);
                List<Vec3> wps = new ArrayList<>(List.of(out, dest.target()));
                long tC0 = System.nanoTime();
                CheckResult cr = checkRoute(view, from, wps, dest, discs);
                tC += (System.nanoTime() - tC0) / 1_000_000;
                if (cr.ok()) {
                    return new PlanResult(true, "", wps, 0, scanMs, astarMs, tC, 0, cells);
                }
            }
            // Session 4: the straight second leg is the weak point of
            // the original escape — a vehicle boxed in by a fence
            // band fails it in every direction, because the straight
            // line from ANY nearby escape point crosses the same band
            // (the gate is the only way through, and it is not on a
            // straight line from here). Compose the escape leg with
            // a real road route from the escape point instead: drive
            // out of the trap, join the network, ride it to the goal
            // cell, then the destination. The full polyline still has
            // to pass the exact checker.
            Map<Long, Integer> grid = gridFor(ex);
            Long goalCell = nearestCell(grid, dest.target().x, dest.target().z, 64);
            if (goalCell != null) {
                for (int k = 0; k < 8; k++) {
                    double ang = Math.PI / 4.0 * k;
                    Vec3 out = new Vec3(from.x + Math.cos(ang) * 4.0, from.y,
                            from.z + Math.sin(ang) * 4.0);
                    Long startCell = nearestCell(grid, out.x, out.z, 64);
                    if (startCell == null) continue;
                    List<Long> path = astar(grid, startCell, goalCell);
                    if (path == null || path.isEmpty()) continue;
                    List<Vec3> roadWps = pathToWaypoints(path, grid);
                    List<Vec3> wps = new ArrayList<>();
                    wps.add(out);
                    wps.addAll(roadWps);
                    wps.add(dest.target());
                    long tC0 = System.nanoTime();
                    CheckResult cr = checkRoute(view, from, wps, dest, discs);
                    tC += (System.nanoTime() - tC0) / 1_000_000;
                    if (cr.ok()) {
                        return new PlanResult(true, "", wps, roadWps.size(),
                                scanMs, astarMs, tC, 0, cells);
                    }
                }
            }
            return null;
        }

        /**
         * Build the terrain grid over the planning box (2 m cells):
         * for every cell, the surface kind and height from the same
         * ground sampler the route checker uses, anchored at the
         * column heightmap so the true surface is always in range.
         */
        private void buildTerrain() {
            terrCell = 2;
            terrNx = (maxX - minX) / terrCell + 1;
            terrNz = (maxZ - minZ) / terrCell + 1;
            terrGround = new double[terrNx * terrNz];
            terrKind = new byte[terrNx * terrNz];
            terrFall = new boolean[terrNx * terrNz];
            for (int i = 0; i < terrNx; i++) {
                for (int j = 0; j < terrNz; j++) {
                    double wx = minX + i * terrCell + terrCell / 2.0;
                    double wz = minZ + j * terrCell + terrCell / 2.0;
                    int idx = j * terrNx + i;
                    int top = view.heightTop((int) Math.floor(wx), (int) Math.floor(wz));
                    if (top == Integer.MIN_VALUE) {
                        terrKind[idx] = 0; // unloaded: unknown
                        continue;
                    }
                    Ground g = sampleGround(view, wx, wz, top);
                    if (g.kind() == 1) {
                        terrKind[idx] = 1;
                        terrGround[idx] = g.y();
                    } else if (g.kind() == 2) {
                        terrKind[idx] = 2;
                    } else if (g.kind() == 0) {
                        // Session 3: "nothing within the scan window"
                        // used to be lumped with unloaded-unknown and
                        // treated as passable, so the grid routed over
                        // pits and cliff voids the exact checker then
                        // rejected. Classify by the landing probe the
                        // checker itself uses: a solid landing far
                        // below is a FALL cell (reachable by dropping,
                        // at its landing height), water is water, and
                        // no landing at all is impassable (kind 3).
                        Ground land = probeLanding(view, wx, wz, top);
                        if (land.kind() == 1) {
                            terrKind[idx] = 1;
                            terrGround[idx] = land.y();
                            terrFall[idx] = true;
                        } else if (land.kind() == 2) {
                            terrKind[idx] = 2;
                        } else {
                            terrKind[idx] = 3;
                        }
                    } else {
                        terrKind[idx] = 0;
                    }
                }
            }
        }

        /**
         * Off-road routing on the terrain grid (round-2 item 2): A*
         * over the 2 m cells where a step is allowed when the target
         * cell is not water, sits outside every keep-out disc, and —
         * when both cells' heights are known — rises or drops by at
         * most 2.4 m per cell (the vehicle's front/rear ground
         * averaging bridges more than a single centreline sample
         * suggests). Unknown (unloaded) cells are passable at a cost
         * penalty, matching the route checker's "cannot judge"
         * treatment. The resulting polyline still has to pass the
         * exact checkRoute gate, so the grid may be optimistic but
         * never unsound: if the exact check rejects it, the candidate
         * simply does not exist.
         */
        private PlanResult tryTerrainRoute(Vec3 from, Destination dest, List<double[]> discs,
                                           long scanMs, long astarMs, long checkMs, int cells) {
            int spanX = maxX - minX, spanZ = maxZ - minZ;
            if (spanX > 768 || spanZ > 768) return null;
            if (terrKind == null) buildTerrain();
            int n = terrNx * terrNz;
            if (n < 4 || n > 200_000) return null;
            boolean[] pass = new boolean[n];
            for (int idx = 0; idx < n; idx++) {
                // Water (2) and known no-ground (3) cells are never
                // passable; unknown (0, unloaded) cells stay passable
                // at the A* cost penalty, as before.
                if (terrKind[idx] == 2 || terrKind[idx] == 3) continue;
                double wx = minX + (idx % terrNx) * terrCell + terrCell / 2.0;
                double wz = minZ + (idx / terrNx) * terrCell + terrCell / 2.0;
                if (discHit(discs, wx, wz)) continue;
                pass[idx] = true;
            }
            int si = terrainIndex(from.x, from.z);
            int gi = terrainIndex(dest.target().x, dest.target().z);
            if (!pass[gi]) gi = nearestPassable(pass, gi);
            if (gi < 0) return null;
            if (!pass[si]) si = nearestPassable(pass, si);
            if (si < 0) return null;
            List<Integer> path = terrainAstar(pass, si, gi);
            if (path == null) return null;
            // Waypoints: EVERY cell centre of the path, then the
            // destination. An earlier version simplified the polyline
            // (direction changes / every ~10 m), but the chords cut
            // corners of impassable cells — a route around a pond
            // clipped the pond's corner cell and the exact checker
            // rightly rejected it (field test, round 2). Following
            // the cell centres keeps the driven line inside the cells
            // the search proved passable.
            List<Vec3> wps = new ArrayList<>();
            for (int k = 1; k < path.size(); k++) {
                int b = path.get(k);
                wps.add(new Vec3(minX + (b % terrNx) * terrCell + terrCell / 2.0, 0,
                        minZ + (b / terrNx) * terrCell + terrCell / 2.0));
            }
            if (wps.isEmpty()) {
                wps.add(new Vec3(minX + (gi % terrNx) * terrCell + terrCell / 2.0, 0,
                        minZ + (gi / terrNx) * terrCell + terrCell / 2.0));
            }
            wps.add(dest.target());
            long tC0 = System.nanoTime();
            CheckResult cr = checkRoute(view, from, wps, dest, discs);
            long tC = (System.nanoTime() - tC0) / 1_000_000;
            if (!cr.ok()) {
                // Session 3: keep the failure so plan() can also try
                // detours around THIS candidate's failure point.
                lastTerrainFail = cr;
                return null;
            }
            return new PlanResult(true, "", wps, 0, scanMs, astarMs, checkMs + tC, 0, cells);
        }

        private int terrainIndex(double x, double z) {
            int i = (int) Math.floor((x - minX) / terrCell);
            int j = (int) Math.floor((z - minZ) / terrCell);
            i = Math.max(0, Math.min(terrNx - 1, i));
            j = Math.max(0, Math.min(terrNz - 1, j));
            return j * terrNx + i;
        }

        /** Nearest passable cell by expanding Chebyshev rings (max ~12 cells). */
        private int nearestPassable(boolean[] pass, int idx) {
            int cx = idx % terrNx, cz = idx / terrNx;
            for (int r = 1; r <= 12; r++) {
                int best = -1;
                double bestSq = Double.MAX_VALUE;
                for (int i = Math.max(0, cx - r); i <= Math.min(terrNx - 1, cx + r); i++) {
                    for (int j = Math.max(0, cz - r); j <= Math.min(terrNz - 1, cz + r); j++) {
                        if (Math.max(Math.abs(i - cx), Math.abs(j - cz)) != r) continue;
                        int c = j * terrNx + i;
                        if (!pass[c]) continue;
                        double ddx = i - cx, ddz = j - cz;
                        double sq = ddx * ddx + ddz * ddz;
                        if (sq < bestSq) {
                            bestSq = sq;
                            best = c;
                        }
                    }
                }
                if (best >= 0) return best;
            }
            return -1;
        }

        private List<Integer> terrainAstar(boolean[] pass, int si, int gi) {
            int n = terrNx * terrNz;
            double[] g = new double[n];
            Arrays.fill(g, Double.MAX_VALUE);
            int[] came = new int[n];
            Arrays.fill(came, -1);
            boolean[] closed = new boolean[n];
            int gx = gi % terrNx, gz = gi / terrNx;
            // Session 4: same deterministic (f, h, index) tie-break
            // as the road A*.
            PriorityQueue<Integer> open = new PriorityQueue<>((a, b) -> {
                double ha = Math.hypot((a % terrNx) - gx, (a / terrNx) - gz) * terrCell;
                double hb = Math.hypot((b % terrNx) - gx, (b / terrNx) - gz) * terrCell;
                int c = Double.compare(g[a] + ha, g[b] + hb);
                if (c != 0) return c;
                c = Double.compare(ha, hb);
                if (c != 0) return c;
                return Integer.compare(a, b);
            });
            g[si] = 0.0;
            open.add(si);
            int[][] dxy = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
            int iter = 0;
            while (!open.isEmpty() && iter++ < 400_000) {
                int cur = open.poll();
                if (cur == gi) {
                    List<Integer> path = new ArrayList<>();
                    int c = cur;
                    while (c != -1) {
                        path.add(c);
                        c = came[c];
                    }
                    java.util.Collections.reverse(path);
                    return path;
                }
                if (closed[cur]) continue;
                closed[cur] = true;
                int cx = cur % terrNx, cz = cur / terrNx;
                for (int d = 0; d < 8; d++) {
                    int nx = cx + dxy[d][0], nz = cz + dxy[d][1];
                    if (nx < 0 || nz < 0 || nx >= terrNx || nz >= terrNz) continue;
                    int ni = nz * terrNx + nx;
                    if (!pass[ni] || closed[ni]) continue;
                    if (d % 2 == 1) {
                        // Diagonal step: the segment passes through the
                        // corner shared with both orthogonal neighbours,
                        // so both must be passable too — otherwise the
                        // route cuts the corner of a water/cliff cell.
                        if (!pass[cz * terrNx + nx] || !pass[nz * terrNx + cx]) continue;
                    }
                    double stepLen = terrCell * (d % 2 == 1 ? Math.sqrt(2.0) : 1.0);
                    double cost = stepLen;
                    if (terrKind[cur] == 1 && terrKind[ni] == 1) {
                        double dy = Math.abs(terrGround[ni] - terrGround[cur]);
                        if (dy > 2.4) {
                            // Session 3: a step DOWN onto a fall cell
                            // (a landing the probe found far below) is
                            // a fall, which the road physics performs
                            // and the exact checker allows — permit it
                            // at a heavy cost instead of vetoing every
                            // descent off a plateau edge. Climbing the
                            // same step stays forbidden (no fall helps
                            // you up), as do drops onto ordinary cells
                            // whose surface the grid already knows.
                            if (terrFall[ni] && terrGround[ni] < terrGround[cur]) {
                                cost *= 1.0 + dy * 0.35;
                                double ng = g[cur] + cost;
                                if (ng < g[ni]) {
                                    g[ni] = ng;
                                    came[ni] = cur;
                                    open.add(ni);
                                }
                            }
                            continue;
                        }
                        // Fix3: the 2.4 m centre-to-centre allowance
                        // priced a 1.5 m fence or a 2 m wall as a cheap
                        // slope, so the A* happily routed OVER fences
                        // and the exact checker (1.15 m rise limit)
                        // rejected the only path produced — the search
                        // never tried the gate. Sample the step's
                        // midpoint: if either half-step rises more
                        // than the checker's limit, the step crosses a
                        // wall-like edge and is not allowed. A smooth
                        // slope rises evenly and passes both halves,
                        // exactly as it passes the checker.
                        Ground gm = edgeMidpoint(cur, ni);
                        if (gm != null) {
                            if (gm.kind() == 2) continue; // water mid-step
                            if (gm.kind() == 1
                                    && (gm.y() - terrGround[cur] > 1.15
                                    || terrGround[ni] - gm.y() > 1.15)) {
                                continue;
                            }
                        }
                        cost *= 1.0 + 0.8 * dy / stepLen;
                    } else if (terrKind[ni] == 0) {
                        cost *= 1.6; // unknown ground: allowed, but prefer known
                    }
                    double ng = g[cur] + cost;
                    if (ng < g[ni]) {
                        g[ni] = ng;
                        came[ni] = cur;
                        open.add(ni);
                    }
                }
            }
            return null;
        }

        /**
         * Ground at the midpoint of a terrain-A* step between two cell
         * centres (fix3), sampled once per midpoint column and cached
         * for the life of this Planner. The reference height is the
         * higher endpoint, so the scan window covers both surfaces.
         * Returns null when either endpoint's ground is unknown.
         */
        private Ground edgeMidpoint(int a, int b) {
            if (terrKind[a] != 1 || terrKind[b] != 1) return null;
            double ax = minX + (a % terrNx) * terrCell + terrCell / 2.0;
            double az = minZ + (a / terrNx) * terrCell + terrCell / 2.0;
            double bx = minX + (b % terrNx) * terrCell + terrCell / 2.0;
            double bz = minZ + (b / terrNx) * terrCell + terrCell / 2.0;
            double mx = (ax + bx) / 2.0, mz = (az + bz) / 2.0;
            long key = pack((int) Math.round(mx), (int) Math.round(mz));
            Ground g = edgeMidCache.get(key);
            if (g == null) {
                g = sampleGround(view, mx, mz,
                        Math.max(terrGround[a], terrGround[b]));
                edgeMidCache.put(key, g);
            }
            return g;
        }

        /** The failure worth reporting: a terrain failure explains more
         *  than a disc failure (which may be a replan's own exclusion). */
        private static CheckResult preferReason(CheckResult cur, CheckResult next) {
            if (cur == null) return next;
            if (cur.discFail() && !next.discFail()) return next;
            return cur;
        }

        private PlanResult tryDetours(Vec3 from, Destination dest, CheckResult fail,
                                      List<double[]> discs, long scanMs, long astarMs,
                                      long checkMs, int cells) {
            double dx = dest.target().x - from.x, dz = dest.target().z - from.z;
            double len = Math.hypot(dx, dz);
            if (len < 8.0) return null;
            double px = dz / len, pz = -dx / len;
            double fx = dx / len, fz = dz / len;
            long tC = checkMs;
            // Fix3: two-point detours first — step aside BEFORE the
            // obstacle, cross its line at the lateral offset, then
            // rejoin. The original single mid point sat ON the obstacle
            // line (at the fail point plus a lateral offset), so the
            // approach segment ran diagonally into the obstacle's edge
            // cell and the one workable detour was rejected by the
            // checker (field repro: a gate 0.4 m past the sampled edge
            // of a fence line).
            // Session 3: wider offset ladder — a 5-9 m hop does not
            // clear long obstacles (a parked truck row, a wide pond
            // lobe); 14 m and 20 m crossings join the ladder, still
            // shortest first.
            for (double off : new double[]{5.0, 9.0, 14.0, 20.0}) {
                for (double side : new double[]{1.0, -1.0}) {
                    Vec3 near = new Vec3(fail.failX() - fx * 3.5 + px * off * side, from.y,
                            fail.failZ() - fz * 3.5 + pz * off * side);
                    Vec3 far = new Vec3(fail.failX() + fx * 3.5 + px * off * side, from.y,
                            fail.failZ() + fz * 3.5 + pz * off * side);
                    List<Vec3> wps = new ArrayList<>(List.of(near, far, dest.target()));
                    long tC0 = System.nanoTime();
                    CheckResult cr = checkRoute(view, from, wps, dest, discs);
                    tC += (System.nanoTime() - tC0) / 1_000_000;
                    if (cr.ok()) {
                        return new PlanResult(true, "", wps, 0, scanMs, astarMs, tC, 0, cells);
                    }
                }
            }
            for (double off : new double[]{5.0, 9.0, 14.0}) {
                for (double side : new double[]{1.0, -1.0}) {
                    Vec3 mid = new Vec3(fail.failX() + px * off * side, from.y,
                            fail.failZ() + pz * off * side);
                    List<Vec3> wps = new ArrayList<>(List.of(mid, dest.target()));
                    long tC0 = System.nanoTime();
                    CheckResult cr = checkRoute(view, from, wps, dest, discs);
                    tC += (System.nanoTime() - tC0) / 1_000_000;
                    if (cr.ok()) {
                        return new PlanResult(true, "", wps, 0, scanMs, astarMs, tC, 0, cells);
                    }
                }
            }
            return null;
        }

        private Map<Long, Integer> baseGrid;

        private Map<Long, Integer> gridFor(Exclusions ex) {
            if (baseGrid == null) {
                baseGrid = new HashMap<>(roads);
                applyStaticObstacles(baseGrid);
            }
            if (ex.cells.isEmpty() && ex.discs.isEmpty()) return baseGrid;
            Map<Long, Integer> grid = new HashMap<>(baseGrid);
            grid.keySet().removeIf(k -> ex.cells.contains(k)
                    || discHit(ex.discs, cellX(k) + 0.5, cellZ(k) + 0.5));
            return grid;
        }

        private static boolean discHit(List<double[]> discs, double x, double z) {
            for (double[] d : discs) {
                double ddx = x - d[0], ddz = z - d[1];
                if (ddx * ddx + ddz * ddz < d[2] * d[2]) return true;
            }
            return false;
        }

        /**
         * Remove road cells a vehicle cannot use: cells inside another
         * vehicle's keep-out disc, and cells whose surface is obstructed
         * — the ground sample on the cell must come back as the road
         * itself within one step (1.15 m), exactly the rule the road
         * physics applies while driving. A wall standing on the road or
         * water over it makes the cell impassable, so A* routes around
         * blocked road sections from the start (item 15 primary).
         */
        private void applyStaticObstacles(Map<Long, Integer> grid) {
            List<Long> remove = new ArrayList<>();
            for (Map.Entry<Long, Integer> e : grid.entrySet()) {
                long key = e.getKey();
                int x = cellX(key), z = cellZ(key);
                if (discHit(vehicleDiscs, x + 0.5, z + 0.5)) {
                    remove.add(key);
                    continue;
                }
                Ground g = sampleGround(view, x + 0.5, z + 0.5, e.getValue());
                if (g.kind() == 2 || (g.kind() == 1 && g.y() - e.getValue() > 1.15)) {
                    remove.add(key);
                }
            }
            for (long key : remove) grid.remove(key);
        }
    }

    /** Road (and parking) cells in a box; value = surface y (block top + 1). */
    private Map<Long, Integer> scanRoads(WorldView view, int minX, int maxX,
                                         int minZ, int maxZ, int yRef) {
        Map<Long, Integer> cells = new HashMap<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                int top = view.heightTop(x, z);
                if (top == Integer.MIN_VALUE) continue;
                // Session 4 fix: the scan window used to be anchored
                // at the VEHICLE's height (yRef + 6 down to yRef - 10),
                // so a road lying on terrain more than ~10 m above or
                // below the vehicle — a hilltop street, a valley road
                // inside the same planning box — was never seen, and
                // the road candidate silently did not exist for that
                // whole area. Anchor the window at the column's own
                // surface instead: from the heightmap top down at
                // most 24 levels (enough for a road under a tree
                // canopy or a low bridge), never shallower than the
                // old window where the two overlap.
                int startY = top;
                int yBot = Math.max(top - 24, Math.min(yRef - 10, top - 1));
                for (int y = startY; y >= yBot; y--) {
                    BlockState st = view.state(x, y, z);
                    if (st == null) break;
                    Block b = st.getBlock();
                    if (b == UtBlocks.ROAD_BLOCK || b == UtBlocks.PARKING_BLOCK) {
                        cells.put(pack(x, z), y + 1);
                        break;
                    }
                }
            }
        }
        return cells;
    }

    private Long nearestCell(Map<Long, Integer> roads, double x, double z, double maxDist) {
        Long best = null;
        double bestSq = maxDist * maxDist;
        for (long key : roads.keySet()) {
            double dx = cellX(key) + 0.5 - x;
            double dz = cellZ(key) + 0.5 - z;
            double sq = dx * dx + dz * dz;
            if (sq < bestSq) {
                bestSq = sq;
                best = key;
            }
        }
        return best;
    }

    private List<Long> astar(Map<Long, Integer> roads, long start, long goal) {
        if (LEGACY_ASTAR) return astarLegacy(roads, start, goal);
        return astarDirAware(roads, start, goal);
    }

    /**
     * Direction-aware A* over the road grid (round-2 item 4): eight
     * directions instead of four (no more staircase detours on
     * diagonal roads), a corner-cut guard (a diagonal step needs both
     * orthogonal neighbours to be road), and a turn penalty so that,
     * among near-equal lengths, the route with fewer bends wins —
     * every bend costs real driving time to slow down for. Step cost
     * is the true euclidean length times the road-edge penalty, so
     * the euclidean heuristic stays admissible. The search state is
     * (cell, incoming direction) because the cost of the next step
     * depends on it.
     */
    private List<Long> astarDirAware(Map<Long, Integer> roads, long start, long goal) {
        if (start == goal) return List.of(start);
        int n = roads.size();
        long[] keys = new long[n];
        Map<Long, Integer> index = new HashMap<>(Math.max(16, n * 2));
        int i = 0;
        for (long k : roads.keySet()) {
            keys[i] = k;
            index.put(k, i);
            i++;
        }
        Integer siBox = index.get(start), giBox = index.get(goal);
        if (siBox == null || giBox == null) return null;
        int si = siBox, gi = giBox;
        int gx = cellX(goal), gz = cellZ(goal);
        final int dirs = 9; // 0..7 = incoming direction, 8 = start (none)
        double[] g = new double[n * dirs];
        Arrays.fill(g, Double.MAX_VALUE);
        int[] came = new int[n * dirs];
        Arrays.fill(came, -1);
        boolean[] closed = new boolean[n * dirs];
        // Session 4: deterministic tie-breaking. The old comparator
        // ordered by f alone, so among equal-f states the heap order
        // (an artefact of insertion sequence) decided which of several
        // equal-cost routes came back. Prefer the smaller heuristic
        // (closer to the goal) on ties, then the smaller state id:
        // the same world state now always yields the same route, and
        // the search expands goal-ward instead of sideways.
        PriorityQueue<Integer> open = new PriorityQueue<>((a, b) -> {
            double ha = Math.hypot(cellX(keys[a / dirs]) - gx, cellZ(keys[a / dirs]) - gz);
            double hb = Math.hypot(cellX(keys[b / dirs]) - gx, cellZ(keys[b / dirs]) - gz);
            int c = Double.compare(g[a] + ha, g[b] + hb);
            if (c != 0) return c;
            c = Double.compare(ha, hb);
            if (c != 0) return c;
            return Integer.compare(a, b);
        });
        int startState = si * dirs + 8;
        g[startState] = 0.0;
        open.add(startState);
        int[][] dxy = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
        int iter = 0;
        while (!open.isEmpty() && iter++ < 2_000_000) {
            int cur = open.poll();
            int cell = cur / dirs, inDir = cur % dirs;
            if (cell == gi) {
                List<Long> path = new ArrayList<>();
                int s = cur;
                while (s != -1) {
                    path.add(keys[s / dirs]);
                    s = came[s];
                }
                java.util.Collections.reverse(path);
                return path;
            }
            if (closed[cur]) continue;
            closed[cur] = true;
            int cx = cellX(keys[cell]), cz = cellZ(keys[cell]);
            for (int d = 0; d < 8; d++) {
                int nx = cx + dxy[d][0], nz = cz + dxy[d][1];
                Integer ni = index.get(pack(nx, nz));
                if (ni == null) continue;
                boolean diag = d % 2 == 1;
                if (diag && (!roads.containsKey(pack(cx + dxy[d][0], cz))
                        || !roads.containsKey(pack(cx, cz + dxy[d][1])))) {
                    continue; // never cut a corner across a non-road cell
                }
                int nState = ni * dirs + d;
                if (closed[nState]) continue;
                double step = diag ? Math.sqrt(2.0) : 1.0;
                // Prefer the middle of wide roads (same rule as before).
                if (!roads.containsKey(pack(nx + 1, nz)) || !roads.containsKey(pack(nx - 1, nz))
                        || !roads.containsKey(pack(nx, nz + 1)) || !roads.containsKey(pack(nx, nz - 1))) {
                    step *= 1.15;
                }
                if (inDir != 8 && d != inDir) step += 0.45; // turn penalty
                double ng = g[cur] + step;
                if (ng < g[nState]) {
                    g[nState] = ng;
                    came[nState] = cur;
                    open.add(nState);
                }
            }
        }
        return null;
    }

    /**
     * The round-1 A*: 4 directions, Manhattan heuristic, primitive
     * arrays instead of boxed maps. Kept only as the measurement
     * baseline behind the ut.legacyAstar switch (round-2 item 4).
     */
    private List<Long> astarLegacy(Map<Long, Integer> roads, long start, long goal) {
        if (start == goal) return List.of(start);
        int n = roads.size();
        long[] keys = new long[n];
        Map<Long, Integer> index = new HashMap<>(Math.max(16, n * 2));
        int i = 0;
        for (long k : roads.keySet()) {
            keys[i] = k;
            index.put(k, i);
            i++;
        }
        Integer siBox = index.get(start), giBox = index.get(goal);
        if (siBox == null || giBox == null) return null;
        int si = siBox, gi = giBox;
        int gx = cellX(goal), gz = cellZ(goal);
        double[] g = new double[n];
        Arrays.fill(g, Double.MAX_VALUE);
        int[] came = new int[n];
        Arrays.fill(came, -1);
        boolean[] closed = new boolean[n];
        PriorityQueue<Integer> open = new PriorityQueue<>(
                Comparator.comparingDouble(a -> g[a]
                        + Math.abs(cellX(keys[a]) - gx) + Math.abs(cellZ(keys[a]) - gz)));
        g[si] = 0.0;
        open.add(si);
        int iter = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!open.isEmpty() && iter++ < 200_000) {
            int cur = open.poll();
            if (cur == gi) {
                List<Long> path = new ArrayList<>();
                int c = cur;
                while (c != -1) {
                    path.add(keys[c]);
                    c = came[c];
                }
                java.util.Collections.reverse(path);
                return path;
            }
            if (closed[cur]) continue;
            closed[cur] = true;
            int cx = cellX(keys[cur]), cz = cellZ(keys[cur]);
            for (int[] dir : dirs) {
                int nx = cx + dir[0], nz = cz + dir[1];
                Integer ni = index.get(pack(nx, nz));
                if (ni == null || closed[ni]) continue;
                // Prefer the middle of wide roads: a cell on the edge of
                // the road area (a non-road cell next to it) costs a
                // little more, so paths keep to the interior and the
                // left-hand-traffic offset stays on the road surface.
                double step = 1.0;
                if (!roads.containsKey(pack(nx + 1, nz)) || !roads.containsKey(pack(nx - 1, nz))
                        || !roads.containsKey(pack(nx, nz + 1)) || !roads.containsKey(pack(nx, nz - 1))) {
                    step = 1.15;
                }
                double ng = g[cur] + step;
                if (ng < g[ni]) {
                    g[ni] = ng;
                    came[ni] = cur;
                    open.add(ni);
                }
            }
        }
        return null;
    }

    /**
     * Convert an A* cell path into drive waypoints: keep direction-change
     * points (and a point at least every 8 cells), drop points the
     * line-of-sight shortcut can skip (round-2 item 4), then offset
     * every point to the left of the direction of travel by ~1.05 m
     * (left-hand traffic: the vehicle keeps to the left side of the
     * road).
     */
    private List<Vec3> pathToWaypoints(List<Long> path, Map<Long, Integer> roads) {
        List<double[]> pts = new ArrayList<>();
        for (long key : path) pts.add(new double[]{cellX(key) + 0.5, cellZ(key) + 0.5});
        List<double[]> simplified = new ArrayList<>();
        simplified.add(pts.get(0));
        int lastDirX = 0, lastDirZ = 0, runLen = 0;
        for (int i = 1; i < pts.size(); i++) {
            int dx = (int) Math.signum(pts.get(i)[0] - pts.get(i - 1)[0]);
            int dz = (int) Math.signum(pts.get(i)[1] - pts.get(i - 1)[1]);
            runLen++;
            if ((dx != lastDirX || dz != lastDirZ) && i > 1) {
                simplified.add(pts.get(i - 1));
                runLen = 0;
            } else if (runLen >= 8) {
                simplified.add(pts.get(i));
                runLen = 0;
            }
            lastDirX = dx;
            lastDirZ = dz;
        }
        simplified.add(pts.get(pts.size() - 1));
        if (!LEGACY_ASTAR && simplified.size() > 2) {
            // Line-of-sight shortcut (round-2 item 4): drop intermediate
            // points when the straight segment between two kept points
            // stays on the road corridor (a road cell within one cell
            // of every sample along it). Removes the staircase kinks
            // the cell-by-cell path still has on diagonal roads; the
            // exact route check afterwards validates the polyline.
            List<double[]> cut = new ArrayList<>();
            cut.add(simplified.get(0));
            int anchor = 0;
            while (anchor < simplified.size() - 1) {
                int best = anchor + 1;
                for (int j = simplified.size() - 1; j > anchor + 1; j--) {
                    if (segmentOnRoad(simplified.get(anchor), simplified.get(j), roads)) {
                        best = j;
                        break;
                    }
                }
                cut.add(simplified.get(best));
                anchor = best;
            }
            simplified = cut;
        }
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i < simplified.size(); i++) {
            double[] p = simplified.get(i);
            double[] prev = simplified.get(Math.max(0, i - 1));
            double[] next = simplified.get(Math.min(simplified.size() - 1, i + 1));
            double fx = next[0] - prev[0], fz = next[1] - prev[1];
            double len = Math.hypot(fx, fz);
            double ox = 0, oz = 0;
            if (len > 0.01) {
                // Left of forward (fx, fz) is (fz, -fx) in world axes.
                ox = (fz / len) * 1.05;
                oz = (-fx / len) * 1.05;
            }
            out.add(new Vec3(p[0] + ox, 0, p[1] + oz));
        }
        return out;
    }

    /** True when every sample along the segment has a road cell within one cell. */
    private static boolean segmentOnRoad(double[] a, double[] b, Map<Long, Integer> roads) {
        double dx = b[0] - a[0], dz = b[1] - a[1];
        double len = Math.hypot(dx, dz);
        int steps = Math.max(1, (int) Math.ceil(len / 0.75));
        for (int s = 0; s <= steps; s++) {
            double t = (double) s / steps;
            int cx = (int) Math.floor(a[0] + dx * t);
            int cz = (int) Math.floor(a[1] + dz * t);
            boolean near = false;
            for (int ox = -1; ox <= 1 && !near; ox++) {
                for (int oz = -1; oz <= 1 && !near; oz++) {
                    near = roads.containsKey(pack(cx + ox, cz + oz));
                }
            }
            if (!near) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Route checking with the road-physics ground rules
    // ------------------------------------------------------------------

    /** kind: -1 = unknown (unloaded), 0 = nothing in range, 1 = solid (y = top), 2 = fluid. */
    private record Ground(int kind, double y) {
    }

    /**
     * Mirror of VehicleManager.sampleGround: scan down from refY + 2 to
     * refY - 16; the first collidable block is the ground, a fluid found
     * before any collidable block is open water.
     */
    private Ground sampleGround(WorldView view, double x, double z, double refY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!view.loaded(bx, bz)) return new Ground(-1, 0);
        int yTop = (int) Math.floor(refY + 2.0);
        int yBot = (int) Math.floor(refY - 16.0);
        for (int y = yTop; y >= yBot; y--) {
            BlockState st = view.state(bx, y, bz);
            if (st == null) return new Ground(-1, 0);
            VoxelShape shape = st.getCollisionShape(view.world, view.pos.set(bx, y, bz));
            if (!shape.isEmpty()) {
                return new Ground(1, y + shape.max(Direction.Axis.Y));
            }
            if (!st.getFluidState().isEmpty()) {
                return new Ground(2, y + 1.0);
            }
        }
        return new Ground(0, 0.0);
    }

    /**
     * Look for the ground far below refY (a cliff face the vehicle
     * would fall down): step the sample window downward until a solid
     * or fluid surface shows up, or the probe gives up (~70 m). The
     * topmost surface found wins. Mirrors the road physics, which
     * keeps a vehicle falling at 14 m/s until a surface comes back
     * into its scan range and then drives on from there.
     */
    private Ground probeLanding(WorldView view, double x, double z, double refY) {
        for (double ry = refY - 14.0; ry > refY - 70.0; ry -= 14.0) {
            Ground g = sampleGround(view, x, z, ry);
            if (g.kind() != 0) return g;
        }
        return new Ground(0, 0.0);
    }

    /**
     * Walk a candidate route in 0.75 m steps (the same step the road
     * physics uses for its forward block check) and confirm the vehicle
     * could actually follow it: no open water, no rise over 1.15 m
     * between neighbouring samples, no keep-out disc, no long stretch
     * without ground, and a sane target. Samples in unloaded chunks are
     * skipped — that terrain cannot be judged until the vehicle gets
     * there, and the item-15 fallback covers surprises.
     */
    private CheckResult checkRoute(WorldView view, Vec3 from, List<Vec3> waypoints,
                                   Destination dest, List<double[]> discs) {
        Ground g0 = sampleGround(view, from.x, from.z, from.y);
        if (g0.kind() == 2) {
            return CheckResult.fail("出発地点が水に浸かっています", from.x, from.z);
        }
        // Fix3: a keep-out disc the route STARTS inside cannot be
        // avoided — the vehicle has to drive out of it. The discs are
        // conservative (+0.7 m over the physical box the road physics
        // actually collides with), so starting inside one is common
        // when parked close to another vehicle, and a mid-drive
        // replan's own just-placed exclusion disc often covers the
        // stuck vehicle's position. Such discs are ignored until the
        // route first leaves them, then enforced normally.
        boolean[] discOpen = new boolean[discs.size()];
        for (int i = 0; i < discs.size(); i++) {
            double[] d = discs.get(i);
            double ddx = from.x - d[0], ddz = from.z - d[1];
            discOpen[i] = ddx * ddx + ddz * ddz < d[2] * d[2];
        }
        double lastY = g0.kind() == 1 ? g0.y() : from.y;
        double px = from.x, pz = from.z;
        int gap = 0;
        for (Vec3 wp : waypoints) {
            double dx = wp.x - px, dz = wp.z - pz;
            double segLen = Math.hypot(dx, dz);
            int steps = Math.max(1, (int) Math.ceil(segLen / 0.75));
            for (int s = 1; s <= steps; s++) {
                double t = (double) s / steps;
                double sx = px + dx * t, sz = pz + dz * t;
                for (int i = 0; i < discs.size(); i++) {
                    double[] d = discs.get(i);
                    double ddx = sx - d[0], ddz = sz - d[1];
                    if (ddx * ddx + ddz * ddz < d[2] * d[2]) {
                        if (discOpen[i]) continue; // still driving out of it
                        return CheckResult.failDisc("経路の途中に他の車両がいます", sx, sz);
                    }
                    discOpen[i] = false; // outside now: enforced from here on
                }
                Ground g = sampleGround(view, sx, sz, lastY);
                if (g.kind() == -1) continue;
                if (g.kind() == 2) {
                    return CheckResult.fail("経路の途中に水があり進めません", sx, sz);
                }
                if (g.kind() == 1) {
                    if (g.y() - lastY > 1.15) {
                        return CheckResult.fail("経路の途中に登れない段差・壁があります", sx, sz);
                    }
                    lastY = g.y();
                    gap = 0;
                } else {
                    // Nothing inside the physics scan window. The old
                    // rule refused the route once this stretched past
                    // 6 m, but the real vehicle does not stop at a
                    // drop: it falls (14 m/s) and drives on once the
                    // ground comes back into range (round-2 item 2 —
                    // plateau-to-valley routes were refused although
                    // the physics drives them). Probe deeper for the
                    // landing and keep checking from there; only a
                    // stretch with no ground at all within ~70 m below
                    // still counts as "no ground".
                    Ground land = probeLanding(view, sx, sz, lastY);
                    if (land.kind() == -1) continue;
                    if (land.kind() == 2) {
                        return CheckResult.fail("経路の途中に水があり進めません", sx, sz);
                    }
                    if (land.kind() == 1) {
                        lastY = land.y();
                        gap = 0;
                    } else if (++gap > 8) {
                        return CheckResult.fail("経路の途中に地面のない区間があります", sx, sz);
                    }
                }
            }
            px = wp.x;
            pz = wp.z;
        }
        Ground gt = sampleGround(view, dest.target().x, dest.target().z, lastY);
        if (gt.kind() == 0) {
            // The target column has no ground inside the scan window:
            // accept a landing far below (a valley floor under a point
            // target), but a target over water or over nothing at all
            // is genuinely unreachable (round-2 item 2).
            Ground land = probeLanding(view, dest.target().x, dest.target().z, lastY);
            if (land.kind() == 2) {
                return CheckResult.fail("目的地が水に浸かっています", dest.target().x, dest.target().z);
            }
            if (land.kind() == 1) {
                gt = land;
            } else if (land.kind() == 0) {
                return CheckResult.fail("目的地に地面がありません", dest.target().x, dest.target().z);
            }
        }
        if (gt.kind() == 2) {
            return CheckResult.fail("目的地が水に浸かっています", dest.target().x, dest.target().z);
        }
        if (dest.heightSensitive() && gt.kind() == 1
                && Math.abs(gt.y() - dest.target().y) > 3.0) {
            return CheckResult.fail("目的地との標高差が大きすぎます", dest.target().x, dest.target().z);
        }
        return CheckResult.pass();
    }

    // ------------------------------------------------------------------
    // Starting a drive + fallback replanning (item 15)
    // ------------------------------------------------------------------

    /**
     * Plan the route in full, then start driving. If the planner finds
     * no reachable route, the drive is refused with the reason and the
     * vehicle does not move (items 10 + 11).
     */
    public String startDrive(MinecraftServer server, ServerPlayer driver,
                             VehicleState v, Destination dest) {
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) {
            return "自動運転を開始できません（ワールドが見つかりません）";
        }
        // Session 3 item 3: when told to drive somewhere unloaded,
        // LOAD it instead of refusing or planning blind. The load is
        // synchronous and can take a moment for virgin terrain, so
        // say so first (status display), then load, then plan on the
        // real terrain.
        // The planner looks at the ground from above, and there is a roof over the Nether.
        if (world.dimensionType().hasCeiling()) return "ここでは自動運転を使えません（天井のある世界です）。手で運転してください。";
        int unloaded = countUnloadedCorridor(world, v.position, dest);
        if (unloaded > 0) {
            driver.sendSystemMessage(Component.literal(
                    "経路周辺のチャンクを読み込んでいます…（約" + unloaded + " チャンク）"));
        }
        ensureCorridorLoaded(world, v.position, dest, v.uuid);
        // Session 3 (item 1): progressive search expansion at drive
        // start too — a long wall whose ends sit outside the first
        // search box is routed around by widening the box (the same
        // ladder the replans climb) instead of refusing a reachable
        // destination outright. Only a destination unreachable at
        // every width falls through to the fallback / refusal below.
        PlanResult plan = planRoute(world, v.position, dest, v.uuid, new Exclusions());
        for (int bonus = 50; !plan.reachable() && bonus <= 200; bonus += 50) {
            PlanResult wider = planRouteInternal(world, v.position, dest, v.uuid,
                    new Exclusions(), bonus);
            LOGGER.info("[UT] route plan escalated: dest={} marginBonus={} reachable={}",
                    dest.label(), bonus, wider.reachable());
            if (wider.reachable()) {
                plan = wider;
                break;
            }
        }
        double planLen = 0;
        Vec3 prevPt = v.position;
        for (Vec3 wp : plan.waypoints()) {
            planLen += Math.hypot(wp.x - prevPt.x, wp.z - prevPt.z);
            prevPt = wp;
        }
        LOGGER.info("[UT] route plan: dest={} reachable={} scanMs={} astarMs={} checkMs={} totalMs={} cells={} roadPts={} len={} reason={}",
                dest.label(), plan.reachable(), plan.scanMs(), plan.astarMs(), plan.checkMs(),
                plan.totalMs(), plan.roadCells(), plan.roadPointCount(),
                String.format("%.1f", planLen), plan.failReason());
        if (!plan.reachable()) {
            // Round-2 item 3: do not give up at the first refusal —
            // drive to a reachable point NEAR the destination instead
            // (a parking spot beside an enclosed one, the shore of a
            // lake the target sits in, the last solid ground before a
            // cliff), and say so plainly. Only when nothing nearby is
            // reachable either does the drive stay refused, with the
            // original reason.
            long fbT0 = System.nanoTime();
            Fallback fb = findFallback(world, v, dest, new Exclusions());
            if (fb != null) {
                LOGGER.info("[UT] route fallback: dest={} standIn={} distToDest={} ms={}",
                        dest.label(), fb.dest().label(),
                        String.format("%.1f", fb.distToDest()),
                        (System.nanoTime() - fbT0) / 1_000_000);
                Drive d = new Drive(v.uuid, driver.getUUID(), fb.dest(),
                        sanitizeRoute(fb.plan().waypoints(), fb.dest().target()),
                        fb.plan().roadPointCount());
                drives.put(v.uuid, d);
                return "目的地には到達できないため、近くの地点まで行きます: "
                        + dest.label() + "（元の目的地から約"
                        + Math.round(fb.distToDest()) + " mの地点まで）";
            }
            // Refused: the corridor tickets loaded above have no
            // drive to serve — release them right away (item 3).
            releaseCorridor(v.uuid);
            return "自動運転を開始できません: " + dest.label()
                    + " — 到達不能です（" + plan.failReason() + "）";
        }
        Drive d = new Drive(v.uuid, driver.getUUID(), dest,
                sanitizeRoute(plan.waypoints(), dest.target()), plan.roadPointCount());
        drives.put(v.uuid, d);
        return "自動運転を開始しました: " + dest.label()
                + (plan.roadPointCount() > 0 ? "（道路ブロック経由）" : "（道路なし: 地形を直行します）");
    }

    /** A reachable stand-in destination for an unreachable one (round-2 item 3). */
    private record Fallback(Destination dest, PlanResult plan, double distToDest) {
    }

    /**
     * Fix3 guard: is this stand-in worth driving to at all? A
     * fallback only makes sense NEAR THE DESTINATION — the verified
     * cases are a shore beside a pond centre, a parking block beside
     * an enclosed one, solid ground a few dozen metres from a target.
     * A stand-in right next to the START (the "3 m before the point
     * where the direct route failed" candidate, when the failure is
     * the vehicle not even getting out) produces a token few-blocks
     * drive and strands the vehicle somewhere useless; a stand-in
     * farther from the start than the destination itself is not
     * progress either. When nothing else is available the drive is
     * refused with the original reason instead.
     */
    private static boolean acceptableFallback(Vec3 from, Destination dest, Vec3 standIn,
                                              boolean standInParking) {
        double dStart = Math.hypot(standIn.x - from.x, standIn.z - from.z);
        if (dStart < 10.0) return false;
        double distToDest = Math.hypot(standIn.x - dest.target().x,
                standIn.z - dest.target().z);
        // Session 3 (fix-round leftover b): for a PARKING destination
        // a plain-ground stand-in is only a real substitute within
        // 12 m — a taxi return that "arrives" 30 m short of the
        // parking block has not parked. Another parking block stays
        // acceptable at the general 40 m: it IS a parking spot.
        double maxDist = dest.parking() && !standInParking ? 12.0 : 40.0;
        if (distToDest > maxDist) return false;
        double destDist = Math.hypot(dest.target().x - from.x,
                dest.target().z - from.z);
        // Farther than the destination itself is only acceptable when
        // the stand-in is genuinely next to the destination (a
        // neighbouring parking block just past an enclosed one).
        return dStart <= destDist + 2.0 || distToDest <= 12.0;
    }

    /**
     * Round-2 item 3: search for a reachable stand-in near an
     * unreachable destination. Candidate order: neighbouring parking
     * blocks first for parking targets (the natural "park next
     * door"), then solid-ground points on expanding rings around the
     * target (nearest first), and finally the ground just before the
     * point where the direct route failed. All candidates are planned
     * against one shared Planner (one road scan) with a hard attempt
     * cap. Returns null when nothing nearby is reachable either.
     */
    private Fallback findFallback(ServerLevel world, VehicleState v, Destination dest,
                                  Exclusions baseEx) {
        Vec3 from = v.position;
        Vec3 t = dest.target();
        int m = planMargin(from, t);
        Planner planner = new Planner(world,
                (int) Math.floor(Math.min(from.x, t.x)) - m,
                (int) Math.floor(Math.max(from.x, t.x)) + m,
                (int) Math.floor(Math.min(from.z, t.z)) - m,
                (int) Math.floor(Math.max(from.z, t.z)) + m,
                from, v.uuid);
        List<Destination> candidates = new ArrayList<>();
        if (dest.parking()) {
            List<Destination> near = new ArrayList<>();
            WorldView view = new WorldView(world);
            int cx = (int) Math.floor(t.x), cz = (int) Math.floor(t.z), cy = (int) Math.floor(t.y);
            for (int x = cx - 48; x <= cx + 48; x++) {
                for (int z = cz - 48; z <= cz + 48; z++) {
                    int top = view.heightTop(x, z);
                    if (top == Integer.MIN_VALUE) continue;
                    int startY = top;
                    int yBot = Math.max(top - 24, Math.min(cy - 10, top - 1));
                    for (int y = startY; y >= yBot; y--) {
                        BlockState st = view.state(x, y, z);
                        if (st != null && st.is(UtBlocks.PARKING_BLOCK)) {
                            if (x + 0.5 != t.x || z + 0.5 != t.z) {
                                near.add(new Destination(
                                        String.format("駐車ブロック (%d, %d, %d)", x, y, z),
                                        new Vec3(x + 0.5, y + 1.0, z + 0.5), true, true));
                            }
                            break; // one parking block per column
                        }
                    }
                }
            }
            near.sort(Comparator.comparingDouble(d -> d.target().distanceToSqr(t)));
            for (int i = 0; i < Math.min(4, near.size()); i++) candidates.add(near.get(i));
        }
        // Solid-ground points on expanding rings around the target.
        List<Destination> ring = new ArrayList<>();
        Set<Long> seenCells = new HashSet<>();
        for (double r : new double[]{3, 6, 10, 16, 24, 36}) {
            int count = r <= 6 ? 8 : 12;
            for (int k = 0; k < count; k++) {
                double ang = 2 * Math.PI * k / count + r;
                double px = t.x + Math.cos(ang) * r;
                double pz = t.z + Math.sin(ang) * r;
                if (!seenCells.add(pack((int) Math.floor(px), (int) Math.floor(pz)))) continue;
                int top = planner.view.heightTop((int) Math.floor(px), (int) Math.floor(pz));
                if (top == Integer.MIN_VALUE) continue;
                Ground g = sampleGround(planner.view, px, pz, top);
                if (g.kind() != 1) continue; // solid ground only, never water or void
                ring.add(new Destination(dest.label() + "（付近）",
                        new Vec3(px, g.y(), pz), false, false));
            }
        }
        ring.sort(Comparator.comparingDouble(d -> d.target().distanceToSqr(t)));
        candidates.addAll(ring);
        int attempts = 0;
        boolean guardSkipped = false;
        for (Destination c : candidates) {
            // Fix3 guard: never accept a stand-in next to the start
            // or nowhere near the destination (see acceptableFallback).
            if (!acceptableFallback(from, dest, c.target(), c.parking())) {
                guardSkipped = true;
                continue;
            }
            if (++attempts > 24) break;
            PlanResult p = planner.plan(from, c, baseEx);
            if (p.reachable()) {
                return new Fallback(c, p,
                        Math.hypot(c.target().x - t.x, c.target().z - t.z));
            }
        }
        if (guardSkipped) {
            LOGGER.info("[UT] route fallback: stand-in candidates near the start"
                    + " or far from the destination were rejected for dest={}",
                    dest.label());
        }
        // Last resort: stop just before the point where the direct
        // route to the real destination failed (the shore of the lake,
        // the edge of the cliff).
        CheckResult fail = checkRoute(planner.view, from, List.of(t), dest,
                new ArrayList<>(planner.vehicleDiscs));
        if (!fail.ok()) {
            double dx = from.x - fail.failX(), dz = from.z - fail.failZ();
            double len = Math.hypot(dx, dz);
            if (len > 4.0) {
                double bx = fail.failX() + dx / len * 3.0;
                double bz = fail.failZ() + dz / len * 3.0;
                int top = planner.view.heightTop((int) Math.floor(bx), (int) Math.floor(bz));
                if (top != Integer.MIN_VALUE) {
                    Ground g = sampleGround(planner.view, bx, bz, top);
                    if (g.kind() == 1) {
                        Destination c = new Destination(dest.label() + "（付近）",
                                new Vec3(bx, g.y(), bz), false, false);
                        // Fix3 guard: this candidate sits 3 m before
                        // the failure point — when the failure is right
                        // in front of the vehicle (it cannot even get
                        // out), the stand-in is a few blocks from the
                        // start and driving there is pointless. Refuse
                        // with the original reason instead.
                        if (!acceptableFallback(from, dest, c.target(), false)) {
                            LOGGER.info("[UT] route fallback: last-resort stand-in"
                                    + " rejected by the guard for dest={} (stand-in"
                                    + " too close to the start or too far from the"
                                    + " destination)", dest.label());
                            return null;
                        }
                        PlanResult p = planner.plan(from, c, baseEx);
                        if (p.reachable()) {
                            return new Fallback(c, p, Math.hypot(bx - t.x, bz - t.z));
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Round-2 item 3, mid-drive case: the replans ran out because the
     * destination itself is unreachable from here. Retarget the
     * active drive to a reachable point near the destination instead
     * of ending the drive where it stands.
     */
    private boolean retargetFallback(MinecraftServer server, Drive d, VehicleState v) {
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) return false;
        // The fallback search plans around the destination too —
        // keep its corridor loaded (session 3 item 3).
        ensureCorridorLoaded(world, v.position, d.dest, v.uuid);
        Exclusions ex = new Exclusions();
        ex.cells.addAll(d.bannedCells);
        ex.discs.addAll(d.bannedDiscs);
        Fallback fb = findFallback(world, v, d.dest, ex);
        if (fb == null) return false;
        d.fallbacksUsed++;
        d.dest = fb.dest();
        d.label = fb.dest().label();
        d.target = fb.dest().target();
        d.parkingTarget = fb.dest().parking();
        d.heightSensitive = fb.dest().heightSensitive();
        d.waypoints = sanitizeRoute(fb.plan().waypoints(), fb.dest().target());
        d.roadPointCount = fb.plan().roadPointCount();
        d.wpIndex = 0;
        d.stuckSeconds = 0;
        d.verticalWaitSeconds = 0;
        return true;
    }

    /**
     * Session 4 (team T hook, wired by the integrator): autopilot
     * teleport mode. Called ONLY where a stuck drive is about to end
     * in failure after replans, retreats and fallbacks are exhausted,
     * and only when the driver enabled /ut tpmode. Teleports the
     * vehicle just past the impassable section (TeleportRescue),
     * replans from the landing point and resets the escalation state
     * so the drive continues with a fresh budget. Returns false —
     * leaving the failure ending untouched — when the mode is off,
     * no safe landing exists, or the replan from the landing fails.
     */
    private boolean tryTeleportHop(MinecraftServer server, Drive d, VehicleState v) {
        if (!TpModeSettings.isEnabled(d.driverUuid)) return false;
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) return false;
        Vec3 landing = TeleportRescue.findDriveLanding(world, v, d.dest.target());
        if (landing == null) return false;
        if (!TeleportRescue.applyDriveTeleport(server, v, landing)) return false;
        PlanResult plan = planRouteInternal(world, v.position, d.dest, v.uuid,
                new Exclusions(), 0);
        if (!plan.reachable()) return false;
        d.waypoints = new ArrayList<>(plan.waypoints());
        d.roadPointCount = plan.roadPointCount();
        d.wpIndex = 0;
        d.stuckSeconds = 0;
        d.verticalWaitSeconds = 0;
        d.retreatsUsed = 0;
        d.bannedCells.clear();
        d.bannedDiscs.clear();
        d.lastBanCells.clear();
        LOGGER.info("[UT] teleport hop: vehicle={} landing={} dest={}",
                v.uuid, landing, d.label);
        return true;
    }

    /**
     * Item 15 fallback: the vehicle is physically stuck on an obstacle
     * the pre-drive plan could not know about (something moved in, or a
     * gap the centreline check passed but the body cannot). Ban the
     * spot in front of the vehicle and replan around it.
     */
    private boolean tryReplan(MinecraftServer server, Drive d, VehicleState v, VehicleDefinition def) {
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) return false;
        double[] fwd = forwardOf(v.yaw);
        double dist = def != null ? def.length() / 2.0 + 1.5 : 3.0;
        double ox = v.position.x + fwd[0] * dist;
        double oz = v.position.z + fwd[1] * dist;
        // Fix3: the disc was 3.5 m — centred a car-length ahead of a
        // vehicle wedged diagonally at a fence edge, it covered the
        // gate (the only way through) and every exit, so the replan
        // vetoed itself with a disc failure and the drive died on the
        // spot. 2.0 m still covers the blocked point itself.
        d.bannedDiscs.add(new double[]{ox, oz, 2.0});
        int bcx = (int) Math.floor(ox), bcz = (int) Math.floor(oz);
        d.lastBanCells.clear();
        for (int bx = bcx - 3; bx <= bcx + 3; bx++) {
            for (int bz = bcz - 3; bz <= bcz + 3; bz++) {
                long key = pack(bx, bz);
                d.bannedCells.add(key);
                d.lastBanCells.add(key);
            }
        }
        Exclusions ex = new Exclusions();
        ex.cells.addAll(d.bannedCells);
        ex.discs.addAll(d.bannedDiscs);
        // Session 3 item 1: every attempt searches a WIDER area than
        // the last (margin bonus grows with the attempt count, the
        // Planner box cap grows with it), so a way around a large
        // obstacle that the first box could not contain is found by
        // escalation instead of never. The corridor stays loaded.
        ensureCorridorLoaded(world, v.position, d.dest, v.uuid);
        int bonus = Math.min(200, d.replans * 25);
        PlanResult plan = planRouteInternal(world, v.position, d.dest, v.uuid, ex, bonus);
        d.replans++;
        LOGGER.info("[UT] route replan #{}: vehicle={} reachable={} totalMs={} marginBonus={} reason={}",
                d.replans, v.uuid, plan.reachable(), plan.totalMs(), bonus, plan.failReason());
        if (!plan.reachable() && !d.bannedDiscs.isEmpty()) {
            // Fix3: the disc placed for THIS stop can veto every
            // route — centred on the obstacle a wedged vehicle faces,
            // it also covers the only opening beside it (a gate in a
            // fence) and the terrain cells leading there, so the
            // replan fails on the disc it just created. Retry once
            // without that newest disc (older exclusions stay, and
            // the route still has to pass the exact terrain
            // checker): a route found this way pulls the vehicle out
            // along the checked corridor instead of dying on the
            // spot. Session 4: the retry now also lifts the newest
            // banned CELL batch — the 7x7 square around the same
            // obstacle covers the gate's road cell just as easily
            // as the disc covers its approach, and dropping only the
            // disc left those retries failing on the cells.
            Exclusions ex2 = new Exclusions();
            ex2.cells.addAll(d.bannedCells);
            ex2.cells.removeAll(d.lastBanCells);
            ex2.discs.addAll(d.bannedDiscs.subList(0, d.bannedDiscs.size() - 1));
            PlanResult retry = planRouteInternal(world, v.position, d.dest, v.uuid, ex2, bonus);
            LOGGER.info("[UT] route replan #{} retry without newest disc:"
                            + " vehicle={} reachable={} totalMs={} reason={}",
                    d.replans, v.uuid, retry.reachable(), retry.totalMs(),
                    retry.failReason());
            if (retry.reachable()) plan = retry;
        }
        if (!plan.reachable()) return false;
        d.waypoints = sanitizeRoute(plan.waypoints(), d.target);
        d.roadPointCount = plan.roadPointCount();
        d.wpIndex = 0;
        d.stuckSeconds = 0;
        d.verticalWaitSeconds = 0;
        return true;
    }

    private static double[] forwardOf(float yawDeg) {
        double r = Math.toRadians(yawDeg);
        return new double[]{-Math.sin(r), Math.cos(r)};
    }

    // ------------------------------------------------------------------
    // Per-tick control
    // ------------------------------------------------------------------

    /** Point `look` metres ahead of the vehicle along the remaining path. */
    private Vec3 lookaheadPoint(Drive d, Vec3 pos, double look) {
        double remaining = look;
        Vec3 p = pos;
        double travelled = 0;
        double prevDx = 0, prevDz = 0;
        boolean havePrev = false;
        for (int i = d.wpIndex; i < d.waypoints.size(); i++) {
            Vec3 wp = d.waypoints.get(i);
            double dx = wp.x - p.x, dz = wp.z - p.z;
            double seg = Math.hypot(dx, dz);
            if (seg > 0.01) {
                if (havePrev && travelled > 0.5) {
                    // Fix3: sharp corner at p — aim AT the corner
                    // instead of cutting across it. The plain pursuit
                    // arc through a tight corner (a gate in a fence,
                    // a hairpin between buildings) sweeps the vehicle's
                    // nose across the obstacle cell beside the opening
                    // and wedges it there; driving to the corner point
                    // first keeps the heading inside the checked
                    // corridor. Straight and gently curving stretches
                    // are unaffected (no sharp direction change).
                    double cross = prevDx * dz - prevDz * dx;
                    double dot = prevDx * dx + prevDz * dz;
                    double ang = Math.toDegrees(Math.atan2(Math.abs(cross), dot));
                    if (ang > 40.0) return p;
                }
                prevDx = dx / seg;
                prevDz = dz / seg;
                havePrev = true;
            }
            if (seg <= remaining) {
                remaining -= seg;
                travelled += seg;
                p = wp;
            } else {
                double t = seg > 0 ? remaining / seg : 0;
                return new Vec3(p.x + dx * t, wp.y, p.z + dz * t);
            }
        }
        return d.waypoints.get(d.waypoints.size() - 1);
    }

    /**
     * Speed limit imposed by the bends ahead (round-2 item 1): sample
     * the remaining path at two lookahead spacings, estimate the
     * tightest turn radius from three points on the path, and cap the
     * speed so the yaw rate the bend needs (v / R) stays within the
     * steering's turn-rate limit. The steering limit falls with speed
     * to a 45 deg/s floor, so the cap is computed with the floor value
     * — conservative at low speed, exact at cruise.
     */
    private double curveSpeedLimit(Drive d, VehicleState v, VehicleDefinition def) {
        double limit = def.maxSpeed();
        double spacing = Math.max(4.0, Math.min(18.0, Math.abs(v.speed) * 0.6 + 3.0));
        for (double base : new double[]{0.0, spacing}) {
            Vec3 p0 = base == 0.0 ? v.position : lookaheadPoint(d, v.position, base);
            Vec3 p1 = lookaheadPoint(d, v.position, base + spacing);
            Vec3 p2 = lookaheadPoint(d, v.position, base + spacing * 2.0);
            Vec3 end = d.waypoints.get(d.waypoints.size() - 1);
            if (p1.distanceTo(p2) < 0.05 && p1.distanceTo(end) > 0.05) {
                // Session 4 fix: the lookahead CLAMPS at a sharp
                // corner (fix3), so both far samples land on the
                // corner point itself, the circumradius below
                // degenerates and used to report "no bend" — the
                // sharpest corners (a gate in a fence, a hairpin
                // between buildings) got NO slowdown at all and were
                // taken at cruise speed, swinging the vehicle wide
                // into whatever stood beside the opening. A corner
                // sharp enough to clamp the lookahead is a
                // crawl-speed corner.
                if (limit > 3.5) limit = 3.5;
                continue;
            }
            double r = turnRadius(p0, p1, p2);
            if (r < Double.MAX_VALUE) {
                double vAllow = Math.toRadians(45.0) * r * 0.9;
                if (vAllow < limit) limit = vAllow;
            }
        }
        return limit;
    }

    /** Circumradius of the triangle through three path points (MAX_VALUE when ~straight). */
    private static double turnRadius(Vec3 a, Vec3 b, Vec3 c) {
        double ab = Math.hypot(b.x - a.x, b.z - a.z);
        double bc = Math.hypot(c.x - b.x, c.z - b.z);
        double ca = Math.hypot(a.x - c.x, a.z - c.z);
        double cross = (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x);
        if (Math.abs(cross) < 1e-6 || ab < 0.01 || bc < 0.01 || ca < 0.01) {
            return Double.MAX_VALUE;
        }
        double r = ab * bc * ca / (2.0 * Math.abs(cross));
        return r > 500.0 ? Double.MAX_VALUE : r;
    }

    /** Another vehicle within ~9 m in the front half-plane of {@code v}. */
    private boolean vehicleAheadClose(VehicleState v) {
        double[] f = forwardOf(v.yaw);
        for (VehicleState u : VehicleManager.INSTANCE.all()) {
            // One that drives on ahead is followed instead (Roadside.limit).
            if (u.uuid.equals(v.uuid) || u.world != v.world || u.speed > 1 && Math.abs(Math.IEEEremainder(u.yaw - v.yaw, 360)) < 40) continue;
            double dx = u.position.x - v.position.x;
            double dz = u.position.z - v.position.z;
            double along = dx * f[0] + dz * f[1];
            if (along < 1.0 || along > 9.0) continue;
            double side = Math.abs(dx * f[1] - dz * f[0]);
            if (side < 2.2) return true;
        }
        return false;
    }

    public void tick(MinecraftServer server) {
        // Corridor housekeeping runs even with no active drive: a
        // finished remote drive's tickets are swept from here.
        sweepChunkHolds();
        if (drives.isEmpty()) return;
        double dt = 1.0 / 20.0;
        List<UUID> finished = new ArrayList<>();
        for (Drive d : drives.values()) {
            VehicleState v = VehicleManager.INSTANCE.get(d.vehicleUuid);
            if (v == null) {
                finished.add(d.vehicleUuid);
                continue;
            }
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"road".equals(def.category())) {
                finished.add(d.vehicleUuid);
                continue;
            }
            Integer seat = v.riders.get(d.driverUuid);
            if (seat == null || seat != 0) {
                notify(server, d, "自動運転を終了しました（運転席を離れました）: " + d.label);
                v.throttle = 0;
                v.brake = 1.0;
                finished.add(d.vehicleUuid);
                continue;
            }
            if (v.stopHold) {
                notify(server, d, "自動運転を終了しました（/ut stop）: " + d.label);
                finished.add(d.vehicleUuid);
                continue;
            }
            if ("battery".equals(def.powerType()) && v.energy <= 0.0) {
                notify(server, d, "自動運転を終了しました（バッテリー切れ）: " + d.label);
                v.throttle = 0;
                v.brake = 1.0;
                finished.add(d.vehicleUuid);
                continue;
            }

            d.distanceTravelled += Math.abs(v.speed) * dt;
            if (Math.abs(v.speed) > d.maxSpeedSeen) d.maxSpeedSeen = Math.abs(v.speed);

            // Session 3 retreat manoeuvre: while retreatTicks > 0 the
            // vehicle reverses straight back along its own heading to
            // un-wedge itself, then replans from the backed-out
            // position. Steering, arrival and stuck logic are all
            // bypassed; the lifecycle checks above (driver seat,
            // /ut stop, battery) still apply, and manual input still
            // cancels the whole drive via the input receiver.
            if (d.retreatTicks > 0) {
                d.retreatTicks--;
                v.yaw = d.retreatYaw;
                double moved = Math.hypot(v.position.x - d.retreatFrom.x,
                        v.position.z - d.retreatFrom.z);
                boolean rearBlocked = false;
                if (moved < 4.0) {
                    v.throttle = -0.5;
                    v.brake = 0.0;
                    if (Math.abs(v.speed) < 0.05) {
                        d.retreatBlockSeconds += dt;
                        if (d.retreatBlockSeconds > 1.0) rearBlocked = true;
                    } else {
                        d.retreatBlockSeconds = 0;
                    }
                } else {
                    v.throttle = 0;
                    v.brake = 1.0;
                }
                if (moved >= 4.0 || d.retreatTicks <= 0 || rearBlocked) {
                    v.throttle = 0;
                    v.brake = 1.0;
                    d.retreatTicks = 0;
                    d.retreatBlockSeconds = 0;
                    d.stuckSeconds = 0;
                    if (tryReplan(server, d, v, def)) {
                        notify(server, d, "後退して切り返しました。迂回ルートで再開します: " + d.label);
                    } else if (d.fallbacksUsed < 2 && retargetFallback(server, d, v)) {
                        notify(server, d, "目的地には到達できないため、近くの地点に向かいます: " + d.label);
                    } else if (d.retreatsUsed >= MAX_RETREATS) {
                        // Session 4 (team T hook): teleport mode is the
                        // last resort before giving up — hop past the
                        // impassable section and keep driving.
                        if (tryTeleportHop(server, d, v)) {
                            notify(server, d, "通行できない区間をテレポートで通過しました: " + d.label);
                        } else {
                            notify(server, d, "自動運転を終了しました（障害物を避ける迂回路がなく到達できません）: " + d.label);
                            finished.add(d.vehicleUuid);
                        }
                    }
                    // Otherwise the escalation budget remains: normal
                    // control resumes and the next stuck event
                    // escalates further (wider search, another
                    // retreat) instead of the drive dying here.
                }
                continue;
            }

            Vec3 wp = d.waypoints.get(d.wpIndex);
            boolean last = d.wpIndex == d.waypoints.size() - 1;
            double dx = wp.x - v.position.x;
            double dz = wp.z - v.position.z;
            double dist = Math.hypot(dx, dz);
            // Remaining distance along the whole rest of the route, not
            // just to the current waypoint: the final approach slowdown
            // must engage while the vehicle is still chasing the last
            // road waypoint, otherwise it reaches the target at cruise
            // speed, trips the arrival radius in passing, and coasts
            // several metres past it before the brake stops it (found in
            // in-world verification: parked 5 m beyond the parking block).
            double remaining = dist;
            for (int i = d.wpIndex; i + 1 < d.waypoints.size(); i++) {
                // Session 4 fix: HORIZONTAL distance only. This used
                // Vec3d.distanceTo (3D), but every intermediate
                // waypoint carries y = 0 while the final one is the
                // destination at its real height (~64), so the last
                // summed segment alone contributed 60+ phantom metres
                // to "remaining" for the whole drive. The braking
                // curve below therefore believed it always had tens
                // of metres left, stayed fast until the final
                // waypoint became current, and only then collapsed —
                // the vehicle blew through the 0.45 m parking radius
                // (crossing it between two ticks at speed) and
                // overshot the destination, sometimes repeatedly.
                Vec3 a = d.waypoints.get(i);
                Vec3 b = d.waypoints.get(i + 1);
                remaining += Math.hypot(b.x - a.x, b.z - a.z);
            }
            // Parking arrival radius is tight (0.45 m) so the vehicle
            // centre ends up over the parking block itself, which the
            // charging check samples.
            double arriveRadius = last ? (d.parkingTarget ? 0.45 : 1.5) : 2.6;
            // Arrival is horizontal + vertical: without the height check
            // a vehicle that ended up in a valley underneath a raised
            // destination (e.g. below a platform) "arrived" tens of
            // metres below the target (found in in-world verification).
            boolean heightOk = !d.heightSensitive
                    || Math.abs(v.position.y - d.target.y) <= 3.0;
            if (last && dist < arriveRadius && !heightOk) {
                d.verticalWaitSeconds += dt;
                if (d.verticalWaitSeconds > 6.0) {
                    notify(server, d, "自動運転を終了しました（目的地との標高差が大きく到達できません）: " + d.label);
                    v.throttle = 0;
                    v.brake = 1.0;
                    finished.add(d.vehicleUuid);
                    continue;
                }
            } else {
                d.verticalWaitSeconds = 0;
            }
            if (dist < arriveRadius && heightOk) {
                if (last) {
                    if (Math.abs(v.speed) < 0.6) {
                        v.throttle = 0;
                        v.brake = 1.0;
                        notify(server, d, "到着しました: " + d.label);
                        finished.add(d.vehicleUuid);
                        continue;
                    }
                    // Inside the radius but still fast: brake hard and
                    // let the steering bring it back for a slow pass.
                    v.throttle = 0;
                    v.brake = 1.0;
                } else {
                    d.wpIndex++;
                    continue;
                }
            }

            // Pure-pursuit steering (item 18): aim at a point a
            // speed-dependent lookahead ahead on the path instead of the
            // next waypoint itself, and ease the turn as the heading
            // error shrinks. Aiming straight at each waypoint made the
            // heading hunt around every waypoint switch (weaving); the
            // lookahead cuts corners smoothly and the proportional ease
            // settles the heading without overshoot.
            double look = Math.max(3.5, Math.min(24.0, Math.abs(v.speed) * 0.85 + 2.5));
            Vec3 aim = lookaheadPoint(d, v.position, look);
            double desiredYaw = Math.toDegrees(
                    Math.atan2(-(aim.x - v.position.x), aim.z - v.position.z));
            double err = wrapDegrees(desiredYaw - v.yaw);
            double turnRate = Math.max(45.0, Math.min(160.0, 160.0 - Math.abs(v.speed) * 9.0));
            double gain = Math.min(1.0, Math.abs(err) / 25.0);
            double maxTurn = turnRate * dt * (0.35 + 0.65 * gain);
            double turn = Math.max(-maxTurn, Math.min(maxTurn, err * Math.min(1.0, dt * 6.0)));
            v.yaw = (float) (v.yaw + turn);

            if (Math.abs(err) > 55.0) {
                v.throttle = 0;
                v.brake = v.speed > 0.3 ? 0.8 : 0.0;
            } else if (last && dist < arriveRadius && Math.abs(v.speed) >= 0.6) {
                // Braking inside the arrival radius (set above); do not
                // re-accelerate until the vehicle has slowed down.
                v.throttle = 0;
                v.brake = 1.0;
            } else {
                // Speed control (round-2 item 1): cruise at the
                // vehicle's own top speed — the old fixed caps
                // (9.0 m/s on roads, 6.5 off-road, throttle 0.75) kept
                // every vehicle far below its design speed. Slowing
                // down is now reserved for what actually needs it:
                // a bend ahead (path curvature vs the steering's
                // turn-rate limit), the final approach (a braking
                // curve that reaches creep speed at the target), a
                // vehicle close ahead, or a large heading error now.
                double targetSpeed = def.maxSpeed();
                double curveSpeed = curveSpeedLimit(d, v, def);
                if (curveSpeed < targetSpeed) targetSpeed = curveSpeed;
                // The approach curve is evaluated with a wide margin
                // against the real brake authority (brakeDeceleration
                // + drag, ~6-7 m/s^2 for a car) and at the distance
                // remaining AFTER the ground covered while shedding
                // speed. First field test (round 2) showed why: with
                // a 0.45 factor the limiter only started braking once
                // the vehicle had already crossed the curve at
                // ~26 m/s, and it overshot the goal by ~27 m and off
                // the end of a raised test platform.
                double aComfort = Math.max(0.7, def.brakeDeceleration() * 0.32);
                double sEff = Math.max(0.0, remaining - 0.4 - Math.abs(v.speed) * 0.6);
                double approach = Math.sqrt(2.0 * aComfort * sEff);
                targetSpeed = Math.min(targetSpeed,
                        Math.max(approach, remaining < 2.0 ? 1.2 : 0.0));
                if (vehicleAheadClose(v)) targetSpeed = Math.min(targetSpeed, 5.0);
                targetSpeed = Math.min(targetSpeed, dev.ut.infra.Roadside.INSTANCE.limit(v, def));
                if (Math.abs(err) > 25.0) {
                    targetSpeed = Math.min(targetSpeed, Math.max(3.0, def.maxSpeed() * 0.22));
                }
                // Feed-forward + proportional throttle: the drive
                // model's terminal speed at throttle T is
                // maxSpeed * sqrt(T), so holding speed s takes about
                // (s / maxSpeed)^2 of throttle; the proportional term
                // corrects the estimate. Braking only engages when
                // clearly too fast, so cruising does not saw between
                // throttle and brake.
                double dv = targetSpeed - v.speed;
                double ff = Math.pow(Math.max(0.0,
                        Math.min(1.0, targetSpeed / def.maxSpeed())), 2.0);
                if (targetSpeed < 0.05) {
                    // At a red light or a closed crossing: stand, do not roll on.
                    v.throttle = 0.0;
                    v.brake = 1.0;
                } else if (dv > 0.05) {
                    v.throttle = Math.max(0.0, Math.min(1.0, ff + dv * 0.12));
                    v.brake = 0.0;
                } else if (dv < -0.5) {
                    v.throttle = 0.0;
                    v.brake = Math.max(0.25, Math.min(1.0, -dv * 0.3));
                } else {
                    v.throttle = ff;
                    v.brake = 0.0;
                }
            }

            // Stuck detection: throttle applied but no movement (the road
            // physics stopped the vehicle against a wall / water / car).
            // Session 3 escalation (item 1): replan with a growing
            // search box; if replanning from the wedged position finds
            // nothing, physically RETREAT (reverse out) and replan from
            // the backed-out position; then the round-2 fallback
            // retarget; only when all of that is spent does the drive
            // end as unreachable.
            if (v.throttle > 0 && Math.abs(v.speed) < 0.05) {
                d.stuckSeconds += dt;
                if (d.stuckSeconds > 4.0) {
                    // Covering real ground since the last incident
                    // means this is a NEW incident: reset the
                    // escalation counters so a long drive is not
                    // starved by an early scrape.
                    if (d.distanceTravelled - d.distanceAtStuck > 15.0) {
                        d.replans = 0;
                        d.retreatsUsed = 0;
                        d.fallbacksUsed = 0;
                        // Session 4: the exclusions reset together
                        // with the counters. They were accumulated
                        // for the OLD incident; keeping them for the
                        // whole drive meant a long drive that later
                        // returned through the same street (or past
                        // the same gate) was planned around keep-out
                        // discs and banned cells that no longer
                        // correspond to anything — the stale bans
                        // themselves became a source of spurious
                        // "unreachable" results and detours.
                        d.bannedCells.clear();
                        d.bannedDiscs.clear();
                        d.lastBanCells.clear();
                    }
                    d.distanceAtStuck = d.distanceTravelled;
                    d.stuckSeconds = 0;
                    if (tryReplan(server, d, v, def)) {
                        notify(server, d, "障害物を検知しました。迂回ルートで再開します: " + d.label);
                    } else if (d.retreatsUsed < MAX_RETREATS) {
                        d.retreatsUsed++;
                        d.retreatTicks = 60;
                        d.retreatFrom = v.position;
                        d.retreatYaw = v.yaw;
                        d.retreatBlockSeconds = 0;
                        v.throttle = 0;
                        v.brake = 1.0;
                        notify(server, d, "行き詰まりました。少し後退して切り返します: " + d.label);
                    } else if (d.fallbacksUsed < 2 && retargetFallback(server, d, v)) {
                        // Round-2 item 3: no way to the destination
                        // itself, but a point near it is reachable.
                        notify(server, d, "目的地には到達できないため、近くの地点に向かいます: " + d.label);
                    } else if (tryTeleportHop(server, d, v)) {
                        // Session 4 (team T hook): teleport mode hops
                        // past the impassable section instead of
                        // ending the drive here.
                        notify(server, d, "通行できない区間をテレポートで通過しました: " + d.label);
                    } else {
                        notify(server, d, "自動運転を終了しました（障害物を避ける迂回路がなく到達できません）: " + d.label);
                        v.throttle = 0;
                        v.brake = 1.0;
                        finished.add(d.vehicleUuid);
                    }
                }
            } else {
                d.stuckSeconds = 0;
            }
        }
        for (UUID id : finished) {
            Drive d = drives.remove(id);
            // The drive is over in every sense: its corridor tickets
            // are released here (arrival, give-up, driver left, ...).
            releaseCorridor(id);
            if (d != null && d.distanceTravelled > 1.0) {
                double secs = Math.max(1.0,
                        (System.currentTimeMillis() - d.startMillis) / 1000.0);
                LOGGER.info("[UT] drive summary: dest={} dist={} maxSpeed={} avgSpeed={} replans={} retreats={}",
                        d.label, String.format("%.1f", d.distanceTravelled),
                        String.format("%.2f", d.maxSpeedSeen),
                        String.format("%.2f", d.distanceTravelled / secs), d.replans,
                        d.retreatsUsed);
            }
        }
    }

    private static double wrapDegrees(double deg) {
        double r = deg % 360.0;
        if (r > 180.0) r -= 360.0;
        if (r < -180.0) r += 360.0;
        return r;
    }
}
