package dev.ut.vehicle;

import dev.ut.road.RoadDriveManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Who sat where when they left the game, and where their car was driving by itself. Coming back, they sit in the
 * same seat again and the journey goes on, unless the vehicle has gone away without them.
 */
public final class RideMemory {
    private record Ride(UUID vehicle, int seat, RoadDriveManager.Destination goal) {
    }

    private static final Map<UUID, Ride> RIDES = new HashMap<>();
    private static final double NEAR = 48;

    private RideMemory() {
    }

    public static void clear() {
        RIDES.clear();
    }

    /** Called when a player leaves, while they still sit in their seat. */
    public static void leave(ServerPlayer player) {
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (v == null) {
            RIDES.remove(player.getUUID());
        } else {
            RIDES.put(player.getUUID(), new Ride(v.uuid, v.riders.get(player.getUUID()), RoadDriveManager.INSTANCE.destinationOf(v.uuid)));
        }
        VehicleManager.INSTANCE.markDirty();
    }

    /** Called when a player is back in the world. */
    public static void join(MinecraftServer server, ServerPlayer player) {
        Ride ride = RIDES.remove(player.getUUID());
        if (ride == null) return;
        VehicleManager.INSTANCE.markDirty();
        VehicleState v = VehicleManager.INSTANCE.get(ride.vehicle);
        if (v == null || v.world != player.level().dimension() || v.position.distanceTo(player.position()) > NEAR || v.riders.containsValue(ride.seat)) return;
        if (VehicleManager.INSTANCE.board(player, v, ride.seat) != null) return;
        if (ride.goal == null || ride.seat != 0) return;
        player.sendSystemMessage(Component.literal("前回の続きを走ります。" + RoadDriveManager.INSTANCE.startDrive(server, player, v, ride.goal)));
    }

    static ListTag save() {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Ride> e : RIDES.entrySet()) {
            Ride ride = e.getValue();
            CompoundTag c = new CompoundTag();
            c.store("player", UUIDUtil.CODEC, e.getKey());
            c.store("vehicle", UUIDUtil.CODEC, ride.vehicle);
            c.putInt("seat", ride.seat);
            if (ride.goal != null) {
                c.putString("goal", ride.goal.label());
                c.putDouble("x", ride.goal.target().x);
                c.putDouble("y", ride.goal.target().y);
                c.putDouble("z", ride.goal.target().z);
                c.putBoolean("parking", ride.goal.parking());
                c.putBoolean("level", ride.goal.heightSensitive());
            }
            list.add(c);
        }
        return list;
    }

    static void load(ListTag list) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompoundOrEmpty(i);
            UUID player = c.read("player", UUIDUtil.CODEC).orElse(null), vehicle = c.read("vehicle", UUIDUtil.CODEC).orElse(null);
            if (player == null || vehicle == null) continue;
            RoadDriveManager.Destination goal = c.contains("goal") ? new RoadDriveManager.Destination(c.getStringOr("goal", ""),
                    new Vec3(c.getDoubleOr("x", 0), c.getDoubleOr("y", 64), c.getDoubleOr("z", 0)),
                    c.getBooleanOr("parking", false), c.getBooleanOr("level", false)) : null;
            RIDES.put(player, new Ride(vehicle, c.getIntOr("seat", 0), goal));
        }
    }
}
