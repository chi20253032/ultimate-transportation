package dev.ut.network;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.List;

/**
 * Server -> client snapshot of the route infrastructure: trackside signal
 * aspects, station departure boards and platform doors. Pure data —
 * signals, boards and platform doors are drawn by the client renderer;
 * nothing here creates a game object in the world.
 */
public record InfraSyncPayload(List<SignalEntry> signals, List<BoardEntry> boards,
                               List<PlatformDoorEntry> platformDoors)
        implements CustomPayload {
    public static final Id<InfraSyncPayload> ID = new Id<>(UltimateTransportation.id("infra_sync"));

    /** One trackside signal. aspect: 0=GREEN, 1=YELLOW, 2=RED. */
    public record SignalEntry(double x, double y, double z, float yaw, int aspect, int blockIndex) {
        public static final PacketCodec<RegistryByteBuf, SignalEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.DOUBLE, SignalEntry::x,
                PacketCodecs.DOUBLE, SignalEntry::y,
                PacketCodecs.DOUBLE, SignalEntry::z,
                PacketCodecs.FLOAT, SignalEntry::yaw,
                PacketCodecs.INTEGER, SignalEntry::aspect,
                PacketCodecs.INTEGER, SignalEntry::blockIndex,
                SignalEntry::new);
    }

    /** One station departure board: world position, facing yaw, text lines. */
    public record BoardEntry(double x, double y, double z, float yaw,
                             String stationName, List<String> lines) {
        public static final PacketCodec<RegistryByteBuf, BoardEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.DOUBLE, BoardEntry::x,
                PacketCodecs.DOUBLE, BoardEntry::y,
                PacketCodecs.DOUBLE, BoardEntry::z,
                PacketCodecs.FLOAT, BoardEntry::yaw,
                PacketCodecs.STRING, BoardEntry::stationName,
                PacketCodecs.STRING.collect(PacketCodecs.toList()), BoardEntry::lines,
                BoardEntry::new);
    }

    /**
     * One platform-door unit at a built station: world position of the
     * unit centre (base at platform-top level), yaw (local +Z = direction
     * of travel, local +X = platform side), and whether the doors should
     * be open (a train is dwelling at this station with its doors open).
     * The client animates the sliding panels toward this state.
     */
    public record PlatformDoorEntry(double x, double y, double z, float yaw, boolean open) {
        public static final PacketCodec<RegistryByteBuf, PlatformDoorEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.DOUBLE, PlatformDoorEntry::x,
                PacketCodecs.DOUBLE, PlatformDoorEntry::y,
                PacketCodecs.DOUBLE, PlatformDoorEntry::z,
                PacketCodecs.FLOAT, PlatformDoorEntry::yaw,
                PacketCodecs.BOOLEAN, PlatformDoorEntry::open,
                PlatformDoorEntry::new);
    }

    public static final PacketCodec<RegistryByteBuf, InfraSyncPayload> CODEC = PacketCodec.tuple(
            SignalEntry.CODEC.collect(PacketCodecs.toList()), InfraSyncPayload::signals,
            BoardEntry.CODEC.collect(PacketCodecs.toList()), InfraSyncPayload::boards,
            PlatformDoorEntry.CODEC.collect(PacketCodecs.toList()), InfraSyncPayload::platformDoors,
            InfraSyncPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
