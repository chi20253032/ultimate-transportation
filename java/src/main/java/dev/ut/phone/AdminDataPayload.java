package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.List;

/**
 * Server -> client: the whole-mod administration snapshot for the
 * smartphone's 管理 (admin) app (improvement session 3, team N) — the
 * phone counterpart of the {@code /ut admin} command (team P).
 *
 * Only operators (permission level 2+) receive real data; for anyone
 * else {@code isOp} is false and both lists are empty, so the app can
 * explain itself instead of leaking the world state. Built by
 * {@code PhoneService.buildAdminData}; the admin actions ride the
 * existing {@link PhoneActionPayload} ("admin_refresh", "admin_stop",
 * "admin_lock", "admin_remove") and are re-validated server-side.
 */
public record AdminDataPayload(boolean isOp, List<String> summary,
                               List<VehicleEntry> vehicles)
        implements CustomPayload {
    public static final Id<AdminDataPayload> ID =
            new Id<>(UltimateTransportation.id("admin_data"));

    /** One vehicle row of the admin vehicle list. */
    public record VehicleEntry(String uuid, String label, String category, String state,
                               boolean autopilot, boolean locked) {
        public static final PacketCodec<RegistryByteBuf, VehicleEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, VehicleEntry::uuid,
                PacketCodecs.STRING, VehicleEntry::label,
                PacketCodecs.STRING, VehicleEntry::category,
                PacketCodecs.STRING, VehicleEntry::state,
                PacketCodecs.BOOLEAN, VehicleEntry::autopilot,
                PacketCodecs.BOOLEAN, VehicleEntry::locked,
                VehicleEntry::new);
    }

    public static final PacketCodec<RegistryByteBuf, AdminDataPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.BOOLEAN, AdminDataPayload::isOp,
            PacketCodecs.STRING.collect(PacketCodecs.toList()), AdminDataPayload::summary,
            VehicleEntry.CODEC.collect(PacketCodecs.toList()), AdminDataPayload::vehicles,
            AdminDataPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
