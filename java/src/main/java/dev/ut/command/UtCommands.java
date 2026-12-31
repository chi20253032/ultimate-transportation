package dev.ut.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.ut.block.UtBlocks;
import dev.ut.infra.InfraManager;
import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * /ut commands: help / spawn / list / remove / couple / board / leave / stop.
 * Spawning a vehicle creates a data object in VehicleManager only.
 */
public final class UtCommands {
    private UtCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
                                CommandBuildContext registryAccess,
                                Commands.CommandSelection environment) {
        dispatcher.register(Commands.literal("ut")
                .then(Commands.literal("help").executes(UtCommands::help))
                .then(Commands.literal("spawn")
                        // Greedy string, not word(): word() rejects ':',
                        // so "/ut spawn ut:city_car" died in the parser
                        // ("文字の間に空白を入れてください") before the handler's
                        // namespace normalisation could ever run. The
                        // definition id is the last argument, so taking
                        // the rest of the line is safe.
                        .then(Commands.argument("definition", StringArgument.greedyString())
                                .suggests(live(builder -> {
                                    for (VehicleDefinition d : VehicleManager.INSTANCE.definitions()) {
                                        builder.suggest(d.id());
                                    }
                                }))
                                .executes(UtCommands::spawn)))
                .then(Commands.literal("list").executes(UtCommands::list))
                .then(Commands.literal("remove")
                        // Safe removal (session 3, team P): plain
                        // "/ut remove <uuid>" keeps working, but now
                        // goes through UtAdmin.removeSafely — it
                        // refuses while riders are aboard, a taxi
                        // session owns the vehicle, or the vehicle is
                        // part of a multi-car consist, and it stops
                        // the vehicle's automation before deleting.
                        .then(Commands.literal("near").executes(UtCommands::removeNear))
                        .then(Commands.literal("confirm").executes(UtCommands::removeConfirm))
                        .then(Commands.literal("consist")
                                .then(Commands.argument("uuid", StringArgument.string())
                                        .suggests(live(UtCommands::suggestVehicleUuids))
                                        .executes(UtCommands::removeConsist)))
                        .then(Commands.literal("type")
                                .then(Commands.argument("definition", StringArgument.greedyString())
                                        .suggests(live(builder -> {
                                            for (VehicleDefinition d : VehicleManager.INSTANCE.definitions()) {
                                                builder.suggest(d.id());
                                            }
                                            builder.suggest("all");
                                        }))
                                        .executes(UtCommands::removeType)))
                        .then(Commands.argument("uuid", StringArgument.string())
                                .suggests(live(UtCommands::suggestVehicleUuids))
                                .executes(UtCommands::remove)))
                .then(Commands.literal("admin")
                        .executes(UtCommands::adminStatus)
                        .then(Commands.literal("status").executes(UtCommands::adminStatus))
                        .then(Commands.literal("list")
                                .executes(UtCommands::adminList)
                                .then(Commands.argument("category", StringArgument.word())
                                        .suggests(live(builder -> {
                                            builder.suggest("rail");
                                            builder.suggest("road");
                                            builder.suggest("air");
                                            builder.suggest("water");
                                        }))
                                        .executes(UtCommands::adminList)))
                        .then(Commands.literal("info")
                                .then(Commands.argument("uuid", StringArgument.string())
                                        .suggests(live(UtCommands::suggestVehicleUuids))
                                        .executes(UtCommands::adminInfo)))
                        .then(Commands.literal("tp")
                                .then(Commands.argument("uuid", StringArgument.string())
                                        .suggests(live(UtCommands::suggestVehicleUuids))
                                        .executes(UtCommands::adminTp)))
                        .then(Commands.literal("stopall").executes(UtCommands::adminStopAll))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("uuid", StringArgument.string())
                                        .suggests(live(UtCommands::suggestVehicleUuids))
                                        .executes(UtCommands::remove))))
                .then(Commands.literal("couple").executes(UtCommands::coupleNearby))
                .then(Commands.literal("board").executes(UtCommands::boardNearest))
                .then(Commands.literal("leave").executes(UtCommands::leave))
                .then(Commands.literal("stand").executes(UtCommands::stand))
                .then(Commands.literal("stop").executes(UtCommands::stopRiding))
                .then(Commands.literal("drive")
                        .then(Commands.literal("list").executes(UtCommands::driveList))
                        .then(Commands.literal("menu").executes(UtCommands::driveMenu))
                        .then(Commands.literal("go")
                                .then(Commands.argument("index", IntegerArgument.integer(1))
                                        .executes(UtCommands::driveGo)))
                        .then(Commands.literal("point")
                                .then(Commands.argument("x", DoubleArgument.doubleArg())
                                        .then(Commands.argument("z", DoubleArgument.doubleArg())
                                                .executes(UtCommands::drivePoint))))
                        .then(Commands.literal("stop").executes(UtCommands::driveStop)))
                .then(Commands.literal("taxi").executes(UtCommands::callTaxi))
                .then(Commands.literal("phone").executes(UtCommands::givePhone))
                .then(Commands.literal("lock").executes(UtCommands::lockVehicle))
                .then(Commands.literal("unlock").executes(UtCommands::unlockVehicle))
                .then(Commands.literal("key").executes(UtCommands::issueKey))
                .then(Commands.literal("battery")
                        .executes(UtCommands::batteryShow)
                        .then(Commands.literal("set")
                                .then(Commands.argument("percent", IntegerArgument.integer(0, 100))
                                        .executes(UtCommands::batterySet))))
                .then(Commands.literal("infra")
                        .then(Commands.literal("anchor").executes(UtCommands::infraAnchor))
                        .then(Commands.literal("status").executes(UtCommands::infraStatus))
                        .then(Commands.literal("auto").executes(UtCommands::infraAuto))
                        .then(Commands.literal("build")
                                .then(Commands.argument("station", StringArgument.word())
                                        .suggests(live(builder -> {
                                            for (String k : InfraManager.INSTANCE.stationKeys()) {
                                                builder.suggest(k);
                                            }
                                            builder.suggest("all");
                                        }))
                                        .executes(UtCommands::infraBuild)))
                        .then(Commands.literal("clear")
                                .then(Commands.argument("station", StringArgument.word())
                                        .suggests(live(builder -> {
                                            for (String k : InfraManager.INSTANCE.stationKeys()) {
                                                builder.suggest(k);
                                            }
                                            builder.suggest("all");
                                        }))
                                        .executes(UtCommands::infraClear)))));
    }

    /** Suggestions that only the server knows; the game asks it as the player types. */
    static SuggestionProvider<CommandSourceStack> live(java.util.function.Consumer<SuggestionsBuilder> fill) {
        return SuggestionProviders.serverOnly((server, ctx, builder) -> {
            fill.accept(builder);
            return builder.buildFuture();
        });
    }

    private static int help(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> Component.literal(String.join("\n",
                "ULTIMATE TRANSPORTATION の使い方",
                "【運転】W 加速、S ブレーキ、A / D ハンドル。G 操作画面、J 警笛、V 降りる、B 駐車アシスト、X 長押しで自動運転を止める",
                "車両のアイテムを地面に右クリックすると置けます。車両を右クリックでドア、もう一度で乗車。しゃがんで2回右クリックで片づけ",
                "/ut spawn <車両> — 3 m 先に車両を出す（途中まで打つと候補が出ます）",
                "/ut board — 12 m 以内のいちばん近い車両に乗る ・ /ut leave — 降りる ・ /ut stand — 車内で立つ、座る",
                "/ut stop — 運転中の車両をブレーキで止める",
                "/ut list — 車両の一覧 ・ /ut couple — 40 m 以内の車両をつないで編成にする",
                "/ut paint <色|#RRGGBB|元> — 塗装する ・ /ut sign <文字> — 行先表示に書く",
                "【線路】/ut line tool — 線路の道具をもらう。地面を順に右クリック（しゃがむと駅）、最後に空中を右クリックで完成",
                "/ut line train <路線> <commuter|shinkansen|express|tram|maglev> [両数] — 電車を走らせる",
                "【道路】/ut drive list — 行き先の一覧 ・ /ut drive go <番号> — そこへ自動運転 ・ /ut drive menu — 地図から選ぶ",
                "/ut drive point <x> <z> — 座標へ自動運転 ・ /ut drive stop — やめる（ハンドルやペダルに触れても止まります）",
                "/ut taxi — タクシーを呼ぶ。乗ったらスマホで行き先を選び、H 長押しで発進",
                "/ut phone — スマートフォンをもらう（タクシー、呼び寄せ、施錠、お知らせ）",
                "/ut lock・/ut unlock — 施錠と解錠（鍵が必要） ・ /ut key — 8 m 以内の道路車両の鍵をもらう",
                "/ut battery — 電池の残り。駐車ブロックに止めると充電されます",
                "【片づけ】/ut remove near — 16 m 以内のいちばん近い車両を消す ・ /ut remove <UUID> — 選んで消す",
                "/ut remove consist <UUID> — 編成ごと消す ・ /ut remove type <車両|all> — まとめて消す（30 秒以内に /ut remove confirm）",
                "/ut admin status・list・info・tp・stopall — 全体の管理",
                "【見本の路線】/ut infra anchor — 今いる所を起点に置く ・ /ut infra build <駅|all>・clear — 駅を建てる、消す",
                "/ut infra auto — 近くの電車の自動運転 ・ /ut infra status — 信号と発車案内",
                "/utsettings — 見た目や速度の表示などの設定（G の操作画面からも開けます）")), false);
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        // Both "city_car" and "ut:city_car" resolve to the same
        // definition: a bare path gets the ut: namespace, a fully
        // qualified id is used as given (a foreign namespace simply
        // finds no definition and errors honestly below).
        String rawDefId = StringArgument.getString(ctx, "definition").trim();
        final String defId = rawDefId.contains(":") ? rawDefId : "ut:" + rawDefId;
        Vec3 pos = player.position().add(0, 0, 3);
        VehicleState v = VehicleManager.INSTANCE.spawn(defId, player.level(), pos, player.getYRot());
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("その名前の車両はありません: " + defId));
            return 0;
        }
        VehicleManager.INSTANCE.setCurrentPlayers(ctx.getSource().getServer().getPlayerList().getPlayers());
        VehicleManager.INSTANCE.broadcastAll();
        final VehicleState spawned = v;
        ctx.getSource().sendSuccess(() -> Component.literal(dev.ut.vehicle.Names.of(spawned) + "を出しました。"), false);
        // Road vehicles are EVs with a key: they spawn locked and the
        // spawner receives the key item bound to this vehicle.
        VehicleDefinition def = VehicleManager.INSTANCE.definition(defId);
        if (def != null && "road".equals(def.category())) {
            v.locked = true;
            v.owner = player.getUUID();
            boolean given = player.getInventory().add(UtBlocks.makeKey(v.uuid, defId));
            if (!given) player.drop(UtBlocks.makeKey(v.uuid, defId), false, net.minecraft.util.Prediction.SERVER_ONLY);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "この車には鍵がかかっています。車両キーを渡しました。"
                            + "鍵がないと運転できません（/ut unlock で解錠、/ut key で再発行）。"), false);
        }
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> {
            StringBuilder sb = new StringBuilder("車両の一覧:\n");
            for (VehicleState v : VehicleManager.INSTANCE.all()) {
                sb.append("- ").append(dev.ut.vehicle.Names.of(v)).append(" ").append(v.uuid)
                        .append(String.format("（%.0f, %.0f, %.0f）%.0f km/h",
                                v.position.x, v.position.y, v.position.z, v.speed * 3.6));
                VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
                if (def != null && "road".equals(def.category())) {
                    sb.append(String.format(" 電池 %.0f%%", v.energy * 100.0));
                    if ("battery".equals(def.powerType())) sb.append(v.locked ? " 施錠中" : " 解錠");
                }
                sb.append("\n");
            }
            return Component.literal(sb.toString());
        }, false);
        return 1;
    }

    // ------------------------------------------------------------------
    // Safe vehicle removal + mod administration (session 3, team P).
    // All logic lives in UtAdmin so the smartphone management tab
    // (team N) shares exactly the same behaviour.
    // ------------------------------------------------------------------

    private static void suggestVehicleUuids(SuggestionsBuilder builder) {
        for (VehicleState v : VehicleManager.INSTANCE.all()) builder.suggest(v.uuid.toString());
    }

    /** Resolve a full UUID or unique prefix; sends the error itself. Null = failed. */
    private static VehicleState resolveVehicle(CommandContext<CommandSourceStack> ctx, String raw) {
        List<VehicleState> matches = UtAdmin.findMatches(raw);
        if (matches.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("車両が見つかりません: " + raw));
            return null;
        }
        if (matches.size() > 1) {
            StringBuilder sb = new StringBuilder("UUIDが複数に一致します。完全なUUIDを指定してください:\n");
            for (VehicleState v : matches) {
                sb.append("- ").append(UtAdmin.describe(v)).append(" ").append(v.uuid).append("\n");
            }
            ctx.getSource().sendFailure(Component.literal(sb.toString().stripTrailing()));
            return null;
        }
        return matches.get(0);
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgument.getString(ctx, "uuid");
        VehicleState v = resolveVehicle(ctx, raw);
        if (v == null) return 0;
        UtAdmin.RemoveOutcome out = UtAdmin.removeSafely(v);
        if (out.ok()) {
            ctx.getSource().sendSuccess(() -> Component.literal(out.message()), false);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal(out.message()));
        return 0;
    }

    private static int removeNear(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState best = null;
        double bestDist = 16.0;
        for (VehicleState v : VehicleManager.INSTANCE.in(player.level())) {
            double d = v.position.distanceTo(player.position());
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        if (best == null) {
            ctx.getSource().sendFailure(Component.literal("16 m以内に車両がありません。"));
            return 0;
        }
        UtAdmin.RemoveOutcome out = UtAdmin.removeSafely(best);
        if (out.ok()) {
            ctx.getSource().sendSuccess(() -> Component.literal(out.message()), false);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal(out.message()));
        return 0;
    }

    private static int removeConsist(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgument.getString(ctx, "uuid");
        VehicleState v = resolveVehicle(ctx, raw);
        if (v == null) return 0;
        if (v.consistId == null || UtAdmin.consistMembers(v).size() <= 1) {
            ctx.getSource().sendFailure(Component.literal(
                    "この車両は編成に属していません。単体削除は /ut remove <uuid> を使ってください。"));
            return 0;
        }
        UtAdmin.RemoveOutcome out = UtAdmin.removeConsist(v);
        if (out.ok()) {
            ctx.getSource().sendSuccess(() -> Component.literal(out.message()), false);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal(out.message()));
        return 0;
    }

    /** A pending bulk removal awaiting "/ut remove confirm". */
    private record PendingRemoval(List<UUID> vehicleUuids, String label, long expiresAtMillis) {
    }

    private static final java.util.Map<String, PendingRemoval> PENDING_REMOVALS = new java.util.HashMap<>();
    private static final long PENDING_TTL_MILLIS = 30_000;

    private static String pendingKey(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        return player != null ? player.getUUID().toString() : "console";
    }

    private static int removeType(CommandContext<CommandSourceStack> ctx) {
        String rawDef = StringArgument.getString(ctx, "definition").trim();
        boolean all = rawDef.equalsIgnoreCase("all");
        final String defId = all ? null
                : (rawDef.contains(":") ? rawDef : "ut:" + rawDef);
        if (!all && VehicleManager.INSTANCE.definition(defId) == null) {
            ctx.getSource().sendFailure(Component.literal("その名前の車両はありません: " + defId));
            return 0;
        }
        List<VehicleState> targets = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (!all && !defId.equals(v.definitionId)) continue;
            List<String> blockers = UtAdmin.removalBlockers(v, false);
            if (blockers.isEmpty()) {
                targets.add(v);
            } else {
                skipped.add(UtAdmin.describe(v) + " — " + String.join("、", blockers));
            }
        }
        String label = all ? "全車両" : defId;
        if (targets.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    label + ": 削除できる車両がありません（対象なし、または全て削除不可の状態です）。"), false);
            if (!skipped.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal(
                        "削除不可:\n" + String.join("\n", skipped)), false);
            }
            return 1;
        }
        PENDING_REMOVALS.put(pendingKey(ctx), new PendingRemoval(
                targets.stream().map(v -> v.uuid).toList(),
                label, System.currentTimeMillis() + PENDING_TTL_MILLIS));
        StringBuilder sb = new StringBuilder();
        sb.append(label).append(" のうち ").append(targets.size())
                .append(" 台を削除します。対象:\n");
        for (VehicleState v : targets) {
            sb.append("- ").append(UtAdmin.describe(v)).append("\n");
        }
        if (!skipped.isEmpty()) {
            sb.append("削除不可（スキップ） ").append(skipped.size()).append(" 台:\n");
            for (String s : skipped) sb.append("- ").append(s).append("\n");
        }
        sb.append("実行するには 30 秒以内に /ut remove confirm と入力してください。");
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static int removeConfirm(CommandContext<CommandSourceStack> ctx) {
        PendingRemoval pending = PENDING_REMOVALS.remove(pendingKey(ctx));
        if (pending == null || System.currentTimeMillis() > pending.expiresAtMillis()) {
            ctx.getSource().sendFailure(Component.literal(
                    "確認待ちの削除がありません。先に /ut remove type <車種|all> を実行してください。"));
            return 0;
        }
        int removed = 0;
        List<String> failed = new ArrayList<>();
        for (UUID uuid : pending.vehicleUuids()) {
            VehicleState v = VehicleManager.INSTANCE.get(uuid);
            if (v == null) continue; // already gone by other means
            UtAdmin.RemoveOutcome out = UtAdmin.removeSafely(v);
            if (out.ok()) {
                removed++;
            } else {
                failed.add(out.message());
            }
        }
        final int removedCount = removed;
        ctx.getSource().sendSuccess(() -> Component.literal(
                pending.label() + ": " + removedCount + " 台を削除しました。"), false);
        for (String f : failed) {
            ctx.getSource().sendFailure(Component.literal(f));
        }
        return removed > 0 ? 1 : 0;
    }

    // ------------------------------------------------------------------
    // /ut admin — mod-wide management (foundation: UtAdmin)
    // ------------------------------------------------------------------

    private static int adminStatus(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> Component.literal(UtAdmin.statsText()), false);
        return 1;
    }

    private static int adminList(CommandContext<CommandSourceStack> ctx) {
        // getArgument throws when the optional category node was not used.
        String cat;
        try {
            cat = StringArgument.getString(ctx, "category");
        } catch (IllegalArgumentException e) {
            cat = null;
        }
        final String category = cat;
        ctx.getSource().sendSuccess(() -> Component.literal(UtAdmin.listText(category)), false);
        return 1;
    }

    private static int adminInfo(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgument.getString(ctx, "uuid");
        VehicleState v = resolveVehicle(ctx, raw);
        if (v == null) return 0;
        StringBuilder sb = new StringBuilder();
        sb.append(UtAdmin.describe(v)).append("\n");
        sb.append("UUID: ").append(v.uuid).append("\n");
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        if (def != null) {
            sb.append("カテゴリ: ").append(def.category())
                    .append(" / 動力: ").append(def.powerType())
                    .append(" / 最高速度 ").append(String.format("%.1f", def.maxSpeed())).append(" m/s\n");
        }
        if (!v.riders.isEmpty()) {
            sb.append("乗員UUID: ").append(v.riders.keySet()).append("\n");
        }
        sb.append("ドア: ").append(v.doorsOpen ? "開" : "閉")
                .append(" / ライト: ").append(v.lightsOn ? "点灯" : "消灯");
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static int adminTp(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        String raw = StringArgument.getString(ctx, "uuid");
        VehicleState v = resolveVehicle(ctx, raw);
        if (v == null) return 0;
        ServerLevel there = VehicleManager.levelOf(ctx.getSource().getServer(), v);
        player.teleportTo(there, v.position.x, v.position.y + 1.0, v.position.z, java.util.Set.of(), player.getYRot(), player.getXRot(), true);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "車両へテレポートしました: " + UtAdmin.describe(v)), false);
        return 1;
    }

    private static int adminStopAll(CommandContext<CommandSourceStack> ctx) {
        String msg = UtAdmin.stopAllAutomation();
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    /** Couple all rail vehicles within 30 m of the player, ordered by distance along -Z of the head. */
    private static int coupleNearby(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        List<VehicleState> near = new ArrayList<>();
        for (VehicleState v : VehicleManager.INSTANCE.in(player.level())) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def != null && def.couplable() && v.position.distanceTo(player.position()) < 40) {
                near.add(v);
            }
        }
        near.sort((a, b) -> Double.compare(b.position.z, a.position.z)); // head = largest z first
        if (near.size() < 2) {
            ctx.getSource().sendFailure(Component.literal("つなげる車両が、40 m 以内に2両以上必要です。"));
            return 0;
        }
        List<UUID> ids = new ArrayList<>();
        for (VehicleState v : near) ids.add(v.uuid);
        UUID consistId = VehicleManager.INSTANCE.formConsist(ids);
        ctx.getSource().sendSuccess(() -> Component.literal(ids.size() + "両をつないで編成にしました。"), false);
        return 1;
    }

    private static int boardNearest(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState best = null;
        double bestDist = 12.0;
        for (VehicleState v : VehicleManager.INSTANCE.in(player.level())) {
            double d = v.position.distanceTo(player.position());
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        if (best == null) {
            ctx.getSource().sendFailure(Component.literal("12 m 以内に車両がありません。"));
            return 0;
        }
        // Session 2: board() itself enforces the vehicle key on
        // locked road vehicles and returns a refusal message.
        String refusal = VehicleManager.INSTANCE.board(player, best, 0);
        if (refusal != null) {
            ctx.getSource().sendFailure(Component.literal(refusal));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("運転席に乗りました。W で進み、S で止まり、J で警笛、V で降ります。"), false);
        return 1;
    }

    /** Lines, stations and signals are things of the overworld. */
    private static boolean elsewhere(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getLevel().dimension() == net.minecraft.world.level.Level.OVERWORLD) return false;
        ctx.getSource().sendFailure(Component.literal("線路と駅は、地上の世界で使えます。"));
        return true;
    }

    private static int infraAnchor(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null || elsewhere(ctx)) return 0;
        InfraManager.INSTANCE.setAnchor(player.position());
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "（%.0f, %.0f, %.0f）を起点に、見本の路線を置きました。信号機 %d 基、駅 %d か所、%d 路線、全長 %.0f m です。",
                player.position().x, player.position().y, player.position().z,
                InfraManager.INSTANCE.totalBlocks(), InfraManager.INSTANCE.stationCount(),
                InfraManager.INSTANCE.routes().size(),
                InfraManager.INSTANCE.totalLength())), false);
        return 1;
    }

    private static int infraStatus(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendSuccess(() -> Component.literal(
                InfraManager.INSTANCE.statusText(ctx.getSource().getServer())), false);
        return 1;
    }

    private static int infraBuild(CommandContext<CommandSourceStack> ctx) {
        String key = StringArgument.getString(ctx, "station").toLowerCase();
        if (elsewhere(ctx)) return 0;
        ServerLevel world = ctx.getSource().getLevel();
        String result = InfraManager.INSTANCE.buildStation(world, key);
        if (result.startsWith("できません")) {
            ctx.getSource().sendFailure(Component.literal(result));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static int infraClear(CommandContext<CommandSourceStack> ctx) {
        String key = StringArgument.getString(ctx, "station").toLowerCase();
        if (elsewhere(ctx)) return 0;
        ServerLevel world = ctx.getSource().getLevel();
        String result = InfraManager.INSTANCE.clearStation(world, key);
        if (result.startsWith("できません")) {
            ctx.getSource().sendFailure(Component.literal(result));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static int infraAuto(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState best = null;
        double bestDist = 25.0;
        for (VehicleState v : VehicleManager.INSTANCE.in(player.level())) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"rail".equals(def.category())) continue;
            double d = v.position.distanceTo(player.position());
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        if (best == null) {
            ctx.getSource().sendFailure(Component.literal("25 m 以内に電車がありません。"));
            return 0;
        }
        VehicleState head = VehicleManager.INSTANCE.consistHead(best);
        String result = InfraManager.INSTANCE.toggleAutopilot(head);
        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        // Aboard in any mode counts: a standing player disembarks too.
        VehicleState v = VehicleManager.INSTANCE.vehicleAboard(player.getUUID());
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("車両に乗っていません。"));
            return 0;
        }
        // Easy disembark (session 2 additions): land beside the vehicle
        // on a safe spot instead of being left at the seat position.
        VehicleManager.INSTANCE.disembarkToGround(player);
        ctx.getSource().sendSuccess(() -> Component.literal(
                dev.ut.vehicle.Names.of(v) + "から降りました。"), false);
        return 1;
    }

    /** Stand up / sit down inside the vehicle (improvement item 6). */
    private static int stand(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        String msg = VehicleManager.INSTANCE.toggleStand(player);
        if (msg == null) {
            ctx.getSource().sendFailure(Component.literal("車両に乗っていません。"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static int stopRiding(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState ridden = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (ridden == null) {
            ctx.getSource().sendFailure(Component.literal("車両に乗っていません。"));
            return 0;
        }
        // Brake the consist head, exactly where driving input lands:
        // setting brake on a follower car never reaches the physics
        // integration (followers do not integrate), so the old code
        // silently did nothing when the player rode a non-head car.
        VehicleState v = VehicleManager.INSTANCE.consistHead(ridden);
        if (InfraManager.INSTANCE.isAutopilot(v.uuid)) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "自動運転中なので、/ut stop では止まりません。先に X を長押しして自動運転を止めてください。"), false);
            return 1;
        }
        v.throttle = 0;
        v.brake = 1.0;
        // Server-side hold: without it, the next input payload (sent
        // every tick while a key is held, plus one all-zero payload on
        // key release) overwrote this brake and the stop failed.
        v.stopHold = true;
        final VehicleState target = v;
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "%sを止めています（%.0f km/h）。止まってからアクセルを離すと、また走れます。",
                dev.ut.vehicle.Names.of(target), target.speed * 3.6)), false);
        return 1;
    }

    // ------------------------------------------------------------------
    // Road autopilot / key / battery commands
    // ------------------------------------------------------------------

    /** The road vehicle the player is driving (seat 0), or null. */
    private static VehicleState drivenRoadVehicle(ServerPlayer player) {
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (v == null) return null;
        Integer seat = v.riders.get(player.getUUID());
        if (seat == null || seat != 0) return null;
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        if (def == null || !"road".equals(def.category())) return null;
        return v;
    }

    /** The road vehicle driven by the player, else the nearest within range. */
    private static VehicleState roadVehicleNear(ServerPlayer player, double range) {
        VehicleState driven = drivenRoadVehicle(player);
        if (driven != null) return driven;
        VehicleState best = null;
        double bestDist = range;
        for (VehicleState v : VehicleManager.INSTANCE.in(player.level())) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            if (def == null || !"road".equals(def.category())) continue;
            double d = v.position.distanceTo(player.position());
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        return best;
    }

    private static int driveList(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = drivenRoadVehicle(player);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("道路車両の運転席に座ってください（/ut board）。"));
            return 0;
        }
        List<RoadDriveManager.Destination> dests =
                RoadDriveManager.INSTANCE.computeDestinations(ctx.getSource().getLevel(), v);
        RoadDriveManager.INSTANCE.rememberDestinations(player.getUUID(), dests);
        if (dests.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "目的地が見つかりません。駐車ブロックを置くか、/ut drive point <x> <z> で座標指定してください。"), false);
            return 1;
        }
        StringBuilder sb = new StringBuilder("目的地一覧（/ut drive go <番号> で発進）:\n");
        for (int i = 0; i < dests.size(); i++) {
            sb.append(i + 1).append(". ").append(dests.get(i).label()).append("\n");
        }
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    /** Compute destinations and open the client's autopilot map screen. */
    private static int driveMenu(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = drivenRoadVehicle(player);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("道路車両の運転席に座ってください（/ut board）。"));
            return 0;
        }
        List<RoadDriveManager.Destination> dests =
                RoadDriveManager.INSTANCE.computeDestinations(ctx.getSource().getLevel(), v);
        RoadDriveManager.INSTANCE.rememberDestinations(player.getUUID(), dests);
        // Route-planning session (items 9-12): attach each destination's
        // precomputed route preview and the active drive's route, if any.
        List<RoadDriveManager.PlanResult> previews =
                RoadDriveManager.INSTANCE.planPreviews(ctx.getSource().getLevel(), v, dests);
        List<dev.ut.network.DestinationListPayload.Entry> entries = new ArrayList<>();
        for (int i = 0; i < dests.size(); i++) {
            RoadDriveManager.Destination d = dests.get(i);
            RoadDriveManager.PlanResult p = i < previews.size() ? previews.get(i) : null;
            List<dev.ut.network.DestinationListPayload.RoutePoint> route = new ArrayList<>();
            if (p != null) {
                for (Vec3 wp : p.waypoints()) {
                    route.add(new dev.ut.network.DestinationListPayload.RoutePoint(wp.x, wp.z));
                }
            }
            entries.add(new dev.ut.network.DestinationListPayload.Entry(
                    d.label(), d.target().x, d.target().y, d.target().z, d.parking(), d.heightSensitive(),
                    route, p != null, p != null && p.reachable()));
        }
        List<dev.ut.network.DestinationListPayload.RoutePoint> activeRoute = new ArrayList<>();
        for (Vec3 wp : RoadDriveManager.INSTANCE.activeRoutePoints(v.uuid)) {
            activeRoute.add(new dev.ut.network.DestinationListPayload.RoutePoint(wp.x, wp.z));
        }
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player,
                new dev.ut.network.DestinationListPayload(v.position.x, v.position.z, entries, activeRoute));
        ctx.getSource().sendSuccess(() -> Component.literal("目的地マップを開きました。"), false);
        return 1;
    }

    private static int driveGo(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = drivenRoadVehicle(player);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("道路車両の運転席に座ってください（/ut board）。"));
            return 0;
        }
        if (dev.ut.phone.TaxiService.TAXI_DEF.equals(v.definitionId)) {
            ctx.getSource().sendFailure(Component.literal(
                    "タクシー乗車中は通常の自動運転は使えません。行き先はスマホで指定し、発進キーを長押ししてください。"));
            return 0;
        }
        if (v.locked && !UtBlocks.hasKey(player, v.uuid)) {
            ctx.getSource().sendFailure(Component.literal("施錠されています。対応する車両キーが必要です。"));
            return 0;
        }
        int index = IntegerArgument.getInteger(ctx, "index");
        List<RoadDriveManager.Destination> dests =
                RoadDriveManager.INSTANCE.lastDestinations(player.getUUID());
        if (index < 1 || index > dests.size()) {
            ctx.getSource().sendFailure(Component.literal("先に /ut drive list で目的地を確認してください。"));
            return 0;
        }
        VehicleManager.INSTANCE.cancelParkAssist(v.uuid);
        String msg = RoadDriveManager.INSTANCE.startDrive(
                ctx.getSource().getServer(), player, v, dests.get(index - 1));
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        dev.ut.phone.PhoneService.recordDriveStart(player, msg);
        return 1;
    }

    private static int drivePoint(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = drivenRoadVehicle(player);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("道路車両の運転席に座ってください（/ut board）。"));
            return 0;
        }
        if (dev.ut.phone.TaxiService.TAXI_DEF.equals(v.definitionId)) {
            ctx.getSource().sendFailure(Component.literal(
                    "タクシー乗車中は通常の自動運転は使えません。行き先はスマホで指定し、発進キーを長押ししてください。"));
            return 0;
        }
        if (v.locked && !UtBlocks.hasKey(player, v.uuid)) {
            ctx.getSource().sendFailure(Component.literal("施錠されています。対応する車両キーが必要です。"));
            return 0;
        }
        double x = DoubleArgument.getDouble(ctx, "x");
        double z = DoubleArgument.getDouble(ctx, "z");
        RoadDriveManager.Destination dest = new RoadDriveManager.Destination(
                String.format("座標 (%.0f, %.0f)", x, z), new Vec3(x, v.position.y, z), false, false);
        VehicleManager.INSTANCE.cancelParkAssist(v.uuid);
        String msg = RoadDriveManager.INSTANCE.startDrive(ctx.getSource().getServer(), player, v, dest);
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        dev.ut.phone.PhoneService.recordDriveStart(player, msg);
        return 1;
    }

    // ------------------------------------------------------------------
    // Taxi / smartphone commands (improvement session 2, team C)
    // ------------------------------------------------------------------

    /** Call a taxi to the player's position (same path as the phone). */
    private static int callTaxi(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        String msg = dev.ut.phone.TaxiService.INSTANCE.callTaxi(ctx.getSource().getServer(), player);
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    /** Hand the player the smartphone item. */
    private static int givePhone(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        boolean given = player.getInventory().add(
                new net.minecraft.world.item.ItemStack(dev.ut.phone.PhoneItems.SMARTPHONE));
        if (!given) {
            player.drop(new net.minecraft.world.item.ItemStack(dev.ut.phone.PhoneItems.SMARTPHONE), false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "スマートフォンを渡しました。手に持って右クリックで開きます。"), false);
        return 1;
    }

    private static int driveStop(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
        if (v != null && RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
            RoadDriveManager.INSTANCE.cancel(v.uuid, true);
            ctx.getSource().sendSuccess(() -> Component.literal("自動運転を解除しました。"), false);
            return 1;
        }
        ctx.getSource().sendFailure(Component.literal("自動運転中ではありません。"));
        return 0;
    }

    private static int lockVehicle(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = roadVehicleNear(player, 12.0);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("対象の道路車両がありません。"));
            return 0;
        }
        if (!UtBlocks.hasKey(player, v.uuid)) {
            ctx.getSource().sendFailure(Component.literal("施錠には対応する車両キーが必要です。"));
            return 0;
        }
        v.locked = true;
        ctx.getSource().sendSuccess(() -> Component.literal("施錠しました: " + dev.ut.vehicle.Names.of(v)), false);
        return 1;
    }

    private static int unlockVehicle(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = roadVehicleNear(player, 12.0);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("対象の道路車両がありません。"));
            return 0;
        }
        if (!v.locked) {
            ctx.getSource().sendSuccess(() -> Component.literal("すでに解錠されています: " + dev.ut.vehicle.Names.of(v)), false);
            return 1;
        }
        if (!UtBlocks.hasKey(player, v.uuid)) {
            ctx.getSource().sendFailure(Component.literal("解錠には対応する車両キーが必要です。"));
            return 0;
        }
        v.locked = false;
        ctx.getSource().sendSuccess(() -> Component.literal("解錠しました: " + dev.ut.vehicle.Names.of(v)), false);
        return 1;
    }

    /** A locked car gives its key again to the one who put it there, to a holder of its key and to an operator. */
    public static boolean mayHaveKey(ServerPlayer player, VehicleState v) {
        return !v.locked || v.owner == null || v.owner.equals(player.getUUID()) || UtBlocks.hasKey(player, v.uuid)
                || dev.ut.phone.PhoneService.isAdmin(player);
    }

    private static int issueKey(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = roadVehicleNear(player, 8.0);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("8 m 以内に道路車両がありません。"));
            return 0;
        }
        if (!mayHaveKey(player, v)) {
            ctx.getSource().sendFailure(Component.literal("この車は、ほかの人が置いて施錠しています。車両キーをもらえるのは、置いた人だけです。"));
            return 0;
        }
        boolean given = player.getInventory().add(UtBlocks.makeKey(v.uuid, v.definitionId));
        if (!given) player.drop(UtBlocks.makeKey(v.uuid, v.definitionId), false, net.minecraft.util.Prediction.SERVER_ONLY);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "車両キーを渡しました: " + dev.ut.vehicle.Names.of(v)), false);
        return 1;
    }

    private static int batteryShow(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = roadVehicleNear(player, 12.0);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("対象の道路車両がありません。"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "バッテリー: %.0f%%（%s）", v.energy * 100.0, dev.ut.vehicle.Names.of(v))), false);
        return 1;
    }

    private static int batterySet(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = roadVehicleNear(player, 12.0);
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("対象の道路車両がありません。"));
            return 0;
        }
        int percent = IntegerArgument.getInteger(ctx, "percent");
        v.energy = percent / 100.0;
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "バッテリーを設定しました: %d%% (%s)", percent, v.definitionId)), false);
        return 1;
    }
}
