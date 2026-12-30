package dev.ut.network;

import dev.ut.UltimateTransportation;
import dev.ut.infra.InfraManager;
import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * Server -> client: the vehicles (pure data, no entities). Either all of them, or, for somebody who has the ones
 * before, only those that changed and the ones that are gone: a parked fleet costs nothing while one car drives.
 */
public record VehicleSyncPayload(boolean full, List<Entry> vehicles, List<UUID> gone) implements CustomPacketPayload {
    public VehicleSyncPayload(List<Entry> vehicles) {
        this(true, vehicles, List.of());
    }

    /** What to tell somebody who already has {@code before}, a full snapshot. This one has to be full as well. */
    public VehicleSyncPayload since(VehicleSyncPayload before) {
        Map<UUID, Entry> had = new java.util.HashMap<>(before.vehicles.size() * 2);
        for (Entry e : before.vehicles) had.put(e.uuid(), e);
        List<Entry> changed = new ArrayList<>();
        for (Entry e : vehicles) if (!e.equals(had.remove(e.uuid()))) changed.add(e);
        return new VehicleSyncPayload(false, changed, List.copyOf(had.keySet()));
    }

    public static final Type<VehicleSyncPayload> ID = new Type<>(UltimateTransportation.id("vehicle_sync"));

    /**
     * One vehicle in the snapshot.
     *
     * Improvement session additions (items 3/5/6/18): {@code autopilot}
     * tells the client the vehicle is currently driven by an autopilot
     * (rail infra autopilot or road autopilot), so the control screen
     * can disable its manual driving buttons; {@code riders} lists the
     * UUIDs of players SEATED in this vehicle with {@code riderSeats}
     * as the parallel seat indices (drives the client-side sitting pose
     * and the rider-view smoothing); {@code standing} lists the UUIDs
     * of players standing / walking inside it. UUID lists hold strings.
     */
    public record Entry(UUID uuid, String definitionId, double x, double y, double z,
                        float yaw, float pitch, double speed, boolean doorsOpen, boolean lightsOn,
                        double energy, boolean locked,
                        boolean autopilot, List<String> riders, List<Integer> riderSeats,
                        List<String> standing, int paint, String sign) {
        /** The same vehicle at another speed, for drawing what moves with it. */
        public Entry withSpeed(double other) {
            return new Entry(uuid, definitionId, x, y, z, yaw, pitch, other, doorsOpen, lightsOn, energy, locked,
                    autopilot, riders, riderSeats, standing, paint, sign);
        }

        // Hand-written codec (the field count outgrew the tuple helpers);
        // encode/decode orders must stay identical.
        //
        // Session 3 (Team U) wire compaction: UUIDs travel as 16-byte
        // binary (writeUuid) instead of 37-byte strings, and the rider
        // seat index travels with its rider as a varint under one shared
        // count — riders/riderSeats are parallel lists by construction.
        // The Entry record itself is unchanged, so every consumer
        // (client store, renderer, screens) sees the same data.
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.ofMember(
                (e, buf) -> {
                    buf.writeUUID(e.uuid());
                    buf.writeUtf(e.definitionId());
                    buf.writeDouble(e.x());
                    buf.writeDouble(e.y());
                    buf.writeDouble(e.z());
                    buf.writeFloat(e.yaw());
                    buf.writeFloat(e.pitch());
                    buf.writeDouble(e.speed());
                    buf.writeBoolean(e.doorsOpen());
                    buf.writeBoolean(e.lightsOn());
                    buf.writeDouble(e.energy());
                    buf.writeBoolean(e.locked());
                    buf.writeBoolean(e.autopilot());
                    int rn = Math.min(e.riders().size(), e.riderSeats().size());
                    buf.writeVarInt(rn);
                    for (int i = 0; i < rn; i++) {
                        buf.writeUUID(UUID.fromString(e.riders().get(i)));
                        buf.writeVarInt(e.riderSeats().get(i));
                    }
                    buf.writeVarInt(e.standing().size());
                    for (String s : e.standing()) buf.writeUUID(UUID.fromString(s));
                    buf.writeInt(e.paint());
                    buf.writeUtf(e.sign());
                },
                buf -> {
                    UUID uuid = buf.readUUID();
                    String defId = buf.readUtf();
                    double x = buf.readDouble();
                    double y = buf.readDouble();
                    double z = buf.readDouble();
                    float yaw = buf.readFloat();
                    float pitch = buf.readFloat();
                    double speed = buf.readDouble();
                    boolean doors = buf.readBoolean();
                    boolean lights = buf.readBoolean();
                    double energy = buf.readDouble();
                    boolean locked = buf.readBoolean();
                    boolean autopilot = buf.readBoolean();
                    int rn = buf.readVarInt();
                    List<String> riders = new ArrayList<>(rn);
                    List<Integer> riderSeats = new ArrayList<>(rn);
                    for (int i = 0; i < rn; i++) {
                        riders.add(buf.readUUID().toString());
                        riderSeats.add(buf.readVarInt());
                    }
                    int tn = buf.readVarInt();
                    List<String> standing = new ArrayList<>(tn);
                    for (int i = 0; i < tn; i++) standing.add(buf.readUUID().toString());
                    return new Entry(uuid, defId, x, y, z, yaw, pitch, speed, doors, lights,
                            energy, locked, autopilot, riders, riderSeats, standing, buf.readInt(), buf.readUtf());
                });
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, VehicleSyncPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, VehicleSyncPayload::full,
            Entry.CODEC.apply(ByteBufCodecs.list()), VehicleSyncPayload::vehicles,
            net.minecraft.core.UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()), VehicleSyncPayload::gone,
            VehicleSyncPayload::new);

    /**
     * Full snapshot from live states (main thread). Session 3 (Team U):
     * the work is delegated to {@link VehicleSyncPipeline} — capture on
     * this thread, sequential build — so this method and the async
     * pipeline used by VehicleManager.broadcastAll share one code path
     * and can never diverge.
     */
    public static VehicleSyncPayload snapshot(Collection<VehicleState> states) {
        return VehicleSyncPipeline.build(VehicleSyncPipeline.capture(states));
    }

    public Vec3 posOf(Entry e) {
        return new Vec3(e.x(), e.y(), e.z());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
