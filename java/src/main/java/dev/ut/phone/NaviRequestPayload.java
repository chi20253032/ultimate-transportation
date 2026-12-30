package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server: one car-navigation request (improvement session 3,
 * team N). The server re-validates everything (rider seat, vehicle
 * category, key) in {@link NaviService}; the client never decides
 * authority.
 *
 * Actions:
 *  - "open"  — subscribe to live navi snapshots and include the
 *              destination list (with route previews) in the answer.
 *  - "close" — unsubscribe (sent when the navi screen closes).
 *  - "list"  — resend a snapshot with a fresh destination list.
 *  - "go"    — start the autopilot to destination {@code index} of
 *              the list most recently computed for this player.
 *  - "stop"  — stop the running autopilot of the ridden vehicle.
 *  - "fav"   — toggle the favourite mark of destination {@code index}
 *              of the most recent list (session 4; the answer carries
 *              a fresh list with the updated marks).
 */
public record NaviRequestPayload(String action, int index) implements CustomPacketPayload {
    public static final Type<NaviRequestPayload> ID =
            new Type<>(UltimateTransportation.id("navi_request"));

    public static final StreamCodec<RegistryFriendlyByteBuf, NaviRequestPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, NaviRequestPayload::action,
            ByteBufCodecs.INT, NaviRequestPayload::index,
            NaviRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
