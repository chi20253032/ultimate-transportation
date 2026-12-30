package dev.ut.infra;

import dev.ut.network.InfraSyncPayload;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side infrastructure state for the built-in rail network (two
 * lines since session 13: the Central Loop Line and the Airport Express
 * Line). Each line is operated independently — its own signalling blocks,
 * departure-board sections and autopilot state — while both lines share
 * one route anchor and the Central/Airport transfer stations.
 *
 * Everything is data: signals and boards exist only in this manager plus
 * the client sync snapshot that renders them. The autopilot drives a
 * vehicle by writing its position/speed fields, exactly like the consist
 * trail follower does.
 *
 * Vehicle-to-line assignment (for signals and live status): a vehicle
 * with an autopilot belongs to that autopilot's line; any other rail
 * vehicle belongs to the line whose track it is nearest to (within
 * 12 m). Near the shared endpoints both lines converge, so this rule
 * keeps a loop train dwelling at Central from also occupying the
 * express line's first block.
 */
public final class InfraManager {
    public static final InfraManager INSTANCE = new InfraManager();

    /** Block length (m) for the signalling blocks along each route. */
    private static final double BLOCK_LENGTH_M = 60.0;
    /** Side offset (m) of signals and boards from the track centre line. */
    private static final double SIDE_OFFSET_M = 4.5;
    private static final Vec3 HERE = new Vec3(0, 64, 0);
    /** Further up or down (m) than this is another track: a bridge or a tunnel. */
    private static final double LEVEL_M = 5.0;
    /** Fastest an autopilot runs on a player's own line (m/s), where the train and the bends allow it. */
    private static final double OWN_CRUISE_MPS = 30.0;
    /** Height (m) of the rails above the ground the track lies on: that is where the wheels stand. */
    private static final double RAIL_M = 0.25;
    /** A train this close (m) to a track counts as standing on it. */
    private static final double RAIL_CATCH_M = 2.0;
    /** Tracks this far apart (m) leave room for a train on each. */
    private static final double TRACKS_APART_M = 6.0;
    /** Autopilot dwell time at a station (ticks). */
    private static final int DWELL_TICKS = 120;
    /** Autopilot cruise speed cap (m/s). */
    private static final double CRUISE_MPS = 12.0;
    /** Minimum gap (m) an autopilot train keeps to the train ahead (session 16). */
    private static final double MIN_GAP_M = ObstacleStopLogic.MIN_GAP_M;
    /** Speed cap (m/s) when the next block shows YELLOW (session 16). */
    private static final double YELLOW_CAP_MPS = 6.0;
    /**
     * Ticks a train must stay stopped by an opposing conflict before it
     * retreats to the previous station and yields (session 16).
     */
    private static final int CONFLICT_RETREAT_TICKS = 200;
    /**
     * Predicted arrival ETA (real seconds) at or below which a station
     * board switches its status line to the approach announcement
     * (session 18). At the 12 m/s cruise with the autopilot braking
     * profile this corresponds to roughly the last 40 m of approach.
     */
    private static final double APPROACH_ETA_S = 10.0;

    private static final class Auto {
        /** Where the middle of the first car is. */
        double arc;
        int dir = 1;
        /** Which way the first car points along the track. A coupled train never turns round: it is pushed back. */
        int facing = 1;
        int targetStop = 1;
        boolean dwelling;
        int dwellTicks;
        double speed;
        // Session 16: multi-train conflict handling. A train stopped by
        // an opposing train for CONFLICT_RETREAT_TICKS retreats to the
        // nearest station behind it (retreating), dwells there in yield
        // mode (yielding) until the train that caused the conflict
        // (yieldFrom) has passed or turned, then resumes (origDir).
        boolean retreating;
        boolean yielding;
        int origDir = 1;
        UUID yieldFrom;
        int conflictTicks;
        // Session 18: measured delay (real seconds) accumulated while
        // this train is held up by conflicts — departure-guard holds,
        // yield waits, retreats and stops behind another train. The
        // departure boards add it to the undisturbed prediction and
        // show it as the delay. Reset when the train arrives at a
        // terminus (the next run starts on time). Runtime-only; not
        // persisted, so a restored train starts with no delay.
        double delayS;
        /** True while a departure from a station is being held. */
        boolean departHeld;
        /** Whether the passengers have been told that the next stop is near. */
        boolean announced;
        /**
         * Non-null while stopped by a non-train obstacle (vehicle,
         * player or solid block ahead; improvement 2026-12-15 item
         * 2): a short label for /ut infra status. Runtime-only.
         */
        String obstacleHold;
    }

    /**
     * One train (a single car or a whole consist) on a line, as an arc
     * interval [lo, hi]. {@code auto} is this line's autopilot state for
     * the train, or null for player-driven and foreign-line trains.
     * {@code dwellStop} is the index of the stop of this line the train
     * is dwelling at, or -1. {@code foreign} marks a train assigned to
     * another line that was included only because it stands in one of
     * this line's shared-station zones; the two lines' tracks are
     * physically separate everywhere except at the shared station
     * points themselves, so a foreign train's span projected onto this
     * line's arcs must not be treated like a train on this line's track
     * (doing so deadlocked the shared stations — see departureBlocker).
     */
    private record Span(UUID key, UUID headUuid, double lo, double hi,
                        int dir, Auto auto, int dwellStop, boolean foreign) {
    }

    /** A movement limit for one autopilot train on one tick (session 16). */
    private static final class Constraint {
        /** Distance (m) the head centre may still travel; INF = no limit. */
        double limitDist = Double.POSITIVE_INFINITY;
        /** Next block is YELLOW: cap the speed. */
        boolean yellow;
        /** The train causing the binding limit, if identified. */
        Span blocker;
        /** Label when the binding limit is a non-train obstacle. */
        String obstacleKind;
    }

    /** All per-line operating state. */
    private final class LineOps {
        final RouteNetwork route;
        /** The line as a player laid it, or null for the two built-in ones. */
        final OwnLine own;
        final List<SignalLogic.Block> blocks;
        final Map<UUID, Auto> autopilots = new HashMap<>();
        /**
         * Autopilot states restored from NBT whose vehicle is not (yet)
         * in the VehicleManager. Promoted by tick() once the vehicle
         * exists; pruned shortly after server start if it never appears
         * (vehicle removed while the server was off).
         */
        final Map<UUID, Auto> pendingAutos = new HashMap<>();
        List<SignalLogic.Aspect> lastAspects = List.of();
        /** Where the cars of its trains were put last: where a line crosses itself, the place alone does not tell which way a car goes. */
        final Map<UUID, Double> carArcs = new HashMap<>();
        /** Where this line's trains take turns with those of other lines. */
        List<Zone> zones = List.of();

        LineOps(RouteNetwork route, String blockPrefix, OwnLine own) {
            this.route = route;
            this.own = own;
            this.blocks = SignalLogic.uniformBlocks(blockPrefix, route.length(), BLOCK_LENGTH_M);
        }

        /** Own lines lie in world coordinates; the built-in ones hang on the shared anchor. */
        Vec3 anchor() {
            return own != null ? HERE : anchor;
        }

        Vec3 toWorld(Vec3 local) {
            Vec3 a = anchor();
            return new Vec3(a.x + local.x, a.y + (local.y - 64.0), a.z + local.z);
        }

        Vec3 toLocal(Vec3 world) {
            Vec3 a = anchor();
            return new Vec3(world.x - a.x, world.y - a.y + 64.0, world.z - a.z);
        }

        /** The built-in lines only exist once somebody has placed them. */
        boolean inUse() {
            return own != null || anchorSet || !autopilots.isEmpty() || !pendingAutos.isEmpty();
        }

        private double apartAfter(double stop, int dir, List<LineOps> others) {
            for (double d = 12; d < 160; d += 2) {
                double at = stop + dir * d;
                if (route.ring()) at = route.place(at);
                else if (at < 0 || at > route.length()) return d;
                Vec3 here = toWorld(route.positionAt(at));
                boolean clear = true;
                for (LineOps line : others) clear &= line.off(here, TRACKS_APART_M) > TRACKS_APART_M;
                if (clear) return d;
            }
            return 160;
        }

        /** Distance (m) of a place from this track, or infinity beyond {@code within} or on another level. */
        double off(Vec3 world, double within) {
            Vec3 local = toLocal(world);
            if (!route.near(local, within)) return Double.POSITIVE_INFINITY;
            Vec3 on = route.positionAt(route.arcOf(local));
            double off = Math.hypot(local.x - on.x, local.z - on.z);
            return off > within || Math.abs(local.y - on.y) > LEVEL_M ? Double.POSITIVE_INFINITY : off;
        }
    }

    private final List<LineOps> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Goes up whenever a line is laid, changed or removed. */
    private int linesVersion;
    private final Map<String, LineOps> linesByRouteId = new HashMap<>();

    /** Route anchor: local (0,64,0) maps to this world position. */
    private Vec3 anchor = new Vec3(0, 64, 0);
    /** True once an anchor was explicitly set (command or save restore). */
    private boolean anchorSet;

    /**
     * Stations whose block structures were built with /ut infra build,
     * as "routeId@stationId" keys. The blocks themselves live in the
     * world (and persist with it); this set only records which stations
     * have platform doors to operate and structures to clear.
     */
    private final Set<String> builtStations = new HashSet<>();

    // ---- Session 3 (Team U) broadcast optimisation -------------------
    // Signal, board and platform-door POSITIONS depend only on the
    // anchor and the built-station set, yet broadcast() used to
    // re-sample the route geometry for every item on every broadcast
    // (every 10 ticks). The static geometry is now cached and rebuilt
    // only when the anchor or the built set changes — detected by value
    // comparison each broadcast, which is cheap (a Vec3d and a handful
    // of strings) and cannot miss a mutation path (commands, NBT
    // restore and resetState all flow through the same two fields).
    private Vec3 geoAnchor;
    private List<LineOps> geoLines = List.of();
    private Set<String> geoBuiltStations;
    private List<InfraSyncPayload.SignalEntry> geoSignals = List.of();
    private List<BoardGeometry> geoBoards = List.of();
    private List<DoorGeometry> geoDoors = List.of();

    /** Static part of one departure board (text stays dynamic). */
    private record BoardGeometry(double x, double y, double z, float yaw,
                                 String stationId, String stationName,
                                 List<LineOps> serving) {
    }

    /** Static part of one platform-door unit (open flag stays dynamic). */
    private record DoorGeometry(double x, double y, double z, float yaw,
                                int lineIndex, int stopIndex) {
    }

    /**
     * The last infra payload built, plus the network handler of each
     * player session that already received exactly this payload. An
     * unchanged payload is not re-sent to a session that has it (an
     * idle network previously re-sent the full snapshot at 2 Hz
     * forever); tracking the handler instance means a re-login — a new
     * handler — always receives a fresh copy.
     */
    private InfraSyncPayload lastInfraPayload;
    private final Map<UUID, net.minecraft.server.network.ServerGamePacketListenerImpl> infraDelivered =
            new HashMap<>();

    private InfraPersistentState persistentState;

    private InfraManager() {
        lines.add(new LineOps(RouteNetwork.loopLine(), "blk", null));
        lines.add(new LineOps(RouteNetwork.airportExpress(), "xblk", null));
        for (LineOps line : lines) linesByRouteId.put(line.route.id(), line);
    }

    /** The primary (loop) line's ops, used as the persistence fallback. */
    private LineOps primaryLine() {
        return lines.get(0);
    }

    /** Every station of the lines in use, with its place in the world. */
    /** One line for each train on its own: where it is and what holds it. For looking into a train that stands still. */
    public String trainNotes(MinecraftServer server) {
        StringBuilder sb = new StringBuilder();
        for (LineOps line : lines) for (Map.Entry<UUID, Auto> e : line.autopilots.entrySet()) {
            VehicleState v = VehicleManager.INSTANCE.get(e.getKey());
            if (v == null) continue;
            Auto a = e.getValue();
            List<VehicleState> cars = VehicleManager.INSTANCE.trainOf(v);
            List<Span> spans = spansFor(line);
            Constraint c = constraintFor(line, a, cars, tailOf(cars), spans, v.consistId != null ? v.consistId : v.uuid, server);
            sb.append(String.format(Locale.ROOT, "%s %s arc %.1f of %.1f dir %d to %d speed %.1f%s%s%s limit %.1f %s %s%n", line.route.name(), v.definitionId, a.arc, line.route.length(), a.dir,
                    a.targetStop, a.speed, a.dwelling ? " dwelling " + a.dwellTicks : "", a.departHeld ? " held" : "", a.yielding || a.retreating ? " giving way" : "", c.limitDist, c.obstacleKind, c.blocker));
        }
        return sb.toString();
    }

    public Map<String, Vec3> stationPlaces() {
        Map<String, Vec3> out = new LinkedHashMap<>();
        for (LineOps line : lines) {
            if (!line.inUse()) continue;
            for (Station s : line.route.stops()) {
                out.putIfAbsent(line.own == null ? s.name() : line.route.name() + " " + s.name(), line.toWorld(s.position()));
            }
        }
        return out;
    }

    public List<RouteNetwork> routes() {
        List<RouteNetwork> out = new ArrayList<>();
        for (LineOps line : lines) out.add(line.route);
        return out;
    }

    public int totalBlocks() {
        int n = 0;
        for (LineOps line : lines) n += line.blocks.size();
        return n;
    }

    /** Number of distinct stations across all lines (shared counted once). */
    public int stationCount() {
        Map<String, Station> byId = new LinkedHashMap<>();
        for (LineOps line : lines) {
            for (Station s : line.route.stops()) byId.putIfAbsent(s.id(), s);
        }
        return byId.size();
    }

    public double totalLength() {
        double n = 0;
        for (LineOps line : lines) n += line.route.length();
        return n;
    }

    public Vec3 anchor() {
        return anchor;
    }

    public void setAnchor(Vec3 worldPos) {
        this.anchor = worldPos;
        this.anchorSet = true;
        dirty();
    }

    public boolean anchorSet() {
        return anchorSet;
    }

    // ------------------------------------------------------------------
    // Lines the players laid
    // ------------------------------------------------------------------

    public List<OwnLine> ownLines() {
        List<OwnLine> out = new ArrayList<>();
        for (LineOps line : lines) if (line.own != null) out.add(line.own);
        return out;
    }

    public OwnLine ownLine(String id) {
        LineOps line = linesByRouteId.get(id);
        return line == null ? null : line.own;
    }

    public int linesVersion() {
        return linesVersion;
    }

    /** What a train that runs round a ring shows for where it is going. */
    public static final String AROUND = "環状線";

    /** Where a train that runs by itself is going: the last stop ahead of it. Null for any other. */
    public String goalOf(UUID head) {
        LineOps line = lineOfAutopilot(head);
        if (line == null) return null;
        if (line.route.ring()) return AROUND;
        Auto a = line.autopilots.get(head);
        int last = line.route.stops().size() - 1, dir = a.dir;
        // Standing at the end of the line it already shows where it goes next.
        if (a.dwelling && (a.targetStop + dir < 0 || a.targetStop + dir > last)) dir = -dir;
        return line.route.stop(dir > 0 ? last : 0).name();
    }

