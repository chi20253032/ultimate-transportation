package dev.ut.network;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server one-shot vehicle actions (improvement session).
 *
 * These are discrete requests, not per-tick driving input (that is
 * {@link VehicleInputPayload}). Every action is re-validated on the
 * server against the authoritative rider state; the vehicle UUID in the
 * payload is only a hint for BOARD / DOOR_CLICK (acting on a vehicle
 * the player is not yet riding) and is ignored where the server can
 * derive the vehicle from the rider state.
 *
 *  - BOARD:         click boarding (item 2; session 3 reworked the
 *                   click flow — see DOOR_CLICK). Payload carries the
 *                   clicked vehicle's UUID and, since session 3, a
 *                   seat hint: the seat nearest the click point, chosen
 *                   by the client from the raycast hit position. The
 *                   server boards the player there when the seat is
 *                   free (otherwise the nearest free seat), and only
 *                   while the vehicle's doors are open — a click on a
 *                   closed vehicle is turned into a door opening by
 *                   the server, mirroring the client flow.
 *  - STOP_AUTOPILOT: the 0.5 s long-press stop key (item 4). Applies to
 *                   the vehicle the sender is aboard (rail or road).
 *  - TOGGLE_STAND:  stand up / sit down inside a vehicle (item 6).
 *  - LEAVE:         one-press disembark (session 2 easy-driving
 *                   additions). The server places the player on a safe
 *                   spot beside the vehicle instead of leaving them at
 *                   the seat position. Sent by the leave key and by a
 *                   sneak tap while seated.
 *  - PARK_ASSIST:   creep onto the nearest parking block (session 2
 *                   easy-driving additions). The server validates the
 *                   sender is the seat-0 driver of a road vehicle.
 *  - TAXI_START:    the 0.5 s long-press taxi-start key (session 2
 *                   taxi improvements). The server starts the ride of
 *                   the sender's taxi session to the destination the
 *                   passenger chose in the smartphone; without a
 *                   chosen destination the taxi does not move.
 *  - DOOR_CLICK:    session 3 door flow. A click on a vehicle whose
 *                   doors are closed opens its doors (lock rules
 *                   unchanged: a locked road vehicle still needs its
 *                   key); a click on the vehicle the sender is aboard
 *                   toggles its doors, which is how a seated passenger
 *                   closes the door by hand after sitting down.
 *  - UNSTUCK:       session 3 stuck recovery. The sender asks the
 *                   server to push the vehicle they are aboard out of
 *                   the terrain / away from a vehicle it is wedged
 *                   against (automatic recovery also runs server-side;
 *                   this is the manual trigger).
 */
public record VehicleActionPayload(int action, String vehicleUuid, int seat) implements CustomPacketPayload {
    public static final int ACTION_BOARD = 0;
    public static final int ACTION_STOP_AUTOPILOT = 1;
    public static final int ACTION_TOGGLE_STAND = 2;
    public static final int ACTION_LEAVE = 3;
    public static final int ACTION_PARK_ASSIST = 4;
    public static final int ACTION_TAXI_START = 5;
    public static final int ACTION_DOOR_CLICK = 6;
    public static final int ACTION_UNSTUCK = 7;
    /** A click on a vehicle with the player sneaking: pick it up. */
    public static final int ACTION_PICK_UP = 8;
    /** The driver sounds the horn. */
    public static final int ACTION_HORN = 9;

    public static final Type<VehicleActionPayload> ID = new Type<>(UltimateTransportation.id("vehicle_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VehicleActionPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, VehicleActionPayload::action,
            ByteBufCodecs.STRING_UTF8, VehicleActionPayload::vehicleUuid,
            ByteBufCodecs.INT, VehicleActionPayload::seat,
            VehicleActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
