package dev.ut.vehicle;

import dev.ut.block.UtBlocks;
import dev.ut.infra.InfraManager;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.phone.NotifyLog;
import dev.ut.phone.RemoteDriveManager;
import dev.ut.road.RoadDriveManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative vehicle registry and simulation.
 *
 * Vehicles live ONLY in this manager (plus NBT persistence). Nothing here
 * spawns, references or wraps a Minecraft entity for a vehicle. Players are
 * the only entities involved, and "riding" is implemented by teleporting the
 * player to the seat position every tick (rider-follow), not by the vanilla
 * vehicle/passenger entity system.
 */
public class VehicleManager {
    public static final VehicleManager INSTANCE = new VehicleManager();

    private final Map<String, VehicleDefinition> definitions = new HashMap<>();
    private final Map<UUID, VehicleState> vehicles = new HashMap<>();
    private final Map<UUID, Consist> consists = new HashMap<>();
    private VehiclePersistentState persistentState;

    /**
     * Players standing / walking inside a vehicle instead of sitting on
     * a seat (improvement session item 6). Runtime-only state: keyed by
     * player UUID. While standing, the rider-follow does not glue the
     * player to a seat; instead each tick the vehicle's motion (position
     * delta + yaw delta) is applied to the player's own position and the
     * result is clamped to the vehicle's interior box, so the player is
     * carried along while free to walk inside.
     */
    private final Map<UUID, StandState> standing = new HashMap<>();

    /**
     * Vehicle yaw seen by the rider follow on the previous tick, per
     * vehicle (improvement session 2). Used to compute the per-tick
     * yaw change an autopilot applies to its riders' view direction.
     */
    private final Map<UUID, Float> followPrevYaw = new HashMap<>();

    private static final class StandState {
        UUID vehicleUuid;
        Vec3 lastVehiclePos;
        float lastYaw;

        StandState(UUID vehicleUuid, Vec3 pos, float yaw) {
            this.vehicleUuid = vehicleUuid;
            this.lastVehiclePos = pos;
            this.lastYaw = yaw;
        }
    }

    private VehicleManager() {
        for (VehicleDefinition def : VehicleDefinition.builtins()) {
            definitions.put(def.id(), def);
        }
    }

    /**
     * Drop ALL runtime state (vehicles, consists, standing players,
     * persistence binding).
     *
     * Improvement session item 1: these maps are JVM-wide singletons,
     * but a save's state is only restored when that save actually has
     * UT data on disk (the PersistentState codec runs only for existing
     * data). Without an explicit reset, opening world B after world A
     * in the same game session leaked world A's vehicles, consists and
     * infra anchor into world B — vehicles rendered and operated in a
     * world where they were never created, and world B's own save then
     * persisted the foreign state. bindPersistence therefore resets
     * before binding, so each world's state comes only from its own
     * save (or from nothing, for a fresh world).
     */
    public void resetState() {
        vehicles.clear();
        consists.clear();
        standing.clear();
        followPrevYaw.clear();
        parkAssists.clear();
        buriedTicks.clear();
        overlapTicks.clear();
        stuckTotalTicks.clear();
        failedRecoveries.clear();
        manualUnstickFailures.clear();
        persistentState = null;
        RideMemory.clear();
        // Session 3 (Team U): the next world's first snapshot must be
        // delivered even if it equals the previous world's last one,
        // and a worker build captured from the old world is dropped
        // (its immutable samples are simply never delivered).
        lastPayloads.clear();
        vehicleDelivered.clear();
        pendingSyncBuild = null;
        pendingSyncSeq = 0;
        syncSeq = 0;
        lastDeliveredSyncSeq = 0;
    }

    public void bindPersistence(MinecraftServer server) {
        resetState();
        this.persistentState = VehiclePersistentState.get(server);
    }

    /** Something about a vehicle changed that has to be saved. */
    public void markDirty() {
        dirty();
    }

    private void dirty() {
        if (persistentState != null) persistentState.setDirty();
    }

    public VehicleDefinition definition(String id) {
        return definitions.get(id);
    }

    public Collection<VehicleDefinition> definitions() {
        return definitions.values();
    }

    public Collection<VehicleState> all() {
        return vehicles.values();
    }

    public VehicleState get(UUID uuid) {
        return vehicles.get(uuid);
    }

    /** The vehicles of one world. */
    public List<VehicleState> in(Level level) {
        List<VehicleState> out = new ArrayList<>();
        for (VehicleState v : vehicles.values()) if (v.world == level.dimension()) out.add(v);
        return out;
    }

    /** The world a vehicle is in. */
    public static ServerLevel levelOf(MinecraftServer server, VehicleState v) {
        ServerLevel level = server.getLevel(v.world);
        return level != null ? level : server.overworld();
    }

    public VehicleState spawn(String definitionId, Level level, Vec3 pos, float yaw) {
        VehicleState v = spawn(definitionId, pos, yaw);
        if (v != null) v.world = level.dimension();
        return v;
    }

    public VehicleState spawn(String definitionId, Vec3 pos, float yaw) {
        VehicleDefinition def = definitions.get(definitionId);
        if (def == null) return null;
        VehicleState v = new VehicleState(UUID.randomUUID(), definitionId, pos, yaw);
        vehicles.put(v.uuid, v);
        dirty();
        return v;
    }

    /** Restore from NBT (no dirty marking, no broadcast). */
    /** Puts a vehicle where there is room for it, or nothing at all. */
    public VehicleState place(String definitionId, Level level, Vec3 pos, float yaw) {
        VehicleState v = spawn(definitionId, level, pos, yaw);
        if (v == null) return null;
        VehicleDefinition def = definitions.get(definitionId);
        ServerLevel world = (ServerLevel) level;
        double low = "water".equals(def.category()) ? 1.0 : 0.6;
        if (countBoxPointsInBlocksAt(world, pos, yaw, def, low, Math.max(low + 0.2, def.height() - 0.2), 0.2) == 0 && firstVehicleHit(v, def) == null) return v;
        vehicles.remove(v.uuid);
        return null;
    }

    public void restore(VehicleState state) {
        vehicles.put(state.uuid, state);
        if (state.consistId != null) {
            // The save knows each car's place in its train, not the train itself.
            List<UUID> cars = consists.computeIfAbsent(state.consistId, Consist::new).carUuids;
            int at = 0;
            while (at < cars.size() && vehicles.get(cars.get(at)).consistIndex < state.consistIndex) at++;
            cars.add(at, state.uuid);
        }
    }

    public boolean remove(UUID uuid) {
        VehicleState removed = vehicles.remove(uuid);
        followPrevYaw.remove(uuid);
        parkAssists.remove(uuid);
        if (removed != null) {
            dirty();
            broadcastAll();
            return true;
        }
        return false;
    }

    /** Couple vehicles (head first) into a consist. */
    public UUID formConsist(List<UUID> carUuids) {
        UUID consistId = UUID.randomUUID();
        Consist consist = new Consist(consistId);
        int i = 0;
        for (UUID uuid : carUuids) {
            VehicleState v = vehicles.get(uuid);
            if (v == null) continue;
            v.consistId = consistId;
            v.consistIndex = i++;
            consist.carUuids.add(uuid);
        }
        consists.put(consistId, consist);
        dirty();
        return consistId;
    }

    /**
     * Seat a player on a vehicle. Returns null on success, or a
     * player-facing refusal message.
     *
     * Improvement session 2 (key bug): boarding used to perform NO
     * lock check at all — the key was only consulted for driving
     * input and /ut unlock, so anyone could climb into a locked road
     * vehicle (e.g. holding the unbound key taken from the creative
     * tab, which {@link UtBlocks#keyVehicle} reports as bound to
     * nothing). A locked road vehicle now refuses boarding unless the
     * player holds the key bound to exactly this vehicle's UUID —
     * the same exact-match rule every other key check already used.
     */
    public String board(ServerPlayer player, VehicleState vehicle, int seatIndex) {
        VehicleDefinition def = definitions.get(vehicle.definitionId);
        if (def != null && "road".equals(def.category()) && vehicle.locked
                && !UtBlocks.hasKey(player, vehicle.uuid)) {
            return "施錠されています。対応する車両キーが必要です。";
        }
        // Sitting down anywhere ends a standing session elsewhere.
        if (player.level().dimension() != vehicle.world) return "その車両は別の世界にあります。";
        for (Map.Entry<UUID, Integer> e : vehicle.riders.entrySet()) {
            if (e.getValue() == seatIndex && !e.getKey().equals(player.getUUID())) return "その席にはもう人が乗っています。";
        }
        disembark(player);
        vehicle.riders.put(player.getUUID(), seatIndex);
        return null;
    }

    /**
     * Teleport a rider to a follow position WITHOUT resetting their
     * view direction (improvement session 2, view-jitter fix).
     *
     * The old follow used requestTeleport(x, y, z, player.getYaw(),
     * player.getPitch()): the rotation in that packet is ABSOLUTE, so
     * every tick the client was snapped back to the yaw/pitch the
     * server had last received from it — up to a tick stale. While the
     * player was actively turning the view with the mouse, each tick
     * erased the newest slice of that turn and the camera juddered
     * (the "ブレ" reported by the user); standing still it was
     * invisible, which is why item 13's free-look check passed.
     *
     * This variant flags the rotation components relative
     * (PositionFlag.X_ROT / Y_ROT): the client ADDS {@code deltaYaw}
     * to its own current yaw and leaves its pitch untouched, so the
     * server never overwrites the player's look direction at all.
     * Position and (zero) velocity stay absolute, exactly as the old
     * call sent them. {@code deltaYaw} is 0 except under autopilot,
     * where the vehicle's own yaw change for the tick is passed so a
     * seated player's heading rotates WITH the vehicle while any
     * free-look offset they chose is preserved on top.
     */
    public static void teleportRider(ServerPlayer player, Vec3 pos, float deltaYaw) {
        player.connection.teleport(
                new PositionMoveRotation(pos, Vec3.ZERO, deltaYaw, 0.0f),
                Set.of(Relative.X_ROT, Relative.Y_ROT));
    }

    /** Shortest signed arc from {@code from} to {@code to} (degrees, [-180, 180)). */
    public static float yawDelta(float from, float to) {
        return (float) (((to - from) % 360.0 + 540.0) % 360.0 - 180.0);
    }

    public void disembark(ServerPlayer player) {
        standing.remove(player.getUUID());
        for (VehicleState v : vehicles.values()) {
            Integer seat = v.riders.remove(player.getUUID());
            if (seat != null && seat == 0) {
                parkAssists.remove(v.uuid);
                // The driver just got out. Never leave the driver's last
                // input live on a driverless vehicle: with the throttle
                // untouched, step() kept applying it and the vehicle
                // accelerated away unmanned (session-21 finding: a
                // maglev crept from 103.7 to 109.3 m/s after its driver
                // disembarked). Zero the throttle where driving input
                // lands (the consist head) and apply the brake — the
                // same pair RoadDriveManager uses when a road autopilot
                // loses its driver. A new driver's input payloads
                // overwrite both fields, so re-boarding works normally.
                VehicleState head = consistHead(v);
                head.throttle = 0;
                head.brake = 1.0;
                head.lift = 0;
            }
        }
    }

    /**
     * Disembark and place the player on a safe spot beside the vehicle
     * (improvement session 2, easy-disembark addition).
     *
     * Plain {@link #disembark} leaves the player exactly where the
     * rider follow last put them — the seat position, which is inside
     * the vehicle's body box, up on a deck, or hanging in mid-air.
     * This variant runs the normal disembark cleanup first (including
     * the driver-throttle safety), then teleports the player to the
     * first clear landing found beside the vehicle — right side, left
     * side, front, back, in that order — on solid ground or on water,
     * never inside a wall, never onto lava, and never more than a
     * short drop below the vehicle's base. When nothing qualifies (a
     * plane in flight, a vehicle boxed in by walls) the player simply
     * stays where they are, exactly as before this change.
     *
     * @return the vehicle the player was aboard, or null if not aboard
     */
    public VehicleState disembarkToGround(ServerPlayer player) {
        VehicleState v = vehicleAboard(player.getUUID());
        if (v == null) return null;
        VehicleDefinition def = definitions.get(v.definitionId);
        Vec3 exit = def != null ? findExitPosition(player, v, def) : null;
        disembark(player);
        if (exit != null) {
            teleportRider(player, exit, 0.0f);
            player.fallDistance = 0.0f;
        }
        return v;
    }

    /** First safe landing beside the vehicle, or null when none qualifies. */
    private Vec3 findExitPosition(ServerPlayer player, VehicleState v, VehicleDefinition def) {
        ServerLevel world = (ServerLevel) player.level();
        double[] fwd = forwardOf(v.yaw);
        double rx = fwd[1], rz = -fwd[0]; // right-hand side direction
        double side = def.width() / 2.0 + 1.2;
        double frontBack = def.length() / 2.0 + 1.2;
        double[][] candidates = {
                {rx * side, rz * side},
                {-rx * side, -rz * side},
                {fwd[0] * frontBack, fwd[1] * frontBack},
                {-fwd[0] * frontBack, -fwd[1] * frontBack},
        };
        for (double[] c : candidates) {
            Vec3 spot = landingAt(world, v.position.x + c[0], v.position.z + c[1], v.position.y);
            if (spot != null) return spot;
        }
        return null;
    }

