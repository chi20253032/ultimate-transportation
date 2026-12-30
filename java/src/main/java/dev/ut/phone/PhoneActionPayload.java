package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server: one smartphone action (improvement session 2,
 * team C). The server re-validates everything (key ownership, vehicle
 * state) before acting; the client never decides authority.
 *
 * Actions:
 *  - "refresh"     — just resend the phone data (also how the screen opens)
 *  - "call_taxi"   — summon a taxi to the player's position
 *  - "cancel_taxi" — cancel this player's pending taxi pickup
 *  - "taxi_dest"   — choose ride destination #n of the taxi session
 *                    (the target string carries the list index)
 *  - "taxi_coord"  — set the ride destination by coordinates (the
 *                    target string carries X, {@code text} carries Z)
 *  - "summon"      — drive the keyed vehicle (vehicleUuid) to the player
 *  - "toggle_lock" — lock/unlock the keyed vehicle (vehicleUuid)
 *  - "open_thread" — open the message conversation with the player
 *                    named by vehicleUuid (a player uuid here), marking
 *                    it read; an empty value closes the conversation.
 *                    The phone screens also send this (empty) when the
 *                    phone closes, so the server's idea of the open
 *                    conversation — which drives unread badges — never
 *                    goes stale (session 4, team P).
 *  - "send_message"— send {@code text} to the player named by
 *                    vehicleUuid (a player uuid here)
 *  - "admin_refresh" / "admin_stop" / "admin_lock" / "admin_remove" —
 *                    the admin app (OP-only, re-validated server-side)
 *  - "sns_post"    — post {@code text} to the SNS timeline
 *                    (session 5, team S; the author is always the
 *                    sending player — the payload carries no author)
 *  - "sns_like"    — toggle the sender's like on the SNS post whose
 *                    id the target string carries
 *  - "sns_delete"  — delete the SNS post whose id the target string
 *                    carries (the server only honours the author)
 *
 * Session 4 note (team P): the actions are STRINGS, not numbered
 * constants — there is no sequence to keep collision-free here (that
 * rule applies to the int-coded VehicleActionPayload). Session 4
 * added NO new server actions: the text browser is client-local
 * (pages are fetched by the client, like the Chromium browser is),
 * and the notices badge is tracked client-side.
 *
 * The second component is a generic target string: a vehicle uuid for
 * the vehicle actions, a player uuid for the messaging actions.
 */
public record PhoneActionPayload(String action, String vehicleUuid, String text)
        implements CustomPacketPayload {
    public static final Type<PhoneActionPayload> ID =
            new Type<>(UltimateTransportation.id("phone_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PhoneActionPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, PhoneActionPayload::action,
            ByteBufCodecs.STRING_UTF8, PhoneActionPayload::vehicleUuid,
            ByteBufCodecs.STRING_UTF8, PhoneActionPayload::text,
            PhoneActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
