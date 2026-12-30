package dev.ut.phone;

import dev.ut.UltimateTransportation;
import dev.ut.network.DestinationListPayload;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.List;

/**
 * Server -> client: one car-navigation snapshot (improvement session 3,
 * team N; strengthened in session 4). Built by {@link NaviService} from
 * the road autopilot's public API only; the client (web navi page or
 * the vanilla fallback navi screen) is a pure view of it.
 *
 *  - driving: the vehicle is currently on a road-autopilot drive.
 *  - driveState: "driving" while a drive runs; after a drive ends it
 *    stays "arrived" (the vehicle reached its target) or "ended"
 *    (stopped short) until the next drive starts, so the arrival
 *    announcement does not flash past in a single snapshot; "idle"
 *    when no drive has run yet.
 *  - rerouted: true only on the snapshot right after the autopilot's
 *    remaining route visibly changed (a replan happened).
 *  - destLabel / remainingM / etaSec: the live guidance figures for
 *    that drive (destLabel falls back to the target coordinates for
 *    drives started outside the navi). remainingM is measured ALONG
 *    the remaining route polyline; etaSec is based on the driver's
 *    recent average speed (EMA), not a fixed assumption.
 *  - nextTurn / nextTurnM: the next real turn of the route geometry
 *    (bearing change at a route vertex) and the along-route distance
 *    to it. thenTurn / thenTurnM: the instruction after that (or
 *    "到着" with thenTurnM = remaining distance), "" when the next
 *    instruction is already the arrival.
 *  - route: the REMAINING route polyline (XZ), vehicle first excluded;
 *    the client's mini-map draws it from the vehicle marker.
 *    turnRouteIndex / thenRouteIndex index into this list and mark
 *    the next / following turn points (-1 when there is none).
 *  - destinations: destination candidates with plan previews; only
 *    filled when {@code listIncluded} (answers to "open"/"list"/"fav"),
 *    because computing previews costs a road scan + plans. Entries
 *    carry the planner's failure reason when unreachable, plus
 *    favourite / recent markers (favourites first, then recents,
 *    then the freshly computed candidates).
 *  - message: a one-line outcome of the last navi action for this
 *    player (start result, refusal reason, ...), "" when none.
 */
