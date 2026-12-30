package dev.ut.phone;

import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.TeleportRescue;
import dev.ut.vehicle.TpModeSettings;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Driverless road driving (improvement session 2, team C): moves a road
 * vehicle along a precomputed route while NOBODY sits in the driver
 * seat — taxi pickups and smartphone vehicle summons.
 *
 * The route itself comes from the existing planner:
 * {@link RoadDriveManager#planPreviews} runs the same full pre-drive
 * planning as a manned autopilot start (road network preferred,
 * left-hand offset, terrain-checked, other vehicles avoided), so a
 * remote drive is refused up front with the planner's reason when the
 * destination is unreachable. The per-tick steering mirrors the manned
 * autopilot's pure-pursuit controller and writes the same
 * throttle/brake/yaw inputs, so the vehicle's own road physics
 * (terrain following, collision stop) behave identically.
 *
 * A remote drive ends when: it arrives, the plan/replans fail, the
 * battery dies, somebody boards the vehicle, a manned autopilot drive
 * takes over, or the vehicle is removed.
 *
 * Session 4 (team A): the stuck handling now mirrors the manned
 * autopilot's escalation — replans run WITH exclusions around the
 * blocked spot (previously the identical route came back and the
 * drive looped in place forever), a reverse-out retreat follows when
 * planning from the wedged position finds nothing, and only then
 * does the drive end as unreachable. Also: the approach slowdown
 * uses horizontal remaining distance (the 3D sum added ~64 phantom
 * metres and never engaged, so taxis overshot parking targets at
 * cruise speed), the pursuit lookahead stops at sharp corners
 * (ported from the manned fix3), start() gets a planRoute second
 * chance when the preview box starves a plan, and adopted routes
 * pass RoadDriveManager.sanitizeRoute.
 */
public class RemoteDriveManager {
    public static final RemoteDriveManager INSTANCE = new RemoteDriveManager();

    /** Completion callback: success + a human-readable result message. */
    public interface Done {
        void onDone(boolean success, String message);
    }

    private static final class Drive {
        final UUID vehicleUuid;
        final UUID ownerUuid;
        final RoadDriveManager.Destination dest;
        List<Vec3> waypoints;
        int roadPointCount;
        int wpIndex;
        double stuckSeconds;
        int replans;
        // Session 4: the stuck-escalation state the manned autopilot
        // already had — banned spots for exclusion replans, and the
        // reverse-out retreat for when planning from the wedged
        // position finds nothing. Without these, a remote drive that
        // wedged its nose somewhere the centreline checker passes
        // replanned the IDENTICAL route every 4 seconds, forever:
        // the taxi neither arrived nor ever gave up.
        final Set<Long> bannedCells = new HashSet<>();
        final List<double[]> bannedDiscs = new ArrayList<>();
        final Set<Long> lastBanCells = new HashSet<>();
        int retreatTicks;
        int retreatsUsed;
        Vec3 retreatFrom;
        float retreatYaw;
        double retreatBlockSeconds;
        double distanceTravelled;
        double distanceAtStuck;
        final Done done;

        Drive(UUID vehicleUuid, UUID ownerUuid, RoadDriveManager.Destination dest,
              List<Vec3> waypoints, int roadPointCount, Done done) {
            this.vehicleUuid = vehicleUuid;
            this.ownerUuid = ownerUuid;
            this.dest = dest;
            this.waypoints = waypoints;
            this.roadPointCount = roadPointCount;
            this.done = done;
        }
    }

    // No replan cap (user instruction, 2026-11-21: remove the give-up
    // limit itself, same as RoadDriveManager). A remote drive ends
    // only when replanning itself finds no reachable route — and,
    // since session 4, only after the retreat escalation below is
    // also exhausted, exactly like the manned autopilot.

    /** Max reverse-out manoeuvres per stuck incident (a physical
     *  manoeuvre budget, NOT a replan cap — replans stay unlimited;
     *  the budget resets once the vehicle covers real ground again,
     *  mirroring RoadDriveManager's MAX_RETREATS). */
    private static final int MAX_RETREATS = 6;

    private final Map<UUID, Drive> drives = new HashMap<>();

    private RemoteDriveManager() {
    }

    public boolean isActive(UUID vehicleUuid) {
        return drives.containsKey(vehicleUuid);
    }

    /** Cancel without invoking the completion callback. */
    public void cancel(UUID vehicleUuid, boolean stopVehicle) {
        Drive d = drives.remove(vehicleUuid);
        if (d != null && stopVehicle) {
            VehicleState v = VehicleManager.INSTANCE.get(vehicleUuid);
            if (v != null) {
                v.throttle = 0;
                v.brake = 1.0;
            }
        }
    }

    /**
     * Plan the route in full, then start driving. Returns a start
     * message mirroring the manned autopilot's wording; when the plan
     * is unreachable the vehicle does not move and the message carries
     * the planner's reason.
     */
    public String start(MinecraftServer server, VehicleState v,
                        RoadDriveManager.Destination dest, UUID ownerUuid, Done done) {
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) return "自動運転を開始できません（ワールドが見つかりません）";
        if (world.dimensionType().hasCeiling()) return "ここでは自動運転を使えません（天井のある世界です）";
        if (drives.containsKey(v.uuid)) return "すでに移動中です";
        if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) return "すでに自動運転中です";
        RoadDriveManager.PlanResult plan = plan(world, v, dest);
        if (plan == null || !plan.reachable()) {
            // Session 4: second chance through planRoute before
            // refusing the pickup. planPreviews plans in a fixed
            // ±28 m box; planRoute uses the distance-scaled planning
            // margin (up to 160 m), so a destination the preview box
            // starved — a long pickup run, a wide obstacle band —
            // can still plan here. Only when both say no is the
            // drive refused, with the preview's reason.
            RoadDriveManager.PlanResult alt = RoadDriveManager.INSTANCE.planRoute(
                    world, v.position, dest, v.uuid, new RoadDriveManager.Exclusions());
            if (alt.reachable()) plan = alt;
        }
        if (plan == null || !plan.reachable()) {
            String reason = plan == null ? "ルート計算に失敗しました" : plan.failReason();
            return "到達不能です（" + reason + "）";
        }
        drives.put(v.uuid, new Drive(v.uuid, ownerUuid, dest,
                RoadDriveManager.sanitizeRoute(plan.waypoints(), dest.target()),
                plan.roadPointCount(), done));
        return "出発しました";
    }

    /** One-destination planning through the shared route planner. */
    private RoadDriveManager.PlanResult plan(ServerLevel world, VehicleState v,
                                             RoadDriveManager.Destination dest) {
        List<RoadDriveManager.PlanResult> results =
                RoadDriveManager.INSTANCE.planPreviews(world, v, List.of(dest));
        return results.isEmpty() ? null : results.get(0);
    }

    public void tick(MinecraftServer server) {
        if (drives.isEmpty()) return;
        double dt = 1.0 / 20.0;
        List<Drive> finished = new ArrayList<>();
        for (Drive d : new ArrayList<>(drives.values())) {
            VehicleState v = VehicleManager.INSTANCE.get(d.vehicleUuid);
            if (v == null) {
                finish(d, false, "車両がなくなりました");
                finished.add(d);
                continue;
            }
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"road".equals(def.category())) {
                finish(d, false, "対象車両ではありません");
                finished.add(d);
                continue;
            }
            if (!v.riders.isEmpty()) {
                // Somebody boarded: hand the vehicle over to them.
                v.throttle = 0;
                v.brake = 1.0;
                finish(d, false, "乗車されたため移動を終了しました");
                finished.add(d);
                continue;
            }
            if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
                finish(d, false, "自動運転に切り替わりました");
                finished.add(d);
                continue;
            }
            if ("battery".equals(def.powerType()) && v.energy <= 0.0) {
                v.throttle = 0;
                v.brake = 1.0;
                finish(d, false, "バッテリー切れです");
                finished.add(d);
                continue;
            }

            d.distanceTravelled += Math.abs(v.speed) * dt;

            // Session 4 retreat manoeuvre (mirrors the manned
            // autopilot): while retreatTicks > 0 the vehicle reverses
            // straight back along its own heading to un-wedge itself,
            // then replans from the backed-out position. Steering,
            // arrival and stuck logic are bypassed; the lifecycle
            // checks above (boarded, autopilot takeover, battery)
            // still apply.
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
                    if (replan(server, d, v)) {
                        d.replans++;
                    } else if (tryTeleportHop(server, d, v)) {
                        // Session 4 (team T hook): teleport mode hops
                        // past the impassable section; drive continues.
                    } else if (d.retreatsUsed >= MAX_RETREATS) {
                        finish(d, false, "障害物を避ける迂回路がなく到達できません");
                        finished.add(d);
                    }
                    // Otherwise the escalation budget remains:
                    // normal control resumes and the next stuck event
                    // escalates further instead of the drive dying here.
                }
                continue;
            }

            Vec3 wp = d.waypoints.get(d.wpIndex);
            boolean last = d.wpIndex == d.waypoints.size() - 1;
            double dx = wp.x - v.position.x;
            double dz = wp.z - v.position.z;
            double dist = Math.hypot(dx, dz);
            double remaining = dist;
            for (int i = d.wpIndex; i + 1 < d.waypoints.size(); i++) {
                // Session 4 fix: HORIZONTAL distance only — the 3D
                // Vec3d.distanceTo added the destination's absolute
                // height (~64 m of phantom distance, since every
                // intermediate waypoint carries y = 0) to "remaining"
                // for the whole drive, so the approach slowdowns
                // below (remaining < 10 / < 4) never engaged and the
                // vehicle arrived at full cruise speed, overshooting
                // the 0.45 m parking radius between ticks. Same bug
                // as fixed in RoadDriveManager's tick.
                Vec3 a = d.waypoints.get(i);
                Vec3 b = d.waypoints.get(i + 1);
                remaining += Math.hypot(b.x - a.x, b.z - a.z);
            }
            double arriveRadius = last ? (d.dest.parking() ? 0.45 : 1.5) : 2.6;
            boolean heightOk = !d.dest.heightSensitive()
                    || Math.abs(v.position.y - d.dest.target().y) <= 3.0;
            if (dist < arriveRadius && heightOk) {
                if (last) {
                    if (Math.abs(v.speed) < 0.6) {
                        v.throttle = 0;
                        v.brake = 1.0;
                        finish(d, true, "到着しました");
                        finished.add(d);
                        continue;
                    }
                    v.throttle = 0;
                    v.brake = 1.0;
                } else {
                    d.wpIndex++;
                    continue;
                }
            }

            // Pure-pursuit steering, same shape as the manned autopilot.
            double look = Math.max(3.0, Math.min(10.0, Math.abs(v.speed) * 0.9 + 2.0));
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
                v.throttle = 0;
                v.brake = 1.0;
            } else {
                double cruise = d.wpIndex < d.roadPointCount ? 9.0 : 6.5;
                double targetSpeed = cruise;
                if (remaining < 10.0) targetSpeed = Math.min(targetSpeed, 3.0);
                if (remaining < 4.0) targetSpeed = Math.min(targetSpeed, 1.3);
                if (Math.abs(err) > 25.0) targetSpeed = Math.min(targetSpeed, 3.5);
                targetSpeed = Math.min(targetSpeed, dev.ut.infra.Roadside.INSTANCE.limit(v, def));
                if (targetSpeed < 0.05) {
                    v.throttle = 0.0;
                    v.brake = 1.0;
                } else if (v.speed < targetSpeed) {
                    v.throttle = 0.75;
                    v.brake = 0.0;
                } else if (v.speed > targetSpeed + 1.0) {
                    v.throttle = 0.0;
                    v.brake = 0.5;
                } else {
                    v.throttle = 0.0;
                    v.brake = 0.0;
                }
            }

            // Stuck: throttle applied but the road physics hold the
            // vehicle (wall / water / another vehicle). Session 4
            // escalation, mirroring the manned autopilot: replan WITH
            // exclusions around the blocked spot (no retry cap); if
            // planning from the wedged position finds nothing,
            // retreat (reverse out) and replan from there; give up
            // with the reason only when all of that is exhausted.
            // Before this, the replan ran with NO exclusions, so it
            // returned the very route the vehicle was wedged on —
            // the drive looped in place forever (or, when the plan
            // from the wedged spot happened to fail, died at the
            // first obstacle with no attempt to back out).
            if (v.throttle > 0 && Math.abs(v.speed) < 0.05) {
                d.stuckSeconds += dt;
                if (d.stuckSeconds > 4.0) {
                    // Covering real ground since the last incident
                    // means this is a NEW incident: reset the
                    // escalation state, exclusions included.
                    if (d.distanceTravelled - d.distanceAtStuck > 15.0) {
                        d.replans = 0;
                        d.retreatsUsed = 0;
                        d.bannedCells.clear();
                        d.bannedDiscs.clear();
                        d.lastBanCells.clear();
                    }
                    d.distanceAtStuck = d.distanceTravelled;
                    d.stuckSeconds = 0;
                    if (replan(server, d, v)) {
                        d.replans++;
                    } else if (d.retreatsUsed < MAX_RETREATS) {
                        d.retreatsUsed++;
                        d.retreatTicks = 60;
                        d.retreatFrom = v.position;
                        d.retreatYaw = v.yaw;
                        d.retreatBlockSeconds = 0;
                        v.throttle = 0;
                        v.brake = 1.0;
                    } else if (tryTeleportHop(server, d, v)) {
                        // Session 4 (team T hook): teleport mode hops
                        // past the impassable section; drive continues.
                    } else {
                        v.throttle = 0;
                        v.brake = 1.0;
                        finish(d, false, "障害物を避ける迂回路がなく到達できません");
                        finished.add(d);
                    }
                }
            } else {
                d.stuckSeconds = 0;
            }
        }
        for (Drive d : finished) drives.remove(d.vehicleUuid);
    }

    /**
     * Session 4: exclusion replan, the same scheme as the manned
     * autopilot's tryReplan. The spot ahead of the wedged vehicle is
     * banned (a 2.0 m disc + a 7x7 road-cell batch) and the route is
     * replanned through planRoute with those exclusions; if that
     * fails, retry once without the newest disc/batch (they can
     * cover the only opening beside the obstacle). The corridor is
     * re-loaded first, as on the manned path.
     */
    /**
     * Session 4 (team T hook, wired by the integrator): autopilot
     * teleport mode for remote/taxi drives. Called only where the
     * drive is about to give up after replans and retreats are
     * exhausted, and only when the requesting player (the drive's
     * owner) enabled /ut tpmode. Teleports just past the impassable
     * section and replans from the landing; false leaves the failure
     * ending untouched.
     */
    private boolean tryTeleportHop(MinecraftServer server, Drive d, VehicleState v) {
        if (!TpModeSettings.isEnabled(d.ownerUuid)) return false;
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) return false;
        Vec3 landing = TeleportRescue.findDriveLanding(world, v, d.dest.target());
        if (landing == null) return false;
        if (!TeleportRescue.applyDriveTeleport(server, v, landing)) return false;
        d.stuckSeconds = 0;
        d.retreatsUsed = 0;
        d.bannedCells.clear();
        d.bannedDiscs.clear();
        d.lastBanCells.clear();
        if (replan(server, d, v)) {
            d.replans++;
            return true;
        }
        return false;
    }

    private boolean replan(MinecraftServer server, Drive d, VehicleState v) {
        ServerLevel world = VehicleManager.levelOf(server, v);
        if (world == null) return false;
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        double[] fwd = forwardOf(v.yaw);
        double dist = def != null ? def.length() / 2.0 + 1.5 : 3.0;
        double ox = v.position.x + fwd[0] * dist;
        double oz = v.position.z + fwd[1] * dist;
        d.bannedDiscs.add(new double[]{ox, oz, 2.0});
        int bcx = (int) Math.floor(ox), bcz = (int) Math.floor(oz);
        d.lastBanCells.clear();
        for (int bx = bcx - 3; bx <= bcx + 3; bx++) {
            for (int bz = bcz - 3; bz <= bcz + 3; bz++) {
                long key = packCell(bx, bz);
                d.bannedCells.add(key);
                d.lastBanCells.add(key);
            }
        }
        RoadDriveManager.INSTANCE.ensureCorridorLoaded(world, v.position, d.dest, v.uuid);
        RoadDriveManager.Exclusions ex = new RoadDriveManager.Exclusions();
        ex.cells.addAll(d.bannedCells);
        ex.discs.addAll(d.bannedDiscs);
        RoadDriveManager.PlanResult plan =
                RoadDriveManager.INSTANCE.planRoute(world, v.position, d.dest, v.uuid, ex);
        if (!plan.reachable() && !d.bannedDiscs.isEmpty()) {
            RoadDriveManager.Exclusions ex2 = new RoadDriveManager.Exclusions();
            ex2.cells.addAll(d.bannedCells);
            ex2.cells.removeAll(d.lastBanCells);
            ex2.discs.addAll(d.bannedDiscs.subList(0, d.bannedDiscs.size() - 1));
            RoadDriveManager.PlanResult retry =
                    RoadDriveManager.INSTANCE.planRoute(world, v.position, d.dest, v.uuid, ex2);
            if (retry.reachable()) plan = retry;
        }
        if (!plan.reachable()) return false;
        d.waypoints = RoadDriveManager.sanitizeRoute(plan.waypoints(), d.dest.target());
        d.roadPointCount = plan.roadPointCount();
        d.wpIndex = 0;
        return true;
    }

    /** RoadDriveManager's cell packing, duplicated verbatim: the
     *  exclusion cell keys must match the planner's grid keys. */
    private static long packCell(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFF_FFFFL);
    }

    private static double[] forwardOf(float yawDeg) {
        double r = Math.toRadians(yawDeg);
        return new double[]{-Math.sin(r), Math.cos(r)};
    }

    private void finish(Drive d, boolean success, String message) {
        drives.remove(d.vehicleUuid);
        if (d.done != null) d.done.onDone(success, message);
    }

    /**
     * Point `look` metres ahead of the vehicle along the remaining
     * path. Session 4: the sharp-corner stop is ported from the
     * manned autopilot (its fix3) — this copy never got it, so a
     * remote drive's pursuit arc cut across tight corners (a gate in
     * a fence, a hairpin between buildings) and swept the vehicle's
     * nose over the obstacle cell beside the opening, wedging taxis
     * exactly where the manned autopilot had already been fixed.
     */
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
                    // Sharp corner at p: aim AT the corner instead
                    // of cutting across it.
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

    private static double wrapDegrees(double deg) {
        double r = deg % 360.0;
        if (r > 180.0) r -= 360.0;
        if (r < -180.0) r += 360.0;
        return r;
    }

    /** Drop all runtime state (world stop / switch). */
    public void clear() {
        drives.clear();
    }
}
