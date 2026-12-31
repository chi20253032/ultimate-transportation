package dev.ut;

import dev.ut.block.UtBlocks;
import dev.ut.command.UtCommands;
import dev.ut.infra.InfraManager;
import dev.ut.network.DestinationListPayload;
import dev.ut.network.DriveGoPayload;
import dev.ut.network.InfraSyncPayload;
import dev.ut.network.TracksPayload;
import dev.ut.network.VehicleActionPayload;
import dev.ut.network.VehicleInputPayload;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.phone.AdminDataPayload;
import dev.ut.phone.MessageStore;
import dev.ut.phone.NaviDataPayload;
import dev.ut.phone.NaviRequestPayload;
import dev.ut.phone.NaviService;
import dev.ut.phone.PhoneActionPayload;
import dev.ut.phone.PhoneChatDataPayload;
import dev.ut.phone.PhoneDataPayload;
import dev.ut.phone.PhoneItems;
import dev.ut.phone.PhoneService;
import dev.ut.phone.RemoteDriveManager;
import dev.ut.phone.TaxiService;
import dev.ut.road.RoadDriveManager;
import dev.ut.sns.SnsStore; // session5-sns
import dev.ut.sound.UtSounds;
import dev.ut.storage.VehicleChestService; // session4-chest
import dev.ut.storage.VehicleChestStore; // session4-chest
import dev.ut.vehicle.TpModeCommand;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ULTIMATE TRANSPORTATION (Java / Fabric).
 *
 * HARD RULE: this mod never creates a Minecraft entity for a vehicle —
 * no custom entities, no vanilla vehicle entities, no armor stands, no
 * display entities. Vehicles are entries in {@link VehicleManager} and are
 * drawn by the client-side {@code VehicleRenderer} from synced data.
 */
public class UltimateTransportation implements ModInitializer {
    public static final String MOD_ID = "ultimate_transportation";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    /** Last time each player was warned about a locked vehicle (ms). */
    private static final java.util.Map<java.util.UUID, Long> LOCK_WARN_MS = new java.util.HashMap<>();

    /** Last time each taxi passenger was warned that controls are locked (ms). */
    private static final java.util.Map<java.util.UUID, Long> TAXI_WARN_MS = new java.util.HashMap<>();

