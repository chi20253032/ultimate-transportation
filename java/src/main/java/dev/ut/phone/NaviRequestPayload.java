package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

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
public record NaviRequestPayload(String action, int index) implements CustomPayload {
    public static final Id<NaviRequestPayload> ID =
            new Id<>(UltimateTransportation.id("navi_request"));

    public static final PacketCodec<RegistryByteBuf, NaviRequestPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, NaviRequestPayload::action,
            PacketCodecs.INTEGER, NaviRequestPayload::index,
            NaviRequestPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
