package dev.ut.network;

import dev.ut.UltimateTransportation;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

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
        implements CustomPacketPayload {
    public static final Type<DestinationListPayload> ID =
            new Type<>(UltimateTransportation.id("destination_list"));

    /** One point of a route polyline (world XZ; heights are not needed on the map). */
    public record RoutePoint(double x, double z) {
        public static final StreamCodec<RegistryFriendlyByteBuf, RoutePoint> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, RoutePoint::x,
                ByteBufCodecs.DOUBLE, RoutePoint::z,
                RoutePoint::new);
    }

    public record Entry(String label, double x, double y, double z, boolean parking,
                        boolean heightSensitive, List<RoutePoint> route,
                        boolean routeKnown, boolean reachable) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Entry::label,
                ByteBufCodecs.DOUBLE, Entry::x,
                ByteBufCodecs.DOUBLE, Entry::y,
                ByteBufCodecs.DOUBLE, Entry::z,
                ByteBufCodecs.BOOL, Entry::parking,
                ByteBufCodecs.BOOL, Entry::heightSensitive,
                RoutePoint.CODEC.apply(ByteBufCodecs.list()), Entry::route,
                ByteBufCodecs.BOOL, Entry::routeKnown,
                ByteBufCodecs.BOOL, Entry::reachable,
                Entry::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, DestinationListPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, DestinationListPayload::originX,
            ByteBufCodecs.DOUBLE, DestinationListPayload::originZ,
            Entry.CODEC.apply(ByteBufCodecs.list()), DestinationListPayload::destinations,
            RoutePoint.CODEC.apply(ByteBufCodecs.list()), DestinationListPayload::activeRoute,
            DestinationListPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
