package dev.ut.network;

import dev.ut.UltimateTransportation;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client -> server driving input for the vehicle the player is riding. */
public record VehicleInputPayload(String vehicleUuid, double throttle, double brake,
                                  boolean toggleDoors, boolean toggleLights, float steerYawDelta, float lift)
        implements CustomPacketPayload {
    public static final Type<VehicleInputPayload> ID = new Type<>(UltimateTransportation.id("vehicle_input"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VehicleInputPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, VehicleInputPayload::vehicleUuid,
            ByteBufCodecs.DOUBLE, VehicleInputPayload::throttle,
            ByteBufCodecs.DOUBLE, VehicleInputPayload::brake,
            ByteBufCodecs.BOOL, VehicleInputPayload::toggleDoors,
            ByteBufCodecs.BOOL, VehicleInputPayload::toggleLights,
            ByteBufCodecs.FLOAT, VehicleInputPayload::steerYawDelta,
            ByteBufCodecs.FLOAT, VehicleInputPayload::lift,
            VehicleInputPayload::new);

    public UUID vehicleUuidParsed() {
        return UUID.fromString(vehicleUuid);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