    /**
     * A safe standing position in one block column: scan down from
     * just above the vehicle's base for the first fluid surface or
     * solid top with two blocks of clear space above it. Water counts
     * as a safe landing (the player swims); lava never does. The scan
     * reaches at most 6 blocks below the vehicle's base, so a vehicle
     * in flight or over a cliff yields no landing and the caller keeps
     * the historical behaviour.
     */
    private Vec3 landingAt(ServerLevel world, double x, double z, double refY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int yTop = (int) Math.floor(refY) + 2;
        int yBot = (int) Math.floor(refY) - 6;
        for (int y = yTop; y >= yBot; y--) {
            BlockPos pos = new BlockPos(bx, y, bz);
            BlockState state = world.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) {
                // First fluid met from above is the surface.
                if (state.getFluidState().is(Fluids.WATER)) {
                    return new Vec3(x, y + 1.0, z);
                }
                return null;
            }
            var shape = state.getCollisionShape(world, pos);
            if (shape.isEmpty()) continue;
            // Feet on this block's top: the two blocks above it must
            // be free of collision, or the player lands inside a wall.
            if (!world.getBlockState(pos.above()).getCollisionShape(world, pos.above()).isEmpty()) continue;
            if (!world.getBlockState(pos.above(2)).getCollisionShape(world, pos.above(2)).isEmpty()) continue;
            return new Vec3(x, y + shape.max(Direction.Axis.Y), z);
        }
        return null;
    }

    public VehicleState vehicleOf(UUID playerUuid) {
        for (VehicleState v : vehicles.values()) {
            if (v.riders.containsKey(playerUuid)) return v;
        }
        return null;
    }

    /** The vehicle a player is aboard in any mode (seated or standing). */
    public VehicleState vehicleAboard(UUID playerUuid) {
        VehicleState seated = vehicleOf(playerUuid);
        if (seated != null) return seated;
        StandState st = standing.get(playerUuid);
        return st != null ? vehicles.get(st.vehicleUuid) : null;
    }

    /** UUIDs of the players currently standing inside the given vehicle. */
    public java.util.Collection<UUID> standingAboard(UUID vehicleUuid) {
        List<UUID> out = new ArrayList<>();
        for (Map.Entry<UUID, StandState> e : standing.entrySet()) {
            if (e.getValue().vehicleUuid.equals(vehicleUuid)) out.add(e.getKey());
        }
        return out;
    }

    /**
     * Toggle between sitting on a seat and standing inside the vehicle
     * (improvement session item 6). Returns a player-facing message, or
     * null when the player is not aboard at all.
     *
     * Standing up as the driver applies the same safety as disembarking
     * (throttle zeroed, brake applied on the consist head): a vehicle
     * must never keep a live throttle with nobody in the driver's seat.
     */
    public String toggleStand(ServerPlayer player) {
        UUID uuid = player.getUUID();
        VehicleState seated = vehicleOf(uuid);
        if (seated != null) {
            Integer seat = seated.riders.remove(uuid);
            if (seat != null && seat == 0) {
                VehicleState head = consistHead(seated);
                head.throttle = 0;
                head.brake = 1.0;
            }
            standing.put(uuid, new StandState(seated.uuid, seated.position, seated.yaw));
            return "立ち上がりました。車内を歩けます（座席に座る: もう一度同じ操作）。"
                    + "車両が動くと一緒に運ばれます。";
        }
        StandState st = standing.get(uuid);
        if (st != null) {
            VehicleState v = vehicles.get(st.vehicleUuid);
            if (v == null) {
                standing.remove(uuid);
                return null;
            }
            VehicleDefinition def = definitions.get(v.definitionId);
            if (def == null) return null;
            // Sit on the nearest free seat (any seat, driver included).
            int bestSeat = -1;
            double bestDistSq = Double.MAX_VALUE;
            for (int i = 0; i < def.seats().size(); i++) {
                if (v.riders.containsValue(i)) continue;
                Vec3 seatPos = v.seatWorldPosition(def, i);
                double d = seatPos.distanceToSqr(player.position());
                if (d < bestDistSq) {
                    bestDistSq = d;
                    bestSeat = i;
                }
            }
            if (bestSeat < 0) return "空いている座席がありません。";
            standing.remove(uuid);
            v.riders.put(uuid, bestSeat);
            return "座席に座りました。";
        }
        return null;
    }

    /** Every car of the train a vehicle belongs to, first car first; just the vehicle when it is on its own. */
    public List<VehicleState> trainOf(VehicleState member) {
        Consist consist = member.consistId == null ? null : consists.get(member.consistId);
        if (consist == null || consist.carUuids.size() < 2) return List.of(member);
        List<VehicleState> out = new ArrayList<>(consist.carUuids.size());
        for (UUID uuid : consist.carUuids) {
            VehicleState car = vehicles.get(uuid);
            if (car != null) out.add(car);
        }
        return out.isEmpty() ? List.of(member) : out;
    }

    /** The head vehicle of the consist {@code member} belongs to (or itself). */
    public VehicleState consistHead(VehicleState member) {
        if (member.consistId == null) return member;
        Consist consist = consists.get(member.consistId);
        if (consist == null || consist.carUuids.isEmpty()) return member;
        VehicleState head = vehicles.get(consist.carUuids.get(0));
        return head != null ? head : member;
    }

    // ------------------------------------------------------------------
    // Parking assist (improvement session 2, easy-driving addition).
    //
    // Stopping a manually driven road EV exactly on a parking block —
    // the spot that enables charging next to a charger block — was
    // fiddly with plain W/S/A/D. The assist is a small server-side
    // creep controller owned here: while active it writes the
    // vehicle's throttle / brake / yaw each tick before integration,
    // steering at walking pace to the centre of the chosen parking
    // block and settling exactly on it, where the normal charging rule
    // (stopped, on a parking block, charger nearby) takes over. Any
    // manual driving input cancels it (handled in the input receiver,
    // mirroring the road autopilot), as do disembarking, the /ut stop
    // brake hold, and starting a real autopilot.
    // ------------------------------------------------------------------

    private static final class ParkAssist {
        final double targetX;
        final double targetZ;
        final boolean chargerSpot;
        int ticks;
        int stillTicks;

        ParkAssist(double targetX, double targetZ, boolean chargerSpot) {
            this.targetX = targetX;
            this.targetZ = targetZ;
            this.chargerSpot = chargerSpot;
        }
    }

    private final Map<UUID, ParkAssist> parkAssists = new HashMap<>();
    /** Horizontal search radius (blocks) for a parking spot. */
    private static final int PARK_SEARCH_RADIUS = 16;
    /** Score penalty (m) for a spot without a charger, so a charger spot a little farther away wins. */
    private static final double PARK_CHARGER_PREFERENCE = 3.0;
    /** The assist gives up after this many ticks (30 s). */
    private static final int PARK_TIMEOUT_TICKS = 600;

    public boolean isParkAssisting(UUID vehicleUuid) {
        return parkAssists.containsKey(vehicleUuid);
    }

    /** Cancel a running parking assist (the caller owns any message). */
    public void cancelParkAssist(UUID vehicleUuid) {
        parkAssists.remove(vehicleUuid);
    }

    /**
     * Start the parking assist for the road vehicle {@code v} driven
     * by {@code player}. Returns a player-facing message (start
     * confirmation or refusal reason). The chosen spot is the nearest
     * parking block within {@link #PARK_SEARCH_RADIUS} m, with charger
     * spots preferred (see {@link #PARK_CHARGER_PREFERENCE}).
     */
    public String startParkAssist(MinecraftServer server, ServerPlayer player, VehicleState v) {
        VehicleDefinition def = definitions.get(v.definitionId);
        if (def == null || !"road".equals(def.category())) {
            return "駐車アシストは道路車両でのみ使えます。";
        }
        if (v.locked && !UtBlocks.hasKey(player, v.uuid)) {
            return "施錠されています。対応する車両キーが必要です。";
        }
        if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
            return "自動運転中は駐車アシストを使えません。";
        }
        if (dev.ut.phone.RemoteDriveManager.INSTANCE.isActive(v.uuid)) {
            return "その車両は呼び寄せ／迎車中です。";
        }
        if ("battery".equals(def.powerType()) && v.energy <= 0.0) {
            return "バッテリー切れのため駐車アシストを開始できません。";
        }
        ServerLevel world = levelOf(server, v);
        int cx = (int) Math.floor(v.position.x);
        int cy = (int) Math.floor(v.position.y);
        int cz = (int) Math.floor(v.position.z);
        BlockPos best = null;
        boolean bestCharger = false;
        double bestScore = Double.MAX_VALUE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -PARK_SEARCH_RADIUS; dx <= PARK_SEARCH_RADIUS; dx++) {
            for (int dz = -PARK_SEARCH_RADIUS; dz <= PARK_SEARCH_RADIUS; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    m.set(cx + dx, cy + dy, cz + dz);
                    if (!world.getBlockState(m).is(UtBlocks.PARKING_BLOCK)) continue;
                    double ddx = m.getX() + 0.5 - v.position.x;
                    double ddz = m.getZ() + 0.5 - v.position.z;
                    double dist = Math.hypot(ddx, ddz);
                    boolean charger = chargerNear(world, m);
                    double score = dist + (charger ? 0.0 : PARK_CHARGER_PREFERENCE);
                    if (score < bestScore) {
                        bestScore = score;
                        best = m.immutable();
                        bestCharger = charger;
                    }
                }
            }
        }
        if (best == null) {
            return "近くに駐車ブロックが見つかりません（" + PARK_SEARCH_RADIUS + " m以内）。";
        }
        double dist = Math.hypot(best.getX() + 0.5 - v.position.x, best.getZ() + 0.5 - v.position.z);
        parkAssists.put(v.uuid, new ParkAssist(best.getX() + 0.5, best.getZ() + 0.5, bestCharger));
        return String.format("駐車アシストを開始しました（目標まで約 %.0f m%s）。手動入力で解除されます。",
                dist, bestCharger ? "、充電器つきの駐車ブロック" : "");
    }

    /** One tick of every running parking assist; runs before integration. */
    /** Whoever drives into the night or a tunnel has the lamps on, and off again in daylight or when nobody is left. */
    private void switchLamps(MinecraftServer server) {
        for (VehicleState head : vehicles.values()) {
            if (consistHead(head) != head) continue;
            ServerLevel level = levelOf(server, head);
            List<VehicleState> cars = trainOf(head);
            boolean dark = false;
            if (cars.stream().anyMatch(car -> !car.riders.isEmpty()) || InfraManager.INSTANCE.isAutopilot(head.uuid) || dev.ut.road.RoadDriveManager.INSTANCE.isDriving(head.uuid)) {
                net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(head.position.x, head.position.y + 2, head.position.z);
                // Not on and off again at the edge of a shadow. Where nothing is loaded, only the hour counts.
                dark = (level.isLoaded(at) ? level.getMaxLocalRawBrightness(at) : 15 - level.getSkyDarken()) < (head.inTheDark ? 11 : 8);
            }
            for (VehicleState car : cars) if (dark != car.inTheDark) {
                car.inTheDark = dark;
                car.lightsOn = dark;
            }
        }
    }

    private void tickParkAssists(MinecraftServer server) {
        if (parkAssists.isEmpty()) return;
        for (UUID vehicleUuid : new ArrayList<>(parkAssists.keySet())) {
            ParkAssist pa = parkAssists.get(vehicleUuid);
            VehicleState v = vehicles.get(vehicleUuid);
            if (pa == null || v == null) {
                parkAssists.remove(vehicleUuid);
                continue;
            }
            UUID driver = null;
            for (Map.Entry<UUID, Integer> e : v.riders.entrySet()) {
                if (e.getValue() == 0) driver = e.getKey();
            }
            if (driver == null || v.stopHold) {
                // Nobody to serve (disembark also removes the assist;
                // this is the belt-and-braces path), or the driver
                // ordered a full stop with /ut stop.
                parkAssists.remove(vehicleUuid);
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(driver);
            double dx = pa.targetX - v.position.x;
            double dz = pa.targetZ - v.position.z;
            double dist = Math.hypot(dx, dz);
            pa.ticks++;
            if (pa.ticks > PARK_TIMEOUT_TICKS) {
                parkAssists.remove(vehicleUuid);
                v.throttle = 0;
                v.brake = 1.0;
                if (player != null) player.sendSystemMessage(Component.literal(
                        "駐車アシスト: 時間切れのため解除しました。"));
                continue;
            }
            if (dist <= 0.30) {
                // Settle exactly on the spot centre; y stays with the
                // terrain following, which already rests the vehicle on
                // the parking block's top face.
                v.position = new Vec3(pa.targetX, v.position.y, pa.targetZ);
                v.speed = 0;
                v.throttle = 0;
                v.brake = 1.0;
                parkAssists.remove(vehicleUuid);
                if (player != null) player.sendSystemMessage(Component.literal(pa.chargerSpot
                        ? "駐車アシスト: 駐車ブロックに停車しました。停車中に充電されます。"
                        : "駐車アシスト: 駐車ブロックに停車しました。"));
                continue;
            }
            // Blocked: the assist is applying throttle but the vehicle
            // is not moving (road physics reverts moves into walls and
            // other vehicles). Give up instead of pushing forever.
            if (Math.abs(v.speed) < 0.05 && v.throttle > 0.0) {
                if (++pa.stillTicks > 40) {
                    parkAssists.remove(vehicleUuid);
                    v.throttle = 0;
                    v.brake = 1.0;
                    if (player != null) player.sendSystemMessage(Component.literal(
                            "駐車アシスト: 障害物のため駐車ブロックに近づけませんでした。"));
                    continue;
                }
            } else {
                pa.stillTicks = 0;
            }
            float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float dyaw = yawDelta(v.yaw, desiredYaw);
            if (Math.abs(dyaw) > 25.0f && dist > 1.0) {
                // Turn toward the spot first. Steering rotates the
                // vehicle in place in this model, exactly like manual
                // A/D with no throttle.
                v.yaw += Math.max(-4.0f, Math.min(4.0f, dyaw));
                v.throttle = 0;
                v.brake = v.speed != 0.0 ? 1.0 : 0.0;
            } else {
                v.yaw += Math.max(-3.0f, Math.min(3.0f, dyaw));
                double targetSpeed = Math.max(0.5, Math.min(2.8, dist * 0.9));
                if (v.speed < targetSpeed) {
                    v.throttle = 0.45;
                    v.brake = 0;
                } else if (v.speed > targetSpeed + 0.4) {
                    v.throttle = 0;
                    v.brake = 0.5;
                } else {
                    v.throttle = 0.15;
                    v.brake = 0;
                }
            }
        }
    }

    /** One server tick (dt = 1/20 s). Called from ServerTickEvents. */
    public void tick(MinecraftServer server) {
        double dt = 1.0 / 20.0;
        // 0a) Parking assist writes its creep inputs before integration,
        //     like the autopilots do in their own tick hooks.
        lookAfterThoseAboard(server);
        tickParkAssists(server);
        // 0) Release a brake hold left on a stopped, driverless vehicle
        //    (e.g. the driver disembarked mid-stop) so it cannot lock the
        //    vehicle forever. A hold with a driver aboard is released by
        //    the input receiver once the stop completes.
        for (VehicleState v : vehicles.values()) {
            if (v.stopHold && v.speed == 0 && !v.riders.containsValue(0)) {
                v.stopHold = false;
            }
        }
        // Trains that stand on a track are placed on it, car by car; only the others follow their first car's trail.
        java.util.Set<UUID> onTrack = new java.util.HashSet<>();
        // 1) Integrate heads and free vehicles.
        for (VehicleState v : vehicles.values()) {
            boolean follower = v.consistId != null && v.consistIndex > 0;
            if (!follower) {
                VehicleDefinition def = definitions.get(v.definitionId);
                if (def != null) {
                    Vec3 prevPos = v.position;
                    v.step(def, dt);
                    if ("road".equals(def.category())) {
                        // Road vehicles own their vertical channel here:
                        // terrain following + simple collision (session 15).
                        // Rail keeps step()'s fixed y; air/water keep their
                        // dedicated models below.
                        applyRoadPhysics(server, v, def, prevPos);
                    } else if ("rail".equals(def.category())) {
                        // Session 3 (Team V): manually driven trains get
                        // a collision stop (blocks intruding into the
                        // body box, a blocked path ahead, another vehicle
                        // on the track). Autopilot trains are positioned
                        // by InfraManager from its own state, so they are
                        // skipped here — their block system owns them.
                        applyRailCollision(server, v, def, prevPos);
                        if (InfraManager.INSTANCE.guide(v, null)) onTrack.add(v.uuid);
                    } else {
                        applyVerticalModel(server, v, def, dt, prevPos);
                    }
                }
            }
        }
        // 1.5) EV charging: a stopped road EV standing on a parking block
        //      with a charger block nearby recharges (see tryCharge).
        for (VehicleState v : vehicles.values()) {
            VehicleDefinition def = definitions.get(v.definitionId);
            if (def != null && "road".equals(def.category())
                    && "battery".equals(def.powerType()) && v.speed == 0.0) {
                tryCharge(server, v, dt);
            }
        }
        // 2) Consist trail following.
        for (Consist consist : consists.values()) {
            if (consist.carUuids.isEmpty()) continue;
            VehicleState head = vehicles.get(consist.carUuids.get(0));
            if (head == null) continue;
            if (onTrack.contains(head.uuid)) {
                consist.forgetTrail();
                continue;
            }
            consist.layTrail(trainOf(head));
            consist.pushHead(head.position, head.yaw);
            for (int i = 1; i < consist.carUuids.size(); i++) {
                VehicleState car = vehicles.get(consist.carUuids.get(i));
                if (car == null) continue;
                VehicleDefinition def = definitions.get(car.definitionId);
                double len = def != null ? def.length() : 20.0;
                Vec3 pos = consist.samplePosBehind(Consist.offsetFor(i, len));
                if (pos != null) {
                    car.position = pos;
                    car.yaw = consist.sampleYawBehind(Consist.offsetFor(i, len));
                    car.speed = head.speed;
                }
            }
        }
        // 2.5) Stuck recovery (session 3, Team V): a vehicle buried in
        //      terrain or wedged deep into another vehicle is detected
        //      over a few ticks and pushed out to the nearest free
        //      space, so it can never stay stuck forever. Runs after
        //      the consist following so recovered heads take their
        //      followers with them on the next tick.
        tickStuckRecovery(server);
        if (server.getTickCount() % 10 == 0) switchLamps(server);
        // What drives is somewhere else at the next autosave.
        if (server.getTickCount() % 100 == 0 && vehicles.values().stream().anyMatch(v -> v.speed != 0)) dirty();
        // 3) Rider follow: teleport each rider to their seat.
        //    Improvement session item 13: only the POSITION is glued to
        //    the seat; the view rotation is the player's own. Session 2
        //    keeps that promise properly: the follow now goes through
        //    teleportRider, whose rotation is RELATIVE, so the server
        //    never snaps the view back to a stale echoed yaw (the old
        //    absolute echo juddered the camera while the player was
        //    turning it — the reported view jitter).
        //
        //    Autopilot view following (session 2): while a vehicle is
        //    on autopilot, its riders' view yaw additionally receives
        //    the vehicle's own yaw change for this tick, so their
        //    heading relative to the vehicle is preserved through
        //    curves and terminus turnarounds while any free-look
        //    offset stays untouched. The delta is applied exactly once
        //    per tick per rider:
        //      - road autopilot: applied here (the vehicle integrated
        //        in step 1 of this same tick).
        //      - rail consist followers of an autopilot train: applied
        //        here (followers moved in step 2 of this tick).
        //      - the autopilot train itself (its head): NOT applied
        //        here — InfraManager moves it after this follow and
        //        delivers the delta in its re-seat, fresher by the
        //        same tick's actual movement.
        //    Manual driving never rotates the view (out of scope).
        for (VehicleState v : vehicles.values()) {
            if (v.riders.isEmpty()) {
                followPrevYaw.remove(v.uuid);
                continue;
            }
            VehicleDefinition def = definitions.get(v.definitionId);
            if (def == null) continue;
            boolean infraOwnsReseat = InfraManager.INSTANCE.isAutopilot(consistHead(v).uuid);
            boolean autopilot = infraOwnsReseat
                    || RoadDriveManager.INSTANCE.isDriving(v.uuid);
            Float prevYaw = followPrevYaw.put(v.uuid, v.yaw);
            float deltaYaw = 0.0f;
            if (autopilot && !infraOwnsReseat && prevYaw != null) {
                deltaYaw = yawDelta(prevYaw, v.yaw);
            }
            for (Map.Entry<UUID, Integer> e : v.riders.entrySet()) {
                ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
                if (player == null) continue;
                Vec3 seat = v.seatWorldPosition(def, e.getValue());
                teleportRider(player, seat, deltaYaw);
            }
        }
        // 3.5) Standing passengers (item 6): carry each standing player
        //      by the motion of the vehicle they are inside, then clamp
        //      the result into that vehicle's interior box. The player's
        //      own walking happens between these per-tick carries on
        //      top of the carried position, so they can move around the
        //      cabin while the vehicle carries them. The host vehicle
        //      is re-evaluated every tick, which is what lets a player
        //      walk through the coupler gap into the next car of a
        //      consist: whichever car currently contains them (with a
        //      small margin over the gap) becomes the carrier.
        if (!standing.isEmpty()) {
            for (UUID playerUuid : new ArrayList<>(standing.keySet())) {
                StandState st = standing.get(playerUuid);
                if (st == null) continue;
                ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
                if (player == null) continue;
                VehicleState host = vehicles.get(st.vehicleUuid);
                if (host == null) {
                    standing.remove(playerUuid);
                    continue;
                }
                VehicleState found = pickStandHost(host, player.position());
                if (found != host) {
                    st.vehicleUuid = found.uuid;
                    st.lastVehiclePos = found.position;
                    st.lastYaw = found.yaw;
                    host = found;
                }
                VehicleDefinition def = definitions.get(host.definitionId);
                if (def == null) continue;
                Vec3 playerPos = player.position();
                boolean vehicleMoved = !host.position.equals(st.lastVehiclePos)
                        || host.yaw != st.lastYaw;
                Vec3 target = null;
                if (vehicleMoved) {
                    // Carry: rotate the player's offset from the vehicle
                    // centre by the yaw change, re-anchor at the new
                    // centre, then clamp into the interior box.
                    Vec3 offset = playerPos.subtract(st.lastVehiclePos);
                    Vec3 carried = host.position.add(rotateYaw(offset, host.yaw - st.lastYaw));
                    target = clampToInterior(host, def, carried);
                } else {
                    // Vehicle standing still: never fight the player's
                    // own walking — only pull them back when they step
                    // outside the interior box. The comparison needs an
                    // epsilon: clampToInterior round-trips through the
                    // vehicle's rotated frame, so for a non-axis-aligned
                    // vehicle the result is never bit-identical even
                    // when the player is well inside, and an exact
                    // comparison would re-teleport the player every
                    // tick and strangle their walking speed.
                    Vec3 clamped = clampToInterior(host, def, playerPos);
                    if (clamped.distanceToSqr(playerPos) > 1.0e-6) target = clamped;
                }
                if (target != null) {
                    // Same relative-rotation rule as the seated follow:
                    // carrying a standing player must never snap their
                    // view direction either (session 2 view-jitter fix).
                    teleportRider(player, target, 0.0f);
                }
                st.lastVehiclePos = host.position;
                st.lastYaw = host.yaw;
            }
        }
        // 4) Sync snapshot to all clients (cheap at this scale; see DESIGN.md
        //    for the delta-sync optimisation note).
        if (server.getTickCount() % 2 == 0) broadcastAll();
    }

    /** Rotate a horizontal offset by a yaw delta (seat-position convention). */
    private static Vec3 rotateYaw(Vec3 o, double degrees) {
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        return new Vec3(o.x * cos - o.z * sin, o.y, o.x * sin + o.z * cos);
    }

    /** World position -> vehicle-local frame (inverse of the seat transform). */
    private static Vec3 toLocalFrame(VehicleState v, Vec3 world) {
        return rotateYaw(world.subtract(v.position), -v.yaw);
    }

    /** Vehicle-local frame -> world position. */
    private static Vec3 fromLocalFrame(VehicleState v, Vec3 local) {
        return v.position.add(rotateYaw(local, v.yaw));
    }

    /**
     * Clamp a world position into a vehicle's interior box: sideways and
     * lengthwise inside the body (inside a consist the clamp reaches a
     * little past the car ends toward a coupled neighbour, so walking
     * through the coupler gap is not blocked by the end wall of the car
     * being left), and vertically between the interior floor (lowest
     * seat level) and headroom above it.
     */
    private Vec3 clampToInterior(VehicleState host, VehicleDefinition def, Vec3 world) {
        Vec3 local = toLocalFrame(host, world);
        // Session 3 (Team V): for aircraft the definition width is the
        // WINGSPAN, but the walkable interior is the fuselage — clamp
        // sideways to a cabin width so standing players are not carried
        // out onto the wings.
        double interiorWidth = "air".equals(def.category())
                ? Math.min(def.width(), 2.2) : def.width();
        double halfW = Math.max(0.2, interiorWidth / 2.0 - 0.35);
        double halfL = Math.max(0.2, def.length() / 2.0 - 0.35);
        double extFront = 0.0, extRear = 0.0;
        if (host.consistId != null) {
            Consist consist = consists.get(host.consistId);
            if (consist != null) {
                if (host.consistIndex > 0) extFront = 1.1;
                if (host.consistIndex < consist.carUuids.size() - 1) extRear = 1.1;
            }
        }
        double floorY = minSeatY(def) - 0.05;
        double lx = Math.max(-halfW, Math.min(halfW, local.x));
        double lz = Math.max(-halfL - extRear, Math.min(halfL + extFront, local.z));
        double ly = Math.max(floorY, Math.min(floorY + 2.2, local.y));
        return fromLocalFrame(host, new Vec3(lx, ly, lz));
    }

    /** Lowest seat height of a definition: the interior floor level. */
    private static double minSeatY(VehicleDefinition def) {
        double min = Double.MAX_VALUE;
        for (VehicleDefinition.Seat s : def.seats()) min = Math.min(min, s.y());
        return min == Double.MAX_VALUE ? 0.5 : min;
    }

    /**
     * Which vehicle carries a standing player: the current host while
     * the player is still inside it (with a margin over the coupler
     * gap), otherwise the consist member the player has walked into.
     * "Most inside" wins when two cars both contain the player (the
     * middle of the gap), so the hand-over happens mid-gap.
     */
    private VehicleState pickStandHost(VehicleState current, Vec3 playerPos) {
        if (current.consistId == null) return current;
        Consist consist = consists.get(current.consistId);
        if (consist == null) return current;
        VehicleState best = null;
        double bestInside = Double.NEGATIVE_INFINITY;
        for (UUID carUuid : consist.carUuids) {
            VehicleState car = vehicles.get(carUuid);
            if (car == null) continue;
            VehicleDefinition def = definitions.get(car.definitionId);
            if (def == null) continue;
            Vec3 local = toLocalFrame(car, playerPos);
            if (Math.abs(local.x) > def.width() / 2.0 + 0.3) continue;
            if (local.z < -def.length() / 2.0 - 1.1 || local.z > def.length() / 2.0 + 1.1) continue;
            if (local.y < -1.5 || local.y > def.height() + 2.0) continue;
            double inside = def.length() / 2.0 - Math.abs(local.z);
            if (inside > bestInside) {
                bestInside = inside;
                best = car;
            }
        }
        return best != null ? best : current;
    }

    /**
     * Vertical channel for air/water vehicles, mirroring ut-core (Rust)
     * flight.rs / marine.rs. Rail/road vehicles keep y from step().
     *
     * Sampling uses the overworld: vehicle state is dimension-agnostic in
     * the current design (see FINAL-SUMMARY known limitations).
     */
    private void applyVerticalModel(MinecraftServer server, VehicleState v,
                                    VehicleDefinition def, double dt, Vec3 prevPos) {
        ServerLevel world = levelOf(server, v);
        if (world == null) return;
        int bx = (int) Math.floor(v.position.x);
        int bz = (int) Math.floor(v.position.z);
        // Vehicles are data objects and keep ticking while their chunk is
        // unloaded (e.g. after a restart with the player far away). The
        // heightmap of an unloaded chunk reports the world bottom, which
        // snapped a parked plane to y=-64 in session-6 testing. Skip the
        // vertical model until the chunk is actually loaded.
        if (world.getChunk(bx >> 4, bz >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) return;
        switch (def.category()) {
            case "air" -> {
                double groundY = groundBelow(world, bx, bz, v.position.y + 1.2);
                if (!v.airborne && groundY > world.getMinY() - 1) v.ground = v.position;
                if ("ut:helicopter".equals(def.id())) {
                    HelicopterModel.step(v, def, v.riders.containsValue(0), groundY, dt);
                } else {
                // No dedicated elevator channel in the Java input payload:
                // the driver's throttle doubles as elevator (see FlightModel).
                FlightModel.fromDefinition(def).step(v, v.throttle, groundY, dt);
                }
                // Session 3 (Team V): body collision for aircraft. The
                // flight model owns only the vertical channel, so
                // without this the plane flew straight through
                // buildings and other vehicles. If the body box now
                // intersects solid blocks (or a vehicle at this
                // altitude), the move is reverted and the speed killed;
                // the stall model then settles the plane down the face
                // it hit instead of letting it pass through.
                if (sweptBodyHit(world, v, def, prevPos, 0.35, def.height() - 0.25, 0.25)
                        || firstVehicleHit(v, def) != null) {
                    v.position = prevPos;
                    v.speed = 0.0;
                }
            }
            case "water" -> {
                Double waterY = sampleWaterSurface(world, v);
                if (waterY != null) {
                    double load = def.seats().isEmpty() ? 0.0
                            : Math.min(1.0, (double) v.riders.size() / def.seats().size());
                    MarineModel.step(v, waterY, load, def.height(), def.maxSpeed(),
                            world.getGameTime() / 20.0);
                    // Session 3 (Team V): hull collision. Solid blocks
                    // rising into the band around the waterline (shores,
                    // piers, bridge pillars) and other vessels stop the
                    // ferry instead of letting the hull pass through;
                    // the lakebed below the band is ignored, so shallow
                    // water stays navigable. Only x/z revert — the
                    // buoyancy model keeps owning y.
                    Vec3 midPos = new Vec3((prevPos.x + v.position.x) / 2.0, v.position.y,
                            (prevPos.z + v.position.z) / 2.0);
                    if (bandIntersectsBlocks(world, v, def, waterY - 0.5, waterY + 1.3)
                            || bandIntersectsBlocksAt(world, midPos, v.yaw, def, waterY - 0.5, waterY + 1.3)
                            || firstVehicleHit(v, def) != null) {
                        v.position = new Vec3(prevPos.x, v.position.y, prevPos.z);
                        v.speed = 0.0;
                    }
                }
            }
            default -> {
            }
        }
        backFromTheVoid(server, world, v);
    }

    /** The top of what lies under a point: not the roof of a hangar, nor the ceiling of the Nether. */
    private static double groundBelow(ServerLevel world, int x, int z, double y) {
        int top = world.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (top <= y) return top > world.getMinY() ? top : world.getMinY() - 64.0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int at = (int) Math.floor(y); at >= world.getMinY(); at--) {
            BlockState state = world.getBlockState(pos.set(x, at, z));
            if (!state.getFluidState().isEmpty()) return at + 1.0;
            var shape = state.getCollisionShape(world, pos);
            if (!shape.isEmpty() && at + shape.max(Direction.Axis.Y) <= y) return at + shape.max(Direction.Axis.Y);
        }
        return world.getMinY() - 64.0;
    }

    /** What falls out of the world, as over the void of the End, is back where it last stood on the ground. */
    private void backFromTheVoid(MinecraftServer server, ServerLevel world, VehicleState v) {
        if (v.position.y > world.getMinY() - 12 || v.ground == null) return;
        v.position = v.ground;
        v.speed = 0;
        v.throttle = 0;
        v.brake = 1;
        v.verticalSpeed = 0;
        v.airborne = false;
        dirty();
        notifyAboard(server, v, "奈落に落ちたので、最後に地面にいた所へ戻しました。");
    }

    /**
     * The driver has gone into another world, through a portal or by a command: the vehicle comes along, and with it
     * everybody aboard. Trains stay on their tracks, and so does whatever finds no room on the other side.
     */
    private boolean follow(MinecraftServer server, VehicleState v, VehicleDefinition def, ServerPlayer driver) {
        if ("rail".equals(def.category()) || v.consistId != null || dev.ut.phone.TaxiService.TAXI_DEF.equals(v.definitionId)) return false;
        ServerLevel to = (ServerLevel) driver.level();
        Vec3 from = v.position, at = driver.position();
        ResourceKey<Level> was = v.world;
        v.world = to.dimension();
        v.position = at;
        Vec3 spot = null;
        for (double r = def.length() / 2 + 2; r <= def.length() / 2 + 14 && spot == null; r += 1.5) {
            for (int k = 0; k < 12 && spot == null; k++) {
                double angle = k * Math.PI / 6;
                spot = landingAt(to, v, def, at.x + Math.cos(angle) * r, at.z + Math.sin(angle) * r);
            }
        }
        if (spot == null) {
            v.world = was;
            v.position = from;
            return false;
        }
        RoadDriveManager.INSTANCE.cancel(v.uuid, true);
        parkAssists.remove(v.uuid);
        v.position = spot;
        v.ground = spot;
        v.speed = 0;
        v.throttle = 0;
        v.brake = 1;
        v.verticalSpeed = 0;
        v.airborne = false;
        List<UUID> aboard = new ArrayList<>(v.riders.keySet());
        aboard.addAll(standingAboard(v.uuid));
        for (UUID uuid : aboard) {
            ServerPlayer other = server.getPlayerList().getPlayer(uuid);
            if (other != null && other.level() != to) other.teleportTo(to, spot.x, spot.y, spot.z, Set.of(), other.getYRot(), other.getXRot(), true);
            StandState st = standing.get(uuid);
            if (st != null) st.lastVehiclePos = spot;
        }
        dirty();
        return true;
    }

    /** Whoever died or went to another world is no longer aboard, unless the vehicle came along. */
    private void lookAfterThoseAboard(MinecraftServer server) {
        for (VehicleState v : vehicles.values()) {
            if (v.riders.isEmpty()) continue;
            VehicleDefinition def = definitions.get(v.definitionId);
            for (Map.Entry<UUID, Integer> e : List.copyOf(v.riders.entrySet())) {
                ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
                if (player == null || !player.isDeadOrDying() && player.level().dimension() == v.world) continue;
                if (def != null && e.getValue() == 0 && !player.isDeadOrDying() && follow(server, v, def, player)) break;
                disembark(player);
            }
        }
        for (Map.Entry<UUID, StandState> e : List.copyOf(standing.entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            VehicleState host = vehicles.get(e.getValue().vehicleUuid);
            if (player != null && host != null && (player.isDeadOrDying() || player.level().dimension() != host.world)) standing.remove(e.getKey());
        }
    }

    // ------------------------------------------------------------------
    // Road terrain following + simple collision (session 15).
    //
    // Road vehicles used to keep the y they were spawned at forever: they
    // could not climb a slope and drove straight off platform edges at
    // constant height (fix-round observation). They now sample the ground
    // surface ahead/behind, follow it with a nose-up/nose-down pitch, treat
    // an unclimbable rise or open water in the path as a wall, and stop
    // instead of passing through another vehicle. Everything is computed
    // from block collision shapes on the server; the saved/synced state
    // format is unchanged (position + pitch already exist).
    // ------------------------------------------------------------------

    /** Max ground rise (m) between neighbouring samples that still counts as a climbable step. */
    private static final double ROAD_MAX_STEP = 1.15;
    /** How far above the vehicle base the ground scan starts (keeps low bridges passable). */
    private static final double ROAD_SCAN_UP = 2.0;
    /** How far below the vehicle base the ground scan looks before giving up. */
    private static final double ROAD_SCAN_DOWN = 16.0;
    /** Descent rate (m/s) when the ground falls away under the vehicle. */
    private static final double ROAD_FALL_RATE = 14.0;
    /** Penetration depth (m) tolerated before two vehicle boxes count as colliding. */
    private static final double ROAD_OVERLAP_EPS = 0.1;

    /** kind: 0 = nothing found in range, 1 = solid surface (y = its top), 2 = fluid surface. */
    private record GroundSample(int kind, double y) {
    }

    /**
     * Highest surface in one block column, scanning down from above the
     * vehicle's current base. The first collidable block wins (so a bridge
     * deck is the ground, not the water below it); a fluid surface is only
     * reported when no solid block sits above it, which keeps open water
     * from ever being mistaken for a road.
     */
    private GroundSample sampleGround(ServerLevel world, double x, double z, double refY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int yTop = (int) Math.floor(refY + ROAD_SCAN_UP);
        int yBot = (int) Math.floor(refY - ROAD_SCAN_DOWN);
        for (int y = yTop; y >= yBot; y--) {
            BlockPos pos = new BlockPos(bx, y, bz);
            BlockState state = world.getBlockState(pos);
            var shape = state.getCollisionShape(world, pos);
            if (!shape.isEmpty()) {
                return new GroundSample(1, y + shape.max(Direction.Axis.Y));
            }
            if (!state.getFluidState().isEmpty()) {
                return new GroundSample(2, y + 1.0);
            }
            // Non-colliding, non-fluid (tall grass, signs, ...): keep scanning.
        }
        return new GroundSample(0, 0.0);
    }

    /**
     * Walk from the vehicle centre toward (dirX, dirZ) in small steps and
     * report whether the path is blocked: a rise of more than
     * {@link #ROAD_MAX_STEP} between neighbouring ground samples is a wall
     * (a slope rises gradually and passes; a wall jumps), and open water in
     * the path blocks as well.
     */
    private boolean pathBlocked(ServerLevel world, VehicleState v,
                                  double dirX, double dirZ, double maxDist) {
        return pathBlockedFrom(world, v.position, dirX, dirZ, maxDist);
    }

    /** {@link #pathBlocked} from an arbitrary origin (session 3: slide candidates, rail). */
    private boolean pathBlockedFrom(ServerLevel world, Vec3 origin,
                                    double dirX, double dirZ, double maxDist) {
        GroundSample centre = sampleGround(world, origin.x, origin.z, origin.y);
        double last = centre.kind() == 1 ? centre.y() : origin.y;
        for (double d = 0.75; d <= maxDist; d += 0.75) {
            GroundSample s = sampleGround(world,
                    origin.x + dirX * d, origin.z + dirZ * d, origin.y);
            if (s.kind() == 2) return true;
            if (s.kind() == 1) {
                if (s.y() - last > ROAD_MAX_STEP) return true;
                last = s.y();
            }
        }
        return false;
    }

    /** Forward unit vector of a yaw (matches VehicleState.step's convention). */
    private static double[] forwardOf(float yaw) {
        double rad = Math.toRadians(yaw);
        return new double[]{-Math.sin(rad), Math.cos(rad)};
    }

    /** Half-extent of a vehicle's box projected onto a horizontal axis. */
    private static double projectedRadius(VehicleDefinition def, float yaw, double ax, double az) {
        double[] f = forwardOf(yaw);
        double rx = f[1], rz = -f[0]; // right = forward rotated -90 degrees
        return (Math.abs(f[0] * ax + f[1] * az) * def.length()
                + Math.abs(rx * ax + rz * az) * def.width()) / 2.0;
    }

    /** 2D separating-axis overlap test of two vehicle boxes (top-down). */
    private boolean boxesOverlap(VehicleState a, VehicleDefinition aDef, VehicleState b) {
        return boxesOverlapAt(a.position, a.yaw, aDef, b);
    }

    /** {@link #boxesOverlap} with the first box placed at an explicit position. */
    private boolean boxesOverlapAt(Vec3 aPos, float aYaw, VehicleDefinition aDef, VehicleState b) {
        VehicleDefinition bDef = definitions.get(b.definitionId);
        if (bDef == null) return false;
        double dx = b.position.x - aPos.x;
        double dz = b.position.z - aPos.z;
        double reach = (aDef.length() + bDef.length()) / 2.0 + 1.0;
        if (dx * dx + dz * dz > reach * reach) return false;
        double[][] axes = new double[4][];
        axes[0] = forwardOf(aYaw);
        axes[1] = new double[]{axes[0][1], -axes[0][0]};
        axes[2] = forwardOf(b.yaw);
        axes[3] = new double[]{axes[2][1], -axes[2][0]};
        for (double[] axis : axes) {
            double dist = Math.abs(dx * axis[0] + dz * axis[1]);
            double ra = projectedRadius(aDef, aYaw, axis[0], axis[1]);
            double rb = projectedRadius(bDef, b.yaw, axis[0], axis[1]);
            if (dist > ra + rb - ROAD_OVERLAP_EPS) return false;
        }
        return true;
    }

    /**
     * One tick of road physics for {@code v}, whose horizontal move for
     * this tick has already been integrated by {@code step()} from
     * {@code prevPos}. On a collision the move is reverted and the speed
     * is stopped (or matched to the vehicle ahead); otherwise the vehicle
     * is settled onto the sampled terrain with a matching pitch.
     */
    private void applyRoadPhysics(MinecraftServer server, VehicleState v,
                                  VehicleDefinition def, Vec3 prevPos) {
        ServerLevel world = levelOf(server, v);
        if (world == null) return;
        int bx = (int) Math.floor(v.position.x);
        int bz = (int) Math.floor(v.position.z);
        // Same unloaded-chunk guard as the vertical models: never sample
        // (and never snap) against terrain that is not really there.
        if (world.getChunk(bx >> 4, bz >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) return;
        double dt = 1.0 / 20.0;
        double[] fwd = forwardOf(v.yaw);
        double sampleDist = Math.max(1.0, def.length() / 2.0 - 0.4);

        // (b) Obstacles: wall / unclimbable step / open water in the path.
        boolean blocked = false;
        if (v.speed > 0.01) {
            blocked = pathBlocked(world, v, fwd[0], fwd[1], def.length() / 2.0 + 0.6);
        } else if (v.speed < -0.01) {
            blocked = pathBlocked(world, v, -fwd[0], -fwd[1], def.length() / 2.0 + 0.6);
        }
        // (a) Other vehicles: never pass through one.
        VehicleState hit = null;
        if (!blocked && v.speed != 0.0) {
            hit = firstVehicleHit(v, def);
        }
        // (c) Body overlap: the forward probe reads the ground line
        // ahead of the nose, but a thin wall approached diagonally can
        // slip between its samples while a body corner already
        // intrudes (measured in-game: ~0.8 m of corner penetration at
        // a -150 deg approach before the probe noticed the wall).
        // Sample the body box itself — upper band only, so a climbable
        // step (top below the band) is not mistaken for a wall.
        boolean bodyHit = v.speed != 0.0
                && sweptBodyHit(world, v, def, prevPos,
                        def.height() * 0.55, def.height() - 0.25, 0.25);
        if (blocked || hit != null || bodyHit) {
            // Session 3 (Team V): wall sliding. Before giving up on the
            // whole move, retry with only its X or only its Z component:
            // a vehicle nosing diagonally into a wall (or another
            // vehicle) now slides along it instead of sticking fast —
            // one half of the "car gets buried / cannot get out" field
            // complaint. A slide candidate must itself be clear: no
            // vehicle overlap at the candidate spot, and the short path
            // along the SLIDE direction (not the facing) unblocked.
            boolean slid = false;
            Vec3[] slides = {
                    new Vec3(v.position.x, prevPos.y, prevPos.z),
                    new Vec3(prevPos.x, prevPos.y, v.position.z),
            };
            for (Vec3 cand : slides) {
                double sx = cand.x - prevPos.x;
                double sz = cand.z - prevPos.z;
                double sl = Math.hypot(sx, sz);
                if (sl < 1.0e-6) continue;
                if (vehicleHitAt(v, def, cand) != null) continue;
                if (countBoxPointsInBlocksAt(world, cand, v.yaw, def,
                        def.height() * 0.55, def.height() - 0.25, 0.25) > 0) continue;
                if (pathBlockedFrom(world, cand, sx / sl, sz / sl, 1.1)) continue;
                v.position = cand;
                slid = true;
                break;
            }
            if (!slid) {
                v.position = prevPos;
                if (hit != null) {
                    // Match the other vehicle's speed along our heading when it
                    // is slower, so a queue can roll instead of deadlocking;
                    // a stopped or oncoming vehicle stops us fully.
                    double[] uFwd = forwardOf(hit.yaw);
                    double uAlong = hit.speed * (fwd[0] * uFwd[0] + fwd[1] * uFwd[1]);
                    if (v.speed > 0) v.speed = Math.max(0.0, Math.min(v.speed, uAlong));
                    else v.speed = Math.min(0.0, Math.max(v.speed, uAlong));
                } else {
                    v.speed = 0.0;
                }
                return;
            }
            // Slid along the obstacle: keep the speed and fall through
            // to the terrain following below with the slid position.
        }

        // Terrain following from the front/rear ground samples.
        GroundSample gF = sampleGround(world,
                v.position.x + fwd[0] * sampleDist, v.position.z + fwd[1] * sampleDist, v.position.y);
        GroundSample gR = sampleGround(world,
                v.position.x - fwd[0] * sampleDist, v.position.z - fwd[1] * sampleDist, v.position.y);
        GroundSample gC = sampleGround(world, v.position.x, v.position.z, v.position.y);
        boolean fOk = gF.kind() == 1, rOk = gR.kind() == 1, cOk = gC.kind() == 1;
        double y = v.position.y;
        if (!fOk && !rOk && !cOk) {
            // No ground within scan depth (drove off an edge): fall simply
            // until a surface comes into range again.
            v.position = new Vec3(v.position.x, y - ROAD_FALL_RATE * dt, v.position.z);
            v.pitch += (0f - v.pitch) * (float) Math.min(1.0, dt * 4.0);
            backFromTheVoid(server, world, v);
            return;
        }
        if (fOk && rOk && cOk && Math.abs(gC.y() - y) < 0.6) v.ground = v.position;
        double targetY;
        float targetPitch;
        if (fOk && rOk) {
            targetY = (gF.y() + gR.y()) / 2.0;
            if (cOk) targetY = Math.max(targetY, gC.y()); // crest protection
            targetPitch = (float) Math.toDegrees(
                    Math.atan2(gF.y() - gR.y(), sampleDist * 2.0));
        } else if (cOk) {
            targetY = gC.y();
            targetPitch = 0f;
        } else {
            targetY = fOk ? gF.y() : gR.y();
            targetPitch = v.pitch;
        }
        if (targetY > y) {
            y = Math.min(targetY, y + ROAD_MAX_STEP); // auto-step up, capped per tick
        } else if (targetY < y) {
            y = Math.max(targetY, y - ROAD_FALL_RATE * dt);
        }
        v.position = new Vec3(v.position.x, y, v.position.z);
        v.pitch += (targetPitch - v.pitch) * (float) Math.min(1.0, dt * 8.0);
    }

    // ------------------------------------------------------------------
    // Session 3 (Team V): collision sampling helpers, rail collision,
    // and stuck recovery.
    //
    // The helpers below sample points of a vehicle's oriented body box
    // against block collision shapes. They back the air/water/rail
    // collision stops, the buried detection, and the push-out search —
    // one sampling rule everywhere keeps the behaviours consistent.
    // ------------------------------------------------------------------

    /** True when the world point lies inside a block's collision shape. */
    private boolean pointInSolid(ServerLevel world, double x, double y, double z) {
        BlockPos pos = new BlockPos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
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
     * Count body-box sample points (a 3x5 footprint grid at two heights,
     * inset from the body faces) that lie inside solid blocks, for the
     * vehicle {@code v} at its current position.
     */
    private int countBoxPointsInBlocks(ServerLevel world, VehicleState v, VehicleDefinition def,
                                       double yLoLocal, double yHiLocal, double inset) {
        return countBoxPointsInBlocksAt(world, v.position, v.yaw, def, yLoLocal, yHiLocal, inset);
    }

    /** {@link #countBoxPointsInBlocks} for a hypothetical placement. */
    private int countBoxPointsInBlocksAt(ServerLevel world, Vec3 basePos, float yaw,
                                         VehicleDefinition def, double yLoLocal, double yHiLocal,
                                         double inset) {
        double hw = Math.max(0.1, def.width() / 2.0 - inset);
        double hl = Math.max(0.1, def.length() / 2.0 - inset);
        double[] xs = {-hw, 0.0, hw};
        double[] zs = {-hl, -hl / 2.0, 0.0, hl / 2.0, hl};
        double[] ys = {yLoLocal, yHiLocal};
        int count = 0;
        for (double lx : xs) {
            for (double lz : zs) {
                Vec3 off = rotateYaw(new Vec3(lx, 0, lz), yaw);
                for (double ly : ys) {
                    if (pointInSolid(world, basePos.x + off.x, basePos.y + ly, basePos.z + off.z)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /**
     * Swept body-box block check between the previous and current
     * positions: the box is sampled at sub-steps of at most ~0.9 m so
     * a 1-block-thick wall cannot slip between the sample rows of a
     * fast vehicle (measured in-game: a small plane ground-taxiing at
     * speed tunneled through a 1-block wall whose plane fell between
     * the 1.875 m-spaced sample rows, and was only caught afterwards
     * by the buried recovery).
     */
    private boolean sweptBodyHit(ServerLevel world, VehicleState v, VehicleDefinition def,
                                 Vec3 prevPos, double yLo, double yHi, double inset) {
        double dx = v.position.x - prevPos.x;
        double dy = v.position.y - prevPos.y;
        double dz = v.position.z - prevPos.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int n = Math.min(6, Math.max(1, (int) Math.ceil(dist / 0.9)));
        for (int i = 1; i <= n; i++) {
            double t = (double) i / n;
            Vec3 p = new Vec3(prevPos.x + dx * t, prevPos.y + dy * t, prevPos.z + dz * t);
            if (countBoxPointsInBlocksAt(world, p, v.yaw, def, yLo, yHi, inset) > 0) return true;
        }
        return false;
    }

    /**
     * True when any footprint point of the vehicle at the two given
     * WORLD heights lies inside a solid block (ferry hull band check).
     */
    private boolean bandIntersectsBlocks(ServerLevel world, VehicleState v, VehicleDefinition def,
                                         double yLoWorld, double yHiWorld) {
        return bandIntersectsBlocksAt(world, v.position, v.yaw, def, yLoWorld, yHiWorld);
    }

    /** {@link #bandIntersectsBlocks} for a hypothetical placement. */
    private boolean bandIntersectsBlocksAt(ServerLevel world, Vec3 basePos, float yaw,
                                           VehicleDefinition def, double yLoWorld, double yHiWorld) {
        double hw = Math.max(0.1, def.width() / 2.0 - 0.3);
        double hl = Math.max(0.1, def.length() / 2.0 - 0.3);
        double[] xs = {-hw, 0.0, hw};
        double[] zs = {-hl, -hl / 2.0, 0.0, hl / 2.0, hl};
        double[] ys = {yLoWorld, yHiWorld};
        for (double lx : xs) {
            for (double lz : zs) {
                Vec3 off = rotateYaw(new Vec3(lx, 0, lz), yaw);
                for (double wy : ys) {
                    if (pointInSolid(world, basePos.x + off.x, wy, basePos.z + off.z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * The first OTHER vehicle whose box overlaps {@code v} placed at
     * {@code pos}, or null. Members of the same consist are excluded
     * (coupled cars are meant to touch), and the vertical ranges must
     * overlap too — a plane flying over a parked car, or an elevated
     * train passing over a ground vehicle, is not a collision.
     */
    private VehicleState vehicleHitAt(VehicleState v, VehicleDefinition def, Vec3 pos) {
        for (VehicleState u : vehicles.values()) {
            if (u == v || u.world != v.world) continue;
            if (v.consistId != null && v.consistId.equals(u.consistId)) continue;
            if (!boxesOverlapAt(pos, v.yaw, def, u)) continue;
            VehicleDefinition uDef = definitions.get(u.definitionId);
            // The top-down overlap must also overlap vertically: an
            // elevated line passing over a ground vehicle (or a plane
            // flying over a parked car) is not a collision. Measured
            // in-game: a ground train under an elevated autopilot line
            // was held in place by the 2D-only test whenever a train
            // passed overhead.
            double aTop = pos.y + def.height();
            double bTop = u.position.y + (uDef != null ? uDef.height() : 0.0);
            if (pos.y >= bTop || u.position.y >= aTop) continue;
            return u;
        }
        return null;
    }

    /** {@link #vehicleHitAt} at the vehicle's current position. */
    private VehicleState firstVehicleHit(VehicleState v, VehicleDefinition def) {
        return vehicleHitAt(v, def, v.position);
    }

    /**
     * Height (m above the vehicle origin) below which a block beside
     * the train is treated as platform/step furniture rather than body
     * intrusion. Station platforms are built from whole blocks whose
     * centres sit at least 1.65 m from the track centre line
     * (StationBuilder.LAT_MIN), so a platform block edge can reach
     * 1.15 m from the centre line — inside the 1.30 m side sample of a
     * 2.9 m wide train — and its top is about 0.5-1.0 m above the
     * train origin. The old full-width sample from y+0.3 therefore
     * counted a correctly berthed train as buried in the platform and
     * reverted every move (the "manual train cannot move in a specific
     * direction at a platform" defect; which direction failed depended
     * on the block alignment and the train's offset along the
     * platform). 1.35 m clears platform tops while a wall across the
     * track is still caught by the centre-column low band below.
     */
    private static final double RAIL_PLATFORM_BAND_TOP = 1.35;

    /** Body-box block intrusion for a train placed at {@code pos}. */
    private boolean railBodyBlockedAt(ServerLevel world, Vec3 pos, float yaw,
                                      VehicleDefinition def) {
        // Upper band: full width. Low band: centre column only
        // (inset collapses the side samples onto the centre line), so
        // platform edges beside the train never count, while a low
        // wall or terrain rise across the track still does.
        return countBoxPointsInBlocksAt(world, pos, yaw, def,
                        RAIL_PLATFORM_BAND_TOP, def.height() - 0.3, 0.15) > 0
                || countBoxPointsInBlocksAt(world, pos, yaw, def,
                        0.3, RAIL_PLATFORM_BAND_TOP, def.width() / 2.0 - 0.1) > 0;
    }

    /**
     * Swept leading-edge check between the previous and current
     * positions: the nose (or tail, when reversing) sample points are
     * walked along the movement segment in steps of at most 0.25 m, so
     * a 1-block wall cannot slip between the body sample rows of a
     * fast train (a maglev at 138.9 m/s moves 6.95 m per tick).
     */
    private boolean railLeadingEdgeBlocked(ServerLevel world, VehicleState v,
                                           VehicleDefinition def, Vec3 prevPos) {
        double dx = v.position.x - prevPos.x;
        double dz = v.position.z - prevPos.z;
        double dist = Math.hypot(dx, dz);
        int n = Math.min(64, Math.max(1, (int) Math.ceil(dist / 0.25)));
        double hw = Math.max(0.1, def.width() / 2.0 - 0.15);
        double hl = Math.max(0.1, def.length() / 2.0 - 0.15);
        double leadZ = v.speed > 0 ? hl : -hl;
        double[][] points = {
                {-hw, RAIL_PLATFORM_BAND_TOP}, {0.0, RAIL_PLATFORM_BAND_TOP},
                {hw, RAIL_PLATFORM_BAND_TOP},
                {-hw, def.height() - 0.3}, {0.0, def.height() - 0.3},
                {hw, def.height() - 0.3},
                {0.0, 0.3},
        };
        for (int i = 1; i <= n; i++) {
            double t = (double) i / n;
            Vec3 base = new Vec3(prevPos.x + dx * t, prevPos.y, prevPos.z + dz * t);
            for (double[] p : points) {
                Vec3 off = rotateYaw(new Vec3(p[0], 0, leadZ), v.yaw);
                if (pointInSolid(world, base.x + off.x, base.y + p[1], base.z + off.z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Collision stop for a manually driven train (session 3, Team V).
     * Rail keeps its y and follows its heading; what it must not do is
     * pass through a wall built across the track or another vehicle
     * standing on the line. Autopilot trains are skipped: InfraManager
     * positions them from its own state after this tick, so a revert
     * here would be overwritten anyway — their block system owns train
     * separation.
     *
     * <p>The road centre-line step rule ({@link #pathBlockedFrom}) is
     * deliberately NOT applied to rail: it samples ground height along
     * the centre line with a road vehicle's 1.15 m step limit, so
     * terrain or station furniture ahead of a train read as a wall in
     * one direction only. The body-box and leading-edge checks above
     * replace it. A train that already overlaps something at its
     * previous position is allowed to move (drive out of the overlap)
     * instead of being reverted forever; the stuck recovery remains
     * the backstop for genuinely buried vehicles.
     */
    private void applyRailCollision(MinecraftServer server, VehicleState v,
                                    VehicleDefinition def, Vec3 prevPos) {
        if (v.speed == 0.0) return;
        if (InfraManager.INSTANCE.isAutopilot(v.uuid)) return;
        ServerLevel world = levelOf(server, v);
        if (world == null) return;
        int bx = (int) Math.floor(v.position.x);
        int bz = (int) Math.floor(v.position.z);
        if (world.getChunk(bx >> 4, bz >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) return;
        boolean wasBlocked = railBodyBlockedAt(world, prevPos, v.yaw, def)
                || vehicleHitAt(v, def, prevPos) != null;
        if (wasBlocked) return; // already overlapping: let it drive out
        boolean blocked = railBodyBlockedAt(world, v.position, v.yaw, def)
                || railLeadingEdgeBlocked(world, v, def, prevPos)
                || firstVehicleHit(v, def) != null;
        if (blocked) {
            v.position = prevPos;
            v.speed = 0.0;
        }
    }

    // ------------------------------------------------------------------
    // Stuck recovery (session 3, Team V).
    //
    // Field complaint: "the car gets buried and cannot get out". The
    // shapes of the trap: (1) the body ends up inside solid terrain
    // (spawned or restored inside a hill, nosed deep into a fence cell
    // with the body wedged, terrain edited around a parked vehicle) —
    // every driving direction is then blocked by the same physics that
    // keeps vehicles out of walls; (2) two vehicles spawned at the same
    // spot overlap so deeply that every move of either is reverted by
    // the vehicle-overlap test. Both are detected over a few ticks
    // (never on a single transient frame) and recovered by pushing the
    // vehicle to the nearest free space. The driver can also trigger
    // the same recovery by hand (ACTION_UNSTUCK / {@link #unstick}).
    // ------------------------------------------------------------------

    private final Map<UUID, Integer> buriedTicks = new HashMap<>();
    private final Map<UUID, Integer> overlapTicks = new HashMap<>();
    /** Ticks a vehicle must stay buried before the auto push-out fires (0.75 s). */
    private static final int BURIED_TICKS_TO_RECOVER = 15;
    /** Ticks a deep vehicle overlap must persist before separation fires (1 s). */
    private static final int OVERLAP_TICKS_TO_SEPARATE = 20;
    /** SAT penetration (m) beyond which two vehicles count as wedged, not just touching. */
    private static final double DEEP_OVERLAP = 0.35;

    // ------------------------------------------------------------------
    // Last-resort teleport rescue (session 4, Team T).
    //
    // The push-out above is deliberately conservative: it only moves a
    // vehicle a few metres, and some traps defeat it completely (a
    // vehicle restored inside a solid hill, wedged under a ceiling
    // with every ring candidate occupied, two vehicles interlocked
    // inside a wall). Field instruction: "a buried vehicle that
    // absolutely cannot get out must be teleported". So when the
    // normal recovery DEMONSTRABLY cannot free the vehicle — several
    // consecutive failed attempts while it stays stuck — the vehicle
    // is teleported to the nearest safe standing position found by
    // {@link #findTeleportLanding}. This never fires during normal
    // driving: it is reachable only from the stuck detection below
    // (a buried / wedged vehicle is by definition not driving), it
    // never fires while an autopilot drive owns the vehicle (the
    // drive managers run their own escalation; see
    // {@link TeleportRescue} for their opt-in teleport mode), and a
    // single transient detection can never trigger it.
    // ------------------------------------------------------------------

    /** Consecutive failed push-out / separation attempts before teleport escalation. */
    private static final int FAILED_RECOVERIES_BEFORE_TELEPORT = 3;
    /** Minimum ticks a vehicle must have been continuously stuck before teleport (3 s). */
    private static final int MIN_STUCK_TICKS_BEFORE_TELEPORT = 60;
    /** Failed manual unstick presses before the press escalates to a teleport. */
    private static final int MANUAL_UNSTICK_FAILURES_BEFORE_TELEPORT = 3;
    /** Horizontal radius (m) of the rescue landing search around a stuck vehicle. */
    private static final double RESCUE_SEARCH_RADIUS = 24.0;
    /** How far straight up (m) the landing search lifts before going horizontal. */
    private static final double RESCUE_LIFT_MAX = 16.0;

    /** Ticks the vehicle has been continuously buried or wedged (reset when free). */
    private final Map<UUID, Integer> stuckTotalTicks = new HashMap<>();
    /** Consecutive failed automatic recovery attempts for the vehicle. */
    private final Map<UUID, Integer> failedRecoveries = new HashMap<>();
    /** Consecutive failed manual unstick presses for the vehicle. */
    private final Map<UUID, Integer> manualUnstickFailures = new HashMap<>();

    private void tickStuckRecovery(MinecraftServer server) {
        for (VehicleState v : vehicles.values()) {
            if (v.consistId != null && v.consistIndex > 0) continue; // followers retrace the head
            VehicleDefinition def = definitions.get(v.definitionId);
            if (def == null) continue;
            ServerLevel world = levelOf(server, v);
            int bx = (int) Math.floor(v.position.x);
            int bz = (int) Math.floor(v.position.z);
            if (world.getChunk(bx >> 4, bz >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) continue;
            // (1) Buried in solid blocks. Water is exempt (a hull below
            // the waterline is normal; shores are the hull collision's
            // job), and autopilot trains are exempt (InfraManager owns
            // their position and would fight the push-out).
            boolean railAutopilot = "rail".equals(def.category())
                    && InfraManager.INSTANCE.isAutopilot(v.uuid);
            // The sample inset keeps the probe inside the body's core:
            // for wide bodies (an aircraft's "width" is its wingspan) a
            // wingtip merely touching a wall after a collision stop
            // must not read as a burial — measured in-game: a plane
            // stopped at a wall was push-out "recovered" backwards
            // after 15 ticks because two wingtip samples touched it.
            double buriedInset = Math.max(0.2, def.width() / 2.0 - 1.6);
            boolean buried = !"water".equals(def.category()) && !railAutopilot
                    && countBoxPointsInBlocks(world, v, def, 0.35,
                            Math.max(0.6, def.height() * 0.62), buriedInset) >= 2;
            if (buried) {
                if (buriedTicks.merge(v.uuid, 1, Integer::sum) >= BURIED_TICKS_TO_RECOVER) {
                    buriedTicks.remove(v.uuid);
                    if (tryPushOut(world, v, def)) {
                        clearStuckBookkeeping(v.uuid);
                        notifyAboard(server, v, "地形に埋まっていた車両を復旧しました。");
                    } else {
                        registerRecoveryFailure(server, v, def);
                    }
                }
            } else {
                buriedTicks.remove(v.uuid);
            }
            // (2) Wedged deep into another vehicle.
            VehicleState partner = deepOverlapPartner(v, def);
            if (partner != null) {
                if (overlapTicks.merge(v.uuid, 1, Integer::sum) >= OVERLAP_TICKS_TO_SEPARATE) {
                    overlapTicks.remove(v.uuid);
                    VehicleState mover = pickSeparationMover(v, partner);
                    VehicleState other = mover == v ? partner : v;
                    if (trySeparate(world, mover, other)) {
                        clearStuckBookkeeping(mover.uuid);
                        notifyAboard(server, v, "重なっていた車両を分離して復旧しました。");
                    } else {
                        registerRecoveryFailure(server, mover,
                                definitions.get(mover.definitionId));
                    }
                }
            } else {
                overlapTicks.remove(v.uuid);
            }
            // Continuous-stuck accounting for the teleport escalation:
            // the clock only runs while the vehicle is provably stuck
            // right now, and the failure counter only means anything
            // for an uninterrupted stuck episode.
            if (buried || partner != null) {
                stuckTotalTicks.merge(v.uuid, 1, Integer::sum);
            } else {
                stuckTotalTicks.remove(v.uuid);
                failedRecoveries.remove(v.uuid);
            }
        }
    }

    /** A vehicle {@code v} is wedged into (SAT penetration beyond {@link #DEEP_OVERLAP}), or null. */
    private VehicleState deepOverlapPartner(VehicleState v, VehicleDefinition def) {
        for (VehicleState u : vehicles.values()) {
            if (u == v || u.world != v.world) continue;
            if (v.consistId != null && v.consistId.equals(u.consistId)) continue;
            VehicleDefinition uDef = definitions.get(u.definitionId);
            if (uDef != null) {
                // Same vertical gate as vehicleHitAt: boxes on
                // different levels never wedge into each other.
                if (v.position.y >= u.position.y + uDef.height()
                        || u.position.y >= v.position.y + def.height()) continue;
            }
            double[] pen = minPenetration(v, def, u);
            if (pen != null && pen[2] > DEEP_OVERLAP) return u;
        }
        return null;
    }

    /**
     * {axisX, axisZ, penetration} of the shallowest separating axis of
     * two vehicle boxes (the axis points from {@code a} toward
     * {@code b}), or null when the boxes do not overlap at all.
     */
    private double[] minPenetration(VehicleState a, VehicleDefinition aDef, VehicleState b) {
        VehicleDefinition bDef = definitions.get(b.definitionId);
        if (bDef == null) return null;
        double dx = b.position.x - a.position.x;
        double dz = b.position.z - a.position.z;
        double[][] axes = new double[4][];
        axes[0] = forwardOf(a.yaw);
        axes[1] = new double[]{axes[0][1], -axes[0][0]};
        axes[2] = forwardOf(b.yaw);
        axes[3] = new double[]{axes[2][1], -axes[2][0]};
        double[] best = null;
        for (double[] axis : axes) {
            double dist = Math.abs(dx * axis[0] + dz * axis[1]);
            double ra = projectedRadius(aDef, a.yaw, axis[0], axis[1]);
            double rb = projectedRadius(bDef, b.yaw, axis[0], axis[1]);
            double pen = ra + rb - dist;
            if (pen < -ROAD_OVERLAP_EPS) return null; // separated on this axis
            if (best == null || pen < best[2]) {
                double sign = (dx * axis[0] + dz * axis[1]) >= 0 ? 1.0 : -1.0;
                best = new double[]{axis[0] * sign, axis[1] * sign, Math.max(0.0, pen)};
            }
        }
        return best;
    }

    /** The vehicle of a wedged pair that gets pushed: the one without a seated driver. */
    private VehicleState pickSeparationMover(VehicleState a, VehicleState b) {
        boolean aDriven = a.riders.containsValue(0);
        boolean bDriven = b.riders.containsValue(0);
        if (aDriven && !bDriven) return b;
        if (bDriven && !aDriven) return a;
        return a;
    }

    /**
     * Push {@code mover} out of {@code other} along the shallowest
     * overlap axis. The landing spot must be free of blocks and of
     * other vehicles; otherwise nothing moves (the caller retries on
     * a later detection cycle).
     */
    private boolean trySeparate(ServerLevel world, VehicleState mover, VehicleState other) {
        VehicleDefinition mDef = definitions.get(mover.definitionId);
        if (mDef == null) return false;
        double[] pen = minPenetration(mover, mDef, other);
        if (pen == null) return false;
        Vec3 cand = mover.position.add(
                -pen[0] * (pen[2] + 0.3), 0, -pen[1] * (pen[2] + 0.3));
        if (countBoxPointsInBlocksAt(world, cand, mover.yaw, mDef, 0.35,
                Math.max(0.6, mDef.height() * 0.62), 0.2) > 0) return false;
        if (vehicleHitAt(mover, mDef, cand) != null) return false;
        mover.position = cand;
        mover.speed = 0.0;
        dirty();
        return true;
    }

    /**
     * Push a buried vehicle to the nearest free space. Horizontal
     * candidates come first (roll out from under a low ceiling or out
     * of a hollow), then straight up (out of a hill). Rail vehicles
     * only move up: their x/z belongs to the route running underneath.
     */
    private boolean tryPushOut(ServerLevel world, VehicleState v, VehicleDefinition def) {
        List<Vec3> candidates = new ArrayList<>();
        if (!"rail".equals(def.category())) {
            for (int r = 1; r <= 7; r++) {
                for (int k = 0; k < 8; k++) {
                    double ang = k * Math.PI / 4.0;
                    double ox = Math.cos(ang) * r, oz = Math.sin(ang) * r;
                    candidates.add(v.position.add(ox, 0.0, oz));
                    candidates.add(v.position.add(ox, 0.5, oz));
                }
            }
        }
        for (double dy = 0.5; dy <= 8.0; dy += 0.5) {
            candidates.add(v.position.add(0, dy, 0));
        }
        for (Vec3 cand : candidates) {
            if (recoverySpotFree(world, v, def, cand)) {
                v.position = cand;
                v.speed = 0.0;
                v.throttle = 0;
                v.brake = 1.0;
                dirty();
                return true;
            }
        }
        return false;
    }

    /** A push-out landing spot: no blocks inside the body, no vehicle there, ground below for road. */
    private boolean recoverySpotFree(ServerLevel world, VehicleState v, VehicleDefinition def, Vec3 cand) {
        if (countBoxPointsInBlocksAt(world, cand, v.yaw, def, 0.35,
                Math.max(0.6, def.height() * 0.62), 0.2) > 0) return false;
        if (vehicleHitAt(v, def, cand) != null) return false;
        if ("road".equals(def.category())) {
            // A road vehicle must land on ground, not hover over a void.
            if (sampleGround(world, cand.x, cand.z, cand.y).kind() != 1) return false;
        }
        return true;
    }

    /** Drop every stuck-recovery counter for a vehicle that is free again. */
    private void clearStuckBookkeeping(UUID uuid) {
        buriedTicks.remove(uuid);
        overlapTicks.remove(uuid);
        stuckTotalTicks.remove(uuid);
        failedRecoveries.remove(uuid);
    }

    /**
     * One automatic recovery attempt (push-out or separation) just
     * failed while the vehicle stayed stuck. Count it; once the
     * failure count AND the continuous-stuck duration both pass their
     * thresholds, escalate to the last-resort teleport. A vehicle
     * owned by an active autopilot drive is skipped: the drive
     * managers run their own escalation (including the opt-in
     * teleport mode via {@link TeleportRescue}), and a rescue firing
     * underneath a running drive would fight it.
     */
    private void registerRecoveryFailure(MinecraftServer server, VehicleState target,
                                         VehicleDefinition def) {
        if (def == null) return;
        int fails = failedRecoveries.merge(target.uuid, 1, Integer::sum);
        int stuckTicks = stuckTotalTicks.getOrDefault(target.uuid, 0);
        if (fails < FAILED_RECOVERIES_BEFORE_TELEPORT
                || stuckTicks < MIN_STUCK_TICKS_BEFORE_TELEPORT) return;
        if (RoadDriveManager.INSTANCE.isDriving(target.uuid)
                || RemoteDriveManager.INSTANCE.isActive(target.uuid)) {
            // Do not accumulate while a drive owns the vehicle; the
            // escalation is re-armed once the drive ends.
            failedRecoveries.remove(target.uuid);
            return;
        }
        ServerLevel world = levelOf(server, target);
        if (world == null) return;
        if (!tryTeleportRescue(server, world, target, def,
                "通常の復旧では抜け出せなかったため、安全な場所へテレポートしました。")) {
            // No safe landing anywhere in range either: restart the
            // failure cycle so the cheap push-out keeps retrying (the
            // terrain may change) instead of re-running the full
            // teleport scan every recovery cycle.
            failedRecoveries.remove(target.uuid);
        }
    }

    /**
     * Teleport a provably stuck vehicle to the nearest safe landing
     * found by {@link #findTeleportLanding} and notify the riders.
     * {@code message} may be null when the caller reports the result
     * itself (the manual unstick path).
     */
    private boolean tryTeleportRescue(MinecraftServer server, ServerLevel world,
                                      VehicleState v, VehicleDefinition def, String message) {
        Vec3 landing = findTeleportLanding(world, v, null, RESCUE_SEARCH_RADIUS);
        if (landing == null) return false;
        return applyTeleport(server, v, landing, message);
    }

    /**
     * Find a safe teleport landing for {@code v}.
     *
     * <p>With {@code goalHint == null} (buried rescue): straight up
     * first, then expanding horizontal rings around the current
     * position, nearest first, out to {@code maxDist}. With a goal
     * hint (autopilot teleport mode): candidates step from the
     * vehicle toward the goal, nearest first with widening lateral
     * offsets, and a candidate only counts when it is strictly closer
     * to the goal than the vehicle is now — so the first fit is by
     * construction just past the impassable section.
     *
     * <p>Every candidate must pass {@link #teleportSpotFree}: the
     * vehicle's footprint fits with no blocks inside the body, no
     * other vehicle occupies it, road vehicles land on solid ground,
     * and the chunk is loaded. Rail vehicles only ever lift straight
     * up: their x/z belongs to the route running underneath.
     *
     * @return the landing (vehicle-base position), or null when no
     *         candidate passed.
     */
    public Vec3 findTeleportLanding(ServerLevel world, VehicleState v, Vec3 goalHint,
                                     double maxDist) {
        VehicleDefinition def = definitions.get(v.definitionId);
        if (def == null) return null;
        // (1) Straight up at the current x/z: the classic burial is a
        // hill or a ceiling, and lifting keeps the vehicle exactly
        // where its driver left it.
        for (double dy = 0.5; dy <= RESCUE_LIFT_MAX; dy += 0.5) {
            Vec3 cand = v.position.add(0, dy, 0);
            if (teleportSpotFree(world, v, def, cand)) return cand;
        }
        if ("rail".equals(def.category())) return null;
        if (goalHint == null) {
            // (2) Rescue: expanding rings, nearest first.
            for (double r = 2.0; r <= maxDist; r += 2.0) {
                for (int k = 0; k < 16; k++) {
                    double ang = k * Math.PI / 8.0;
                    Vec3 cand = landingAt(world, v, def,
                            v.position.x + Math.cos(ang) * r,
                            v.position.z + Math.sin(ang) * r);
                    if (cand != null) return cand;
                }
            }
            return null;
        }
        // (3) Drive mode: step toward the goal past the blockage.
        double dx = goalHint.x - v.position.x;
        double dz = goalHint.z - v.position.z;
        double distToGoal = Math.hypot(dx, dz);
        if (distToGoal < 1.0) return null;
        double ux = dx / distToGoal, uz = dz / distToGoal;
        double px = -uz, pz = ux; // lateral axis
        double limit = Math.min(maxDist, distToGoal);
        double[] laterals = {0.0, 2.0, -2.0, 4.0, -4.0, 8.0, -8.0};
        for (double step = 3.0; step <= limit; step += 2.0) {
            for (double lat : laterals) {
                double cx = v.position.x + ux * step + px * lat;
                double cz = v.position.z + uz * step + pz * lat;
                if (Math.hypot(cx - v.position.x, cz - v.position.z) > maxDist) continue;
                Vec3 cand = landingAt(world, v, def, cx, cz);
                if (cand == null) continue;
                // Progress check: never teleport sideways or backwards.
                if (Math.hypot(goalHint.x - cand.x, goalHint.z - cand.z)
                        >= distToGoal - 1.0) continue;
                return cand;
            }
        }
        return null;
    }

    /**
     * The landing at one (x, z): the ground surface near the vehicle's
     * current height first (where a driven vehicle belongs), then
     * explicit lifts/drops around that height for bridge decks, pits
     * and multi-level terrain the single-column sample reads
     * differently. Null when no height at this column fits.
     */
    private Vec3 landingAt(ServerLevel world, VehicleState v, VehicleDefinition def,
                            double x, double z) {
        GroundSample g = sampleGround(world, x, z, v.position.y);
        if (g.kind() == 1) {
            Vec3 cand = new Vec3(x, g.y(), z);
            if (teleportSpotFree(world, v, def, cand)) return cand;
        }
        double[] dys = {0.0, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, -1.0, -2.0, -4.0, -8.0};
        for (double dy : dys) {
            Vec3 cand = new Vec3(x, v.position.y + dy, z);
            if (teleportSpotFree(world, v, def, cand)) return cand;
        }
        return null;
    }

    /** A teleport landing: chunk loaded, and the push-out spot test passes. */
    private boolean teleportSpotFree(ServerLevel world, VehicleState v, VehicleDefinition def,
                                     Vec3 cand) {
        int bx = (int) Math.floor(cand.x);
        int bz = (int) Math.floor(cand.z);
        if (world.getChunk(bx >> 4, bz >> 4,
                net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) return false;
        return recoverySpotFree(world, v, def, cand);
    }

    /**
     * Move {@code v} to {@code landing} as a teleport: the landing is
     * revalidated first (the world may have changed since the search),
     * then the position is replaced, speed/throttle are zeroed, the
     * brake is applied and every stuck counter is cleared. Riders and
     * standing players are carried by the normal rider-follow on the
     * next tick; when {@code message} is non-null they are notified
     * through the aboard action-bar path and the phone notice log.
     * Returns false — moving nothing — when revalidation fails.
     */
    public boolean applyTeleport(MinecraftServer server, VehicleState v, Vec3 landing,
                                 String message) {
        VehicleDefinition def = definitions.get(v.definitionId);
        if (def == null) return false;
        ServerLevel world = levelOf(server, v);
        if (world == null) return false;
        if (!teleportSpotFree(world, v, def, landing)) return false;
        v.position = landing;
        v.speed = 0.0;
        v.throttle = 0;
        v.brake = 1.0;
        v.verticalSpeed = 0.0;
        v.airborne = false;
        clearStuckBookkeeping(v.uuid);
        manualUnstickFailures.remove(v.uuid);
        dirty();
        if (message != null) {
            notifyAboard(server, v, message);
            for (UUID rider : v.riders.keySet()) {
                NotifyLog.push(rider, message);
            }
        }
        return true;
    }

    public void notifyAboard(MinecraftServer server, VehicleState v, String message) {
        for (UUID rider : v.riders.keySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(rider);
            if (p != null) p.sendOverlayMessage(Component.literal(message));
        }
        for (UUID stander : standingAboard(v.uuid)) {
            ServerPlayer p = server.getPlayerList().getPlayer(stander);
            if (p != null) p.sendOverlayMessage(Component.literal(message));
        }
    }

    /**
     * Manual stuck recovery (session 3, Team V): the unstick key asks
     * for the same push-out / separation the automatic detection runs.
     * Session 4 (Team T): when the vehicle IS stuck but the normal
     * recovery fails, the failed presses are counted, and after
     * {@link #MANUAL_UNSTICK_FAILURES_BEFORE_TELEPORT} consecutive
     * failures the press escalates to the last-resort teleport — the
     * manual twin of the automatic escalation. A press on a vehicle
     * that is not stuck resets the count, so the escalation can only
     * ever build up on a vehicle that is provably trapped.
     * Returns a player-facing result message, or null when the player
     * is not aboard any vehicle.
     */
    public String unstick(ServerPlayer player) {
        VehicleState v = vehicleAboard(player.getUUID());
        if (v == null) return null;
        VehicleDefinition def = definitions.get(v.definitionId);
        if (def == null) return null;
        ServerLevel world = (ServerLevel) player.level();
        if (world == null) return null;
        boolean buriedNow = !"water".equals(def.category())
                && countBoxPointsInBlocks(world, v, def, 0.35,
                        Math.max(0.6, def.height() * 0.62), 0.2) >= 2;
        if (buriedNow && tryPushOut(world, v, def)) {
            manualUnstickFailures.remove(v.uuid);
            clearStuckBookkeeping(v.uuid);
            return "車両を復旧しました（埋没から押し出しました）。";
        }
        VehicleState partner = deepOverlapPartner(v, def);
        if (partner != null) {
            VehicleState mover = pickSeparationMover(v, partner);
            VehicleState other = mover == v ? partner : v;
            if (trySeparate(world, mover, other)) {
                manualUnstickFailures.remove(v.uuid);
                clearStuckBookkeeping(mover.uuid);
                return "車両を復旧しました（重なっていた車両を分離しました）。";
            }
        }
        if (!buriedNow && partner == null) {
            manualUnstickFailures.remove(v.uuid);
            return "復旧は不要でした（埋没も重なりも検出されませんでした）。";
        }
        // Provably stuck, and the normal recovery just failed.
        int fails = manualUnstickFailures.merge(v.uuid, 1, Integer::sum);
        if (fails >= MANUAL_UNSTICK_FAILURES_BEFORE_TELEPORT) {
            manualUnstickFailures.remove(v.uuid);
            MinecraftServer server = world.getServer();
            if (server != null && tryTeleportRescue(server, world, v, def, null)) {
                return "通常の復旧では抜け出せなかったため、安全な場所へテレポートしました。";
            }
            return "テレポート復旧も失敗しました（周囲に安全な場所が見つかりませんでした）。";
        }
        return "復旧できませんでした。あと"
                + (MANUAL_UNSTICK_FAILURES_BEFORE_TELEPORT - fails)
                + "回押すとテレポート復旧を試みます。";
    }

    // ------------------------------------------------------------------
    // Session 3 (Team V): the click door flow.
    //
    // The old flow boarded on the first click. The new flow mirrors a
    // real vehicle: click 1 opens the door, click 2 sits you in the
    // seat nearest the click point, and once seated you click the
    // vehicle again to close the door by hand. /ut board and the other
    // existing entry points are unchanged. Lock rules are NOT weakened:
    // opening the door of a locked road vehicle needs its key, exactly
    // like boarding did, and taxis stay keyless as before (they are
    // never locked; a called taxi also waits with its doors open, so
    // its passengers board on the first click as they always have).
    // ------------------------------------------------------------------

    /** True when the player is seated in or standing inside {@code v}. */
    public boolean isAboard(ServerPlayer player, VehicleState v) {
        if (v.riders.containsKey(player.getUUID())) return true;
        StandState st = standing.get(player.getUUID());
        return st != null && st.vehicleUuid.equals(v.uuid);
    }

    /**
     * A door click on {@code v}: toggles the doors of the vehicle the
     * player is aboard (this is how a seated passenger closes the door
     * by hand), or opens the doors of a vehicle the player is standing
     * next to. Returns a player-facing message.
     */
    public String clickDoor(ServerPlayer player, VehicleState v) {
        VehicleDefinition def = definitions.get(v.definitionId);
        if (def == null) return null;
        if (isAboard(player, v)) {
            v.doorsOpen = !v.doorsOpen;
            dirty();
            return v.doorsOpen ? "ドアを開きました。" : "ドアを閉めました。";
        }
        if (v.doorsOpen) {
            return "ドアは開いています。もう一度クリックすると、クリックした場所の座席に座れます。";
        }
        if ("road".equals(def.category()) && v.locked
                && !UtBlocks.hasKey(player, v.uuid)) {
            return "施錠されています。対応する車両キーが必要です。";
        }
        v.doorsOpen = true;
        dirty();
        return "ドアを開きました。もう一度クリックすると、クリックした場所の座席に座れます。";
    }

    /**
     * Board via the click flow: with the doors closed this IS the
     * first click, so it opens the door instead of boarding; with the
     * doors open it seats the player at {@code seatHint} (the seat
     * nearest the click point), falling back to the free seat nearest
     * the hinted one, then to the first free seat.
     */
    public String boardClicked(ServerPlayer player, VehicleState v, int seatHint) {
        VehicleDefinition def = definitions.get(v.definitionId);
        if (def == null) return null;
        if (!v.doorsOpen) {
            return clickDoor(player, v);
        }
        int seat = chooseSeat(v, def, seatHint);
        if (seat < 0) return "この車両は満席です。";
        String refusal = board(player, v, seat);
        if (refusal != null) return refusal;
        return seat == 0 ? "運転席に乗りました。" + howToDrive(def) + " G で操作画面、V で降ります。ドアは車両を右クリックすると閉まります。"
                : "座席に乗りました。V で降ります。R で立って歩けます。ドアは車両を右クリックすると閉まります。";
    }

    /** The keys that move this kind of vehicle, for somebody who has just sat down at its wheel. */
    private static String howToDrive(VehicleDefinition def) {
        if ("ut:helicopter".equals(def.id())) return "スペースで上がり、Ctrl で下がります。W で前へ、A と D で向きを変えます。";
        return switch (def.category()) {
            case "air" -> "W で走り出し、速くなると飛び立ちます。S でブレーキ、A と D で曲がります。";
            case "rail" -> "W で進み、S で止まります。J で警笛。";
            default -> "W で進み、S で止まり、A と D で曲がります。J で警笛。";
        };
    }

    /** Seat choice for the click flow (see {@link #boardClicked}). */
    private int chooseSeat(VehicleState v, VehicleDefinition def, int seatHint) {
        int n = def.seats().size();
        if (seatHint >= 0 && seatHint < n) {
            if (!v.riders.containsValue(seatHint)) return seatHint;
            VehicleDefinition.Seat hint = def.seats().get(seatHint);
            int best = -1;
            double bestD = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (v.riders.containsValue(i)) continue;
                VehicleDefinition.Seat s = def.seats().get(i);
                double dx = s.x() - hint.x(), dy = s.y() - hint.y(), dz = s.z() - hint.z();
                double d = dx * dx + dy * dy + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            if (best >= 0) return best;
        }
        for (int i = 0; i < n; i++) {
            if (!v.riders.containsValue(i)) return i;
        }
        return -1;
    }

    /**
     * Delegates to the canonical charging-spot rule in
     * {@link dev.ut.block.UtBlocks#isChargingSpot}: since the
     * improvement-session-3 block merge, a parking block is a charging
     * spot by itself (a legacy charger block within range also counts,
     * so pre-merge parking + charger setups charge identically).
     * Shared by the charging rule and the parking assist's spot choice,
     * so the spot the assist calls a "charger spot" is exactly a spot
     * that will charge.
     */
    private static boolean chargerNear(ServerLevel world, BlockPos parkingPos) {
        return dev.ut.block.UtBlocks.isChargingSpot(world, parkingPos);
    }

    /** Charge gained per second on a charging parking spot (full in ~25 s). */
    private static final double CHARGE_RATE = 0.04;

    /**
     * One tick of EV charging for a stopped road EV. The vehicle charges
     * when any cell of the 3x3 area under it is a parking block and that
     * block is a charging spot under the merged rule (see
     * {@link #chargerNear}): the parking block alone now completes
     * parking + charging; a legacy charger block alone (no parking
     * block under the vehicle) still does nothing.
     */
    private void tryCharge(MinecraftServer server, VehicleState v, double dt) {
        if (v.energy >= 1.0) return;
        ServerLevel world = levelOf(server, v);
        if (world == null) return;
        int bx = (int) Math.floor(v.position.x);
        int bz = (int) Math.floor(v.position.z);
        if (world.getChunk(bx >> 4, bz >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null) return;
        // The parking spot counts when any cell of the 3x3 area under
        // the vehicle is a parking block (a vehicle body covers several
        // blocks; the centre cell alone made borderline stops fail).
        BlockPos centre = new BlockPos(bx, (int) Math.floor(v.position.y - 0.5), bz);
        BlockPos parkingPos = null;
        for (int dx = -1; dx <= 1 && parkingPos == null; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos p = centre.offset(dx, 0, dz);
                if (world.getBlockState(p).is(dev.ut.block.UtBlocks.PARKING_BLOCK)) {
                    parkingPos = p;
                    break;
                }
            }
        }
        if (parkingPos == null) return;
        if (!chargerNear(world, parkingPos)) return;
        double before = v.energy;
        v.energy = Math.min(1.0, v.energy + CHARGE_RATE * dt);
        // Persist at most once per second while charging.
        if ((int) (before * 20) != (int) (v.energy * 20)) dirty();
    }

    /**
     * Top water surface near the vehicle.
     *
     * Scans a tall column and takes the first water found from above, so
     * the true surface is located even when the hull floats several
     * metres below it (deep draft). The previous implementation scanned
     * only +2/-3 around the vehicle's current y: once boarding increased
     * the ferry's draft past ~3 m, the window top fell below the surface,
     * each tick sampled a lower layer as the "surface", and the ferry
     * ratcheted down until the window held no water at all and it stayed
     * submerged for good (session-6 in-world finding).
     */
    private Double sampleWaterSurface(ServerLevel world, VehicleState v) {
        int bx = (int) Math.floor(v.position.x);
        int bz = (int) Math.floor(v.position.z);
        int y0 = (int) Math.floor(v.position.y);
        for (int y = y0 + 24; y >= y0 - 24; y--) {
            BlockPos pos = new BlockPos(bx, y, bz);
            if (world.getBlockState(pos).getFluidState().is(Fluids.WATER)) {
                return (double) (y + 1);
            }
        }
        return null;
    }

    /**
     * Broadcast the vehicle snapshot (called every 2 ticks and after
     * removals). Session 3 (Team U) pipeline: the main thread only
     * CAPTURES immutable samples (cheap field copies); payload
     * construction runs on the worker pool once the fleet is large
     * enough for the sequential build to matter (measured ~0.7 ms at
     * 200 vehicles), and the finished payload is delivered from the
     * main thread on a later call. Small fleets keep the historical
     * fully synchronous path. Only one worker build is ever in flight —
     * snapshots are disposable, so a busy pool simply skips a cycle —
     * and sequence numbers guarantee a stale build can never overwrite
     * a newer delivery.
     */
    public void broadcastAll() {
        if (pendingSyncBuild != null) {
            if (!pendingSyncBuild.isDone()) {
                return; // workers still building; next call retries
            }
            VehicleSyncPayload built = pendingSyncBuild.join();
            long seq = pendingSyncSeq;
            pendingSyncBuild = null;
            if (seq > lastDeliveredSyncSeq) {
                lastDeliveredSyncSeq = seq;
                deliverSnapshot(built);
            }
        }
        List<dev.ut.network.VehicleSyncPipeline.Sample> samples =
                dev.ut.network.VehicleSyncPipeline.capture(vehicles.values());
        if (samples.size() < SYNC_ASYNC_MIN_VEHICLES) {
            lastDeliveredSyncSeq = ++syncSeq;
            deliverSnapshot(dev.ut.network.VehicleSyncPipeline.build(samples));
            return;
        }
        pendingSyncSeq = ++syncSeq;
        pendingSyncBuild = dev.ut.network.VehicleSyncPipeline.buildAsync(samples);
    }

    /** Fleet size at which snapshot building moves to the worker pool. */
    private static final int SYNC_ASYNC_MIN_VEHICLES = 32;
    /** Worker snapshot build in flight, if any (Team U pipeline). */
    private java.util.concurrent.CompletableFuture<VehicleSyncPayload> pendingSyncBuild;
    private long pendingSyncSeq;
    private long syncSeq;
    private long lastDeliveredSyncSeq;

    /** Send a built snapshot to every player who needs it (main thread). */
    private void deliverSnapshot(VehicleSyncPayload payload) {
        // Everybody is told of the vehicles in their own world only.
        Map<ResourceKey<Level>, List<ServerPlayer>> worlds = new HashMap<>();
        Set<UUID> online = new java.util.HashSet<>();
        for (ServerPlayer player : lastServerPlayers()) {
            online.add(player.getUUID());
            worlds.computeIfAbsent(player.level().dimension(), k -> new ArrayList<>()).add(player);
        }
        lastPayloads.keySet().retainAll(worlds.keySet());
        worlds.forEach((world, players) -> {
            VehicleSyncPayload here = new VehicleSyncPayload(payload.vehicles().stream().filter(e -> {
                VehicleState v = vehicles.get(e.uuid());
                return v != null && v.world == world;
            }).toList());
            VehicleSyncPayload before = lastPayloads.put(world, here);
            VehicleSyncPayload changes = before == null ? null : here.since(before);
            boolean unchanged = changes != null && changes.vehicles().isEmpty() && changes.gone().isEmpty();
            for (ServerPlayer player : players) {
                Delivered now = new Delivered(player.connection, world);
                boolean hasTheLast = now.equals(vehicleDelivered.get(player.getUUID()));
                if (unchanged && hasTheLast) continue;
                ServerPlayNetworking.send(player, changes != null && hasTheLast ? changes : here);
                vehicleDelivered.put(player.getUUID(), now);
            }
        });
        vehicleDelivered.keySet().retainAll(online);
    }

    /** What a player was told last: over which connection, and about which world. */
    private record Delivered(net.minecraft.server.network.ServerGamePacketListenerImpl over, ResourceKey<Level> world) {
    }

    private final Map<ResourceKey<Level>, VehicleSyncPayload> lastPayloads = new HashMap<>();
    private final Map<UUID, Delivered> vehicleDelivered = new HashMap<>();

    // The manager keeps the player list via a lightweight hook set in tick().
    private List<ServerPlayer> currentPlayers = List.of();

    private List<ServerPlayer> lastServerPlayers() {
        return currentPlayers;
    }

    public void setCurrentPlayers(List<ServerPlayer> players) {
        this.currentPlayers = players;
    }
}
