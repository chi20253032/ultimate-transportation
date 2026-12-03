package dev.ut.network;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.List;

/**
 * Server -> client: the destination list for the road autopilot map
 * screen, computed by /ut drive menu. Pure data (labels + coordinates);
 * the client draws a top-down schematic from it. Origin is the vehicle
 * position the list was computed for.
 *
 * Each entry also carries the precomputed route to that destination
 * (item 12): the polyline the autopilot would follow, whether a route
 * preview was computed at all (routeKnown), and whether the destination
 * is reachable. activeRoute is the remaining route of the drive already
 * in progress, when the menu is opened mid-drive.
 */
public record DestinationListPayload(double originX, double originZ, List<Entry> destinations,
                                     List<RoutePoint> activeRoute)
        implements CustomPayload {
    public static final Id<DestinationListPayload> ID =
            new Id<>(UltimateTransportation.id("destination_list"));

    /** One point of a route polyline (world XZ; heights are not needed on the map). */
    public record RoutePoint(double x, double z) {
        public static final PacketCodec<RegistryByteBuf, RoutePoint> CODEC = PacketCodec.tuple(
                PacketCodecs.DOUBLE, RoutePoint::x,
                PacketCodecs.DOUBLE, RoutePoint::z,
                RoutePoint::new);
    }

    public record Entry(String label, double x, double y, double z, boolean parking,
                        boolean heightSensitive, List<RoutePoint> route,
                        boolean routeKnown, boolean reachable) {
        public static final PacketCodec<RegistryByteBuf, Entry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, Entry::label,
                PacketCodecs.DOUBLE, Entry::x,
                PacketCodecs.DOUBLE, Entry::y,
                PacketCodecs.DOUBLE, Entry::z,
                PacketCodecs.BOOLEAN, Entry::parking,
                PacketCodecs.BOOLEAN, Entry::heightSensitive,
                RoutePoint.CODEC.collect(PacketCodecs.toList()), Entry::route,
                PacketCodecs.BOOLEAN, Entry::routeKnown,
                PacketCodecs.BOOLEAN, Entry::reachable,
                Entry::new);
    }

    public static final PacketCodec<RegistryByteBuf, DestinationListPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.DOUBLE, DestinationListPayload::originX,
            PacketCodecs.DOUBLE, DestinationListPayload::originZ,
            Entry.CODEC.collect(PacketCodecs.toList()), DestinationListPayload::destinations,
            RoutePoint.CODEC.collect(PacketCodecs.toList()), DestinationListPayload::activeRoute,
            DestinationListPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