public record NaviDataPayload(String vehicleUuid, String definitionId, int speedKmh,
                              boolean driving, String destLabel, int remainingM, int etaSec,
                              String nextTurn, int nextTurnM,
                              List<DestinationListPayload.RoutePoint> route,
                              double vehicleX, double vehicleZ, int yaw,
                              List<Dest> destinations, boolean listIncluded,
                              String message,
                              String thenTurn, int thenTurnM,
                              int turnRouteIndex, int thenRouteIndex,
                              String driveState, boolean rerouted)
        implements CustomPayload {
    public static final Id<NaviDataPayload> ID =
            new Id<>(UltimateTransportation.id("navi_data"));

    /** One destination candidate for the navi picker. */
    public record Dest(String label, double x, double y, double z, boolean parking,
                       boolean heightSensitive, boolean reachable, boolean routeKnown,
                       int distanceM, String failReason, boolean favorite, boolean recent) {
        // Hand-written codec (like the outer payload): 12 components
        // are past what this codebase relies on PacketCodec.tuple for.
        public static final PacketCodec<RegistryByteBuf, Dest> CODEC = PacketCodec.of(
                (value, buf) -> {
                    PacketCodecs.STRING.encode(buf, value.label());
                    PacketCodecs.DOUBLE.encode(buf, value.x());
                    PacketCodecs.DOUBLE.encode(buf, value.y());
                    PacketCodecs.DOUBLE.encode(buf, value.z());
                    PacketCodecs.BOOLEAN.encode(buf, value.parking());
                    PacketCodecs.BOOLEAN.encode(buf, value.heightSensitive());
                    PacketCodecs.BOOLEAN.encode(buf, value.reachable());
                    PacketCodecs.BOOLEAN.encode(buf, value.routeKnown());
                    PacketCodecs.INTEGER.encode(buf, value.distanceM());
                    PacketCodecs.STRING.encode(buf, value.failReason());
                    PacketCodecs.BOOLEAN.encode(buf, value.favorite());
                    PacketCodecs.BOOLEAN.encode(buf, value.recent());
                },
                buf -> new Dest(
                        PacketCodecs.STRING.decode(buf),
                        PacketCodecs.DOUBLE.decode(buf),
                        PacketCodecs.DOUBLE.decode(buf),
                        PacketCodecs.DOUBLE.decode(buf),
                        PacketCodecs.BOOLEAN.decode(buf),
                        PacketCodecs.BOOLEAN.decode(buf),
                        PacketCodecs.BOOLEAN.decode(buf),
                        PacketCodecs.BOOLEAN.decode(buf),
                        PacketCodecs.INTEGER.decode(buf),
                        PacketCodecs.STRING.decode(buf),
                        PacketCodecs.BOOLEAN.decode(buf),
                        PacketCodecs.BOOLEAN.decode(buf)));
    }

    // Hand-written codec: the component count exceeds PacketCodec.tuple's
    // arity, so the fields are written in declaration order instead.
    private static final PacketCodec<RegistryByteBuf, List<DestinationListPayload.RoutePoint>>
            ROUTE_CODEC = DestinationListPayload.RoutePoint.CODEC.collect(PacketCodecs.toList());
    private static final PacketCodec<RegistryByteBuf, List<Dest>>
            DESTS_CODEC = Dest.CODEC.collect(PacketCodecs.toList());

    public static final PacketCodec<RegistryByteBuf, NaviDataPayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                PacketCodecs.STRING.encode(buf, value.vehicleUuid());
                PacketCodecs.STRING.encode(buf, value.definitionId());
                PacketCodecs.INTEGER.encode(buf, value.speedKmh());
                PacketCodecs.BOOLEAN.encode(buf, value.driving());
                PacketCodecs.STRING.encode(buf, value.destLabel());
                PacketCodecs.INTEGER.encode(buf, value.remainingM());
                PacketCodecs.INTEGER.encode(buf, value.etaSec());
                PacketCodecs.STRING.encode(buf, value.nextTurn());
                PacketCodecs.INTEGER.encode(buf, value.nextTurnM());
                ROUTE_CODEC.encode(buf, value.route());
                PacketCodecs.DOUBLE.encode(buf, value.vehicleX());
                PacketCodecs.DOUBLE.encode(buf, value.vehicleZ());
                PacketCodecs.INTEGER.encode(buf, value.yaw());
                DESTS_CODEC.encode(buf, value.destinations());
                PacketCodecs.BOOLEAN.encode(buf, value.listIncluded());
                PacketCodecs.STRING.encode(buf, value.message());
                PacketCodecs.STRING.encode(buf, value.thenTurn());
                PacketCodecs.INTEGER.encode(buf, value.thenTurnM());
                PacketCodecs.INTEGER.encode(buf, value.turnRouteIndex());
                PacketCodecs.INTEGER.encode(buf, value.thenRouteIndex());
                PacketCodecs.STRING.encode(buf, value.driveState());
                PacketCodecs.BOOLEAN.encode(buf, value.rerouted());
            },
            buf -> new NaviDataPayload(
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    PacketCodecs.BOOLEAN.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    ROUTE_CODEC.decode(buf),
                    PacketCodecs.DOUBLE.decode(buf),
                    PacketCodecs.DOUBLE.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    DESTS_CODEC.decode(buf),
                    PacketCodecs.BOOLEAN.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    PacketCodecs.INTEGER.decode(buf),
                    PacketCodecs.STRING.decode(buf),
                    PacketCodecs.BOOLEAN.decode(buf)));

    /** The empty snapshot used when the player is not aboard a road vehicle. */
    public static NaviDataPayload empty(String message) {
        return new NaviDataPayload("", "", 0, false, "", 0, 0, "", 0,
                List.of(), 0, 0, 0, List.of(), false, message,
                "", 0, -1, -1, "idle", false);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
