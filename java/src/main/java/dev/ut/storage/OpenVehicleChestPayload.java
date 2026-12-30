package dev.ut.storage;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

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
public record OpenVehicleChestPayload(String vehicleUuid) implements CustomPayload {
    public static final Id<OpenVehicleChestPayload> ID =
            new Id<>(UltimateTransportation.id("vehicle_chest_open"));

    public static final PacketCodec<RegistryByteBuf, OpenVehicleChestPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, OpenVehicleChestPayload::vehicleUuid,
            OpenVehicleChestPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