    // -- What the roadside asks -------------------------------------------

    void changed() {
        dirty();
    }

    boolean knows(String lineId) {
        return linesByRouteId.containsKey(lineId);
    }

    /** The place on a line, in the world, or null when the line is not there. */
    Vec3 placeOn(String lineId, double arc) {
        LineOps line = linesByRouteId.get(lineId);
        return line == null || !line.inUse() || arc > line.route.length() + 1 ? null : line.toWorld(line.route.positionAt(arc));
    }

    float yawOn(String lineId, double arc) {
        return linesByRouteId.get(lineId).route.yawAt(arc);
    }

    /**
     * A train as a crossing sees it: from where to where it stands, and which way it goes, if it goes.
     * {@code round} is the length of the ring it runs on, or 0.
     */
    record Body(double lo, double hi, int dir, double speed, boolean leaving, double round) {
        /** Whether the crossing at {@code arc} has to be closed for it. */
        boolean comes(double arc) {
            if (round <= 0) return near(arc);
            double from = lo + (arc - lo) - Math.floor((arc - lo) / round) * round;
            return near(from) || near(from - round);
        }

        private boolean near(double arc) {
            if (arc > lo - 3 && arc < hi + 3) return true;
            double ahead = dir > 0 ? arc - hi : lo - arc;
            return ahead > 0 && (leaving ? ahead < 45 : speed > 0.3 && ahead < Math.max(28, speed * 8));
        }
    }

    List<Body> bodies(String lineId) {
        LineOps line = linesByRouteId.get(lineId);
        List<Body> out = new ArrayList<>();
        for (Span s : spansFor(line)) {
            if (s.foreign()) continue;
            VehicleState head = VehicleManager.INSTANCE.get(s.headUuid());
            Auto a = s.auto();
            int dir = s.dir();
            boolean leaving = a != null && a.dwelling && !a.yielding && !a.departHeld && a.dwellTicks < 70;
            // At the end of the line the train leaves the way it came.
            if (leaving && !line.route.ring() && (a.targetStop + dir < 0 || a.targetStop + dir >= line.route.stops().size())) dir = -dir;
            out.add(new Body(s.lo(), s.hi(), dir, head == null ? 0 : Math.abs(head.speed), leaving,
                    line.route.ring() ? line.route.length() : 0));
        }
        return out;
    }

    /** Changes whenever the players have to be sent the tracks again. */
    public String tracksState() {
        StringBuilder sb = new StringBuilder().append(linesVersion).append(builtInPlaced() ? anchor.toString() : "");
        for (LineOps line : lines) sb.append(',').append(line.autopilots.size());
        return sb.toString();
    }

    /** How many trains run on a line by themselves. */
    public int trainsOn(String id) {
        LineOps line = linesByRouteId.get(id);
        return line == null ? 0 : line.autopilots.size();
    }

    /** The first cars of the trains that run on a line by themselves. */
    public List<VehicleState> trainHeads(String id) {
        LineOps line = linesByRouteId.get(id);
        List<VehicleState> out = new ArrayList<>();
        if (line == null) return out;
        for (UUID uuid : line.autopilots.keySet()) {
            VehicleState v = VehicleManager.INSTANCE.get(uuid);
            if (v != null) out.add(v);
        }
        return out;
    }

    /** Whether the two built-in lines were placed somewhere. */
    public boolean builtInPlaced() {
        return lines.get(0).inUse() || lines.get(1).inUse();
    }

    /** The first id nobody uses. */
    public String freeLineId() {
        for (int i = 1; ; i++) if (!linesByRouteId.containsKey("own:" + i)) return "own:" + i;
    }

    /** Adds the line, or replaces the one with its id. Trains keep running from where they are. */
    public void putLine(OwnLine own) {
        LineOps before = linesByRouteId.get(own.id());
        LineOps next = new LineOps(own.route(at -> stationAt(at, own.id())), own.id().replace(':', '-'), own);
        linesByRouteId.put(own.id(), next);
        if (before == null) {
            lines.add(next);
        } else {
            lines.set(lines.indexOf(before), next);
            Set<String> stations = new HashSet<>();
            for (Station s : next.route.stops()) stations.add(builtKey(next.route, s));
            builtStations.removeIf(k -> k.startsWith(own.id() + "@") && !stations.contains(k));
            next.pendingAutos.putAll(before.pendingAutos);
            boolean same = before.own.sameTrack(own);
            if (!same) Roadside.INSTANCE.moved(own.id(), arc -> next.route.arcOf(next.toLocal(before.toWorld(before.route.positionAt(arc)))));
            for (Map.Entry<UUID, Auto> e : before.autopilots.entrySet()) {
                VehicleState v = VehicleManager.INSTANCE.get(e.getKey());
                if (v == null) continue;
                // A new name or color is no reason to stop.
                next.autopilots.put(e.getKey(), same ? e.getValue() : newAuto(next, v));
            }
        }
        shareStations(next);
        linesVersion++;
        dirty();
    }

    /** The key of the station that another line, laid earlier, has at a place in the world; null without one. */
    private String stationAt(Vec3 at, String except) {
        for (LineOps line : lines) {
            if (line.route.id().equals(except)) return null;
            if (line.own == null) continue;
            for (Station s : line.route.stops()) if (s.position().distanceTo(at) < 1.5) return s.id();
        }
        return null;
    }

    /** A line changed or went: branches that begin at its stations have to call them by their new keys. */
    private void shareStations(LineOps changed) {
        for (int i = 0; i < lines.size(); i++) {
            LineOps line = lines.get(i);
            if (line == changed || line.own == null) continue;
            RouteNetwork route = line.own.route(at -> stationAt(at, line.own.id()));
            boolean same = true;
            for (int k = 0; k < route.stops().size(); k++) same &= route.stop(k).id().equals(line.route.stop(k).id());
            if (same) continue;
            LineOps next = new LineOps(route, line.own.id().replace(':', '-'), line.own);
            for (int k = 0; k < route.stops().size(); k++) {
                if (builtStations.remove(builtKey(line.route, line.route.stop(k)))) builtStations.add(builtKey(route, route.stop(k)));
            }
            next.autopilots.putAll(line.autopilots);
            next.pendingAutos.putAll(line.pendingAutos);
            linesByRouteId.put(line.own.id(), next);
            lines.set(i, next);
        }
    }

    /** Puts up again what other lines' stations lost when one at the same place was taken away. */
    private void mendStations(ServerLevel world, LineOps gone) {
        for (LineOps line : lines) {
            if (line == gone || line.own == null) continue;
            for (Station s : line.route.stops()) {
                if (isStationBuilt(line.route, s) && gone.route.stops().stream().anyMatch(o -> o.position().distanceTo(s.position()) < 30)) {
                    StationBuilder.build(world, line.anchor(), line.route, s, tracksBy(line, s, null));
                }
            }
        }
    }

    /** Where a branch leaves a line: a station in the middle of it, or null when none is near. */
    record Fork(String lineId, String station, double arc) {
    }

    Fork forkNear(Vec3 world) {
        for (LineOps line : lines) {
            if (line.own == null) continue;
            for (Station s : line.route.stops()) {
                if (Math.hypot(s.position().x - world.x, s.position().z - world.z) < 5 && Math.abs(s.position().y - world.y) < 4) return new Fork(line.route.id(), s.name(), s.arcM());
            }
        }
        return null;
    }

    /** The place on a line some way from another towards a place in the world: the piece of track a branch shares. */
    Vec3 leadFrom(Fork fork, Vec3 towards, double metres) {
        LineOps line = linesByRouteId.get(fork.lineId());
        if (line == null) return null;
        Vec3 at = line.route.positionAt(fork.arc()), way = line.route.directionAt(fork.arc());
        int dir = (towards.x - at.x) * way.x + (towards.z - at.z) * way.z >= 0 ? 1 : -1;
        double arc = fork.arc() + dir * metres;
        if (!line.route.ring() && (arc < 0 || arc > line.route.length())) return null;
        return line.toWorld(line.route.positionAt(arc));
    }

    /** Takes the line away, with the station blocks that were built for it. Its trains stop where they are. */
    public boolean removeLine(ServerLevel world, String id) {
        LineOps line = linesByRouteId.get(id);
        if (line == null || line.own == null) return false;
        for (Station stop : line.route.stops()) {
            if (isStationBuilt(line.route, stop)) StationBuilder.clear(world, line.anchor(), line.route, stop);
        }
        for (UUID uuid : line.autopilots.keySet()) {
            VehicleState v = VehicleManager.INSTANCE.get(uuid);
            if (v != null) v.speed = 0;
        }
        builtStations.removeIf(k -> k.startsWith(id + "@"));
        linesByRouteId.remove(id);
        lines.remove(line);
        mendStations(world, line);
        shareStations(null);
        linesVersion++;
        dirty();
        return true;
    }

    /** Half the width (m) that a platform leaves to a track that is not its own: as much as to its own. */
    private static final double TRACK_HALF_M = 1.6;

    /** The places near a station where trains come by on a track that is not the station's own: one line's, or any with null. */
    private java.util.function.Predicate<net.minecraft.core.BlockPos> tracksBy(LineOps line, Station stop, LineOps only) {
        Vec3 here = line.toWorld(stop.position());
        List<Vec3> by = new ArrayList<>();
        for (LineOps other : lines) {
            if (other.own == null || only != null && other != only || only == null && other == line) continue;
            if (!other.route.near(other.toLocal(here), 25)) continue;
            for (double arc = 0; arc <= other.route.length(); arc += 0.5) {
                Vec3 at = other.toWorld(other.route.positionAt(arc));
                if (at.distanceToSqr(here) < 25 * 25) by.add(at);
            }
        }
        if (by.isEmpty()) return pos -> false;
        return pos -> {
            for (Vec3 at : by) {
                double dx = pos.getX() + 0.5 - at.x, dz = pos.getZ() + 0.5 - at.z;
                if (dx * dx + dz * dz < TRACK_HALF_M * TRACK_HALF_M && pos.getY() + 1 > at.y + 0.4 && pos.getY() < at.y + 4.6) return true;
            }
            return false;
        };
    }

    /** Builds the platforms of one of the players' lines. Returns the number of blocks placed. */
    public int buildStations(ServerLevel world, String id) {
        LineOps line = linesByRouteId.get(id);
        if (line == null) return 0;
        int placed = 0;
        for (Station stop : line.route.stops()) {
            placed += StationBuilder.build(world, line.anchor(), line.route, stop, tracksBy(line, stop, null)).placed();
            builtStations.add(builtKey(line.route, stop));
        }
        // And the platforms that stood there before make room for this line.
        for (LineOps other : lines) {
            if (other == line || other.own == null) continue;
            for (Station stop : other.route.stops()) {
                if (isStationBuilt(other.route, stop)) StationBuilder.clear(world, other.anchor(), other.route, stop, tracksBy(other, stop, line));
            }
        }
        dirty();
        return placed;
    }

    /** Whether any platform of this line stands. */
    public boolean isBuilt(String id) {
        return builtStations.stream().anyMatch(k -> k.startsWith(id + "@"));
    }

    public int clearStations(ServerLevel world, String id) {
        LineOps line = linesByRouteId.get(id);
        if (line == null) return 0;
        int removed = 0;
        for (Station stop : line.route.stops()) {
            if (!isStationBuilt(line.route, stop)) continue;
            removed += StationBuilder.clear(world, line.anchor(), line.route, stop);
            builtStations.remove(builtKey(line.route, stop));
        }
        mendStations(world, line);
        dirty();
        return removed;
    }

    /** A place on a track: which line, how far along it, and how far from it one stands. */
    public record Spot(String lineId, String lineName, double arc, double off, Vec3 at, float yaw, boolean own) {
    }

    /** The track nearest to a place, or null when none is within {@code within} metres. */
    public Spot spotNear(Vec3 world, double within) {
        LineOps best = null;
        double off = Double.POSITIVE_INFINITY;
        for (LineOps line : lines) {
            if (!line.inUse()) continue;
            double d = line.off(world, within);
            if (d < off) {
                off = d;
                best = line;
            }
        }
        if (best == null) return null;
        double arc = best.route.arcOf(best.toLocal(world));
        return new Spot(best.route.id(), best.route.name(), arc, off, best.toWorld(best.route.positionAt(arc)),
                best.route.yawAt(arc), best.own != null);
    }

