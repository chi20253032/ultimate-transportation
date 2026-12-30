package dev.ut.network;

import dev.ut.UltimateTransportation;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server -> client snapshot of the route infrastructure: trackside signal
 * aspects, station departure boards and platform doors. Pure data —
 * signals, boards and platform doors are drawn by the client renderer;
 * nothing here creates a game object in the world.
 */
public record InfraSyncPayload(List<SignalEntry> signals, List<BoardEntry> boards,
                               List<PlatformDoorEntry> platformDoors, List<CrossingEntry> crossings, List<LightEntry> lights)
        implements CustomPacketPayload {
    public static final Type<InfraSyncPayload> ID = new Type<>(UltimateTransportation.id("infra_sync"));

    /** One trackside signal. aspect: 0=GREEN, 1=YELLOW, 2=RED. */
    public record SignalEntry(double x, double y, double z, float yaw, int aspect, int blockIndex) {
        public static final StreamCodec<RegistryFriendlyByteBuf, SignalEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, SignalEntry::x,
                ByteBufCodecs.DOUBLE, SignalEntry::y,
                ByteBufCodecs.DOUBLE, SignalEntry::z,
                ByteBufCodecs.FLOAT, SignalEntry::yaw,
                ByteBufCodecs.INT, SignalEntry::aspect,
                ByteBufCodecs.INT, SignalEntry::blockIndex,
                SignalEntry::new);
    }

    /** One station departure board: world position, facing yaw, text lines. */
    public record BoardEntry(double x, double y, double z, float yaw,
                             String stationName, List<String> lines) {
        public static final StreamCodec<RegistryFriendlyByteBuf, BoardEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, BoardEntry::x,
                ByteBufCodecs.DOUBLE, BoardEntry::y,
                ByteBufCodecs.DOUBLE, BoardEntry::z,
                ByteBufCodecs.FLOAT, BoardEntry::yaw,
                ByteBufCodecs.STRING_UTF8, BoardEntry::stationName,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), BoardEntry::lines,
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
        public static final StreamCodec<RegistryFriendlyByteBuf, PlatformDoorEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, PlatformDoorEntry::x,
                ByteBufCodecs.DOUBLE, PlatformDoorEntry::y,
                ByteBufCodecs.DOUBLE, PlatformDoorEntry::z,
                ByteBufCodecs.FLOAT, PlatformDoorEntry::yaw,
                ByteBufCodecs.BOOL, PlatformDoorEntry::open,
                PlatformDoorEntry::new);
    }

    /** A level crossing: the middle of the track there, and the direction (yaw) the track runs in. */
    public record CrossingEntry(double x, double y, double z, float yaw, boolean closed) {
        public static final StreamCodec<RegistryFriendlyByteBuf, CrossingEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, CrossingEntry::x,
                ByteBufCodecs.DOUBLE, CrossingEntry::y,
                ByteBufCodecs.DOUBLE, CrossingEntry::z,
                ByteBufCodecs.FLOAT, CrossingEntry::yaw,
                ByteBufCodecs.BOOL, CrossingEntry::closed,
                CrossingEntry::new);
    }

    /** A traffic light; its lamps face {@code yaw}. aspect: 0=green, 1=yellow, 2=red. */
    public record LightEntry(double x, double y, double z, float yaw, int aspect) {
        public static final StreamCodec<RegistryFriendlyByteBuf, LightEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, LightEntry::x,
                ByteBufCodecs.DOUBLE, LightEntry::y,
                ByteBufCodecs.DOUBLE, LightEntry::z,
                ByteBufCodecs.FLOAT, LightEntry::yaw,
                ByteBufCodecs.INT, LightEntry::aspect,
                LightEntry::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, InfraSyncPayload> CODEC = StreamCodec.composite(
            SignalEntry.CODEC.apply(ByteBufCodecs.list()), InfraSyncPayload::signals,
            BoardEntry.CODEC.apply(ByteBufCodecs.list()), InfraSyncPayload::boards,
            PlatformDoorEntry.CODEC.apply(ByteBufCodecs.list()), InfraSyncPayload::platformDoors,
            CrossingEntry.CODEC.apply(ByteBufCodecs.list()), InfraSyncPayload::crossings,
            LightEntry.CODEC.apply(ByteBufCodecs.list()), InfraSyncPayload::lights,
            InfraSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
