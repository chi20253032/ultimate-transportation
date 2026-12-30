package dev.ut.storage;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server: "open the storage of this vehicle"
 * (improvement session 4, team C).
 *
 * Sent by the chest key (default C). The vehicle UUID is only a hint —
 * the vehicle the player is aboard, or the nearest one in reach, as
 * resolved by the client from the synced snapshots. The server
 * re-validates everything in {@link VehicleChestService}: the vehicle
 * must exist, the sender must be riding it (any seat, seated or
 * standing) or within reach of it, and a locked road vehicle refuses
 * anyone not holding its key — the same rule as boarding.
 */
public record OpenVehicleChestPayload(String vehicleUuid) implements CustomPacketPayload {
    public static final Type<OpenVehicleChestPayload> ID =
            new Type<>(UltimateTransportation.id("vehicle_chest_open"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenVehicleChestPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, OpenVehicleChestPayload::vehicleUuid,
            OpenVehicleChestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
