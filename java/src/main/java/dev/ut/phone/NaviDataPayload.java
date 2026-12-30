package dev.ut.phone;

import dev.ut.UltimateTransportation;
import dev.ut.network.DestinationListPayload;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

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
        implements CustomPacketPayload {
    public static final Type<NaviDataPayload> ID =
            new Type<>(UltimateTransportation.id("navi_data"));

    /** One destination candidate for the navi picker. */
    public record Dest(String label, double x, double y, double z, boolean parking,
                       boolean heightSensitive, boolean reachable, boolean routeKnown,
                       int distanceM, String failReason, boolean favorite, boolean recent) {
        // Hand-written codec (like the outer payload): 12 components
        // are past what this codebase relies on PacketCodec.tuple for.
        public static final StreamCodec<RegistryFriendlyByteBuf, Dest> CODEC = StreamCodec.ofMember(
                (value, buf) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buf, value.label());
                    ByteBufCodecs.DOUBLE.encode(buf, value.x());
                    ByteBufCodecs.DOUBLE.encode(buf, value.y());
                    ByteBufCodecs.DOUBLE.encode(buf, value.z());
                    ByteBufCodecs.BOOL.encode(buf, value.parking());
                    ByteBufCodecs.BOOL.encode(buf, value.heightSensitive());
                    ByteBufCodecs.BOOL.encode(buf, value.reachable());
                    ByteBufCodecs.BOOL.encode(buf, value.routeKnown());
                    ByteBufCodecs.INT.encode(buf, value.distanceM());
                    ByteBufCodecs.STRING_UTF8.encode(buf, value.failReason());
                    ByteBufCodecs.BOOL.encode(buf, value.favorite());
                    ByteBufCodecs.BOOL.encode(buf, value.recent());
                },
                buf -> new Dest(
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.DOUBLE.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.INT.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf)));
    }

    // Hand-written codec: the component count exceeds PacketCodec.tuple's
    // arity, so the fields are written in declaration order instead.
    private static final StreamCodec<RegistryFriendlyByteBuf, List<DestinationListPayload.RoutePoint>>
            ROUTE_CODEC = DestinationListPayload.RoutePoint.CODEC.apply(ByteBufCodecs.list());
    private static final StreamCodec<RegistryFriendlyByteBuf, List<Dest>>
            DESTS_CODEC = Dest.CODEC.apply(ByteBufCodecs.list());

    public static final StreamCodec<RegistryFriendlyByteBuf, NaviDataPayload> CODEC = StreamCodec.ofMember(
            (value, buf) -> {
                ByteBufCodecs.STRING_UTF8.encode(buf, value.vehicleUuid());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.definitionId());
                ByteBufCodecs.INT.encode(buf, value.speedKmh());
                ByteBufCodecs.BOOL.encode(buf, value.driving());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.destLabel());
                ByteBufCodecs.INT.encode(buf, value.remainingM());
                ByteBufCodecs.INT.encode(buf, value.etaSec());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.nextTurn());
                ByteBufCodecs.INT.encode(buf, value.nextTurnM());
                ROUTE_CODEC.encode(buf, value.route());
                ByteBufCodecs.DOUBLE.encode(buf, value.vehicleX());
                ByteBufCodecs.DOUBLE.encode(buf, value.vehicleZ());
                ByteBufCodecs.INT.encode(buf, value.yaw());
                DESTS_CODEC.encode(buf, value.destinations());
                ByteBufCodecs.BOOL.encode(buf, value.listIncluded());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.message());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.thenTurn());
                ByteBufCodecs.INT.encode(buf, value.thenTurnM());
                ByteBufCodecs.INT.encode(buf, value.turnRouteIndex());
                ByteBufCodecs.INT.encode(buf, value.thenRouteIndex());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.driveState());
                ByteBufCodecs.BOOL.encode(buf, value.rerouted());
            },
            buf -> new NaviDataPayload(
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ROUTE_CODEC.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    DESTS_CODEC.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ByteBufCodecs.INT.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf)));

    /** The empty snapshot used when the player is not aboard a road vehicle. */
    public static NaviDataPayload empty(String message) {
        return new NaviDataPayload("", "", 0, false, "", 0, 0, "", 0,
                List.of(), 0, 0, 0, List.of(), false, message,
                "", 0, -1, -1, "idle", false);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