    @Override
    public void onInitialize() {
        UtBlocks.register();
        UtSounds.register();
        // Improvement session 2, team C: smartphone item + taxi dispatch.
        PhoneItems.register();

        PayloadTypeRegistry.clientboundPlay().register(VehicleSyncPayload.ID, VehicleSyncPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(InfraSyncPayload.ID, InfraSyncPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(TracksPayload.ID, TracksPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(DestinationListPayload.ID, DestinationListPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PhoneDataPayload.ID, PhoneDataPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PhoneChatDataPayload.ID, PhoneChatDataPayload.CODEC);
        // Improvement session 3, team N: car navigation + phone admin app.
        PayloadTypeRegistry.clientboundPlay().register(NaviDataPayload.ID, NaviDataPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(AdminDataPayload.ID, AdminDataPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(dev.ut.network.HornPayload.ID, dev.ut.network.HornPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VehicleInputPayload.ID, VehicleInputPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DriveGoPayload.ID, DriveGoPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VehicleActionPayload.ID, VehicleActionPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PhoneActionPayload.ID, PhoneActionPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(NaviRequestPayload.ID, NaviRequestPayload.CODEC);

        // Smartphone actions: the server validates and executes, then
        // answers with a fresh phone data payload (see PhoneService).
        ServerPlayNetworking.registerGlobalReceiver(PhoneActionPayload.ID, (payload, context) ->
                PhoneService.handleAction(context.server(), context.player(), payload));

        // Car navigation requests (open/close/list/go/stop); all
        // authority is re-validated server-side in NaviService.
        ServerPlayNetworking.registerGlobalReceiver(NaviRequestPayload.ID, (payload, context) ->
                NaviService.handleAction(context.server(), context.player(), payload));

        // session4-chest: in-vehicle storage open requests (payload
        // type + receiver live in VehicleChestService).
        VehicleChestService.register();

        // Destination picked on the client's autopilot map screen. All
        // authority stays server-side: the sender must be the seat-0
        // driver of a road vehicle and hold the key when it is locked.
        ServerPlayNetworking.registerGlobalReceiver(DriveGoPayload.ID, (payload, context) -> {
            VehicleState ridden = VehicleManager.INSTANCE.vehicleOf(context.player().getUUID());
            if (ridden == null) return;
            Integer seat = ridden.riders.get(context.player().getUUID());
            if (seat == null || seat != 0) return;
            VehicleDefinition def = VehicleManager.INSTANCE.definition(ridden.definitionId);
            if (def == null || !"road".equals(def.category())) return;
            // Taxi passengers pick their destination in the smartphone
            // instead; the map screen must not start a taxi ride.
            if (TaxiService.TAXI_DEF.equals(ridden.definitionId)) {
                context.player().sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "タクシー乗車中は操作できません。行き先はスマホのタクシータブで指定してください。"));
                return;
            }
            if (ridden.locked && !UtBlocks.hasKey(context.player(), ridden.uuid)) {
                context.player().sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "施錠されています。対応する車両キーが必要です。"));
                return;
            }
            RoadDriveManager.Destination dest = new RoadDriveManager.Destination(
                    payload.label(),
                    new net.minecraft.world.phys.Vec3(payload.x(), payload.y(), payload.z()),
                    payload.parking(), payload.heightSensitive());
            VehicleManager.INSTANCE.cancelParkAssist(ridden.uuid);
            String msg = RoadDriveManager.INSTANCE.startDrive(
                    context.server(), context.player(), ridden, dest);
            context.player().sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
            // Team C: feed the start/refusal into the phone notifications.
            PhoneService.recordDriveStart(context.player(), msg);
        });

        ServerPlayNetworking.registerGlobalReceiver(VehicleInputPayload.ID, (payload, context) -> {
            // Driving authority comes from the server-side rider state, not
            // from the vehicle named in the payload: the client addresses
            // the nearest vehicle, which in a coupled consist is usually a
            // follower car rather than the vehicle the player rides.
            VehicleState ridden = VehicleManager.INSTANCE.vehicleOf(context.player().getUUID());
            if (ridden == null) return;
            // Only the current rider (seat 0 = driver) may drive.
            Integer seat = ridden.riders.get(context.player().getUUID());
            if (seat == null || seat != 0) return;
            // Taxi passengers never drive (session 2 taxi improvements):
            // aboard a taxi the player is a passenger, so every driving
            // input — including the door/light toggles folded into this
            // payload — is dropped server-side. The ride itself is
            // started from the phone + the hold key and run by the road
            // autopilot; the X-hold stop action stays available, and
            // leaving the vehicle is never blocked.
            if (TaxiService.TAXI_DEF.equals(ridden.definitionId)) {
                if (payload.throttle() != 0 || payload.brake() != 0
                        || payload.steerYawDelta() != 0
                        || payload.toggleDoors() || payload.toggleLights()) {
                    long now = System.currentTimeMillis();
                    Long last = TAXI_WARN_MS.get(context.player().getUUID());
                    if (last == null || now - last > 3000) {
                        TAXI_WARN_MS.put(context.player().getUUID(), now);
                        context.player().sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                                "タクシー乗車中は操作できません。"));
                    }
                }
                return;
            }
            // Driving any consist member drives the whole consist via its
            // head (followers do not integrate their own throttle).
            VehicleState v = VehicleManager.INSTANCE.consistHead(ridden);
            // Vehicle key: a locked road vehicle only accepts driving
            // input from a driver holding its key item. Other payloads
            // (including door/light toggles) are dropped entirely.
            VehicleDefinition lockDef = VehicleManager.INSTANCE.definition(v.definitionId);
            if (lockDef != null && "road".equals(lockDef.category()) && v.locked
                    && !UtBlocks.hasKey(context.player(), v.uuid)) {
                v.throttle = 0;
                long now = System.currentTimeMillis();
                Long last = LOCK_WARN_MS.get(context.player().getUUID());
                if (last == null || now - last > 3000) {
                    LOCK_WARN_MS.put(context.player().getUUID(), now);
                    context.player().sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                            "この車両は施錠されています。対応する車両キーが必要です。"));
                }
                return;
            }
            // Manual driving input cancels a running road autopilot.
            if (RoadDriveManager.INSTANCE.isDriving(v.uuid)
                    && (payload.throttle() != 0 || payload.brake() != 0 || payload.steerYawDelta() != 0)) {
                RoadDriveManager.INSTANCE.cancel(v.uuid, false);
                context.player().sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "手動操作のため自動運転を解除しました。"));
            }
            // The same manual input cancels a running parking assist
            // (session 2 easy-driving addition).
            if (VehicleManager.INSTANCE.isParkAssisting(v.uuid)
                    && (payload.throttle() != 0 || payload.brake() != 0 || payload.steerYawDelta() != 0)) {
                VehicleManager.INSTANCE.cancelParkAssist(v.uuid);
                context.player().sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "手動操作のため駐車アシストを解除しました。"));
            }
            // Brake hold from /ut stop: payloads stream in every tick
            // while any key is held (plus one final all-zero payload on
            // key release), and unconditionally assigning them here used
            // to overwrite the brake the stop command had just set, so
            // the stop silently failed. While the hold is active the
            // payload's throttle/brake are ignored; the hold clears once
            // the vehicle is fully stopped and a no-throttle payload
            // arrives (the driver released the keys at least once).
            if (v.stopHold && v.speed == 0 && payload.throttle() <= 0) {
                v.stopHold = false;
            }
            if (v.stopHold) {
                v.throttle = 0;
                v.brake = 1.0;
            } else {
                v.throttle = within(payload.throttle(), 1);
                v.brake = Math.max(0, within(payload.brake(), 1));
            }
            if (payload.toggleDoors()) ridden.doorsOpen = !ridden.doorsOpen;
            if (payload.toggleLights()) ridden.lightsOn = !ridden.lightsOn;
            v.yaw += (float) within(payload.steerYawDelta(), 45);
            v.lift = within(payload.lift(), 1);
        });

        // One-shot vehicle actions (improvement session): right-click
        // boarding, the long-press autopilot stop key, stand/sit toggle.
        // Authority always comes from the server-side rider state.
        ServerPlayNetworking.registerGlobalReceiver(VehicleActionPayload.ID, (payload, context) -> {
            net.minecraft.server.level.ServerPlayer player = context.player();
            switch (payload.action()) {
                case VehicleActionPayload.ACTION_BOARD -> {
                    java.util.UUID uuid;
                    try {
                        uuid = java.util.UUID.fromString(payload.vehicleUuid());
                    } catch (IllegalArgumentException e) {
                        return;
                    }
                    VehicleState v = VehicleManager.INSTANCE.get(uuid);
                    if (v == null) return;
                    if (VehicleManager.INSTANCE.vehicleAboard(player.getUUID()) != null) return;
                    VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
                    if (def == null) return;
                    // The click raycast reached ~6.5 m from the camera;
                    // allow slack for long vehicles (centre distance).
                    double maxDist = def.length() / 2.0 + 10.0;
                    if (v.world != player.level().dimension() || player.position().distanceTo(v.position) > maxDist) {
                        player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                                "車両が遠すぎて乗れません。"));
                        return;
                    }
                    // Session 3 (Team V): the click door flow lives in
                    // VehicleManager.boardClicked — with the doors
                    // closed this click opens the door instead of
                    // boarding; with them open it seats the player at
                    // the seat nearest the click point (payload seat
                    // hint). board() inside still enforces the vehicle
                    // key on locked road vehicles (session 2).
                    String msg = VehicleManager.INSTANCE.boardClicked(player, v, payload.seat());
                    if (msg != null) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
                    }
                }
                case VehicleActionPayload.ACTION_DOOR_CLICK -> {
                    // Session 3 (Team V): click 1 of the door flow
                    // (open the door), and the seated passenger's
                    // manual door close. The manager decides from the
                    // authoritative rider state which of the two the
                    // click means.
                    java.util.UUID uuid;
                    try {
                        uuid = java.util.UUID.fromString(payload.vehicleUuid());
                    } catch (IllegalArgumentException e) {
                        return;
                    }
                    VehicleState v = VehicleManager.INSTANCE.get(uuid);
                    if (v == null) return;
                    VehicleState aboard = VehicleManager.INSTANCE.vehicleAboard(player.getUUID());
                    if (aboard != null && aboard != v) return;
                    if (aboard == null) {
                        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
                        if (def == null) return;
                        double maxDist = def.length() / 2.0 + 10.0;
                        if (v.world != player.level().dimension() || player.position().distanceTo(v.position) > maxDist) {
                            player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                                    "車両が遠すぎます。"));
                            return;
                        }
                    }
                    String msg = VehicleManager.INSTANCE.clickDoor(player, v);
                    if (msg != null) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
                    }
                }
                case VehicleActionPayload.ACTION_PICK_UP -> {
                    VehicleState v;
                    try {
                        v = VehicleManager.INSTANCE.get(java.util.UUID.fromString(payload.vehicleUuid()));
                    } catch (IllegalArgumentException e) {
                        return;
                    }
                    VehicleDefinition def = v == null ? null : VehicleManager.INSTANCE.definition(v.definitionId);
                    if (def == null || v.world != player.level().dimension() || VehicleManager.INSTANCE.vehicleAboard(player.getUUID()) != null
                            || player.position().distanceTo(v.position) > def.length() / 2.0 + 10.0) return;
                    player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(dev.ut.vehicle.VehicleItem.pickUp(player, v)));
                }
                case VehicleActionPayload.ACTION_HORN -> {
                    String silent = dev.ut.vehicle.Horn.sound(player);
                    if (silent != null && !silent.isEmpty()) player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(silent));
                }
                case VehicleActionPayload.ACTION_UNSTUCK -> {
                    // Session 3 (Team V): manual trigger for the stuck
                    // recovery (buried push-out / overlap separation).
                    String msg = VehicleManager.INSTANCE.unstick(player);
                    if (msg != null) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
                    }
                }
                case VehicleActionPayload.ACTION_STOP_AUTOPILOT -> {
                    VehicleState ridden = VehicleManager.INSTANCE.vehicleAboard(player.getUUID());
                    if (ridden == null) return;
                    VehicleState head = VehicleManager.INSTANCE.consistHead(ridden);
                    boolean stopped = InfraManager.INSTANCE.stopAutopilot(head);
                    if (!stopped && RoadDriveManager.INSTANCE.isDriving(ridden.uuid)) {
                        RoadDriveManager.INSTANCE.cancel(ridden.uuid, true);
                        stopped = true;
                    }
                    player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(stopped
                            ? "自動運転を停止しました。"
                            : "自動運転中ではありません。"));
                }
                case VehicleActionPayload.ACTION_TOGGLE_STAND -> {
                    String msg = VehicleManager.INSTANCE.toggleStand(player);
                    if (msg != null) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
                    }
                }
                case VehicleActionPayload.ACTION_LEAVE -> {
                    // Easy disembark (session 2 additions): one press,
                    // and the server lands the player on a safe spot
                    // beside the vehicle. Works seated and standing,
                    // on every vehicle category.
                    VehicleState v = VehicleManager.INSTANCE.disembarkToGround(player);
                    if (v != null) {
                        player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                                dev.ut.vehicle.Names.of(v) + "から降りました。"));
                    }
                }
                case VehicleActionPayload.ACTION_PARK_ASSIST -> {
                    // Parking assist (session 2 additions): only the
                    // seat-0 driver of the vehicle they are riding.
                    VehicleState ridden = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
                    if (ridden == null) return;
                    Integer seat = ridden.riders.get(player.getUUID());
                    if (seat == null || seat != 0) {
                        player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                                "駐車アシストは運転席でのみ使えます。"));
                        return;
                    }
                    // Taxi passengers cannot operate the vehicle at all.
                    if (TaxiService.TAXI_DEF.equals(ridden.definitionId)) {
                        player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                                "タクシー乗車中は操作できません。"));
                        return;
                    }
                    String msg = VehicleManager.INSTANCE.startParkAssist(
                            context.server(), player, ridden);
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
                }
                case VehicleActionPayload.ACTION_TAXI_START -> {
                    // Taxi ride start (session 2 taxi improvements):
                    // the 0.5 s hold key. TaxiService re-validates the
                    // session, the seat and the chosen destination;
                    // without a destination the taxi does not move.
                    String msg = TaxiService.INSTANCE.startRide(context.server(), player);
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
                }
                default -> {
                }
            }
        });

        // A disconnecting driver is a driver who got out: route it
        // through disembark so the rider entry does not leak and the
        // vehicle does not keep the driver's last throttle (the same
        // unmanned-acceleration bug as /ut leave, via the other exit).
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT
                .register((handler, server) -> {
                    dev.ut.vehicle.RideMemory.leave(handler.getPlayer());
                    VehicleManager.INSTANCE.disembark(handler.getPlayer());
                });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                server.execute(() -> {
                    dev.ut.vehicle.RideMemory.join(server, handler.getPlayer());
                    // The recipe book knows from the start what there is to build.
                    handler.getPlayer().awardRecipes(server.getRecipeManager().getRecipes().stream()
                            .filter(r -> r.id().identifier().getNamespace().equals(MOD_ID)).toList());
                }));

        CommandRegistrationCallback.EVENT.register(UtCommands::register);
        // Session 4 (team T): /ut tpmode — autopilot teleport mode.
        CommandRegistrationCallback.EVENT.register(TpModeCommand::register);
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> {
            dev.ut.command.LineCommands.register(dispatcher);
            dev.ut.command.LookCommands.register(dispatcher);
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            // Worlds saved before 26.4 keep their vehicles and lines in another place.
            dev.ut.storage.SaveUpgrade.run(server);
            VehicleManager.INSTANCE.bindPersistence(server);
            // Infra state binds after the vehicles so restored autopilot
            // entries can be matched to their vehicles.
            InfraManager.INSTANCE.bindPersistence(server);
            // Smartphone message history binds to the world's saved
            // data, so conversations survive restarts.
            MessageStore.bind(server);
            // session5-sns: the SNS timeline binds the same way.
            SnsStore.bind(server);
            // session4-chest: per-vehicle storage contents bind to the
            // world's saved data the same way.
            VehicleChestStore.bind(server);
            LOGGER.info("[UT] Vehicle manager ready; {} definitions loaded",
                    VehicleManager.INSTANCE.definitions().size());
        });

        // Item 1 (cross-world state leak): the managers are JVM-wide
        // singletons. bindPersistence already resets before binding the
        // next world's save; resetting again on stop keeps no state at
        // all alive between worlds.
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            VehicleManager.INSTANCE.resetState();
            InfraManager.INSTANCE.resetState();
            dev.ut.infra.TrackDrafts.INSTANCE.clear();
            TracksPayload.forget();
            // Team C runtime state is per-world too (taxi sessions,
            // remote drives, phone notification history and watchers).
            RemoteDriveManager.INSTANCE.clear();
            RoadDriveManager.INSTANCE.clear();
            TaxiService.INSTANCE.clear();
            PhoneService.clear();
            dev.ut.phone.NotifyLog.clear();
            MessageStore.clear();
            // session5-sns: per-world runtime state, dropped like
            // the other stores.
            SnsStore.clear();
            // session4-chest: per-world runtime state, dropped like
            // the other stores above.
            VehicleChestStore.clear();
            VehicleChestService.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            VehicleManager.INSTANCE.setCurrentPlayers(server.getPlayerList().getPlayers());
            // Road autopilot writes its driving inputs before the vehicle
            // integration runs, so they apply in the same tick.
            RoadDriveManager.INSTANCE.tick(server);
            // Team C: driverless drives (taxi pickup / phone summon)
            // write their inputs at the same point for the same reason.
            RemoteDriveManager.INSTANCE.tick(server);
            VehicleManager.INSTANCE.tick(server);
            InfraManager.INSTANCE.tick(server);
            TracksPayload.tick(server);
            TaxiService.INSTANCE.tick(server);
            PhoneService.tickWatchers(server);
            // session4-chest: once a second, drop the stored items of
            // any vehicle that was removed (see VehicleChestService).
            VehicleChestService.tick(server);
        });

        LOGGER.info("[UT] ULTIMATE TRANSPORTATION initialized (entity-free transport)");
    }

    /** What a player's game sends, held to what a pedal or a wheel can do. */
    private static double within(double value, double most) {
        return Double.isNaN(value) ? 0 : Math.max(-most, Math.min(most, value));
    }
}
