package dev.ut.vehicle;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

/**
 * Teleport utilities for the autopilot teleport mode (improvement
 * session 4, Team T). This is the ONLY entry point the drive managers
 * (RoadDriveManager / RemoteDriveManager, Team A) need; the actual
 * search lives in {@link VehicleManager} so the landing validation is
 * literally the same code the buried-vehicle push-out recovery uses —
 * one sampling rule everywhere, no divergent second implementation.
 *
 * Contract for callers (see reports/session4-teleport.md for the full
 * hook specification):
 * <ul>
 *   <li>Call ONLY after planning escalation is exhausted (replans,
 *       retreats and the destination fallback all failed) and ONLY
 *       when the requesting player has teleport mode ON
 *       ({@link TpModeSettings#isEnabled}).</li>
 *   <li>{@link #findDriveLanding} returns a landing point just past
 *       the impassable section, biased toward the destination, or
 *       null when no sane landing exists within
 *       {@link #MAX_DRIVE_TELEPORT_DISTANCE}.</li>
 *   <li>After a successful {@link #applyDriveTeleport}, the drive
 *       must replan from the landing point (the old waypoints lead
 *       into the blockage) and reset its stuck bookkeeping.</li>
 * </ul>
 *
 * Teleporting a vehicle moves only its server-side data (position /
 * speed); riders and standing players follow through the normal
 * rider-follow on the next tick. No entity is involved, as everywhere
 * in this mod.
 */
public final class TeleportRescue {

    /**
     * Maximum horizontal distance (m) a drive teleport may jump. Long
     * enough to clear a collapsed bridge, a walled-off district or a
     * terrain-edit crater; short enough that a "teleport" can never
     * become a substitute for driving the route. The landing must also
     * end up strictly closer to the destination than the vehicle is
     * now, so a jump sideways or backwards is impossible.
     */
    public static final double MAX_DRIVE_TELEPORT_DISTANCE = 48.0;

    private TeleportRescue() {
    }

    /**
     * Compute a safe teleport landing just past the impassable section
     * ahead of {@code v}, biased toward {@code destination}.
     *
     * @return the landing point (vehicle-base position, same semantics
     *         as {@link VehicleState#position}), or null when no
     *         candidate passed the sanity checks: footprint fits with
     *         no blocks inside the body, no other vehicle there, a
     *         solid ground below for road vehicles, chunk loaded,
     *         within {@link #MAX_DRIVE_TELEPORT_DISTANCE}, and strictly
     *         closer to the destination than the current position.
     */
    public static Vec3d findDriveLanding(ServerWorld world, VehicleState v, Vec3d destination) {
        if (world == null || v == null || destination == null) return null;
        return VehicleManager.INSTANCE.findTeleportLanding(world, v, destination,
                MAX_DRIVE_TELEPORT_DISTANCE);
    }

    /**
     * Move {@code v} to {@code landing}: position is replaced, speed /
     * throttle are zeroed and the brake is applied, and the riders are
     * notified through the manager's existing aboard-notification
     * path. Returns false (and moves nothing) when the landing fails a
     * final revalidation, so a stale candidate can never drop a
     * vehicle into a wall.
     */
    public static boolean applyDriveTeleport(MinecraftServer server, VehicleState v, Vec3d landing) {
        if (server == null || v == null || landing == null) return false;
        return VehicleManager.INSTANCE.applyTeleport(server, v, landing,
                "自動運転テレポートモード: 通行できない区間をテレポートで通過しました。");
    }
}
