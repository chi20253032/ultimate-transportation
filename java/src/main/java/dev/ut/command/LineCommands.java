package dev.ut.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.ut.infra.InfraManager;
import dev.ut.infra.OwnLine;
import dev.ut.infra.TrackDrafts;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /ut line …: the players' own lines. The screen of the track tool sends the same commands. */
public final class LineCommands {
    private LineCommands() {
    }

    /** What a train of each kind is made of: its first car and the cars between and behind. */
    public static final Map<String, List<String>> TRAINS = new java.util.LinkedHashMap<>();

    static {
        TRAINS.put("commuter", List.of("ut:commuter_train_front", "ut:commuter_train_car", "ut:commuter_train_front"));
        TRAINS.put("shinkansen", List.of("ut:shinkansen_front", "ut:shinkansen_car", "ut:shinkansen_front"));
        TRAINS.put("express", List.of("ut:express_front", "ut:express_car", "ut:express_front"));
        TRAINS.put("maglev", List.of("ut:maglev_shinkansen"));
        TRAINS.put("tram", List.of("ut:tram"));
    }

    public static final int MOST_CARS = 8;

    /** The cars of a train: a cab at both ends, middle cars between. Kinds with a single car stay single. */
    public static List<String> cars(String kind, int count) {
        List<String> parts = TRAINS.get(kind);
        if (parts == null) return List.of();
        List<String> out = new ArrayList<>();
        int n = parts.size() == 1 ? 1 : Math.max(1, Math.min(MOST_CARS, count));
        for (int i = 0; i < n; i++) out.add(i == 0 ? parts.get(0) : i == n - 1 ? parts.get(2) : parts.get(1));
        return out;
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ut").then(Commands.literal("line")
                .then(Commands.literal("list").executes(LineCommands::list))
                .then(Commands.literal("finish").executes(ctx -> player(ctx, TrackDrafts.INSTANCE::finish)))
                .then(Commands.literal("cancel").executes(ctx -> player(ctx, TrackDrafts.INSTANCE::cancel)))
                .then(Commands.literal("undo").executes(ctx -> player(ctx, p -> {
                    TrackDrafts.INSTANCE.air(p, true);
                    return "ひとつ戻しました。";
                })))
                .then(Commands.literal("tool").executes(ctx -> player(ctx, p -> {
                    p.getInventory().add(new net.minecraft.world.item.ItemStack(dev.ut.block.UtBlocks.TRACK_TOOL));
                    return "「線路づくり」の道具を渡しました。地面を右クリックすると線路が伸びます。";
                })))
                .then(Commands.literal("remove").then(line().executes(ctx -> on(ctx, own -> {
                    TrainsGone gone = clearTrains(own);
                    if (gone.kept > 0) return "人が乗っている電車があります。降りてから消してください。";
                    InfraManager.INSTANCE.removeLine(ctx.getSource().getLevel(), own.id());
                    return "「" + own.name() + "」を消しました。";
                }))))
                .then(Commands.literal("name").then(line().then(Commands.argument("name", StringArgument.greedyString())
                        .executes(ctx -> on(ctx, own -> {
                            String name = tidy(StringArgument.getString(ctx, "name"));
                            if (name.isEmpty()) return "名前を入れてください。";
                            InfraManager.INSTANCE.putLine(own.withName(name));
                            return "路線の名前を「" + name + "」にしました。";
                        })))))
                .then(Commands.literal("color").then(line().then(Commands.argument("number", IntegerArgument.integer(1, OwnLine.COLORS.length))
                        .executes(ctx -> on(ctx, own -> {
                            InfraManager.INSTANCE.putLine(own.withColor(OwnLine.COLORS[IntegerArgument.getInteger(ctx, "number") - 1]));
                            return "「" + own.name() + "」の色を変えました。";
                        })))))
                .then(Commands.literal("station").then(line().then(Commands.argument("number", IntegerArgument.integer(1))
                        .then(Commands.argument("name", StringArgument.greedyString()).executes(ctx -> on(ctx, own -> renameStation(ctx, own)))))))
                .then(Commands.literal("build").then(line().executes(ctx -> on(ctx, own ->
                        "駅のブロックを " + InfraManager.INSTANCE.buildStations(ctx.getSource().getLevel(), own.id()) + " 個置きました。"))))
                .then(Commands.literal("unbuild").then(line().executes(ctx -> on(ctx, own ->
                        "駅のブロックを " + InfraManager.INSTANCE.clearStations(ctx.getSource().getLevel(), own.id()) + " 個片づけました。"))))
                .then(Commands.literal("dig").then(line().executes(ctx -> on(ctx, own ->
                        dig(ctx.getSource().getLevel(), own)))))
                .then(Commands.literal("train").then(line().then(Commands.argument("kind", StringArgument.word())
                        .suggests(UtCommands.live(builder -> TRAINS.keySet().forEach(builder::suggest)))
                        .executes(ctx -> on(ctx, own -> start(ctx, own, 1)))
                        .then(Commands.argument("cars", IntegerArgument.integer(1, MOST_CARS))
                                .executes(ctx -> on(ctx, own -> start(ctx, own, IntegerArgument.getInteger(ctx, "cars"))))))))
                .then(Commands.literal("clear").then(line().executes(ctx -> on(ctx, own -> {
                    TrainsGone gone = clearTrains(own);
                    return "電車を " + gone.gone + " 本片づけました。" + (gone.kept > 0 ? "人が乗っている " + gone.kept + " 本は残しました。" : "");
                }))))));
    }

    private static String dig(net.minecraft.server.level.ServerLevel world, OwnLine own) {
        int dug = TrackDrafts.INSTANCE.inTheWay(world, own, true), left = TrackDrafts.INSTANCE.inTheWay(world, own, false);
        return "線路の上のブロックを " + dug + " 個取りのぞきました（読み込まれている範囲）。"
                + (left > 0 ? "チェストなど、中に物が入るブロックが " + left + " 個残っています。手で片づけてください。" : "");
    }

    private interface Work {
        String on(OwnLine line);
    }

    private interface Doing {
        String by(ServerPlayer player);
    }

    /** The number of a line: 1 for the first one laid. */
    private static RequiredArgumentBuilder<CommandSourceStack, Integer> line() {
        return Commands.argument("line", IntegerArgument.integer(1)).suggests(UtCommands.live(builder -> {
            for (OwnLine own : InfraManager.INSTANCE.ownLines()) builder.suggest(own.id().substring(4));
        }));
    }

    private static int player(CommandContext<CommandSourceStack> ctx, Doing doing) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        String result = doing.by(player);
        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static int on(CommandContext<CommandSourceStack> ctx, Work work) {
        OwnLine own = InfraManager.INSTANCE.ownLine("own:" + IntegerArgument.getInteger(ctx, "line"));
        if (own == null) {
            ctx.getSource().sendFailure(Component.literal("その番号の路線はありません。/ut line list で確かめてください。"));
            return 0;
        }
        String result = work.on(own);
        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static String tidy(String name) {
        String clean = name.strip().replaceAll("\\p{Cntrl}|§", "");
        return clean.length() > 24 ? clean.substring(0, 24) : clean;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        List<OwnLine> lines = InfraManager.INSTANCE.ownLines();
        StringBuilder sb = new StringBuilder(lines.isEmpty()
                ? "自分で敷いた線路はまだありません。/ut line tool で道具を受け取れます。" : "自分で敷いた線路：");
        for (OwnLine own : lines) {
            sb.append("\n").append(own.id().substring(4)).append(". ").append(own.name()).append("：")
                    .append(String.join("・", own.nodes().stream().filter(OwnLine.Node::isStation).map(OwnLine.Node::station).toList()))
                    .append("（電車 ").append(InfraManager.INSTANCE.trainsOn(own.id())).append(" 本）");
        }
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static String renameStation(CommandContext<CommandSourceStack> ctx, OwnLine own) {
        int number = IntegerArgument.getInteger(ctx, "number");
        String name = tidy(StringArgument.getString(ctx, "name"));
        if (name.isEmpty()) return "名前を入れてください。";
        List<OwnLine.Node> nodes = new ArrayList<>(own.nodes());
        int seen = 0;
        for (int i = 0; i < nodes.size(); i++) {
            if (!nodes.get(i).isStation() || ++seen != number) continue;
            if (nodes.stream().anyMatch(n -> n.station().equals(name))) return "同じ名前の駅がもうあります。";
            nodes.set(i, new OwnLine.Node(nodes.get(i).at(), name));
            InfraManager infra = InfraManager.INSTANCE;
            boolean built = infra.isBuilt(own.id());
            infra.putLine(own.withNodes(nodes));
            // The name also stands on the sign.
            if (built) infra.buildStations(ctx.getSource().getLevel(), own.id());
            return number + "つめの駅を「" + name + "」にしました。";
        }
        return "その番号の駅はありません。";
    }

    private static String start(CommandContext<CommandSourceStack> ctx, OwnLine own, int count) {
        String kind = StringArgument.getString(ctx, "kind");
        List<String> cars = cars(kind, count);
        if (cars.isEmpty()) return "電車の種類は " + String.join("・", TRAINS.keySet()) + " です。";
        VehicleState first = InfraManager.INSTANCE.startTrain(own.id(), cars, ctx.getSource().getServer());
        if (first == null) return "駅がどこもふさがっています。前の電車が出てから、もう一度どうぞ。";
        VehicleManager.INSTANCE.setCurrentPlayers(ctx.getSource().getServer().getPlayerList().getPlayers());
        VehicleManager.INSTANCE.broadcastAll();
        return "「" + own.name() + "」に " + cars.size() + " 両の電車を走らせました。";
    }

    private record TrainsGone(int gone, int kept) {
    }

    /** Removes the trains of a line, except those somebody rides in. */
    private static TrainsGone clearTrains(OwnLine own) {
        int gone = 0, kept = 0;
        for (VehicleState head : InfraManager.INSTANCE.trainHeads(own.id())) {
            List<VehicleState> cars = new ArrayList<>(VehicleManager.INSTANCE.trainOf(head));
            if (cars.stream().anyMatch(car -> !car.riders.isEmpty() || !VehicleManager.INSTANCE.standingAboard(car.uuid).isEmpty())) {
                kept++;
                continue;
            }
            InfraManager.INSTANCE.stopAutopilot(head);
            for (VehicleState car : cars) VehicleManager.INSTANCE.remove(car.uuid);
            gone++;
        }
        return new TrainsGone(gone, kept);
    }
}
