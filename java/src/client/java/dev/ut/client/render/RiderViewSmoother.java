package dev.ut.client.render;

import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.vehicle.VehicleDefinition;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;

/**
 * Rider view smoothing (improvement session item 18).
 *
 * The server glues a seated player to the seat with a teleport every
 * tick (20 Hz), while vehicles render interpolated between the 10 Hz
 * sync snapshots. Without this, the rider's camera steps at the raw
 * follow rate against a smoothly moving vehicle. Once per frame —
 * invoked from the GameRenderer mixin before render-state extraction,
 * so both the camera and the player model use it — when the local
 * player is seated, their client-side position is placed on the seat
 * computed from the SAME interpolated transform the renderer uses, so
 * camera and vehicle move together smoothly.
 *
 * This is a client-side visual placement only: the server keeps full
 * authority (its per-tick teleport re-anchors the player at tick
 * rate), and it applies only while seated — standing players (item 6)
 * walk with their own real movement and are never overridden.
 */
public final class RiderViewSmoother {
    private static final Map<String, VehicleDefinition> DEFS = new HashMap<>();

    static {
        for (VehicleDefinition d : VehicleDefinition.builtins()) DEFS.put(d.id(), d);
    }

    private RiderViewSmoother() {
    }

    public static void apply() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        // Session 2: advance the store's smoothed playback clock once
        // per frame, before anything reads an interpolated entry for
        // this frame (vehicles render after this hook in the same
        // frame). Runs even when nobody is seated — the clock drives
        // ALL vehicle rendering, not just the rider's own vehicle.
        ClientVehicleStore.INSTANCE.advanceFrameClock();
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) return;
        String me = player.getUuid().toString();
        for (VehicleSyncPayload.Entry raw : ClientVehicleStore.INSTANCE.all()) {
            int idx = raw.riders().indexOf(me);
            if (idx < 0) continue;
            if (idx >= raw.riderSeats().size()) return;
            int seatIndex = raw.riderSeats().get(idx);
            VehicleDefinition def = DEFS.get(raw.definitionId());
            if (def == null || seatIndex < 0 || seatIndex >= def.seats().size()) return;
            VehicleSyncPayload.Entry e = ClientVehicleStore.INSTANCE.interpolated(raw);
            Vec3d seat = seatWorldPosition(e, def, seatIndex);
            player.setPosition(seat);
            // Pin the render-interpolation origin to the same point so
            // the lerped render position is exactly the seat.
            player.resetPosition();
            return;
        }
    }

    /**
     * The eye height the local player should use while seated in a UT
     * vehicle (improvement session 2, low-ceiling fix), or null when
     * they are not seated (standing players and non-riders keep the
     * vanilla 1.62).
     *
     * A seated player's camera sits at seat + eye height. The vanilla
     * standing eye height (1.62) puts the camera at seat + 1.62, which
     * is ABOVE the roof of a low vehicle — the city car's ceiling
     * liner sat at ~1.35 and its roof at ~1.44, while its driver's
     * camera was at 0.5 + 1.62 = 2.12, outside the car entirely. The
     * sitting eye height is
     * therefore derived from the vehicle's own geometry: enough to
     * see over the dashboard, but always ~0.30 below the vehicle's
     * roof line. For every tall vehicle (bus, truck, trains, ferry)
     * the result stays at the vanilla 1.62 and nothing changes; only
     * genuinely low cabins (city car, small plane) are lowered.
     * Consumed by the Entity eye-height mixin, local player only.
     */
    public static Float sittingEyeHeight(ClientPlayerEntity player) {
        String me = player.getUuid().toString();
        for (VehicleSyncPayload.Entry raw : ClientVehicleStore.INSTANCE.all()) {
            int idx = raw.riders().indexOf(me);
            if (idx < 0) continue;
            if (idx >= raw.riderSeats().size()) return null;
            int seatIndex = raw.riderSeats().get(idx);
            VehicleDefinition def = DEFS.get(raw.definitionId());
            if (def == null || seatIndex < 0 || seatIndex >= def.seats().size()) return null;
            double seatY = def.seats().get(seatIndex).y();
            double h = def.height() - seatY - 0.30;
            return (float) Math.max(0.85, Math.min(1.62, h));
        }
        return null;
    }

    /** Mirror of VehicleState.seatWorldPosition on a synced entry. */
    private static Vec3d seatWorldPosition(VehicleSyncPayload.Entry e,
                                           VehicleDefinition def, int seatIndex) {
        VehicleDefinition.Seat seat = def.seats().get(seatIndex);
        double sx = seat.x(), sy = seat.y(), sz = seat.z();
        if ("road".equals(def.category()) && e.pitch() != 0f) {
            double pr = Math.toRadians(e.pitch());
            double cosP = Math.cos(pr), sinP = Math.sin(pr);
            double ny = sy * cosP + sz * sinP;
            double nz = -sy * sinP + sz * cosP;
            sy = ny;
            sz = nz;
        }
        double rad = Math.toRadians(e.yaw());
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double rx = sx * cos - sz * sin;
        double rz = sx * sin + sz * cos;
        return new Vec3d(e.x() + rx, e.y() + sy, e.z() + rz);
    }
}
