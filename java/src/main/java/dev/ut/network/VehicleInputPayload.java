package dev.ut.network;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.UUID;

/** Client -> server driving input for the vehicle the player is riding. */
public record VehicleInputPayload(String vehicleUuid, double throttle, double brake,
                                  boolean toggleDoors, boolean toggleLights, float steerYawDelta)
        implements CustomPayload {
    public static final Id<VehicleInputPayload> ID = new Id<>(UltimateTransportation.id("vehicle_input"));

    public static final PacketCodec<RegistryByteBuf, VehicleInputPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, VehicleInputPayload::vehicleUuid,
            PacketCodecs.DOUBLE, VehicleInputPayload::throttle,
            PacketCodecs.DOUBLE, VehicleInputPayload::brake,
            PacketCodecs.BOOLEAN, VehicleInputPayload::toggleDoors,
            PacketCodecs.BOOLEAN, VehicleInputPayload::toggleLights,
            PacketCodecs.FLOAT, VehicleInputPayload::steerYawDelta,
            VehicleInputPayload::new);

    public UUID vehicleUuidParsed() {
        return UUID.fromString(vehicleUuid);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
