package dev.ut.network;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Client -> server: the player picked a destination on the autopilot map
 * screen. The server re-validates everything (the sender must be the
 * seat-0 driver of a road vehicle, and must hold the key when locked)
 * before starting the drive, so this payload is a request, not an order.
 */
public record DriveGoPayload(String label, double x, double y, double z, boolean parking,
                             boolean heightSensitive)
        implements CustomPayload {
    public static final Id<DriveGoPayload> ID = new Id<>(UltimateTransportation.id("drive_go"));

    public static final PacketCodec<RegistryByteBuf, DriveGoPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, DriveGoPayload::label,
            PacketCodecs.DOUBLE, DriveGoPayload::x,
            PacketCodecs.DOUBLE, DriveGoPayload::y,
            PacketCodecs.DOUBLE, DriveGoPayload::z,
            PacketCodecs.BOOLEAN, DriveGoPayload::parking,
            PacketCodecs.BOOLEAN, DriveGoPayload::heightSensitive,
            DriveGoPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
