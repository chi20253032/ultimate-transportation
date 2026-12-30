package dev.ut.phone;

import dev.ut.block.UtBlocks;
import dev.ut.infra.InfraManager;
import dev.ut.road.RoadDriveManager;
import dev.ut.sns.SnsService; // session5-sns
import dev.ut.storage.VehicleChestService;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server side of the smartphone (improvement session 2, team C):
 * builds the phone data payload, executes phone actions with full
 * server-side validation, and runs the watchers that feed the
 * notification history ({@link NotifyLog}).
 *
 * Vehicle management covers the road vehicles the player holds a key
 * for — the key item is the ownership proof everywhere else in this
 * mod, so it is here too:
 *  - summon: the vehicle drives itself to the player via
 *    {@link RemoteDriveManager} (shared route planner).
 *  - lock/unlock: flips the vehicle's lock flag; requires the key.
 *
 * The watchers observe EXISTING behaviour once a second and record it;
 * they never modify the systems they watch:
 *  - autopilot: {@link #recordDriveStart} is called with the message
 *    every manned drive start already produces (refusals are logged at
 *    once; starts are remembered so the later arrival can be told
 *    apart from a cancellation by comparing the vehicle's final
 *    position with the route's last waypoint).
 *  - charging: a keyed vehicle's charge rising to 100 % is logged as
 *    "充電が完了しました" for every online key holder.
 */
public final class PhoneService {
    private PhoneService() {
    }

    private static final int MAX_LISTED_VEHICLES = 12;
    private static final int MAX_NOTICES = 12;
    private static final int MAX_TAXI_DESTINATIONS = 24;

    // ------------------------------------------------------------------
    // Data for the phone screen
    // ------------------------------------------------------------------

    /** Said behind the name of a vehicle that is in another world. */
    private static String elsewhere(ServerPlayer player, VehicleState v) {
        if (v.world == player.level().dimension()) return "";
        return v.world == net.minecraft.world.level.Level.NETHER ? "（ネザー）" : v.world == net.minecraft.world.level.Level.END ? "（エンド）"
                : v.world == net.minecraft.world.level.Level.OVERWORLD ? "（地上）" : "（別の世界）";
    }

    public static PhoneDataPayload buildData(MinecraftServer server, ServerPlayer player) {
        List<PhoneDataPayload.VehicleEntry> vehicles = new ArrayList<>();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"road".equals(def.category())) continue;
            if (TaxiService.TAXI_DEF.equals(v.definitionId)) continue; // taxis are public
            if (!UtBlocks.hasKey(player, v.uuid)) continue;
            int dist = (int) Math.round(v.position.distanceTo(player.position()));
            boolean busy = RoadDriveManager.INSTANCE.isDriving(v.uuid)
                    || RemoteDriveManager.INSTANCE.isActive(v.uuid)
                    || !v.riders.isEmpty();
            vehicles.add(new PhoneDataPayload.VehicleEntry(
                    v.uuid.toString(), shortName(v.definitionId) + elsewhere(player, v), dist,
                    (int) Math.round(v.energy * 100.0), v.locked, busy));
        }
        vehicles.sort(Comparator.comparingInt(PhoneDataPayload.VehicleEntry::distance));
        if (vehicles.size() > MAX_LISTED_VEHICLES) {
            vehicles = new ArrayList<>(vehicles.subList(0, MAX_LISTED_VEHICLES));
        }
        // Taxi ride destinations: the session's candidate list
        // (parking blocks, stations, structures around the taxi) with
        // the chosen one marked. Distances are from the taxi — that
        // is the ride the passenger is about to take.
        List<PhoneDataPayload.TaxiDestEntry> taxiDests = new ArrayList<>();
        String taxiChosen = "";
        RoadDriveManager.Destination chosen = TaxiService.INSTANCE.chosenFor(player);
        if (chosen != null) taxiChosen = chosen.label();
        VehicleState taxi = TaxiService.INSTANCE.sessionTaxi(player.getUUID());
        List<RoadDriveManager.Destination> dests =
                TaxiService.INSTANCE.destinationsFor(server, player);
        for (int i = 0; i < dests.size() && i < MAX_TAXI_DESTINATIONS; i++) {
            RoadDriveManager.Destination d = dests.get(i);
            int dist = taxi != null
                    ? (int) Math.round(d.target().distanceTo(taxi.position)) : 0;
            boolean isChosen = chosen != null
                    && d.label().equals(chosen.label())
                    && d.target().equals(chosen.target());
            taxiDests.add(new PhoneDataPayload.TaxiDestEntry(d.label(), dist, isChosen));
        }
        return new PhoneDataPayload(
                TaxiService.INSTANCE.statusFor(player),
                vehicles,
                NotifyLog.list(player.getUUID(), MAX_NOTICES),
                taxiDests,
                taxiChosen,
                // session5-sns: the SNS timeline for this player.
                SnsService.buildEntries(player));
    }

    public static void sendData(MinecraftServer server, ServerPlayer player) {
        // Chat data goes first: the client pairs the two payloads, and
        // the phone data payload is what (re)opens the screen, so the
        // chat half must already be fresh when it lands.
        ServerPlayNetworking.send(player, buildChatData(server, player));
        ServerPlayNetworking.send(player, buildData(server, player));
    }

    // ------------------------------------------------------------------
    // Messaging (player-to-player, improvement session 2 add-on)
    // ------------------------------------------------------------------

    /** The messaging half of the phone data for one player. */
    public static PhoneChatDataPayload buildChatData(MinecraftServer server,
                                                     ServerPlayer player) {
        // Keep the name directory current for everyone online, so
        // conversation partners can be named (and reached) later.
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            MessageStore.notePlayer(p.getUUID(), p.getName().getString());
        }
        UUID me = player.getUUID();

        List<PhoneChatDataPayload.PlayerEntry> players = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getUUID().equals(me)) continue;
            players.add(new PhoneChatDataPayload.PlayerEntry(
                    p.getUUID().toString(), p.getName().getString()));
        }
        players.sort(Comparator.comparing(PhoneChatDataPayload.PlayerEntry::name));

        List<PhoneChatDataPayload.ThreadEntry> threads = new ArrayList<>();
        for (MessageStore.ThreadSummary t : MessageStore.threadsFor(me)) {
            String preview = t.last().text();
            if (preview.length() > 28) preview = preview.substring(0, 28) + "…";
            if (t.last().from().equals(me)) preview = "自分: " + preview;
            threads.add(new PhoneChatDataPayload.ThreadEntry(
                    t.partner().toString(), t.partnerName(), preview,
                    MessageStore.formatTime(t.last().timeMillis()), t.unread()));
        }

        UUID open = MessageStore.openThread(me);
        List<PhoneChatDataPayload.ChatEntry> openMessages = new ArrayList<>();
        if (open != null) {
            for (MessageStore.StoredMessage m : MessageStore.messages(me, open)) {
                openMessages.add(new PhoneChatDataPayload.ChatEntry(
                        m.fromName(), m.from().equals(me),
                        MessageStore.formatTime(m.timeMillis()), m.text()));
            }
        }
        return new PhoneChatDataPayload(players, threads,
                open == null ? "" : open.toString(), openMessages);
    }

    /** Open (or close, on an empty/invalid target) a conversation. */
    private static void openThread(MinecraftServer server, ServerPlayer player,
                                   String uuidStr) {
        UUID partner = parseUuid(uuidStr);
        if (partner == null || partner.equals(player.getUUID())
                || !MessageStore.isKnown(partner)) {
            MessageStore.setOpenThread(player.getUUID(), null);
            return;
        }
        MessageStore.setOpenThread(player.getUUID(), partner);
        MessageStore.markRead(player.getUUID(), partner);
    }

    /** Validate and store one outgoing message, then notify the peer. */
    private static void sendMessage(MinecraftServer server, ServerPlayer player,
                                    String uuidStr, String text) {
        UUID partner = parseUuid(uuidStr);
        if (partner == null || !MessageStore.isKnown(partner)) {
            player.sendSystemMessage(Component.literal("送信できません（相手が見つかりません）。"));
            return;
        }
        ServerPlayer recipient = server.getPlayerList().getPlayer(partner);
        String partnerName = recipient != null
                ? recipient.getName().getString()
                : MessageStore.nameOf(partner, "プレイヤー");
        MessageStore.StoredMessage stored = MessageStore.send(
                player.getUUID(), player.getName().getString(),
                partner, partnerName, text);
        if (stored == null) {
            player.sendSystemMessage(Component.literal("送信できません（メッセージが空です）。"));
            return;
        }
        // Sending implies the sender is looking at this conversation.
        MessageStore.setOpenThread(player.getUUID(), partner);
        MessageStore.markRead(player.getUUID(), partner);
        // Notify the recipient: a history entry in their お知らせ tab
        // (kept even while offline), a quiet chat line, and a fresh
        // phone payload so an open phone shows the unread badge / the
        // message itself at once.
        String notice = player.getName().getString() + " さんからメッセージが届きました";
        NotifyLog.push(partner, notice);
        if (recipient != null) {
            recipient.sendSystemMessage(Component.literal("【スマホ】" + notice));
            sendData(server, recipient);
        }
    }

    private static UUID parseUuid(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String shortName(String definitionId) {
        return dev.ut.vehicle.Names.of(definitionId);
    }

    // ------------------------------------------------------------------
    // Actions from the phone screen
    // ------------------------------------------------------------------

    public static void handleAction(MinecraftServer server, ServerPlayer player,
                                    PhoneActionPayload payload) {
        switch (payload.action()) {
            case "refresh" -> {
                // Data only; the client opens/refreshes its screen.
                // For a taxi session this also recomputes the ride
                // destination candidates from the taxi's position.
                TaxiService.INSTANCE.refreshDestinations(server, player);
            }
            case "call_taxi" -> {
                String msg = TaxiService.INSTANCE.callTaxi(server, player);
                player.sendSystemMessage(Component.literal(msg));
            }
            case "taxi_dest" -> {
                // The target string carries the destination index.
                int index;
                try {
                    index = Integer.parseInt(payload.vehicleUuid());
                } catch (NumberFormatException e) {
                    index = -1;
                }
                String msg = TaxiService.INSTANCE.chooseDestination(player, index);
                player.sendSystemMessage(Component.literal(msg));
            }
            case "taxi_coord" -> {
                // X travels in the uuid field, Z in the text field
                // (the phone payload's two free strings).
                String msg = TaxiService.INSTANCE.setCoordinateDestination(
                        server, player, payload.vehicleUuid(), payload.text());
                player.sendSystemMessage(Component.literal(msg));
            }
            case "cancel_taxi" -> {
                String msg = TaxiService.INSTANCE.cancelTaxi(server, player);
                player.sendSystemMessage(Component.literal(msg));
            }
            case "summon" -> summon(server, player, payload.vehicleUuid());
            case "toggle_lock" -> toggleLock(server, player, payload.vehicleUuid());
            // session4 integration: vehicle storage from the phone's
            // vehicle tab (validation lives in VehicleChestService).
            case "open_chest" -> VehicleChestService.open(player, payload.vehicleUuid());
            case "admin_refresh" -> sendAdminData(server, player);
            case "admin_stop", "admin_lock", "admin_remove" ->
                    adminOp(server, player, payload.action(), payload.vehicleUuid());
            case "open_thread" -> openThread(server, player, payload.vehicleUuid());
            case "send_message" -> sendMessage(server, player,
                    payload.vehicleUuid(), payload.text());
            // session5-sns: SNS post / like / delete (validation and
            // rate limiting live in SnsService).
            case "sns_post", "sns_like", "sns_delete" ->
                    SnsService.handleAction(server, player, payload);
            default -> {
                return;
            }
        }
        sendData(server, player);
    }

    private static void summon(MinecraftServer server, ServerPlayer player, String uuidStr) {
        VehicleState v = keyedRoadVehicle(player, uuidStr);
        if (v == null) {
            player.sendSystemMessage(Component.literal("呼び寄せできません（対象車両が見つからないか、鍵がありません）。"));
            return;
        }
        if (v.world != player.level().dimension()) {
            player.sendSystemMessage(Component.literal("呼び寄せできません（車両は別の世界にあります）。"));
            return;
        }
        if (!v.riders.isEmpty()) {
            player.sendSystemMessage(Component.literal("呼び寄せできません（誰かが乗車中です）。"));
            return;
        }
        if (RoadDriveManager.INSTANCE.isDriving(v.uuid)
                || RemoteDriveManager.INSTANCE.isActive(v.uuid)) {
            player.sendSystemMessage(Component.literal("その車両はすでに移動中です。"));
            return;
        }
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        if (def != null && "battery".equals(def.powerType()) && v.energy <= 0.0) {
            player.sendSystemMessage(Component.literal("呼び寄せできません（バッテリー切れです）。"));
            return;
        }
        final VehicleState target = v;
        final String label = shortName(v.definitionId);
        RoadDriveManager.Destination dest = new RoadDriveManager.Destination(
                "呼び寄せ地点", player.position(), false, false);
        String result = RemoteDriveManager.INSTANCE.start(server, v, dest, player.getUUID(),
                (success, message) -> {
                    ServerPlayer owner = server.getPlayerList().getPlayer(player.getUUID());
                    String msg = success
                            ? "車両が到着しました: " + label
                            : "車両の呼び寄せが終了しました: " + label + "（" + message + "）";
                    NotifyLog.push(player.getUUID(), msg);
                    if (owner != null) {
                        owner.sendSystemMessage(Component.literal(msg));
                        sendData(server, owner);
                    }
                });
        if ("出発しました".equals(result)) {
            String msg = "車両の呼び寄せを開始しました: " + label;
            NotifyLog.push(player.getUUID(), msg);
            player.sendSystemMessage(Component.literal(msg));
        } else {
            String msg = "呼び寄せできません: " + label + " — " + result;
            NotifyLog.push(player.getUUID(), msg);
            player.sendSystemMessage(Component.literal(msg));
        }
    }

    private static void toggleLock(MinecraftServer server, ServerPlayer player, String uuidStr) {
        VehicleState v = keyedRoadVehicle(player, uuidStr);
        if (v == null) {
            player.sendSystemMessage(Component.literal("操作できません（対象車両が見つからないか、鍵がありません）。"));
            return;
        }
        v.locked = !v.locked;
        VehicleManager.INSTANCE.markDirty();
        String msg = (v.locked ? "施錠しました: " : "解錠しました: ") + shortName(v.definitionId);
        NotifyLog.push(player.getUUID(), msg);
        player.sendSystemMessage(Component.literal(msg));
    }

    // ------------------------------------------------------------------
    // Administration (smartphone admin app, improvement session 3,
    // team N — the phone counterpart of /ut admin)
    // ------------------------------------------------------------------

    /** Permission level 2 (gamemaster) or above, via the 1.21.11 permission API. */
    public static boolean isAdmin(ServerPlayer player) {
        return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static AdminDataPayload buildAdminData(MinecraftServer server,
                                                  ServerPlayer player) {
        if (!isAdmin(player)) {
            return new AdminDataPayload(false, List.of(), List.of());
        }
        int rail = 0, road = 0, air = 0, water = 0, other = 0, autopilots = 0;
        List<AdminDataPayload.VehicleEntry> entries = new ArrayList<>();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            String category = def != null ? def.category() : "?";
            switch (category) {
                case "rail" -> rail++;
                case "road" -> road++;
                case "air" -> air++;
                case "water" -> water++;
                default -> other++;
            }
            boolean autopilot = InfraManager.INSTANCE.isAutopilot(v.uuid)
                    || RoadDriveManager.INSTANCE.isDriving(v.uuid);
            if (autopilot) autopilots++;
            String state;
            if (!v.riders.isEmpty()) {
                UUID driver = v.riders.keySet().iterator().next();
                ServerPlayer dp = server.getPlayerList().getPlayer(driver);
                state = "乗車中（" + (dp != null ? dp.getName().getString() : "プレイヤー")
                        + "、" + v.riders.size() + "名）";
            } else if (autopilot) {
                state = "自動運転中";
            } else {
                state = "待機中";
            }
            entries.add(new AdminDataPayload.VehicleEntry(
                    v.uuid.toString(), shortName(v.definitionId), categoryLabel(category),
                    state + " ・ " + Math.round(Math.abs(v.speed)) + " m/s",
                    autopilot, v.locked));
        }
        entries.sort(Comparator.comparing(AdminDataPayload.VehicleEntry::label));
        if (entries.size() > 24) entries = new ArrayList<>(entries.subList(0, 24));
        List<String> summary = new ArrayList<>();
        summary.add("車両総数: " + VehicleManager.INSTANCE.all().size()
                + "（鉄道 " + rail + " / 道路 " + road + " / 航空 " + air
                + " / 水上 " + water + (other > 0 ? " / その他 " + other : "") + "）");
        summary.add("自動運転中: " + autopilots + " 台");
        summary.add("鉄道インフラ: 路線 " + InfraManager.INSTANCE.routes().size()
                + " / 駅 " + InfraManager.INSTANCE.stationCount()
                + " / 構造物ブロック " + InfraManager.INSTANCE.totalBlocks()
                + " / 総延長 " + Math.round(InfraManager.INSTANCE.totalLength()) + " m");
        summary.add("オンラインプレイヤー: "
                + server.getPlayerList().getPlayers().size() + " 名");
        return new AdminDataPayload(true, summary, entries);
    }

    private static String categoryLabel(String category) {
        return switch (category) {
            case "rail" -> "鉄道";
            case "road" -> "道路";
            case "air" -> "航空";
            case "water" -> "水上";
            default -> category;
        };
    }

    public static void sendAdminData(MinecraftServer server, ServerPlayer player) {
        ServerPlayNetworking.send(player, buildAdminData(server, player));
    }

    /** One admin operation from the phone's 管理 app; OP-only, re-validated here. */
    private static void adminOp(MinecraftServer server, ServerPlayer player,
                                String action, String uuidStr) {
        if (!isAdmin(player)) {
            player.sendSystemMessage(Component.literal("管理機能にはOP権限（権限レベル2以上）が必要です。"));
            sendAdminData(server, player);
            return;
        }
        UUID uuid = parseUuid(uuidStr);
        VehicleState v = uuid != null ? VehicleManager.INSTANCE.get(uuid) : null;
        if (v == null) {
            player.sendSystemMessage(Component.literal("対象車両が見つかりません。"));
            sendAdminData(server, player);
            return;
        }
        String label = shortName(v.definitionId);
        String msg = switch (action) {
            case "admin_stop" -> {
                boolean stopped = InfraManager.INSTANCE.stopAutopilot(
                        VehicleManager.INSTANCE.consistHead(v));
                if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
                    RoadDriveManager.INSTANCE.cancel(v.uuid, true);
                    stopped = true;
                }
                yield stopped ? "自動運転を停止しました: " + label
                        : "自動運転中ではありません: " + label;
            }
            case "admin_lock" -> {
                v.locked = !v.locked;
                yield (v.locked ? "施錠しました: " : "解錠しました: ") + label;
            }
            case "admin_remove" -> {
                if (!v.riders.isEmpty()) {
                    yield "乗車中の車両は削除できません: " + label;
                }
                yield VehicleManager.INSTANCE.remove(v.uuid)
                        ? "車両を削除しました: " + label
                        : "削除できませんでした: " + label;
            }
            default -> "";
        };
        if (!msg.isEmpty()) {
            NotifyLog.push(player.getUUID(), "【管理】" + msg);
            player.sendSystemMessage(Component.literal(msg));
        }
        sendAdminData(server, player);
    }

    /** The road vehicle named by uuid, but only if the player holds its key. */
    private static VehicleState keyedRoadVehicle(ServerPlayer player, String uuidStr) {
        UUID uuid;
        try {
            uuid = UUID.fromString(uuidStr);
        } catch (IllegalArgumentException e) {
            return null;
        }
        VehicleState v = VehicleManager.INSTANCE.get(uuid);
        if (v == null) return null;
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        if (def == null || !"road".equals(def.category())) return null;
        if (!UtBlocks.hasKey(player, v.uuid)) return null;
        return v;
    }

    // ------------------------------------------------------------------
    // Notification watchers
    // ------------------------------------------------------------------

    /** A manned autopilot drive in progress, watched for its outcome. */
    private static final class DriveWatch {
        final UUID vehicleUuid;
        final String label;
        Vec3 target;

        DriveWatch(UUID vehicleUuid, String label) {
            this.vehicleUuid = vehicleUuid;
            this.label = label;
        }
    }

    private static final Map<UUID, DriveWatch> driveWatches = new HashMap<>();
    /** Label of the most recent drive start per player (from the start message). */
    private static final Map<UUID, String> pendingLabels = new HashMap<>();
    private static final Map<UUID, Double> lastEnergy = new HashMap<>();
    private static final Map<UUID, Boolean> wasRising = new HashMap<>();
    private static final Map<UUID, Boolean> chargeAnnounced = new HashMap<>();
    private static int tickCounter;

    /**
     * Feed a manned drive's start message (the exact string the player
     * already sees in chat) into the notification history. Refusals are
     * logged immediately; successful starts lend their destination
     * label to the arrival watch.
     */
    public static void recordDriveStart(ServerPlayer player, String startMessage) {
        if (startMessage == null) return;
        if (startMessage.startsWith("自動運転を開始できません")) {
            NotifyLog.push(player.getUUID(), startMessage);
            return;
        }
        String prefix = "自動運転を開始しました: ";
        if (startMessage.startsWith(prefix)) {
            String label = startMessage.substring(prefix.length());
            int cut = label.indexOf('（');
            if (cut >= 0) label = label.substring(0, cut);
            pendingLabels.put(player.getUUID(), label);
            NotifyLog.push(player.getUUID(), "自動運転を開始しました: " + label);
        }
    }

    /** Called once per server tick from the server tick hook. */
    public static void tickWatchers(MinecraftServer server) {
        // Session 3, team N: the car navi has its own 10-tick cadence
        // and hooks in here so no extra tick registration was needed.
        NaviService.tick(server);
        if (++tickCounter % 20 != 0) return;
        watchDrives(server);
        watchCharging(server);
    }

    private static void watchDrives(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID me = player.getUUID();
            VehicleState ridden = VehicleManager.INSTANCE.vehicleOf(me);
            boolean driving = ridden != null
                    && RoadDriveManager.INSTANCE.isDriving(ridden.uuid);
            DriveWatch watch = driveWatches.get(me);
            if (driving) {
                if (watch == null || !watch.vehicleUuid.equals(ridden.uuid)) {
                    watch = new DriveWatch(ridden.uuid,
                            pendingLabels.getOrDefault(me, "目的地"));
                    driveWatches.put(me, watch);
                }
                List<Vec3> route = RoadDriveManager.INSTANCE.activeRoutePoints(ridden.uuid);
                if (!route.isEmpty()) watch.target = route.get(route.size() - 1);
            } else if (watch != null) {
                driveWatches.remove(me);
                VehicleState v = VehicleManager.INSTANCE.get(watch.vehicleUuid);
                if (v != null && watch.target != null) {
                    double dx = v.position.x - watch.target.x;
                    double dz = v.position.z - watch.target.z;
                    if (Math.hypot(dx, dz) <= 2.5) {
                        NotifyLog.push(me, "到着しました: " + watch.label);
                    } else {
                        NotifyLog.push(me, "自動運転が終了しました: " + watch.label);
                    }
                }
            }
        }
    }

    private static void watchCharging(MinecraftServer server) {
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"road".equals(def.category())
                    || !"battery".equals(def.powerType())) {
                continue;
            }
            double prev = lastEnergy.getOrDefault(v.uuid, v.energy);
            boolean rising = v.energy > prev + 1e-9;
            if (rising && v.energy < 0.999) wasRising.put(v.uuid, true);
            if (v.energy >= 0.999
                    && wasRising.getOrDefault(v.uuid, false)
                    && !chargeAnnounced.getOrDefault(v.uuid, false)) {
                // The charge was observed rising and has reached full.
                chargeAnnounced.put(v.uuid, true);
                String msg = "充電が完了しました: " + shortName(v.definitionId);
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (UtBlocks.hasKey(p, v.uuid)) {
                        NotifyLog.push(p.getUUID(), msg);
                        p.sendSystemMessage(Component.literal(msg));
                    }
                }
            }
            if (v.energy < 0.99) {
                wasRising.put(v.uuid, false);
                chargeAnnounced.put(v.uuid, false);
            }
            lastEnergy.put(v.uuid, v.energy);
        }
    }

    /** Drop all runtime state (world stop / switch). */
    public static void clear() {
        SnsService.clear(); // session5-sns
        NaviService.clear();
        driveWatches.clear();
        pendingLabels.clear();
        lastEnergy.clear();
        wasRising.clear();
        chargeAnnounced.clear();
    }
}
