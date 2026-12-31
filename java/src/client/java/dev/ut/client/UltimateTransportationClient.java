package dev.ut.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ut.client.render.InfraRenderer;
import dev.ut.client.render.RiderViewSmoother;
import dev.ut.client.render.VehicleRenderer;
import dev.ut.client.sound.VehicleSoundManager;
import dev.ut.client.webui.WebScreens;
import dev.ut.network.DestinationListPayload;
import dev.ut.network.InfraSyncPayload;
import dev.ut.network.VehicleActionPayload;
import dev.ut.network.VehicleInputPayload;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.storage.OpenVehicleChestPayload; // session4-chest
import dev.ut.vehicle.VehicleDefinition;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client entrypoint: receives vehicle snapshots, renders them with the
 * custom renderer, and provides driving input (W/S/A/D while riding),
 * the control screen (key: G while riding), right-click boarding,
 * door/light keys, a stand/sit key, and a 0.5 s long-press autopilot
 * stop key (improvement session items 2/3/4/6). Session 2 adds the
 * one-press leave key, the parking assist key, and the taxi-start
 * key (0.5 s hold to start a taxi ride chosen in the smartphone).
 */
public class UltimateTransportationClient implements ClientModInitializer {
    private static final Map<String, VehicleDefinition> DEFS = new HashMap<>();

    static {
        for (VehicleDefinition d : VehicleDefinition.builtins()) DEFS.put(d.id(), d);
    }

    private static KeyMapping openControlKey;
    private static KeyMapping doorsKey;
    private static KeyMapping lightsKey;
    private static KeyMapping hornKey;
    private static KeyMapping standKey;
    private static KeyMapping stopAutopilotKey;
    private static KeyMapping leaveKey;
    private static KeyMapping parkAssistKey;
    private static KeyMapping taxiStartKey;
    private static KeyMapping unstickKey;
    private static KeyMapping chestKey; // session4-chest
    /** Sneak key state last tick, for edge-triggered sneak dismount. */
    private static boolean sneakWasDown;
    private static boolean inputActive;
    private static boolean pendingDoors;
    private static boolean pendingLights;
    /** Ticks the stop key has been held continuously (item 4). */
    private static int stopHoldTicks;
    private static boolean stopSent;
    /** Ticks the taxi-start key has been held continuously. */
    private static int taxiHoldTicks;
    private static boolean taxiStartSent;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(VehicleSyncPayload.ID,
                (payload, context) -> ClientVehicleStore.INSTANCE.apply(payload));
        ClientPlayNetworking.registerGlobalReceiver(InfraSyncPayload.ID,
                (payload, context) -> ClientInfraStore.INSTANCE.apply(payload));
        ClientPlayNetworking.registerGlobalReceiver(dev.ut.network.HornPayload.ID,
                (payload, context) -> dev.ut.client.sound.HornSound.play(payload.vehicle()));
        ClientPlayNetworking.registerGlobalReceiver(dev.ut.network.TracksPayload.ID,
                (payload, context) -> ClientTracks.apply(payload));
        // Session 3, team N: the destination map opens as a web page
        // when the Web UI backend is available, vanilla otherwise.
        ClientPlayNetworking.registerGlobalReceiver(DestinationListPayload.ID,
                (payload, context) -> context.client().gui.setScreen(WebScreens.map(payload)));

