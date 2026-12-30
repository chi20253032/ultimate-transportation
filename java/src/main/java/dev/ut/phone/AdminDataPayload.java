package dev.ut.phone;

import dev.ut.UltimateTransportation;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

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
        implements CustomPacketPayload {
    public static final Type<AdminDataPayload> ID =
            new Type<>(UltimateTransportation.id("admin_data"));

    /** One vehicle row of the admin vehicle list. */
    public record VehicleEntry(String uuid, String label, String category, String state,
                               boolean autopilot, boolean locked) {
        public static final StreamCodec<RegistryFriendlyByteBuf, VehicleEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, VehicleEntry::uuid,
                ByteBufCodecs.STRING_UTF8, VehicleEntry::label,
                ByteBufCodecs.STRING_UTF8, VehicleEntry::category,
                ByteBufCodecs.STRING_UTF8, VehicleEntry::state,
                ByteBufCodecs.BOOL, VehicleEntry::autopilot,
                ByteBufCodecs.BOOL, VehicleEntry::locked,
                VehicleEntry::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, AdminDataPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, AdminDataPayload::isOp,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), AdminDataPayload::summary,
            VehicleEntry.CODEC.apply(ByteBufCodecs.list()), AdminDataPayload::vehicles,
            AdminDataPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