    /**
     * Puts a train of these cars at the first station that is free, first car ahead, and sets it going.
     * Returns its first car, or null with nothing placed when every station is taken.
     */
    public VehicleState startTrain(String id, List<String> cars, MinecraftServer server) {
        LineOps line = linesByRouteId.get(id);
        if (line == null || cars.isEmpty()) return null;
        double[] behind = new double[cars.size()];
        double[] half = new double[cars.size()];
        for (int i = 0; i < behind.length; i++) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(cars.get(i));
            half[i] = (def != null ? def.length() : 20.0) / 2.0;
            if (i > 0) behind[i] = behind[i - 1] + half[i - 1] + half[i] + dev.ut.vehicle.Consist.COUPLING_GAP;
        }
        double tail = behind[behind.length - 1];
        List<Span> spans = spansFor(line);
        boolean ring = line.route.ring();
        if (ring && tail + half[0] + half[half.length - 1] + 2 * MIN_GAP_M > line.route.length()) return null;
        for (int stop = 0; stop < line.route.stops().size(); stop++) {
            double head = haltArc(line, stop, 1, tail);
            boolean free = true;
            for (Span s : spans) {
                double from = head - tail - half[half.length - 1] - MIN_GAP_M, to = head + half[0] + MIN_GAP_M;
                if (ring ? line.route.ahead(from, s.lo(), 1) < to - from || line.route.ahead(s.lo(), from, 1) < s.hi() - s.lo()
                        : s.lo() < to && s.hi() > from) free = false;
            }
            if (!free) continue;
            List<UUID> uuids = new ArrayList<>();
            VehicleState first = null;
            for (int i = 0; i < cars.size(); i++) {
                double arc = line.route.place(head - behind[i]);
                VehicleState v = VehicleManager.INSTANCE.spawn(cars.get(i), line.toWorld(line.route.positionAt(arc)), line.route.yawAt(arc));
                if (v == null) continue;
                uuids.add(v.uuid);
                if (first == null) first = v;
            }
            if (first == null) return null;
            if (uuids.size() > 1) VehicleManager.INSTANCE.formConsist(uuids);
            line.autopilots.put(first.uuid, newAuto(line, first));
            place(line, first, line.autopilots.get(first.uuid).arc, 1, 0, server);
            dirty();
            return first;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Cars on the track
    // ------------------------------------------------------------------

    /** How far (m) the middle of the last car is behind the middle of the first. */
    private static double tailOf(List<VehicleState> cars) {
        double tail = 0;
        for (int i = 1; i < cars.size(); i++) {
            tail += lengthOf(cars.get(i - 1)) / 2 + lengthOf(cars.get(i)) / 2 + dev.ut.vehicle.Consist.COUPLING_GAP;
        }
        return tail;
    }

    private static double lengthOf(VehicleState v) {
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        return def != null ? def.length() : 20.0;
    }

    /** Where the first car stands when the train is at a stop: no car may hang over the end of the track. */
    private static double haltArc(LineOps line, int stop, int facing, double tail) {
        double at = line.route.stop(stop).arcM(), end = line.route.length();
        if (line.route.ring()) return at;
        if (tail >= end) return facing > 0 ? end : 0;
        return facing > 0 ? Math.max(at, tail) : Math.min(at, end - tail);
    }

    /** A place on the track; beyond its ends it goes straight on. */
    private static Vec3 along(RouteNetwork route, double arc) {
        Vec3 on = route.positionAt(arc);
        if (route.ring()) return on;
        double over = arc < 0 ? arc : Math.max(0, arc - route.length());
        return over == 0 ? on : on.add(route.directionAt(arc).scale(over));
    }

    /**
     * Seats every car of a train on the track: each on its two bogies, so that it leans into slopes and swings
     * through bends like a real one. The last car of a train looks back when it has a cab.
     */
    private void place(LineOps line, VehicleState head, double arc, int facing, double speed, MinecraftServer server) {
        List<VehicleState> cars = VehicleManager.INSTANCE.trainOf(head);
        double behind = 0;
        for (int i = 0; i < cars.size(); i++) {
            VehicleState car = cars.get(i);
            VehicleDefinition def = VehicleManager.INSTANCE.definition(car.definitionId);
            double length = lengthOf(car);
            if (i > 0) behind += lengthOf(cars.get(i - 1)) / 2 + length / 2 + dev.ut.vehicle.Consist.COUPLING_GAP;
            double at = arc - facing * behind, bogie = length * 0.34;
            Vec3 front = along(line.route, at + facing * bogie), back = along(line.route, at - facing * bogie);
            double flat = Math.hypot(front.x - back.x, front.z - back.z);
            float yaw = flat < 1e-6 ? car.yaw : (float) Math.toDegrees(Math.atan2(-(front.x - back.x), front.z - back.z));
            float pitch = flat < 1e-6 ? 0 : (float) Math.toDegrees(Math.atan2(front.y - back.y, flat));
            boolean looksBack = i > 0 && i == cars.size() - 1 && def != null && def.trainHead();
            float before = car.yaw;
            car.position = line.toWorld(front.lerp(back, 0.5)).add(0, RAIL_M, 0);
            line.carArcs.put(car.uuid, line.route.ring() ? line.route.place(at) : at);
            car.yaw = looksBack ? yaw + 180.0f : yaw;
            car.pitch = looksBack ? -pitch : pitch;
            car.speed = speed;
            if (i > 0) {
                car.doorsOpen = head.doorsOpen;
                car.throttle = 0;
                car.brake = 0;
            }
            if (def == null || server == null) continue;
            // The riders were seated earlier this tick, where the car was before it moved.
            float turned = VehicleManager.yawDelta(before, car.yaw);
            for (Map.Entry<UUID, Integer> r : car.riders.entrySet()) {
                ServerPlayer player = server.getPlayerList().getPlayer(r.getKey());
                if (player == null) continue;
                VehicleManager.teleportRider(player, car.seatWorldPosition(def, r.getValue()), Math.abs(turned) > 90 ? 0 : turned);
            }
        }
    }

    /**
     * Keeps a train somebody drives by hand on the track it stands on, and stops it at the end of the track.
     * Returns false when it is on no track, and moves freely as before.
     */
    public boolean guide(VehicleState head, MinecraftServer server) {
        if (isAutopilot(head.uuid)) return true;
        if (head.world != Level.OVERWORLD) return false;
        LineOps line = null;
        double off = Double.POSITIVE_INFINITY;
        for (LineOps l : lines) {
            if (!l.inUse()) continue;
            double d = l.off(head.position, RAIL_CATCH_M);
            if (d < off) {
                off = d;
                line = l;
            }
        }
        if (line == null) return false;
        double arc = line.route.arcOf(line.toLocal(head.position));
        int facing = yawDir(line, head);
        double tail = tailOf(VehicleManager.INSTANCE.trainOf(head));
        double lowest = facing > 0 ? Math.min(tail, line.route.length()) : 0;
        double highest = facing > 0 ? line.route.length() : Math.max(0, line.route.length() - tail);
        double speed = head.speed;
        if (line.route.ring()) {
            lowest = 0;
            highest = line.route.length();
        } else if (arc <= lowest && speed * facing < 0 || arc >= highest && speed * facing > 0) speed = 0;
        place(line, head, Math.max(lowest, Math.min(highest, arc)), facing, speed, server);
        return true;
    }

    /** The bends' speed limit for a train heading {@code dir}: it brakes before them, not in them. */
    private static double bendLimit(LineOps line, double arc, int dir, double cruise) {
        double limit = cruise;
        double look = cruise * cruise / (2 * ObstacleStopLogic.BRAKE_A) + 10;
        for (double d = 0; d <= look; d += 10) {
            double at = arc + dir * d;
            if (!line.route.ring() && (at < 0 || at > line.route.length())) break;
            double turn = Math.abs(Math.toRadians(VehicleManager.yawDelta(line.route.yawAt(at - 6), line.route.yawAt(at + 6))));
            if (turn < 0.02) continue;
            double inBend = Math.max(5.0, Math.sqrt(1.1 * 12.0 / turn));
            limit = Math.min(limit, Math.sqrt(inBend * inBend + 2 * 0.9 * ObstacleStopLogic.BRAKE_A * Math.max(0, d - 6)));
        }
        return limit;
    }

    private static double cruiseOf(LineOps line, VehicleDefinition def) {
        return Math.min(line.own != null ? OWN_CRUISE_MPS : CRUISE_MPS, def.maxSpeed());
    }

    // ------------------------------------------------------------------
    // Station structures (blocks) and platform doors
    // ------------------------------------------------------------------

    private static String builtKey(RouteNetwork route, Station stop) {
        return route.id() + "@" + stop.id();
    }

    public boolean isStationBuilt(RouteNetwork route, Station stop) {
        return builtStations.contains(builtKey(route, stop));
    }

    /** Station keys accepted by build/clear: central / harbor / airport / all. */
    public List<String> stationKeys() {
        List<String> keys = new ArrayList<>();
        for (LineOps line : lines) {
            if (line.own != null) continue;
            for (Station s : line.route.stops()) {
                String key = s.id().replace("ut:", "");
                if (!keys.contains(key)) keys.add(key);
            }
        }
        return keys;
    }

    private boolean stationMatches(Station stop, String key) {
        return "all".equals(key) || stop.id().equals("ut:" + key);
    }

    /**
     * Build the block structures for one station (or all) on every line
     * serving it. Returns a human-readable summary, or an "Unknown..."
     * / prerequisite message.
     */
    public String buildStation(ServerLevel world, String key) {
        if (!stationKeys().contains(key) && !"all".equals(key)) {
            return "できません。その名前の駅はありません: " + key + "（"
                    + String.join("、", stationKeys()) + "、all から選べます）";
        }
        if (!anchorSet) {
            return "できません。先に /ut infra anchor で見本の路線を置いてください。";
        }
        List<String> parts = new ArrayList<>();
        int totalPlaced = 0;
        for (LineOps line : lines) {
            if (line.own != null) continue;
            for (Station stop : line.route.stops()) {
                if (!stationMatches(stop, key)) continue;
                StationBuilder.Result r = StationBuilder.build(world, line.anchor(), line.route, stop);
                builtStations.add(builtKey(line.route, stop));
                totalPlaced += r.placed();
                parts.add(stop.name() + "（" + line.route.shortName() + "）" + r.placed() + " / " + r.cells() + " ブロック");
            }
        }
        if (parts.isEmpty()) return "できません。当てはまる駅がありません: " + key;
        dirty();
        return "駅を建てました: " + String.join("、", parts) + "。合わせて " + totalPlaced + " ブロックです。";
    }

    /** Remove the generated blocks for one station (or all). */
    public String clearStation(ServerLevel world, String key) {
        if (!stationKeys().contains(key) && !"all".equals(key)) {
            return "できません。その名前の駅はありません: " + key + "（"
                    + String.join("、", stationKeys()) + "、all から選べます）";
        }
        if (!anchorSet) {
            return "できません。先に /ut infra anchor で見本の路線を置いてください。";
        }
        List<String> parts = new ArrayList<>();
        int totalRemoved = 0;
        for (LineOps line : lines) {
            if (line.own != null) continue;
            for (Station stop : line.route.stops()) {
                if (!stationMatches(stop, key)) continue;
                int removed = StationBuilder.clear(world, line.anchor(), line.route, stop);
                builtStations.remove(builtKey(line.route, stop));
                totalRemoved += removed;
                parts.add(stop.name() + "（" + line.route.shortName() + "）" + removed + " ブロック");
            }
        }
        if (parts.isEmpty()) return "できません。当てはまる駅がありません: " + key;
        dirty();
        return "駅を片づけました: " + String.join("、", parts) + "。合わせて " + totalRemoved + " ブロックです。";
    }

    /**
     * Whether the platform doors at one stop should be open: a rail
     * vehicle assigned to this line is stopped at the stop with its own
     * doors open (autopilot dwell, or a player-driven train using the
     * control screen).
     */
    private boolean platformDoorOpen(LineOps line, int stopIndex) {
        Station stop = line.route.stop(stopIndex);
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.world != Level.OVERWORLD) continue;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            if (assignedLine(v) != line) continue;
            if (!v.doorsOpen || v.speed >= 0.05) continue;
            double arc = arcOf(line, v);
            if (Math.abs(line.route.apart(arc, stop.arcM())) < 3.5) return true;
        }
        return false;
    }

    /**
     * Drop ALL runtime infra state (anchor, autopilots, built-station
     * registry, persistence binding).
     *
     * Improvement session item 1: like VehicleManager, this singleton
     * outlives individual worlds inside one game session, and a save's
     * data is only restored when the save has UT data on disk. Without
     * a reset, opening a second world kept the first world's anchor —
     * its signals, departure boards and platform doors rendered in the
     * new world, its built stations stayed registered (a later
     * /ut infra clear could even delete look-alike vanilla blocks
     * there), and the new world's save inherited the foreign anchor.
     * bindPersistence therefore resets before binding.
     */
    public void resetState() {
        for (LineOps line : lines) {
            line.autopilots.clear();
            line.pendingAutos.clear();
            line.lastAspects = List.of();
            if (line.own != null) linesByRouteId.remove(line.route.id());
        }
        lines.removeIf(line -> line.own != null);
        Roadside.INSTANCE.clear();
        linesVersion++;
        anchor = new Vec3(0, 64, 0);
        anchorSet = false;
        turns.clear();
        builtStations.clear();
        persistentState = null;
        // Session 3 (Team U): a new world must re-deliver its infra
        // snapshot even if its content happens to equal the old one.
        lastInfraPayload = null;
        infraDelivered.clear();
    }

    /** Bind the persistent state (called once at server start). */
    public void bindPersistence(MinecraftServer server) {
        resetState();
        this.persistentState = InfraPersistentState.get(server);
    }

    private void dirty() {
        if (persistentState != null) persistentState.setDirty();
    }

    public Vec3 toWorld(Vec3 local) {
        return new Vec3(anchor.x + local.x, anchor.y + (local.y - 64.0), anchor.z + local.z);
    }

    public Vec3 toLocal(Vec3 world) {
        return new Vec3(world.x - anchor.x, world.y - anchor.y + 64.0, world.z - anchor.z);
    }

    // ------------------------------------------------------------------
    // Line assignment
    // ------------------------------------------------------------------

    private LineOps lineOfAutopilot(UUID vehicleUuid) {
        for (LineOps line : lines) {
            if (line.autopilots.containsKey(vehicleUuid)) return line;
        }
        return null;
    }

    /**
     * The line a rail vehicle counts as running on: its autopilot's line
     * if it has one, else the nearest line within 12 m, else null.
     */
    private LineOps assignedLine(VehicleState v) {
        LineOps own = lineOfAutopilot(v.uuid);
        if (own != null) return own;
        if (v.world != Level.OVERWORLD) return null;
        if (v.consistIndex > 0) {
            // The cars of a train belong where their first car belongs.
            VehicleState head = VehicleManager.INSTANCE.consistHead(v);
            if (head != v) return assignedLine(head);
        }
        LineOps best = null;
        double bestLat = Double.POSITIVE_INFINITY;
        for (LineOps line : lines) {
            if (!line.inUse()) continue;
            double lat = line.off(v.position, 12.0);
            if (lat < bestLat) {
                bestLat = lat;
                best = line;
            }
        }
        return best;
    }

    public boolean isAutopilot(UUID vehicleUuid) {
        return lineOfAutopilot(vehicleUuid) != null;
    }

    /**
     * Stop a vehicle's autopilot without toggling it back on
     * (improvement session item 4, the long-press stop key). The train
     * keeps its current speed and is braked to a standstill through the
     * normal step() integration: throttle zeroed, full brake, and the
     * brake hold engaged so streamed driving input cannot undo the stop
     * until the vehicle has halted and the driver releases the keys
     * (the same semantics as /ut stop). Returns false when the vehicle
     * was not on autopilot.
     */
    public boolean stopAutopilot(VehicleState v) {
        LineOps line = lineOfAutopilot(v.uuid);
        if (line == null) return false;
        line.autopilots.remove(v.uuid);
        v.throttle = 0;
        v.brake = 1.0;
        v.stopHold = true;
        dirty();
        return true;
    }

    /**
     * Toggle autopilot for a vehicle. Turning on assigns the vehicle to
     * the line whose track it is nearest to. Returns a human-readable
     * result naming the line.
     */
    public String toggleAutopilot(VehicleState v) {
        LineOps existing = lineOfAutopilot(v.uuid);
        if (existing != null) {
            existing.autopilots.remove(v.uuid);
            v.throttle = 0;
            v.brake = 0;
            dirty();
            return dev.ut.vehicle.Names.of(v) + "の自動運転を止めました（" + existing.route.name() + "）。";
        }
        LineOps line = assignedLine(v);
        if (line == null) {
            return "近くに線路がありません。線路から12 m以内で使ってください（線路は「線路づくり」の道具か /ut infra anchor で用意できます）。";
        }
        Auto a = newAuto(line, v);
        line.autopilots.put(v.uuid, a);
        dirty();
        return line.route.name() + "で自動運転を始めました。今は" + line.route.stop(a.targetStop).name()
                + (a.dwelling ? "に停車中です。" : "へ向かっています。") + multiTrainNote(line);
    }

    /** The autopilot for a train where it stands now: waiting when it is at a stop, otherwise on its way to the next. */
    private Auto newAuto(LineOps line, VehicleState v) {
        RouteNetwork route = line.route;
        List<VehicleState> cars = VehicleManager.INSTANCE.trainOf(v);
        double tail = tailOf(cars);
        Auto a = new Auto();
        a.arc = route.arcOf(line.toLocal(v.position));
        a.facing = yawDir(line, v);
        if (cars.size() == 1) a.facing = 1;
        if (route.ring()) {
            // Round a ring they all go the same way, so that none ever meets another.
            double nearest = Double.POSITIVE_INFINITY;
            for (int i = 0; i < route.stops().size(); i++) {
                double halt = route.stop(i).arcM(), ahead = route.ahead(a.arc, halt, 1);
                if (Math.abs(route.apart(a.arc, halt)) < 1.5) {
                    a.arc = halt;
                    a.targetStop = i;
                    a.dwelling = true;
                    a.dwellTicks = DWELL_TICKS;
                    v.doorsOpen = true;
                    return a;
                }
                if (ahead < nearest) {
                    nearest = ahead;
                    a.targetStop = i;
                }
            }
            return a;
        }
        a.dir = a.facing;
        a.arc = a.facing > 0 ? Math.max(a.arc, Math.min(tail, route.length())) : Math.min(a.arc, Math.max(0, route.length() - tail));
        // Start with a dwell if we are already at a stop.
        int target = -1;
        for (int i = 0; i < route.stops().size(); i++) {
            double halt = haltArc(line, i, a.facing, tail);
            if (Math.abs(halt - a.arc) < 1.5) {
                a.arc = halt;
                a.targetStop = i;
                a.dwelling = true;
                a.dwellTicks = DWELL_TICKS;
                v.doorsOpen = true;
                return a;
            }
            if ((halt - a.arc) * a.dir > 1.0 && (target < 0 || a.dir < 0)) target = i;
        }
        if (target < 0) {
            a.dir = -a.dir;
            target = a.dir > 0 ? 1 : route.stops().size() - 2;
        }
        a.targetStop = target;
        return a;
    }

    /** Note appended when a line gains a second (or later) autopilot train. */
    private String multiTrainNote(LineOps line) {
        int n = line.autopilots.size();
        return n > 1 ? "この路線の電車は" + n + "本になりました。間隔は自動で空けます。" : "";
    }

    /** One server tick. Called after VehicleManager.tick. */
    public void tick(MinecraftServer server) {
        tickNow = server.getTickCount();
        forecasts.keySet().removeIf(uuid -> !isAutopilot(uuid));
        for (LineOps line : lines) {
            promotePendingAutos(line, server);
            stepAutopilots(line, server);
            line.lastAspects = computeAspects(line);
        }
        Roadside.INSTANCE.tick(server.overworld().getGameTime());
        if (server.getTickCount() % 10 == 0) {
            broadcast(server);
        }
    }

    /**
     * Move restored autopilot states into the live map once their vehicle
     * exists. Entries whose vehicle never appears (removed while the
     * server was off) are pruned a few seconds after start.
     */
    private void promotePendingAutos(LineOps line, MinecraftServer server) {
        if (line.pendingAutos.isEmpty()) return;
        List<UUID> done = new ArrayList<>();
        for (Map.Entry<UUID, Auto> e : line.pendingAutos.entrySet()) {
            if (VehicleManager.INSTANCE.get(e.getKey()) != null) {
                line.autopilots.put(e.getKey(), e.getValue());
                done.add(e.getKey());
            } else if (server.getTickCount() > 200) {
                done.add(e.getKey()); // vehicle is gone for good; drop it
            }
        }
        if (!done.isEmpty()) {
            for (UUID id : done) line.pendingAutos.remove(id);
            dirty();
        }
    }

    // ------------------------------------------------------------------
    // Autopilot
    // ------------------------------------------------------------------

    private void stepAutopilots(LineOps line, MinecraftServer server) {
        if (line.autopilots.isEmpty()) return;
        RouteNetwork route = line.route;
        // Tick-start snapshot of every train on this line, so all
        // conflict decisions in this tick use the same positions.
        List<Span> spans = spansFor(line);
        List<UUID> dead = new ArrayList<>();
        for (Map.Entry<UUID, Auto> e : line.autopilots.entrySet()) {
            VehicleState v = VehicleManager.INSTANCE.get(e.getKey());
            if (v == null) { dead.add(e.getKey()); continue; }
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null) { dead.add(e.getKey()); continue; }
            Auto a = e.getValue();
            double dt = 1.0 / 20.0;
            UUID myKey = v.consistId != null ? v.consistId : v.uuid;
            List<VehicleState> cars = VehicleManager.INSTANCE.trainOf(v);
            double tail = tailOf(cars);
            if (a.dwelling) {
                v.doorsOpen = true;
                a.speed = 0;
                // Session 18: time spent waiting to be released from a
                // yield, or held at the station past the scheduled
                // departure by the departure guard, is real delay.
                if (a.yielding || a.departHeld) a.delayS += dt;
                if (a.yielding) {
                    int rel = yieldRelease(line, e.getKey(), a, spans);
                    if (rel == 0) {
                        a.dwellTicks = 20; // keep waiting; re-checked soon
                    } else {
                        resumeFromYield(line, a, v, rel);
                    }
                } else if (--a.dwellTicks <= 0) {
                    // Intended departure, terminus reversal included.
                    int depDir = a.dir;
                    int next = a.targetStop + depDir;
                    if (route.ring()) {
                        // Nobody comes the other way: it waits only until the one ahead has left the next block.
                        if (constraintFor(line, a, cars, tail, spans, myKey, server).limitDist <= 0.35) {
                            a.departHeld = true;
                            a.dwellTicks = 10;
                            v.throttle = 0;
                            v.brake = 0;
                            place(line, v, a.arc, a.facing, 0, server);
                            continue;
                        }
                        next = Math.floorMod(next, route.stops().size());
                    } else if (next < 0 || next >= route.stops().size()) {
                        depDir = -depDir;
                        next = a.targetStop + depDir;
                    }
                    Span blocker = route.ring() ? null : departureBlocker(line, a, myKey, spans, depDir, next);
                    if (blocker != null) {
                        a.departHeld = true;
                        if (blocker.foreign()) {
                            // The blocker is a foreign-line train
                            // dwelling at the target terminus (the only
                            // way a foreign train can block a departure).
                            // It departs on its own line's operation, so
                            // simply hold here and re-check: retreating
                            // cannot help — the blocker is at the
                            // destination, not in the section — and would
                            // only vacate this station pointlessly.
                            a.dwellTicks = 10; // hold, re-check soon
                        } else {
                            // Held at the station. If the hold persists,
                            // the train itself retreats to the next
                            // station back and yields there, so two
                            // trains holding each other at opposite ends
                            // of a section cannot deadlock (found in
                            // session-16 in-world testing: one train
                            // dwelling at each terminus of the
                            // Harbor-Airport section, each waiting for
                            // the other).
                            a.conflictTicks += 10;
                            if (a.conflictTicks >= CONFLICT_RETREAT_TICKS) {
                                stationRetreat(line, a, v, depDir, blocker);
                            } else {
                                a.dwellTicks = 10; // hold, re-check soon
                            }
                        }
                    } else {
                        v.doorsOpen = false;
                        a.dir = depDir;
                        a.targetStop = next;
                        a.dwelling = false;
                        a.announced = false;
                        announce(server, cars, "次は、" + route.stop(next).name() + "です。");
                        a.conflictTicks = 0;
                        a.departHeld = false;
                    }
                }
            }
            if (!a.dwelling) {
                // Session 18: retreating (running away from the target
                // station to yield) also counts as delay.
                if (a.retreating) a.delayS += dt;
                if (cars.size() == 1) a.facing = a.dir;
                double targetArc = haltArc(line, a.targetStop, a.facing, tail);
                double remaining = route.ahead(a.arc, targetArc, a.dir);
                if (!a.announced && !a.retreating && remaining < Math.max(40, a.speed * 6) && remaining > 1) {
                    a.announced = true;
                    boolean end = !route.ring() && (a.targetStop == 0 || a.targetStop == route.stops().size() - 1);
                    announce(server, cars, "まもなく、" + (end ? "終点、" : "") + route.stop(a.targetStop).name() + "です。");
                }
                // On a ring, a hand's breadth past the stop is not a whole round before it.
                if (route.ring() && remaining > route.length() - 2) remaining = 0;
                double cruise = bendLimit(line, a.arc, a.dir, cruiseOf(line, def));
                double desired = approach(remaining, cruise);
                // Session 16: block-signal and train-ahead limits. The
                // limit is a hard clamp on top of the braking-curve
                // profile, so an autopilot train can never pass through
                // another train or enter an occupied block.
                Constraint c = constraintFor(line, a, cars, tail, spans, myKey, server);
                if (c.limitDist < Double.POSITIVE_INFINITY) {
                    double cd = ObstacleStopLogic.desiredSpeedForLimit(c.limitDist);
                    if (cd < desired) desired = cd;
                }
                if (c.yellow) desired = Math.min(desired, YELLOW_CAP_MPS);
                a.speed = ObstacleStopLogic.stepSpeed(a.speed, desired, dt);
                double prevArc = a.arc;
                a.arc += a.dir * a.speed * dt;
                if (c.limitDist < Double.POSITIVE_INFINITY) {
                    double limitCenter = prevArc + a.dir * c.limitDist;
                    if ((a.arc - limitCenter) * a.dir > 0) {
                        a.arc = limitCenter;
                        a.speed = 0;
                    }
                }
                if (remaining <= 0.25 || remaining < (a.arc - prevArc) * a.dir) {
                    a.arc = targetArc;
                    a.speed = 0;
                    a.dwelling = true;
                    a.dwellTicks = DWELL_TICKS;
                    v.doorsOpen = true;
                    if (a.targetStop == 0
                            || a.targetStop == route.stops().size() - 1) {
                        // Session 18: arriving at a terminus ends the
                        // run; the next run starts with no delay.
                        a.delayS = 0;
                        a.departHeld = false;
                    }
                    if (a.retreating) {
                        // Reached the refuge station: yield there until
                        // the conflicting train has passed or turned.
                        a.retreating = false;
                        a.yielding = true;
                    }
                    a.conflictTicks = 0;
                } else {
                    boolean stoppedByConflict = c.limitDist <= 0.35
                            && remaining > 1.0 && a.speed < 0.05;
                    a.obstacleHold = stoppedByConflict ? c.obstacleKind : null;
                    if (stoppedByConflict) {
                        a.conflictTicks++;
                        // Session 18: standing at a red aspect / behind
                        // another train is real delay.
                        a.delayS += dt;
                        if (a.conflictTicks >= CONFLICT_RETREAT_TICKS
                                && !a.retreating && !route.ring()) {
                            tryStartRetreat(line, a, v, c);
                        }
                    } else if (c.limitDist > 0.35) {
                        a.conflictTicks = 0;
                    }
                }
            }
            v.throttle = 0;
            v.brake = 0;
            if (route.ring()) a.arc = route.place(a.arc);
            place(line, v, a.arc, a.facing, a.speed, server);
        }
        for (UUID id : dead) line.autopilots.remove(id);
    }

    /** The speed for {@code remaining} metres to a stop: a firm but even braking curve, and a gentle last metre. */
    /** Said to everybody aboard the train. */
    private static void announce(MinecraftServer server, List<VehicleState> cars, String words) {
        for (VehicleState car : cars) VehicleManager.INSTANCE.notifyAboard(server, car, words);
    }

    private static double approach(double remaining, double cruise) {
        if (remaining <= 0.25) return 0;
        double gentle = Math.max(1.0, remaining * 0.4);
        return Math.min(cruise, Math.min(gentle, Math.max(1.0, Math.sqrt(2 * 0.9 * ObstacleStopLogic.BRAKE_A * remaining))));
    }

    // ------------------------------------------------------------------
    // Multi-train conflict handling (session 16)
    // ------------------------------------------------------------------

    private double clampArc(LineOps line, Vec3 local) {
        return Math.min(line.route.length() - 0.01,
                Math.max(0, line.route.arcOf(local)));
    }

    /** Where on its line a car is. */
    private double arcOf(LineOps line, VehicleState v) {
        Double put = line.carArcs.get(v.uuid);
        if (put != null && put >= 0 && put <= line.route.length()) {
            Vec3 there = line.toWorld(line.route.positionAt(put));
            if (Math.hypot(there.x - v.position.x, there.z - v.position.z) < 1.5 && Math.abs(there.y - v.position.y) < 3) return Math.min(line.route.length() - 0.01, put);
        }
        return clampArc(line, line.toLocal(v.position));
    }

    /** Travel direction (+1 = toward larger arc) of a non-autopilot vehicle. */
    private int yawDir(LineOps line, VehicleState v) {
        double arc = arcOf(line, v);
        Vec3 dir = line.route.directionAt(arc);
        double rad = Math.toRadians(v.yaw);
        double dot = (-Math.sin(rad)) * dir.x + Math.cos(rad) * dir.z;
        return dot >= 0 ? 1 : -1;
    }

    /**
     * All trains on one line as arc intervals, grouped by consist. A
     * train of another line standing in one of this line's station zones
     * (the shared Central/Airport stations) is included as a foreign
     * obstacle, so two lines' trains cannot overlap at a shared station.
     */
    private List<Span> spansFor(LineOps line) {
        Map<UUID, List<VehicleState>> byConsist = new LinkedHashMap<>();
        Map<UUID, Double> arcByVehicle = new HashMap<>();
        Set<UUID> foreignKeys = new HashSet<>();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.world != Level.OVERWORLD) continue;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            Vec3 local = line.toLocal(v.position);
            boolean foreign = false;
            if (assignedLine(v) != line) {
                if (line.off(v.position, TRACKS_APART_M) > TRACKS_APART_M) continue;
                double arc = clampArc(line, local);
                double half = def.length() / 2.0;
                boolean inStationZone = false;
                for (Station s : line.route.stops()) {
                    if (Math.abs(line.route.apart(arc, s.arcM())) < 25.0 + half) {
                        inStationZone = true;
                        break;
                    }
                }
                if (!inStationZone) continue;
                foreign = true;
            }
            UUID key = v.consistId != null ? v.consistId : v.uuid;
            if (foreign) foreignKeys.add(key);
            byConsist.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
            arcByVehicle.put(v.uuid, foreign ? clampArc(line, local) : arcOf(line, v));
        }
        List<Span> spans = new ArrayList<>();
        for (Map.Entry<UUID, List<VehicleState>> e : byConsist.entrySet()) {
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            VehicleState head = null;
            // A train over the seam of a ring is still one piece: every car counts from the one before.
            if (line.route.ring()) e.getValue().sort(java.util.Comparator.comparingInt(v -> v.consistIndex));
            double before = arcByVehicle.get(e.getValue().getFirst().uuid);
            for (VehicleState v : e.getValue()) {
                VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
                double half = (def != null ? def.length() : 20.0) / 2.0;
                double arc = before + line.route.apart(before, arcByVehicle.get(v.uuid));
                before = arc;
                lo = Math.min(lo, arc - half);
                hi = Math.max(hi, arc + half);
                if (v.consistIndex == 0) head = v;
                if (head == null) head = v;
            }
            if (head == null) continue;
            Auto auto = line.autopilots.get(head.uuid);
            int dir = auto != null ? auto.dir : yawDir(line, head);
            int dwellStop = -1;
            if (auto != null) {
                if (auto.dwelling) dwellStop = auto.targetStop;
            } else if (head.speed < 0.05 && head.doorsOpen) {
                double arc = arcByVehicle.get(head.uuid);
                for (int i = 0; i < line.route.stops().size(); i++) {
                    if (Math.abs(line.route.apart(arc, line.route.stop(i).arcM())) < 3.5) {
                        dwellStop = i;
                        break;
                    }
                }
            }
            spans.add(new Span(e.getKey(), head.uuid, lo, hi, dir, auto,
                    dwellStop, foreignKeys.contains(e.getKey())));
        }
        return spans;
    }

    /**
     * A piece of a line that is shared with other lines, around a station or where their tracks cross: its trains
     * and theirs take turns. {@code at} is its middle, {@code before} and {@code after} how far (m) it reaches.
     */
    private record Zone(String key, boolean station, boolean self, double at, double before, double after) {
    }

    private int zonesOf = -1;

    /** Finds the shared pieces of all lines anew when a line was laid, changed or taken away. */
    private void findZones() {
        if (zonesOf == linesVersion) return;
        zonesOf = linesVersion;
        Map<LineOps, List<Zone>> found = new HashMap<>();
        List<Crossings.Track> tracks = new ArrayList<>();
        for (LineOps line : lines) {
            List<Zone> zones = new ArrayList<>();
            found.put(line, zones);
            for (Station stop : line.route.stops()) {
                List<LineOps> others = new ArrayList<>();
                for (LineOps other : lines) if (other != line && other.route.stopIndexOf(stop.id()) >= 0) others.add(other);
                if (!others.isEmpty()) zones.add(new Zone(stop.id(), true, false, stop.arcM(), line.apartAfter(stop.arcM(), -1, others), line.apartAfter(stop.arcM(), 1, others)));
            }
            if (line.own == null) continue;
            List<double[]> points = new ArrayList<>();
            double arc = 0;
            Vec3 last = null;
            for (Vec3 p : line.route.points()) {
                if (last != null) arc += p.distanceTo(last);
                points.add(new double[]{p.x, p.y, p.z, arc});
                last = p;
            }
            tracks.add(new Crossings.Track(line.route.id(), points));
        }
        for (Crossings.Meet meet : Crossings.find(tracks)) {
            LineOps a = linesByRouteId.get(meet.a()), b = linesByRouteId.get(meet.b());
            if (a == null || b == null) continue;
            if (a == b) {
                // A line that crosses itself, like a figure of eight: here every train takes its own turn.
                found.get(a).add(new Zone(meet.key(), false, true, (meet.fromA() + meet.toA()) / 2, (meet.toA() - meet.fromA()) / 2, (meet.toA() - meet.fromA()) / 2));
                found.get(a).add(new Zone(meet.key(), false, true, (meet.fromB() + meet.toB()) / 2, (meet.toB() - meet.fromB()) / 2, (meet.toB() - meet.fromB()) / 2));
                continue;
            }
            // Close to a station of both, the crossing belongs to it: a train that waits there must not stand on the other's way.
            String station = null;
            for (Zone z : found.get(a)) {
                int k = z.station() ? b.route.stopIndexOf(z.key()) : -1;
                if (k >= 0 && meet.fromA() < z.at() + z.after() + 45 && meet.toA() > z.at() - z.before() - 45
                        && meet.fromB() < b.route.stop(k).arcM() + 90 && meet.toB() > b.route.stop(k).arcM() - 90) station = z.key();
            }
            for (LineOps line : List.of(a, b)) {
                double from = line == a ? meet.fromA() : meet.fromB(), to = line == a ? meet.toA() : meet.toB();
                List<Zone> zones = found.get(line);
                if (station == null) {
                    zones.add(new Zone(meet.key(), false, false, (from + to) / 2, (to - from) / 2, (to - from) / 2));
                    continue;
                }
                for (int i = 0; i < zones.size(); i++) {
                    Zone z = zones.get(i);
                    if (z.key().equals(station)) zones.set(i, new Zone(z.key(), true, false, z.at(), Math.max(z.before(), z.at() - from), Math.max(z.after(), to - z.at())));
                }
            }
        }
        found.forEach((line, zones) -> line.zones = List.copyOf(zones));
    }

    /** Whose turn it is at a station of several lines: the line that is let in, and those that stand before it. */
    /**
     * Whether a train that enters a crossing of its own line can also leave it: if it had to stop on it for the train
     * ahead, and that one waited for the same crossing, both would stand there for ever. After a minute it goes anyway.
     */
    private boolean canLeave(LineOps line, Auto a, Zone zone, double front, double before, double length, List<Span> spans, UUID train, int now) {
        if (!zone.self()) return true;
        double needs = Math.max(0, before) + zone.before() + zone.after() + length + BLOCK_LENGTH_M;
        boolean room = true;
        for (Span s : spans) {
            if (s.key().equals(train)) continue;
            double near = a.dir > 0 ? s.lo() : s.hi();
            double gap = line.route.ring() ? line.route.ahead(line.route.place(front), line.route.place(near), a.dir) : (near - front) * a.dir;
            if (gap >= 0 && gap < needs) room = false;
        }
        if (room) {
            leaves.remove(train);
            return true;
        }
        int since = leaves.computeIfAbsent(train, k -> now);
        if (now >= since && now - since < 1200) return false;
        if (now - since > 1400 || now < since) leaves.remove(train);
        return true;
    }

    /** Since when a train has waited for the one ahead to make room, in ticks. */
    private final Map<UUID, Integer> leaves = new HashMap<>();

    private static final class Turn {
        String line;
        int until;
        /** Line to {since, last seen}, in ticks. */
        final Map<String, int[]> waiting = new HashMap<>();
    }

    private final Map<String, Turn> turns = new HashMap<>();

    /**
     * Whether a train may run into a shared station or over a crossing. Two that came from different lines and saw each other
     * there used to wait for one another for ever; now the second one stops where the tracks are still apart.
     */
    private boolean mayEnter(LineOps line, UUID train, Zone zone, boolean standsBefore, int now) {
        String me = zone.self() ? train.toString() : line.route.id();
        Turn turn = turns.computeIfAbsent(zone.key(), k -> new Turn());
        boolean mine = false, others = false;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.world != Level.OVERWORLD) continue;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            LineOps its = assignedLine(v);
            if (its == null) continue;
            boolean inside = false;
            for (Zone z : its.zones) {
                if (!z.key().equals(zone.key())) continue;
                double from = its.route.apart(z.at(), arcOf(its, v));
                inside |= Math.abs(from) - def.length() / 2 <= (from < 0 ? z.before() : z.after()) - 0.3;
            }
            if (!inside) continue;
            if (zone.self() ? train.equals(v.consistId != null ? v.consistId : v.uuid) : its == line) mine = true;
            else others = true;
        }
        turn.waiting.values().removeIf(w -> now - w[1] > 5 || now < w[1]);
        // In a station the next train of the same line may have to come in before the first one can go.
        mine &= zone.station();
        boolean let = !others && (mine || turn.line == null || turn.line.equals(me) || now > turn.until || now < turn.until - 5);
        if (let && !mine && !(me.equals(turn.line) && now <= turn.until)) {
            int[] own = turn.waiting.get(me);
            for (var w : turn.waiting.entrySet()) {
                if (!w.getKey().equals(me) && (own == null || w.getValue()[0] < own[0])) let = false;
            }
        }
        if (let) {
            turn.line = me;
            turn.until = now + 3;
            turn.waiting.remove(me);
        } else if (standsBefore) {
            turn.waiting.computeIfAbsent(me, k -> new int[]{now, now})[1] = now;
        }
        return let;
    }

    /** Block occupancy of one line, excluding one consist's own cars. */
    private List<Boolean> occupancyExcluding(LineOps line, UUID excludeKey) {
        List<Double> arcs = new ArrayList<>();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.world != Level.OVERWORLD) continue;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            if (assignedLine(v) != line) continue;
            UUID key = v.consistId != null ? v.consistId : v.uuid;
            if (key.equals(excludeKey)) continue;
            arcs.add(arcOf(line, v));
        }
        double[] arr = arcs.stream().mapToDouble(Double::doubleValue).toArray();
        return SignalLogic.occupancy(line.blocks, arr);
    }

    private int blockIndex(LineOps line, double arc) {
        for (int i = 0; i < line.blocks.size(); i++) {
            if (line.blocks.get(i).contains(arc)) return i;
        }
        return arc < 0 ? 0 : line.blocks.size() - 1;
    }

    /** First span (not my own) intersecting block {@code blockIdx}, or null. */
    private Span spanInBlock(List<Span> spans, UUID myKey, LineOps line, int blockIdx) {
        SignalLogic.Block b = line.blocks.get(blockIdx);
        for (Span s : spans) {
            if (s.key().equals(myKey)) continue;
            if (s.hi() > b.startM() && s.lo() < b.endM()) return s;
        }
        return null;
    }

    /**
     * The binding movement limit for one autopilot train this tick: the
     * nearest of (a) the boundary of a RED block ahead (aspects computed
     * with the train's own consist excluded), (b) MIN_GAP behind the
     * nearest train ahead, (c) OBSTACLE_GAP behind a non-rail vehicle
     * or a player intruding into the train's envelope ahead, and
     * (d) OBSTACLE_GAP behind a solid block intruding into the track
     * centre band ahead ((c)/(d): improvement 2026-12-15 item 2, the
     * previously unimplemented obstacle stop; the math lives in
     * {@link ObstacleStopLogic}). YELLOW on the next block only caps
     * the speed. All limits share the session-16 enforcement: braking
     * curve plus hard position clamp in stepAutopilots.
     */
    private Constraint constraintFor(LineOps line, Auto a, List<VehicleState> cars, double tail,
                                     List<Span> spans, UUID myKey,
                                     MinecraftServer server) {
        Constraint c = new Constraint();
        // A train that is pushed leads with its last car.
        boolean pushed = a.facing != a.dir;
        VehicleState head = pushed ? cars.getLast() : cars.getFirst();
        boolean ring = line.route.ring();
        double at = a.arc + (pushed ? a.dir * tail : 0);
        if (ring) at = line.route.place(at);
        VehicleDefinition def = VehicleManager.INSTANCE.definition(head.definitionId);
        double headHalf = (def != null ? def.length() : 20.0) / 2.0;
        double front = at + a.dir * headHalf;
        // (a) Signal for the block ahead.
        List<Boolean> occ = occupancyExcluding(line, myKey);
        int idx = blockIndex(line, at);
        // As far as the train needs to stop: a fast one looks several blocks ahead.
        double look = a.speed * a.speed / (2 * ObstacleStopLogic.BRAKE_A) + BLOCK_LENGTH_M;
        for (int k = 1; k < line.blocks.size(); k++) {
            int next = idx + k * a.dir;
            if (ring) next = Math.floorMod(next, line.blocks.size());
            else if (next < 0 || next >= line.blocks.size()) break;
            SignalLogic.Block block = line.blocks.get(next);
            double boundary = a.dir > 0 ? block.startM() : block.endM();
            double d = Math.max(0, line.route.ahead(at, boundary, a.dir) - headHalf);
            if (k > 1 && d > look) break;
            if (occ.get(next)) {
                if (d < c.limitDist) {
                    c.limitDist = d;
                    c.blocker = spanInBlock(spans, myKey, line, next);
                }
                c.yellow = k == 2;
                break;
            }
        }
        // (b) Nearest train ahead (gap keeping). A train entirely behind
        // never limits; a train straddling the front limits to a stop.
        for (Span s : spans) {
            if (s.key().equals(myKey)) continue;
            double d;
            if (ring) {
                double near = a.dir > 0 ? s.lo() : s.hi(), length = s.hi() - s.lo();
                // Over it already, or that far away.
                d = line.route.ahead(near, front, a.dir) < length ? 0 : Math.max(0, line.route.ahead(front, near, a.dir) - MIN_GAP_M);
            } else if (a.dir > 0) {
                if (s.hi() <= front) continue;
                d = Math.max(0, (s.lo() - MIN_GAP_M - headHalf) - at);
            } else {
                if (s.lo() >= front) continue;
                d = Math.max(0, at - (s.hi() + MIN_GAP_M + headHalf));
            }
            if (d < c.limitDist) {
                c.limitDist = d;
                c.blocker = s;
                c.obstacleKind = null;
            }
        }
        // A station of several lines, and a crossing, takes the trains of one line at a time.
        findZones();
        for (Zone zone : line.zones) {
            double edge = zone.at() - a.dir * (a.dir > 0 ? zone.before() : zone.after());
            double d = ring ? line.route.ahead(line.route.place(front), line.route.place(edge), a.dir) : (edge - front) * a.dir;
            if (ring && d > line.route.length() / 2) d -= line.route.length();
            if (d > -0.5 && d < a.speed * a.speed / (2 * ObstacleStopLogic.BRAKE_A) + 15 && d < c.limitDist
                    && !(canLeave(line, a, zone, front, d, tail + lengthOf(cars.getFirst()) / 2 + lengthOf(cars.getLast()) / 2, spans, myKey, server.getTickCount())
                    && mayEnter(line, myKey, zone, d < 1, server.getTickCount()))) {
                c.limitDist = Math.max(0, d);
                c.blocker = null;
                c.obstacleKind = zone.station() ? "ほかの路線の電車がいる駅" : zone.self() ? "ほかの電車が通る交差" : "ほかの路線の電車が通る交差";
            }
        }
        // (c) Non-train obstacles: non-rail vehicles and players whose
        // body overlaps this train's lateral/vertical envelope ahead.
        // Rail vehicles are already covered by (a)/(b) with their
        // consist spans; re-adding them here would resurrect the
        // foreign-line projection deadlocks session 16/21 removed.
        if (def != null) {
            double trainHalfWidth = def.width() / 2.0;
            for (VehicleState v : VehicleManager.INSTANCE.all()) {
                if (v.world != Level.OVERWORLD) continue;
                VehicleDefinition vd = VehicleManager.INSTANCE.definition(v.definitionId);
                if (vd == null || "rail".equals(vd.category())) continue;
                UUID key = v.consistId != null ? v.consistId : v.uuid;
                if (key.equals(myKey)) continue;
                Vec3 local = line.toLocal(v.position);
                if (!line.route.near(local, 20.0)) continue;
                double lateral = line.route.lateralDistance(local);
                if (lateral > 20.0) continue;
                double arc = at + line.route.apart(at, line.route.arcOf(local));
                Vec3 routeDir = line.route.directionAt(arc);
                double rad = Math.toRadians(v.yaw);
                double cos = Math.abs((-Math.sin(rad)) * routeDir.x
                        + Math.cos(rad) * routeDir.z);
                double sin = Math.sqrt(Math.max(0.0, 1.0 - cos * cos));
                double halfAlong = cos * vd.length() / 2.0 + sin * vd.width() / 2.0;
                double halfLateral = sin * vd.length() / 2.0 + cos * vd.width() / 2.0;
                double d = ObstacleStopLogic.obstacleLimitDist(
                        at, a.dir, headHalf, trainHalfWidth,
                        head.position.y, def.height(),
                        arc, lateral, halfAlong, halfLateral,
                        v.position.y, vd.height(),
                        ObstacleStopLogic.OBSTACLE_GAP_M);
                if (d < c.limitDist) {
                    c.limitDist = d;
                    c.blocker = null;
                    c.obstacleKind = "線路上の" + dev.ut.vehicle.Names.of(v);
                }
            }
            for (ServerPlayer player
                    : server.getPlayerList().getPlayers()) {
                if (player.level().dimension() != Level.OVERWORLD) continue;
                Vec3 pos = player.position();
                Vec3 local = line.toLocal(pos);
                if (!line.route.near(local, trainHalfWidth)) continue;
                double lateral = line.route.lateralDistance(local);
                if (lateral > trainHalfWidth) continue;
                double d = ObstacleStopLogic.obstacleLimitDist(
                        at, a.dir, headHalf, trainHalfWidth,
                        head.position.y, def.height(),
                        at + line.route.apart(at, line.route.arcOf(local)), lateral,
                        0.3, 0.0, pos.y, 1.8,
                        ObstacleStopLogic.OBSTACLE_GAP_M);
                if (d < c.limitDist) {
                    c.limitDist = d;
                    c.blocker = null;
                    c.obstacleKind = "線路上の人";
                }
            }
            // (d) Solid blocks in the track centre band ahead.
            double blockD = blockObstacleLimit(line, at, a.dir, head, def, c.limitDist, server);
            if (blockD < c.limitDist) {
                c.limitDist = blockD;
                c.blocker = null;
                c.obstacleKind = "線路をふさぐブロック";
            }
        }
        return c;
    }

    /**
     * Movement limit from the nearest solid block intruding into the
     * track centre band ahead of the train's front face, or INF.
     * Samples every BLOCK_SCAN_STEP_M of arc at lateral offsets
     * -0.75/0/+0.75 m and heights +0.7/+1.7/+2.7 m above the train
     * base (capped below the roof), testing the exact point against
     * each block's collision shape — the same point-in-shape rule
     * VehicleManager uses for road collision. The narrow band is
     * deliberate (see ObstacleStopLogic.BLOCK_SCAN_HALF_WIDTH_M):
     * the mod's own station platforms can never false-trigger it.
     * Unloaded chunks are skipped, never force-loaded: an autopilot
     * train running far from any player keeps its data-only
     * operation, at the price of not seeing block obstacles there
     * (documented limitation). Sampling stops once a hit could no
     * longer beat {@code currentLimit}.
     */
    private double blockObstacleLimit(LineOps line, double at, int dir, VehicleState head,
                                      VehicleDefinition def, double currentLimit,
                                      MinecraftServer server) {
        ServerLevel world = server.overworld();
        if (world == null) return Double.POSITIVE_INFINITY;
        double headHalf = def.length() / 2.0;
        double front = at + dir * headHalf;
        double[] lats = {-ObstacleStopLogic.BLOCK_SCAN_HALF_WIDTH_M, 0.0,
                ObstacleStopLogic.BLOCK_SCAN_HALF_WIDTH_M};
        double[] heights = {0.7, 1.7, 2.7};
        int lastChunkX = Integer.MAX_VALUE, lastChunkZ = Integer.MAX_VALUE;
        boolean lastChunkLoaded = false;
        for (double d = 0.25; d <= ObstacleStopLogic.BLOCK_SCAN_AHEAD_M;
             d += ObstacleStopLogic.BLOCK_SCAN_STEP_M) {
            if (d - ObstacleStopLogic.OBSTACLE_GAP_M >= currentLimit) break;
            double arc = front + dir * d;
            if (!line.route.ring() && (arc < 0.0 || arc > line.route.length())) break;
            Vec3 centre = line.route.positionAt(arc);
            Vec3 dirVec = line.route.directionAt(arc);
            Vec3 side = new Vec3(dirVec.z, 0, -dirVec.x);
            for (double lat : lats) {
                Vec3 local = centre.add(side.scale(lat));
                Vec3 w = line.toWorld(local);
                int bx = (int) Math.floor(w.x), bz = (int) Math.floor(w.z);
                if ((bx >> 4) != lastChunkX || (bz >> 4) != lastChunkZ) {
                    lastChunkX = bx >> 4;
                    lastChunkZ = bz >> 4;
                    lastChunkLoaded = world.getChunk(lastChunkX, lastChunkZ,
                            net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) != null;
                }
                if (!lastChunkLoaded) continue;
                for (double dy : heights) {
                    if (dy >= def.height()) continue;
                    if (pointInSolid(world, w.x, w.y + dy, w.z)) {
                        return ObstacleStopLogic.blockLimitDist(
                                at, dir, headHalf, arc);
                    }
                }
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** True when the world point lies inside a block's collision shape. */
    private static boolean pointInSolid(ServerLevel world,
                                        double x, double y, double z) {
        BlockPos pos = new BlockPos((int) Math.floor(x),
                (int) Math.floor(y), (int) Math.floor(z));
        var shape = world.getBlockState(pos).getCollisionShape(world, pos);
        if (shape.isEmpty()) return false;
        double lx = x - pos.getX(), ly = y - pos.getY(), lz = z - pos.getZ();
        for (var box : shape.toAabbs()) {
            if (lx >= box.minX && lx <= box.maxX && ly >= box.minY && ly <= box.maxY
                    && lz >= box.minZ && lz <= box.maxZ) {
                return true;
            }
        }
        return false;
    }

    /**
     * Departure guard: a dwelling train holds its departure while an
     * opposing train is inside the section to the next station, or while
     * another train dwells at the target station when that station is a
     * terminus (the train there can only leave by reversing into this
     * section, so entering it would deadlock the pair). A train dwelling
     * at the target station itself does not block: gap keeping handles
     * the arrival, and counting it as "in the section" deadlocked two
     * trains dwelling at opposite ends of one section (session 16).
     * Foreign-line trains are judged differently: their line shares
     * only the station points with this one, so they block solely by
     * dwelling at the target terminus — never by their projected
     * presence in the section (that projection deadlocked the shared
     * Central/Airport stations across lines in session-21 testing).
     * Returns the blocking train, or null when departure is clear.
     */
    private Span departureBlocker(LineOps line, Auto a, UUID myKey,
                                  List<Span> spans, int depDir, int depTarget) {
        RouteNetwork route = line.route;
        double fromArc = route.stop(a.targetStop).arcM();
        double toArc = route.stop(depTarget).arcM();
        double lo = Math.min(fromArc, toArc), hi = Math.max(fromArc, toArc);
        boolean terminus = depTarget == 0 || depTarget == route.stops().size() - 1;
        for (Span s : spans) {
            if (s.key().equals(myKey)) continue;
            if (s.foreign()) {
                // A foreign-line train shares only the station points
                // with this line: the two polylines meet at the shared
                // endpoints and are physically separate everywhere
                // else, so its span projected onto this line's arcs is
                // NOT a train in this section. It can only block by
                // dwelling at the target terminus — the one place both
                // lines genuinely occupy the same point. Counting its
                // mere presence in the section deadlocked the shared
                // stations (session-21 finding): a loop train queued
                // outside Central behind an express train dwelling
                // there, while the express train's departure guard
                // waited for the loop train to clear "its" section —
                // each side holding the other forever.
                if (terminus && s.dwellStop() == depTarget) return s;
                continue;
            }
            if (terminus && s.dwellStop() == depTarget) return s;
            if (s.dwellStop() == a.targetStop) continue; // queued at my station
            if (s.dwellStop() == depTarget) continue; // dwelling at my target
            if (s.hi() > lo + 0.5 && s.lo() < hi - 0.5 && s.dir() != depDir) {
                return s;
            }
        }
        return null;
    }

    /**
     * Retreat from a station whose departure stays blocked: run back to
     * the adjacent station in the opposite direction and yield there
     * (the arrival branch turns a retreating train into a yielding one).
     */
    private void stationRetreat(LineOps line, Auto a, VehicleState v,
                                int depDir, Span blocker) {
        RouteNetwork route = line.route;
        int retreatTarget = a.targetStop - depDir;
        if (retreatTarget < 0 || retreatTarget >= route.stops().size()) {
            // At a terminus there is nowhere to retreat to; the train
            // blocking us is the one that has to move (its own conflict
            // rules make it retreat from our station).
            a.conflictTicks = CONFLICT_RETREAT_TICKS / 2;
            a.dwellTicks = 10;
            return;
        }
        a.origDir = depDir;
        a.yieldFrom = blocker != null ? blocker.headUuid() : null;
        a.dir = -depDir;
        a.targetStop = retreatTarget;
        a.retreating = true;
        a.dwelling = false;
        a.conflictTicks = 0;
        v.doorsOpen = false;
    }

    /**
     * Start a retreat: after CONFLICT_RETREAT_TICKS stopped by an
     * opposing autopilot train, reverse to the nearest station behind
     * and yield there. Queuing behind a same-direction leader is normal
     * operation and never triggers a retreat.
     */
    private void tryStartRetreat(LineOps line, Auto a, VehicleState v, Constraint c) {
        Span b = c.blocker;
        if (b == null || b.auto() == null) {
            // Blocked by a player-driven or foreign train: just wait.
            a.conflictTicks = CONFLICT_RETREAT_TICKS / 2;
            return;
        }
        if (b.dir() == a.dir) {
            boolean ahead = a.dir > 0 ? b.lo() >= a.arc - 1.0 : b.hi() <= a.arc + 1.0;
            // Exception to the exception: a leader dwelling at my target
            // station when it is a terminus can only leave by reversing
            // into me, so queueing behind it is not normal operation —
            // retreat and let it turn back.
            boolean terminusBlocker = b.auto().dwelling
                    && b.auto().targetStop == a.targetStop
                    && (a.targetStop == 0
                            || a.targetStop == line.route.stops().size() - 1);
            if (ahead && !terminusBlocker) {
                a.conflictTicks = CONFLICT_RETREAT_TICKS / 2;
                return;
            }
        }
        RouteNetwork route = line.route;
        int retreat = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < route.stops().size(); i++) {
            double d = (a.arc - route.stop(i).arcM()) * a.dir;
            if (d > 2.0 && d < bestDist) {
                bestDist = d;
                retreat = i;
            }
        }
        if (retreat < 0) {
            // Already at the end of the line; nowhere to retreat to.
            a.conflictTicks = CONFLICT_RETREAT_TICKS / 2;
            return;
        }
        a.origDir = a.dir;
        a.yieldFrom = b.headUuid();
        a.dir = -a.dir;
        a.targetStop = retreat;
        a.retreating = true;
        a.conflictTicks = 0;
        v.doorsOpen = false;
    }

    /**
     * Whether a yielding train may leave its refuge station.
     * Returns 0 = keep waiting, 1 = resume in the original direction,
     * 2 = vacate by continuing in the retreat direction (the conflicting
     * train is queued outside this station waiting to get in).
     */
    private int yieldRelease(LineOps line, UUID myUuid, Auto a, List<Span> spans) {
        RouteNetwork route = line.route;
        double rArc = route.stop(a.targetStop).arcM();
        Span causer = null;
        for (Span s : spans) {
            if (s.headUuid().equals(a.yieldFrom)) { causer = s; break; }
        }
        if (causer == null || causer.auto() == null) return 1; // causer gone
        Auto b = causer.auto();
        if (b.yielding) {
            // Both trains are yielding: the lower uuid departs first.
            return myUuid.compareTo(a.yieldFrom) < 0 ? 1 : 0;
        }
        // The causer now travels in my original direction (it turned at
        // a terminus, or was never opposing): I can resume and it will
        // follow or has already gone ahead.
        if (b.dir == a.origDir) return 1;
        // The causer passed my station in its own travel direction.
        if (causer.dir() > 0 && causer.lo() > rArc + 0.5) return 1;
        if (causer.dir() < 0 && causer.hi() < rArc - 0.5) return 1;
        // The causer is stopped on the far side of my station, queued
        // behind me and waiting to enter: vacate in the retreat
        // direction so it can pull in.
        VehicleState bv = VehicleManager.INSTANCE.get(a.yieldFrom);
        if (bv != null && bv.speed < 0.05) {
            boolean onOrigSide = a.origDir > 0
                    ? causer.lo() > rArc - 0.5 : causer.hi() < rArc + 0.5;
            if (onOrigSide) return 2;
        }
        return 0;
    }

    /** Leave the yield dwell and resume running (see yieldRelease). */
    private void resumeFromYield(LineOps line, Auto a, VehicleState v, int rel) {
        RouteNetwork route = line.route;
        a.yielding = false;
        a.yieldFrom = null;
        a.conflictTicks = 0;
        v.doorsOpen = false;
        int dir = rel == 2 ? a.dir : a.origDir;
        int next = a.targetStop + dir;
        if (next < 0 || next >= route.stops().size()) {
            dir = -dir;
            next = a.targetStop + dir;
        }
        a.dir = dir;
        a.targetStop = next;
        a.dwelling = false;
    }

    // ------------------------------------------------------------------
    // Signals and boards (live state)
    // ------------------------------------------------------------------

    /** Arc positions of all rail vehicles assigned to one line. */
    private List<Double> railArcs(LineOps line) {
        List<Double> arcs = new ArrayList<>();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.world != Level.OVERWORLD) continue;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            if (assignedLine(v) != line) continue;
            arcs.add(arcOf(line, v));
        }
        return arcs;
    }

    private List<SignalLogic.Aspect> computeAspects(LineOps line) {
        List<Double> arcs = railArcs(line);
        double[] arr = arcs.stream().mapToDouble(Double::doubleValue).toArray();
        List<Boolean> occupied = SignalLogic.occupancy(line.blocks, arr);
        List<SignalLogic.Aspect> aspects = new ArrayList<>(line.blocks.size());
        for (int i = 0; i < line.blocks.size(); i++) {
            aspects.add(SignalLogic.aspectFor(i, occupied, line.route.ring()));
        }
        return aspects;
    }

    /** Service-clock seconds: one game day (24000 ticks) maps to 86400 s. */
    private double serviceNowS(MinecraftServer server) {
        return server.overworld().getOverworldClockTime() * 3.6;
    }

    /** Live status line for one stop on one line, from actual vehicle state. */
    private String liveStatus(LineOps line, int stopIndex) {
        RouteNetwork route = line.route;
        Station stop = route.stop(stopIndex);
        boolean anyOnRoute = false;
        double nearestApproach = Double.MAX_VALUE;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.world != Level.OVERWORLD) continue;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            if (assignedLine(v) != line) continue;
            anyOnRoute = true;
            double arc = arcOf(line, v);
            double way = route.apart(arc, stop.arcM()), dist = Math.abs(way);
            if (v.doorsOpen && v.speed < 0.05 && dist < 3.0) {
                return "停車中";
            }
            if (v.speed > 0.5) {
                // Direction of travel along the route: +1 if moving to
                // larger arc. Compare the vehicle's heading with the
                // route direction at its position.
                Vec3 dir = route.directionAt(arc);
                double rad = Math.toRadians(v.yaw);
                double dot = (-Math.sin(rad)) * dir.x + Math.cos(rad) * dir.z;
                Auto own = line.autopilots.get(VehicleManager.INSTANCE.consistHead(v).uuid);
                double moveSign = own != null ? own.dir : dot >= 0 ? 1 : -1;
                if (way * moveSign > 0 && dist < nearestApproach) {
                    nearestApproach = dist;
                }
            }
        }
        // Session 18: approach announcement. When the next autopilot
        // arrival at this stop is imminent (predicted ETA at or below
        // APPROACH_ETA_S), the status line switches to the
        // announcement; the wider distance-based approach phase below
        // stays for trains further out and for player-driven trains,
        // which have no predicted arrival.
        double arrivalEta = predictArrivalS(line, stopIndex);
        if (arrivalEta >= 0 && arrivalEta <= APPROACH_ETA_S) {
            return "まもなく到着します";
        }
        if (nearestApproach < 150.0) {
            return "列車接近中 約" + Math.round(nearestApproach) + "m";
        }
        return anyOnRoute ? "運行中" : "列車なし";
    }

    /**
     * Board rows for one stop on one line: next departure each way +
     * live status. When an autopilot train actually serves a departure,
     * its row is the live prediction from the train's real position/speed
     * (marked "(live)"); directions with no live train keep the timetable
     * row, so a board with no train running is unchanged.
     */
    private List<String> boardLines(LineOps line, int stopIndex, double nowS) {
        RouteNetwork route = line.route;
        Station stop = route.stop(stopIndex);
        List<String> rows = new ArrayList<>();
        int last = route.stops().size() - 1;
        if (route.ring()) {
            // One way only: the next stop says which.
            String next = route.stop((stopIndex + 1) % (last + 1)).name();
            double[] live = bestDeparture(line, stopIndex, +1);
            if (live != null) {
                rows.add(next + "方面  " + liveMinutesText(live[0]) + delayText(live[1]));
            } else {
                for (DepartureBoard.Row r : DepartureBoard.board(0, route.headwayS(), stop.travelOffsetS(), next, nowS, 1)) {
                    rows.add(r.destination() + "方面  " + minutesText(r.minutesUntil()));
                }
            }
            rows.add(liveStatus(line, stopIndex));
            return rows;
        }
        if (stopIndex < last) {
            double[] live = bestDeparture(line, stopIndex, +1);
            if (live != null) {
                rows.add(route.stop(last).name() + "方面  "
                        + liveMinutesText(live[0]) + delayText(live[1]));
            } else {
                for (DepartureBoard.Row r : DepartureBoard.board(
                        0, route.headwayS(), stop.travelOffsetS(),
                        route.stop(last).name(), nowS, 1)) {
                    rows.add(r.destination() + "方面  " + minutesText(r.minutesUntil()));
                }
            }
        }
        if (stopIndex > 0) {
            double[] live = bestDeparture(line, stopIndex, -1);
            if (live != null) {
                rows.add(route.stop(0).name() + "方面  "
                        + liveMinutesText(live[0]) + delayText(live[1]));
            } else {
                double reverseOffset = route.scheduledEndToEndS() - stop.travelOffsetS();
                for (DepartureBoard.Row r : DepartureBoard.board(
                        0, route.headwayS(), reverseOffset,
                        route.stop(0).name(), nowS, 1)) {
                    rows.add(r.destination() + "方面  " + minutesText(r.minutesUntil()));
                }
            }
        }
        rows.add(liveStatus(line, stopIndex));
        return rows;
    }

    /**
     * One line's section of a station board: the line name as a header,
     * then that line's departure rows and live status at the station.
     */
    private List<String> boardSection(LineOps line, int stopIndex, double nowS) {
        List<String> out = new ArrayList<>();
        out.add(line.route.name());
        out.addAll(boardLines(line, stopIndex, nowS));
        return out;
    }

    /**
     * Transfer guidance for a station served by more than one line:
     * compares the next departure toward the other shared station on
     * each line (live prediction when an autopilot serves it, timetable
     * otherwise) and names the sooner line. Returns null when the lines
     * share no other station.
     */
    private String transferLine(String stationId, List<LineOps> serving, double nowS) {
        String destId = null;
        outer:
        for (Station s : serving.get(0).route.stops()) {
            if (s.id().equals(stationId)) continue;
            for (LineOps line : serving) {
                if (line.route.stopIndexOf(s.id()) < 0) continue outer;
            }
            destId = s.id();
            break;
        }
        if (destId == null) return null;
        LineOps bestLine = null;
        long bestMinutes = Long.MAX_VALUE;
        String destName = null;
        for (LineOps line : serving) {
            int fromIdx = line.route.stopIndexOf(stationId);
            int destIdx = line.route.stopIndexOf(destId);
            if (fromIdx < 0 || destIdx < 0) continue;
            destName = line.route.stop(destIdx).name();
            int dir = destIdx > fromIdx ? +1 : -1;
            long minutes;
            double liveS = predictDepartureS(line, fromIdx, dir);
            if (liveS >= 0) {
                minutes = (long) Math.floor(liveS * SERVICE_S_PER_REAL_S / 60.0);
            } else {
                Station from = line.route.stop(fromIdx);
                double offset = dir > 0 ? from.travelOffsetS()
                        : line.route.scheduledEndToEndS() - from.travelOffsetS();
                List<DepartureBoard.Row> rows = DepartureBoard.board(
                        0, line.route.headwayS(), offset, destName, nowS, 1);
                minutes = rows.isEmpty() ? Long.MAX_VALUE : rows.get(0).minutesUntil();
            }
            if (minutes < bestMinutes) {
                bestMinutes = minutes;
                bestLine = line;
            }
        }
        if (bestLine == null || destName == null) return null;
        return "乗り換え: " + destName + "へは" + bestLine.route.shortName() + "が先（" + minutesText(bestMinutes) + "）";
    }

    private static String minutesText(long minutes) {
        return minutes <= 0 ? "まもなく" : "あと" + minutes + "分";
    }

    /** World position of a trackside item at arc s, offset to one side. */
    private Vec3 sidePosition(LineOps line, double arc, double sideSign) {
        RouteNetwork route = line.route;
        Vec3 centre = route.positionAt(arc);
        Vec3 dir = route.directionAt(arc);
        // Perpendicular (pointing to the +x/-z side for +arc travel).
        Vec3 side = new Vec3(dir.z, 0, -dir.x);
        Vec3 local = centre.add(side.scale(SIDE_OFFSET_M * sideSign));
        return line.toWorld(local);
    }

    private List<LineOps> inUse() {
        List<LineOps> out = new ArrayList<>(lines.size());
        for (LineOps line : lines) if (line.inUse()) out.add(line);
        return out;
    }

    private void broadcast(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        List<LineOps> lines = inUse();
        ensureInfraGeometry();
        double nowS = serviceNowS(server);
        // Signals: cached positions, current aspects.
        List<InfraSyncPayload.SignalEntry> signals = new ArrayList<>(geoSignals.size());
        int gi = 0;
        for (LineOps line : lines) {
            for (int i = 0; i < line.blocks.size(); i++) {
                InfraSyncPayload.SignalEntry g = geoSignals.get(gi++);
                int aspect = i < line.lastAspects.size()
                        ? line.lastAspects.get(i).ordinal() : 0;
                signals.add(new InfraSyncPayload.SignalEntry(
                        g.x(), g.y(), g.z(), g.yaw(), aspect, g.blockIndex()));
            }
        }
        // Boards: cached positions, fresh text. Stations served by
        // several lines (Central, Airport) get a combined board: one
        // section per line plus a transfer-guidance row.
        List<InfraSyncPayload.BoardEntry> boards = new ArrayList<>();
        for (BoardGeometry bg : geoBoards) {
            List<String> text = new ArrayList<>();
            for (LineOps line : bg.serving()) {
                text.addAll(boardSection(line, line.route.stopIndexOf(bg.stationId()), nowS));
            }
            if (bg.serving().size() >= 2) {
                String transfer = transferLine(bg.stationId(), bg.serving(), nowS);
                if (transfer != null) text.add(transfer);
            }
            boards.add(new InfraSyncPayload.BoardEntry(bg.x(), bg.y(), bg.z(), bg.yaw(),
                    bg.stationName(), text));
        }
        // Platform doors: cached positions, current open flags (one
        // flag per station stop, shared by its door units).
        boolean[][] doorOpen = new boolean[lines.size()][];
        for (int li = 0; li < lines.size(); li++) {
            LineOps line = lines.get(li);
            doorOpen[li] = new boolean[line.route.stops().size()];
            for (int i = 0; i < doorOpen[li].length; i++) {
                if (isStationBuilt(line.route, line.route.stop(i))) {
                    doorOpen[li][i] = false;
                    // At a shared station the doors open for the trains of all its lines.
                    for (LineOps other : lines) {
                        int k = other.route.stopIndexOf(line.route.stop(i).id());
                        if (k >= 0) doorOpen[li][i] |= platformDoorOpen(other, k);
                    }
                }
            }
        }
        List<InfraSyncPayload.PlatformDoorEntry> doors = new ArrayList<>(geoDoors.size());
        for (DoorGeometry dg : geoDoors) {
            doors.add(new InfraSyncPayload.PlatformDoorEntry(
                    dg.x(), dg.y(), dg.z(), dg.yaw(), doorOpen[dg.lineIndex()][dg.stopIndex()]));
        }
        InfraSyncPayload payload = new InfraSyncPayload(signals, boards, doors,
                Roadside.INSTANCE.crossingEntries(), Roadside.INSTANCE.lightEntries());
        // Session 3 (Team U): deliver only what changed, per session —
        // an unchanged payload is not re-sent to a player whose current
        // session already received it.
        boolean unchanged = payload.equals(lastInfraPayload);
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer player : players) {
            online.add(player.getUUID());
            if (unchanged && infraDelivered.get(player.getUUID()) == player.connection) {
                continue;
            }
            ServerPlayNetworking.send(player, payload);
            infraDelivered.put(player.getUUID(), player.connection);
        }
        infraDelivered.keySet().retainAll(online);
        lastInfraPayload = payload;
    }

    /**
     * Rebuild the cached static geometry when the anchor or the
     * built-station set changed since the last broadcast. The position
     * math is exactly what broadcast() used to redo every 10 ticks.
     */
    /** The place for a signal: where it belongs, or as near to that as no other line's trains come by. */
    private Vec3 signalPost(LineOps line, double arc) {
        for (int i = 0; i < 16; i++) for (int side = 1; side >= -1; side -= 2) for (int dir = -1; dir <= 1; dir += 2) {
            double at = arc + dir * i * 2;
            if (line.route.ring()) at = line.route.place(at);
            else if (at < 0 || at > line.route.length()) continue;
            Vec3 pos = sidePosition(line, at, side);
            boolean free = true;
            for (LineOps other : lines) free &= other == line || other.own == null || other.off(pos, 2.4) > 2.4;
            if (free) return pos;
        }
        return sidePosition(line, arc, 1);
    }
    private void ensureInfraGeometry() {
        if (geoAnchor != null && geoAnchor.equals(anchor) && geoLines.equals(inUse())
                && geoBuiltStations != null && geoBuiltStations.equals(builtStations)) {
            return;
        }
        List<LineOps> lines = inUse();
        List<InfraSyncPayload.SignalEntry> signals = new ArrayList<>();
        int globalIndex = 0;
        for (LineOps line : lines) {
            for (int i = 0; i < line.blocks.size(); i++) {
                double arc = line.blocks.get(i).startM();
                Vec3 pos = line.own == null ? sidePosition(line, arc, 1) : signalPost(line, arc);
                float yaw = line.route.yawAt(arc) + 180.0f;
                signals.add(new InfraSyncPayload.SignalEntry(
                        pos.x, pos.y, pos.z, yaw, 0, globalIndex++));
            }
        }
        geoSignals = List.copyOf(signals);
        // One board per distinct station, positioned from the first
        // serving line's geometry. Boards sit 7 m along the route from
        // the stop point so they do not overlap the signal at the same
        // arc position.
        Map<String, Station> stationById = new LinkedHashMap<>();
        for (LineOps line : lines) {
            for (Station s : line.route.stops()) stationById.putIfAbsent(s.id(), s);
        }
        List<BoardGeometry> boards = new ArrayList<>();
        for (Map.Entry<String, Station> e : stationById.entrySet()) {
            String stationId = e.getKey();
            List<LineOps> serving = new ArrayList<>();
            for (LineOps line : lines) {
                if (line.route.stopIndexOf(stationId) >= 0) serving.add(line);
            }
            LineOps first = serving.get(0);
            Station stop = first.route.stop(first.route.stopIndexOf(stationId));
            double boardArc = Math.min(first.route.length(), stop.arcM() + 7.0);
            Vec3 pos = sidePosition(first, boardArc, 1);
            Vec3 dir = first.route.directionAt(boardArc);
            Vec3 side = new Vec3(dir.z, 0, -dir.x);
            // The board front faces away from the track (platform side).
            float yaw = (float) Math.toDegrees(Math.atan2(-side.x, side.z));
            boards.add(new BoardGeometry(pos.x, pos.y, pos.z, yaw,
                    stationId, stop.name(), List.copyOf(serving)));
        }
        geoBoards = List.copyOf(boards);
        // Platform-door units at built stations: one per train doorway.
        List<DoorGeometry> doors = new ArrayList<>();
        for (int li = 0; li < lines.size(); li++) {
            LineOps line = lines.get(li);
            for (int i = 0; i < line.route.stops().size(); i++) {
                Station stop = line.route.stop(i);
                if (!isStationBuilt(line.route, stop)) continue;
                // A shared station has one row of doors: that of the line that was there first.
                boolean has = false;
                for (int k = 0; k < li && !has; k++) {
                    int other = line.own == null ? -1 : lines.get(k).route.stopIndexOf(stop.id());
                    has = other >= 0 && isStationBuilt(lines.get(k).route, lines.get(k).route.stop(other));
                }
                if (has) continue;
                for (double off : StationBuilder.DOOR_OFFSETS) {
                    StationBuilder.DoorSpot spot =
                            StationBuilder.doorSpot(line.anchor(), line.route, stop, stop.arcM() + off);
                    doors.add(new DoorGeometry(
                            spot.pos().x, spot.pos().y, spot.pos().z, spot.yaw(), li, i));
                }
            }
        }
        geoDoors = List.copyOf(doors);
        geoAnchor = anchor;
        geoLines = lines;
        geoBuiltStations = new HashSet<>(builtStations);
    }

    /** Multi-line status for /ut infra status (works from console too). */
    public String statusText(MinecraftServer server) {
        StringBuilder sb = new StringBuilder();
        sb.append(inUse().size()).append("路線");
        if (anchorSet) sb.append(String.format("（見本の路線の起点は %.0f, %.0f, %.0f）", anchor.x, anchor.y, anchor.z));
        sb.append("\n");
        if (builtStations.isEmpty()) {
            sb.append("見本の駅はまだ建てていません（/ut infra build <駅>）\n");
        } else {
            List<String> names = new ArrayList<>();
            for (LineOps line : lines) {
                for (Station s : line.route.stops()) {
                    if (isStationBuilt(line.route, s)) {
                        names.add(s.name() + "（" + line.route.shortName() + "）");
                    }
                }
            }
            sb.append("建ててある駅: ").append(String.join("、", names)).append("\n");
        }
        double nowS = serviceNowS(server);
        for (LineOps line : inUse()) {
            RouteNetwork route = line.route;
            sb.append("■ ").append(route.name()).append(String.format("（%.0f m）\n", route.length()));
            List<Double> arcs = railArcs(line);
            double[] arr = arcs.stream().mapToDouble(Double::doubleValue).toArray();
            List<Boolean> occupied = SignalLogic.occupancy(line.blocks, arr);
            for (int i = 0; i < line.blocks.size(); i++) {
                SignalLogic.Block b = line.blocks.get(i);
                sb.append("信号 ").append(i + 1).append(String.format("（%.0f〜%.0f m）", b.startM(), b.endM()))
                        .append(switch (SignalLogic.aspectFor(i, occupied, route.ring())) {
                            case GREEN -> "青";
                            case YELLOW -> "黄";
                            case RED -> "赤";
                        }).append(occupied.get(i) ? "、電車がいます" : "").append("\n");
            }
            for (int i = 0; i < route.stops().size(); i++) {
                sb.append(route.stop(i).name()).append("の発車案内: ")
                        .append(String.join(" | ", boardSection(line, i, nowS))).append("\n");
            }
            if (line.autopilots.isEmpty()) {
                sb.append("自動運転: なし\n");
            } else {
                for (Map.Entry<UUID, Auto> e : line.autopilots.entrySet()) {
                    Auto a = e.getValue();
                    VehicleState train = VehicleManager.INSTANCE.get(e.getKey());
                    sb.append("自動運転: ").append(train == null ? "電車" : dev.ut.vehicle.Names.of(train))
                            .append(String.format("、%.0f m 地点、%.0f km/h、", a.arc, a.speed * 3.6))
                            .append(route.stop(a.targetStop).name())
                            .append(a.yielding ? "で待ち合わせ中" : a.dwelling ? "に停車中" : a.retreating ? "へ後退中" : "へ走行中")
                            .append(delayText(a.delayS))
                            .append(a.obstacleHold != null ? "（" + a.obstacleHold + "のため停止中）" : "")
                            .append("\n");
                }
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Live departure prediction (real-arrival linkage for the boards)
    // ------------------------------------------------------------------

    /**
     * Service-clock seconds per real second: one game day is 24000 ticks
     * (1200 real seconds) mapped to 86400 service seconds, so the service
     * clock runs 72x faster than real time. Board minutes are service
     * minutes; live ETAs are converted onto the same clock so both kinds
     * of rows count down at the same rate.
     */
    private static final double SERVICE_S_PER_REAL_S = 72.0;

    /**
     * Predicted real seconds from now until an autopilot train on this
     * line next departs stop {@code stopIndex} travelling in direction
     * {@code dirSign} (+1 toward higher stop indices, -1 toward lower),
     * or -1 when no autopilot serves that departure. Derived purely from
     * the live autopilot state (arc, speed, target stop, dwell) by
     * forward-simulating a copy of the state machine, so it tracks the
     * actual train instead of the timetable.
     */
    private double predictDepartureS(LineOps line, int stopIndex, int dirSign) {
        double[] b = bestDeparture(line, stopIndex, dirSign);
        return b == null ? -1 : b[0];
    }

    /**
     * Earliest live departure prediction for one stop and direction as
     * {etaRealS, delayRealS of the serving train}, or null when no
     * autopilot train serves that departure. The ETA is the physical
     * prediction from the train's current state (the undisturbed
     * forward simulation); the serving train's measured conflict delay
     * (session 18) is returned separately for the board's delay suffix.
     * The delay is NOT added to the ETA: the lateness is already
     * reflected in the train's current position and state, so adding
     * it would double-count (a train that lost 20 s to a signal wait
     * and is now running freely again is physically as far from the
     * station as the simulation says — it is simply 20 s late, which
     * is what the delay suffix reports).
     */
    private double[] bestDeparture(LineOps line, int stopIndex, int dirSign) {
        double[] best = null;
        for (Map.Entry<UUID, Auto> e : line.autopilots.entrySet()) {
            Forecast forecast = forecast(line, e.getKey(), e.getValue());
            double at = forecast == null ? -1 : forecast.departs[dirSign > 0 ? 1 : 0][stopIndex];
            if (at < 0) continue;
            if (best == null || at < best[0]) best = new double[]{at, e.getValue().delayS};
        }
        return best;
    }

    /**
     * Delay suffix for a live board row (session 18), or "" when the
     * serving train is running (nearly) on time. The delay is shown in
     * service minutes, the board's clock: measured real delay seconds
     * converted by SERVICE_S_PER_REAL_S. One service minute corresponds
     * to ~0.83 real seconds of accumulated hold.
     */
    private String delayText(double delayRealS) {
        long min = (long) Math.floor(delayRealS * SERVICE_S_PER_REAL_S / 60.0);
        return min < 1 ? "" : "（" + min + "分遅れ）";
    }

    /** When a train will be where, in real seconds from now; -1 for never within the time looked ahead. */
    private static final class Forecast {
        final double[] arrives;
        /** Departures towards lower [0] and higher [1] stops. */
        final double[][] departs;
        int madeAt;

        Forecast(int stops) {
            arrives = new double[stops];
            departs = new double[2][stops];
            java.util.Arrays.fill(arrives, -1);
            java.util.Arrays.fill(departs[0], -1);
            java.util.Arrays.fill(departs[1], -1);
        }
    }

    private final Map<UUID, Forecast> forecasts = new HashMap<>();
    private int tickNow;

    /**
     * Runs one train's autopilot ahead of time, once for all boards. Like the timetable it knows nothing of the
     * other trains; what they cost is shown as a delay.
     */
    private Forecast forecast(LineOps line, UUID uuid, Auto src) {
        Forecast known = forecasts.get(uuid);
        if (known != null && known.madeAt == tickNow && known.arrives.length == line.route.stops().size()) return known;
        VehicleState v = VehicleManager.INSTANCE.get(uuid);
        VehicleDefinition def = v == null ? null : VehicleManager.INSTANCE.definition(v.definitionId);
        if (def == null) return null;
        int stopCount = line.route.stops().size();
        Forecast out = new Forecast(stopCount);
        out.madeAt = tickNow;
        List<VehicleState> cars = VehicleManager.INSTANCE.trainOf(v);
        double tail = tailOf(cars), cruise = cruiseOf(line, def);
        double arc = src.arc, speed = src.speed, dwellLeft = src.dwellTicks / 20.0;
        int dir = src.dir, facing = src.facing, target = src.targetStop;
        boolean dwelling = src.dwelling;
        boolean ring = line.route.ring();
        int left = ring ? stopCount * 2 : stopCount * 3 - 2 - (dwelling ? 1 : 0);
        double dt = 0.2, limit = cruise;
        int step = 0;
        for (double t = 0; t <= FORECAST_S && left > 0; t += dt) {
            if (dwelling) {
                dwellLeft -= dt;
                if (dwellLeft > 0) continue;
                if (!ring && (target + dir < 0 || target + dir >= stopCount)) dir = -dir; // terminus reversal
                double[] leaving = out.departs[dir > 0 ? 1 : 0];
                if (leaving[target] < 0) {
                    leaving[target] = t + dt;
                    left--;
                }
                target = Math.floorMod(target + dir, stopCount);
                if (cars.size() == 1) facing = dir;
                dwelling = false;
            } else {
                double targetArc = haltArc(line, target, facing, tail);
                double remaining = line.route.ahead(arc, targetArc, dir);
                if (ring && remaining > line.route.length() - 2) remaining = 0;
                if (step++ % 5 == 0) limit = bendLimit(line, arc, dir, cruise);
                speed = ObstacleStopLogic.stepSpeed(speed, approach(remaining, limit), dt);
                arc += dir * speed * dt;
                if (remaining <= 0.5 || remaining < speed * dt) {
                    arc = targetArc;
                    speed = 0;
                    dwelling = true;
                    dwellLeft = DWELL_TICKS / 20.0;
                    if (out.arrives[target] < 0) {
                        out.arrives[target] = t + dt;
                        left--;
                    }
                }
            }
        }
        forecasts.put(uuid, out);
        return out;
    }

    /** How far ahead (real seconds) the boards look. */
    private static final double FORECAST_S = 1200.0;

    /**
     * Earliest predicted arrival (real seconds) of any autopilot train
     * at a stop, or -1 when no autopilot train is coming to it
     * (session 18). Accumulated delay is not added (see bestDeparture).
     */
    private double predictArrivalS(LineOps line, int stopIndex) {
        double best = -1;
        for (Map.Entry<UUID, Auto> e : line.autopilots.entrySet()) {
            Auto a = e.getValue();
            if (a.dwelling && a.targetStop == stopIndex) continue;
            Forecast forecast = forecast(line, e.getKey(), a);
            double at = forecast == null ? -1 : forecast.arrives[stopIndex];
            if (at >= 0 && (best < 0 || at < best)) best = at;
        }
        return best;
    }

    /** Board minutes text for a live prediction, on the service clock. */
    private String liveMinutesText(double etaRealS) {
        long min = (long) Math.floor(etaRealS * SERVICE_S_PER_REAL_S / 60.0);
        return minutesText(min);
    }

    // ------------------------------------------------------------------
    // Persistence (anchor + per-line autopilot states)
    // ------------------------------------------------------------------

    /**
     * Encode the current infra state. Read at save time, like vehicles.
     *
     * Format v2: every autopilot entry carries its "routeId". Saves
     * written by format v1 (session 9 / polish session) have no routeId;
     * those entries restore onto the loop line, which was the only line
     * that existed when they were written.
     *
     * Format v3 (session 16): autopilot entries also carry the
     * multi-train conflict state (retreating / yielding / origDir /
     * yieldFrom). v1/v2 entries simply lack those keys and restore with
     * the defaults (not retreating, not yielding), so older saves keep
     * loading unchanged.
     *
     * Format v4 (2.0.0): "ownLines" holds the lines players laid, and
     * autopilot entries say which way their first car faces.
     */
    public CompoundTag toNbt() {
        CompoundTag nbt = new CompoundTag();
        nbt.putInt("format", 4);
        ListTag own = new ListTag();
        for (OwnLine line : ownLines()) own.add(line.toNbt());
        nbt.put("ownLines", own);
        Roadside.INSTANCE.save(nbt);
        nbt.putBoolean("anchorSet", anchorSet);
        nbt.putDouble("anchorX", anchor.x);
        nbt.putDouble("anchorY", anchor.y);
        nbt.putDouble("anchorZ", anchor.z);
        ListTag list = new ListTag();
        for (LineOps line : lines) {
            writeAutos(list, line, line.autopilots);
            writeAutos(list, line, line.pendingAutos);
        }
        nbt.put("autopilots", list);
        ListTag built = new ListTag();
        for (String key : builtStations) built.add(StringTag.valueOf(key));
        nbt.put("builtStations", built);
        return nbt;
    }

    private void writeAutos(ListTag list, LineOps line, Map<UUID, Auto> map) {
        for (Map.Entry<UUID, Auto> e : map.entrySet()) {
            Auto a = e.getValue();
            CompoundTag c = new CompoundTag();
            c.store("uuid", UUIDUtil.CODEC, e.getKey());
            c.putString("routeId", line.route.id());
            c.putDouble("arc", a.arc);
            c.putInt("dir", a.dir);
            c.putInt("facing", a.facing);
            c.putInt("targetStop", a.targetStop);
            c.putBoolean("dwelling", a.dwelling);
            c.putInt("dwellTicks", a.dwellTicks);
            c.putDouble("speed", a.speed);
            c.putBoolean("retreating", a.retreating);
            c.putBoolean("yielding", a.yielding);
            c.putInt("origDir", a.origDir);
            if (a.yieldFrom != null) c.putString("yieldFrom", a.yieldFrom.toString());
            list.add(c);
        }
    }

    /** Restore from NBT. Autopilots go to the pending map; see tick(). */
    public void restoreFromNbt(CompoundTag nbt) {
        if (nbt.getBooleanOr("anchorSet", false)) {
            this.anchor = new Vec3(
                    nbt.getDoubleOr("anchorX", 0.0),
                    nbt.getDoubleOr("anchorY", 64.0),
                    nbt.getDoubleOr("anchorZ", 0.0));
            this.anchorSet = true;
        }
        ListTag own = nbt.getListOrEmpty("ownLines");
        for (int i = 0; i < own.size(); i++) {
            OwnLine line = OwnLine.fromNbt(own.getCompoundOrEmpty(i));
            if (line != null) putLine(line);
        }
        Roadside.INSTANCE.load(nbt);
        ListTag list = nbt.getListOrEmpty("autopilots");
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompoundOrEmpty(i);
            UUID uuid = c.read("uuid", UUIDUtil.CODEC).orElse(null);
            if (uuid == null) continue;
            // v1 saves have no routeId: the loop line was the only line.
            String routeId = c.getStringOr("routeId", RouteNetwork.LOOP_ROUTE_ID);
            LineOps line = linesByRouteId.getOrDefault(routeId, routeId.startsWith("own:") ? null : primaryLine());
            if (line == null) continue; // its line is gone
            Auto a = new Auto();
            a.arc = c.getDoubleOr("arc", 0.0);
            a.dir = c.getIntOr("dir", 1);
            a.facing = c.getIntOr("facing", a.dir);
            a.targetStop = c.getIntOr("targetStop", 1);
            a.dwelling = c.getBooleanOr("dwelling", false);
            a.dwellTicks = c.getIntOr("dwellTicks", 0);
            a.speed = c.getDoubleOr("speed", 0.0);
            // Session 16 conflict state (absent in v1/v2 saves: defaults).
            a.retreating = c.getBooleanOr("retreating", false);
            a.yielding = c.getBooleanOr("yielding", false);
            a.origDir = c.getIntOr("origDir", a.dir);
            String yieldFrom = c.getStringOr("yieldFrom", "");
            if (!yieldFrom.isEmpty()) {
                try {
                    a.yieldFrom = UUID.fromString(yieldFrom);
                } catch (IllegalArgumentException ignored) {
                    a.yieldFrom = null;
                }
            }
            // Clamp the target stop into the restored line's range.
            a.targetStop = Math.max(0, Math.min(line.route.stops().size() - 1, a.targetStop));
            line.pendingAutos.put(uuid, a);
        }
        // Built-station flags (added with station structures; older saves
        // simply have no such list and restore with nothing built).
        if (nbt.contains("builtStations")) {
            ListTag built = nbt.getListOrEmpty("builtStations");
            for (int i = 0; i < built.size(); i++) {
                built.get(i).asString().ifPresent(builtStations::add);
            }
        }
    }
}