        // Item 1: never carry rendered vehicles / infra into another
        // world or server — the stores mirror server state only.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ClientVehicleStore.INSTANCE.clear();
            ClientInfraStore.INSTANCE.clear();
            ClientTracks.clear();
        });

        VehicleRenderer.register();
        InfraRenderer.register();
        dev.ut.client.render.TrackRenderer.register();
        dev.ut.client.render.RoadsideRenderer.register();
        VehicleSoundManager.register();
        // Improvement session 2, team C: smartphone screen + item use.
        // Registered before the right-click boarding callback below,
        // so a phone-in-hand right-click opens the phone — EXCEPT
        // when the click lands on a vehicle: the start-of-tick
        // boarding handler consumes those presses first, because
        // boarding the taxi you just called (phone still in hand)
        // matters more than reopening the phone (post-session-2 fix).
        dev.ut.client.phone.PhoneClient.register();
        // OreUI feature (session 3, Team U): config + /utoreui command.
        // Everything else OreUI does lives in mixins that no-op while
        // the feature is disabled (the default).
        dev.ut.client.oreui.OreUi.init();
        // RiderViewSmoother needs no registration: it is driven once per
        // frame by the GameRenderer mixin (item 18).

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("ultimate_transportation", "category"));
        openControlKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.control",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_G, category));
        doorsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.doors",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_O, category));
        lightsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.lights",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_K, category));
        // J is unbound in vanilla and unused by this mod.
        hornKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.horn",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_J, category));
        standKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.stand",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_R, category));
        stopAutopilotKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.stop_autopilot",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_X, category));
        // Session 2 easy-driving additions: one-press disembark and
        // the parking assist. Defaults are V and B: both are unbound
        // in vanilla (the mnemonic letters L and P are already taken
        // by vanilla — advancements and the social interactions
        // screen — and would pop a screen on every use). G/O/K/R/X
        // are the mod's own keys. Both are rebindable in the options.
        leaveKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.leave",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_V, category));
        parkAssistKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.park_assist",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_B, category));
        // Session 2 taxi improvements: hold to start the taxi ride to
        // the destination chosen in the smartphone. H is unbound in
        // vanilla and unused by this mod (G/O/K/R/X/V/B are taken).
        taxiStartKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.taxi_start",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_H, category));
        // Session 3 (Team V): manual stuck recovery. U is unbound in
        // vanilla and unused by this mod.
        unstickKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.unstick",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_U, category));
        // session4-chest: open the storage of the vehicle being ridden
        // (any seat) or stood next to. C is unbound in vanilla and
        // unused by this mod (G/O/K/R/X/V/B/H/U/N are taken).
        chestKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.chest",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_C, category));
        // session4-chest: chest key polling lives in its own tick
        // handler so the driving-input handler below stays untouched.
        // The target is only a hint — the vehicle the player is aboard
        // (exact, from the synced rider/standing lists), else the
        // nearest vehicle within reach; the server re-validates
        // riding / reach / lock before opening anything.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.gui.screen() != null) return;
            while (chestKey.consumeClick()) {
                String me = client.player.getUUID().toString();
                VehicleSyncPayload.Entry target = null;
                for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
                    if (e.riders().contains(me) || e.standing().contains(me)) {
                        target = e;
                        break;
                    }
                }
                if (target == null) {
                    double bestDist = Double.MAX_VALUE;
                    for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
                        VehicleDefinition def = DEFS.get(e.definitionId());
                        double reach = (def != null ? def.length() / 2.0 : 2.0) + 8.0;
                        double dx = e.x() - client.player.getX();
                        double dy = e.y() - client.player.getY();
                        double dz = e.z() - client.player.getZ();
                        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (dist <= reach && dist < bestDist) {
                            bestDist = dist;
                            target = e;
                        }
                    }
                }
                if (target != null) {
                    ClientPlayNetworking.send(new OpenVehicleChestPayload(target.uuid().toString()));
                }
            }
        });

        // Item 2 / session 3: right-click a vehicle to interact with
        // it. Vehicles are not entities, so the click is resolved by
        // raycasting the camera ray against the synced vehicle boxes.
        // Session 3 reworked the flow into a door flow: the first
        // click opens the door, the second click sits you in the seat
        // nearest the click point, and a click while aboard closes
        // (or opens) the door by hand. Two paths feed the same rule:
        // the item-use callback (fires when holding an ordinary item)
        // and a start-of-tick press consumer that also covers the
        // empty hand and the smartphone in hand.
        UseItemCallback.EVENT.register((player, world, hand) -> tryVehicleClick(player));
        // The track tool, clicked into the air with no line in the making, shows the lines there are.
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClientSide() && player.getItemInHand(hand).is(dev.ut.block.UtBlocks.TRACK_TOOL)
                    && !player.isShiftKeyDown() && !ClientTracks.laying()) {
                Minecraft.getInstance().gui.setScreen(new dev.ut.client.screen.LinesScreen());
            }
            return InteractionResult.PASS;
        });
        ClientTickEvents.START_CLIENT_TICK.register(
                UltimateTransportationClient::vehicleClickTick);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            String me = client.player.getUUID().toString();
            // The vehicle this player is actually aboard, from the
            // synced rider/standing lists (exact; drives the new keys).
            VehicleSyncPayload.Entry exact = null;
            for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
                if (e.riders().contains(me) || e.standing().contains(me)) {
                    exact = e;
                    break;
                }
            }
            // Find the vehicle this player is riding: the nearest vehicle
            // whose centre is within 20 m of the player (the server keeps
            // the player glued to a seat). The radius must cover the
            // longest driver-seat offset from the vehicle centre
            // (shinkansen: 11 m, ferry: ~10.6 m, train front: 8.6 m);
            // a smaller radius silently disables driving input for long
            // vehicles. Sending input for a vehicle the player is not
            // driving is harmless: the server only accepts input from
            // the current seat-0 rider.
            VehicleSyncPayload.Entry riding = exact;
            if (riding == null) {
                double bestDistSq = 400;
                for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
                    double dx = e.x() - client.player.getX();
                    double dy = e.y() - client.player.getY();
                    double dz = e.z() - client.player.getZ();
                    double distSq = dx * dx + dy * dy + dz * dz;
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        riding = e;
                    }
                }
            }
            if (riding == null) {
                pendingDoors = false;
                pendingLights = false;
                stopHoldTicks = 0;
                stopSent = false;
                taxiHoldTicks = 0;
                taxiStartSent = false;
                sneakWasDown = false;
                return;
            }
            final VehicleSyncPayload.Entry current = riding;

            while (openControlKey.consumeClick()) {
                // Session 3, team N: web control screen when the Web
                // UI backend is available, vanilla otherwise.
                client.gui.setScreen(WebScreens.control(current.uuid(),
                        () -> ClientVehicleStore.INSTANCE.get(current.uuid())));
            }
            // Stand up / sit down inside the vehicle (item 6).
            while (standKey.consumeClick()) {
                if (exact != null) {
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_TOGGLE_STAND, exact.uuid().toString(), -1));
                }
            }
            // Easy disembark (session 2 additions): one press of the
            // leave key gets out; the server lands the player on a
            // safe spot beside the vehicle. Works seated and standing,
            // on every vehicle category.
            while (leaveKey.consumeClick()) {
                if (exact != null) {
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_LEAVE, exact.uuid().toString(), -1));
                }
            }
            while (hornKey.consumeClick()) {
                if (exact != null) {
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_HORN, exact.uuid().toString(), -1));
                }
            }
            // Parking assist (session 2 additions): creep onto the
            // nearest parking block. The server validates that the
            // sender is the seat-0 driver of a road vehicle.
            while (parkAssistKey.consumeClick()) {
                if (exact != null) {
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_PARK_ASSIST, exact.uuid().toString(), -1));
                }
            }
            // Manual stuck recovery (session 3, Team V): ask the
            // server to push the vehicle being ridden out of the
            // terrain / away from a vehicle it is wedged against.
            // Automatic recovery also runs server-side; this is the
            // on-demand trigger.
            while (unstickKey.consumeClick()) {
                if (exact != null) {
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_UNSTUCK, exact.uuid().toString(), -1));
                }
            }
            // Vanilla-style dismount: a sneak tap while SEATED also
            // disembarks (the same feel as leaving a boat/minecart).
            // Standing players keep sneak for careful walking inside
            // the vehicle; they use the leave key instead.
            boolean seatedNow = exact != null && exact.riders().contains(me);
            boolean sneakDown = client.options.keyShift.isDown();
            if (seatedNow && sneakDown && !sneakWasDown && client.gui.screen() == null) {
                ClientPlayNetworking.send(new VehicleActionPayload(
                        VehicleActionPayload.ACTION_LEAVE, exact.uuid().toString(), -1));
            }
            sneakWasDown = sneakDown;
            // Door / light toggles (item 2): folded into the next
            // driving-input payload below.
            while (doorsKey.consumeClick()) {
                if (exact != null) pendingDoors = true;
            }
            while (lightsKey.consumeClick()) {
                if (exact != null) pendingLights = true;
            }

            // Item 4: holding the stop key for 0.5 s (10 ticks) stops
            // the autopilot of the vehicle being ridden; a short press
            // must NOT stop it.
            if (exact != null && exact.autopilot() && stopAutopilotKey.isDown()) {
                stopHoldTicks++;
                if (stopHoldTicks == 5) {
                    client.player.sendOverlayMessage(Component.literal(
                            "自動運転を停止するには、そのまま長押ししてください…"));
                }
                if (stopHoldTicks >= 10 && !stopSent) {
                    stopSent = true;
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_STOP_AUTOPILOT, exact.uuid().toString(), -1));
                    client.player.sendOverlayMessage(Component.literal("自動運転を停止しました"));
                }
            } else {
                stopHoldTicks = 0;
                stopSent = false;
            }

            // Taxi ride start (session 2 taxi improvements): while
            // seated in a taxi, holding the taxi-start key for 0.5 s
            // (10 ticks) asks the server to start the ride to the
            // destination chosen in the smartphone. Same hold pattern
            // as the autopilot stop above; the server re-validates
            // the session, the seat and the destination, and refuses
            // (with a message) when no destination is chosen.
            boolean inTaxi = exact != null
                    && "ut:taxi".equals(exact.definitionId())
                    && exact.riders().contains(me);
            if (inTaxi && !exact.autopilot() && taxiStartKey.isDown()) {
                taxiHoldTicks++;
                if (taxiHoldTicks == 5) {
                    client.player.sendOverlayMessage(Component.literal(
                            "そのまま長押しでタクシーが発進します…"));
                }
                if (taxiHoldTicks >= 10 && !taxiStartSent) {
                    taxiStartSent = true;
                    ClientPlayNetworking.send(new VehicleActionPayload(
                            VehicleActionPayload.ACTION_TAXI_START, exact.uuid().toString(), -1));
                }
            } else {
                taxiHoldTicks = 0;
                taxiStartSent = false;
            }

            if (client.gui.screen() == null) {
                double throttle = 0;
                double brake = 0;
                if (client.options.keyUp.isDown()) throttle = 1.0;
                if (client.options.keyDown.isDown()) brake = 1.0;
                float steer = 0;
                // Item 16 (steering inversion bug): the server adds this
                // delta to the vehicle yaw, and in Minecraft's yaw
                // convention an INCREASE turns right (yaw 0 = south,
                // +90 = west). The old mapping sent +2 for the LEFT key
                // and -2 for RIGHT, so A steered right and D steered
                // left. Left must decrease the yaw, right increase it.
                if (client.options.keyLeft.isDown()) steer = -2.0f;
                if (client.options.keyRight.isDown()) steer = 2.0f;
                // A helicopter climbs with the jump key and comes down with the sprint key.
                float lift = 0;
                if ("ut:helicopter".equals(current.definitionId())) {
                    if (client.options.keyJump.isDown()) lift = 1;
                    else if (client.options.keySprint.isDown()) lift = -1;
                }
                boolean active = throttle != 0 || brake != 0 || steer != 0 || lift != 0;
                // Send one final all-zero payload when the keys are
                // released; otherwise the server keeps the last nonzero
                // throttle latched and the vehicle accelerates forever.
                // Pending door/light toggles also force a send.
                if (active || inputActive || pendingDoors || pendingLights) {
                    ClientPlayNetworking.send(new VehicleInputPayload(
                            current.uuid().toString(), throttle, brake,
                            pendingDoors, pendingLights, steer, lift));
                    pendingDoors = false;
                    pendingLights = false;
                }
                inputActive = active;
            }
        });
    }

    /**
     * What a right-click on a vehicle means right now (session 3 door
     * flow): the target vehicle, the click point in the vehicle's
     * local frame, and whether the player is aboard it. Vehicles are
     * not entities, so the click is resolved by raycasting the camera
     * ray against the synced vehicle boxes. A block hit closer than
     * the vehicle wins for a player on foot, so players do not
     * interact through walls or when they meant a block.
     */
    private record ClickTarget(VehicleSyncPayload.Entry entry, Vec3 localPoint, boolean aboard) {
    }

    private static ClickTarget clickTarget(Player player) {
        Minecraft client = Minecraft.getInstance();
        if (player != client.player) return null;
        if (client.gui.screen() != null) return null;
        String me = player.getUUID().toString();
        Vec3 origin = player.getEyePosition(1.0f);
        Vec3 dir = player.getViewVector(1.0f);
        // Aboard: only the player's own vehicle can be door-clicked,
        // and only through its SIDE faces (where the doors are). The
        // camera sits inside the body box, so the test is where the
        // ray EXITS the box: a side exit (local axis 0, ±x) is a door
        // click; looking along the cabin (front/back/top exit) is
        // not, so the smartphone and other items keep working while
        // seated — taxi passengers need the phone mid-ride.
        for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
            if (e.riders().contains(me) || e.standing().contains(me)) {
                VehicleDefinition def = DEFS.get(e.definitionId());
                if (def == null) return null;
                RayBoxHit hit = rayBox(origin, dir, e, def);
                if (hit == null || hit.exitAxis() != 0) return null;
                return new ClickTarget(e, hit.localExit(), true);
            }
        }
        // On foot: the nearest vehicle the ray reaches first. The ray
        // may also start inside a box (the player walked into the
        // vehicle's space — vehicles have no player collision), which
        // yields tEnter 0 and the inside point as the click point.
        VehicleSyncPayload.Entry best = null;
        RayBoxHit bestHit = null;
        double bestT = 6.5;
        for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
            VehicleDefinition def = DEFS.get(e.definitionId());
            if (def == null) continue;
            RayBoxHit hit = rayBox(origin, dir, e, def);
            if (hit == null) continue;
            if (hit.tEnter() < bestT) {
                bestT = hit.tEnter();
                best = e;
                bestHit = hit;
            }
        }
        if (best == null) return null;
        if (client.hitResult instanceof BlockHitResult blockHit
                && blockHit.getLocation().distanceTo(origin) < bestT) {
            return null;
        }
        return new ClickTarget(best, bestHit.localEnter(), false);
    }

    /**
     * Resolve one right-click through the door flow. Returns true
     * when the click was consumed by a vehicle:
     *  - aboard the clicked vehicle  -> door toggle (close/open by hand)
     *  - doors closed                 -> open the door (click 1)
     *  - doors open                   -> board the seat nearest the
     *    click point (click 2)
     */
    private static boolean onVehicleClick(Player player) {
        ClickTarget target = clickTarget(player);
        if (target == null) return false;
        VehicleSyncPayload.Entry e = target.entry();
        if (player.isShiftKeyDown() && !target.aboard()) {
            ClientPlayNetworking.send(new VehicleActionPayload(VehicleActionPayload.ACTION_PICK_UP, e.uuid().toString(), -1));
            return true;
        }
        if (target.aboard() || !e.doorsOpen()) {
            ClientPlayNetworking.send(new VehicleActionPayload(
                    VehicleActionPayload.ACTION_DOOR_CLICK, e.uuid().toString(), -1));
        } else {
            int seat = nearestSeat(e, target.localPoint());
            ClientPlayNetworking.send(new VehicleActionPayload(
                    VehicleActionPayload.ACTION_BOARD, e.uuid().toString(), seat));
        }
        return true;
    }

    /** The seat nearest a click point (vehicle-local coordinates). */
    private static int nearestSeat(VehicleSyncPayload.Entry e, Vec3 localPoint) {
        VehicleDefinition def = DEFS.get(e.definitionId());
        if (def == null) return -1;
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < def.seats().size(); i++) {
            VehicleDefinition.Seat s = def.seats().get(i);
            double dx = s.x() - localPoint.x;
            double dy = s.y() - localPoint.y;
            double dz = s.z() - localPoint.z;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** Right-click vehicle interaction, item-use callback path. */
    private static InteractionResult tryVehicleClick(Player player) {
        return onVehicleClick(player) ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    /**
     * Right-click vehicle interaction, tick path (post-session-2 bug
     * fix, kept for the session-3 door flow).
     *
     * The callback above only ever runs when vanilla routes the
     * click to item use — which requires a non-empty hand, and even
     * then the smartphone's own use handler (registered earlier)
     * consumes the click to open the phone. In practice that meant
     * clicking a vehicle with an empty hand did nothing, and
     * clicking the taxi you had just called — phone still in hand —
     * opened the phone instead of boarding (field report; both
     * reproduced in verification). So at the START of the client
     * tick, before vanilla input handling sees it, a pending
     * use-key press is consumed here when — and only when — the
     * crosshair ray resolves to a vehicle interaction (the exact
     * rule the callback path uses) and turned into the same door /
     * board action. Clicks that do not resolve to a vehicle are
     * never touched: the phone still opens, blocks still place.
     */
    private static void vehicleClickTick(Minecraft client) {
        if (client.player == null || client.gui.screen() != null) return;
        if (clickTarget(client.player) == null) return;
        if (!client.options.keyUse.consumeClick()) return;
        onVehicleClick(client.player);
    }

    /**
     * Ray vs. a vehicle's oriented box (local frame: x = width,
     * y = 0..height, z = length). Reports the enter/exit distances,
     * both hit points in the local frame, and which local axis the
     * ray exits through (0 = ±x side, 1 = top/bottom, 2 = front/back)
     * — the door flow needs the exit face for a player whose camera
     * is inside the box. Null on a miss.
     */
    private record RayBoxHit(double tEnter, double tExit, Vec3 localEnter, Vec3 localExit, int exitAxis) {
    }

    private static RayBoxHit rayBox(Vec3 origin, Vec3 dir,
                                    VehicleSyncPayload.Entry e, VehicleDefinition def) {
        Vec3 lo = rotateYaw(origin.subtract(e.x(), e.y(), e.z()), -e.yaw());
        Vec3 ld = rotateYaw(dir, -e.yaw());
        double[] o = {lo.x, lo.y, lo.z};
        double[] d = {ld.x, ld.y, ld.z};
        double[] mn = {-def.width() / 2.0, 0.0, -def.length() / 2.0};
        double[] mx = {def.width() / 2.0, def.height(), def.length() / 2.0};
        double tmin = 0.0, tmax = Double.MAX_VALUE;
        int exitAxis = -1;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-8) {
                if (o[i] < mn[i] || o[i] > mx[i]) return null;
            } else {
                double inv = 1.0 / d[i];
                double t1 = (mn[i] - o[i]) * inv;
                double t2 = (mx[i] - o[i]) * inv;
                if (t1 > t2) {
                    double tmp = t1;
                    t1 = t2;
                    t2 = tmp;
                }
                tmin = Math.max(tmin, t1);
                if (t2 < tmax) {
                    tmax = t2;
                    exitAxis = i;
                }
                if (tmin > tmax) return null;
            }
        }
        return new RayBoxHit(tmin, tmax,
                lo.add(ld.scale(tmin)), lo.add(ld.scale(tmax)), exitAxis);
    }

    /** Rotate a horizontal vector by a yaw (vehicle-model convention). */
    private static Vec3 rotateYaw(Vec3 v, double degrees) {
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        return new Vec3(v.x * cos - v.z * sin, v.y, v.x * sin + v.z * cos);
    }
}
