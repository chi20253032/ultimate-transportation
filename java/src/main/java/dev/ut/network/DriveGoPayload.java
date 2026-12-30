package dev.ut.network;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server: the player picked a destination on the autopilot map
 * screen. The server re-validates everything (the sender must be the
 * seat-0 driver of a road vehicle, and must hold the key when locked)
 * before starting the drive, so this payload is a request, not an order.
 */
public record DriveGoPayload(String label, double x, double y, double z, boolean parking,
                             boolean heightSensitive)
        implements CustomPacketPayload {
    public static final Type<DriveGoPayload> ID = new Type<>(UltimateTransportation.id("drive_go"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DriveGoPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, DriveGoPayload::label,
            ByteBufCodecs.DOUBLE, DriveGoPayload::x,
            ByteBufCodecs.DOUBLE, DriveGoPayload::y,
            ByteBufCodecs.DOUBLE, DriveGoPayload::z,
            ByteBufCodecs.BOOL, DriveGoPayload::parking,
            ByteBufCodecs.BOOL, DriveGoPayload::heightSensitive,
            DriveGoPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
