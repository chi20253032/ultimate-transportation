package dev.ut.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import dev.ut.vehicle.Looks;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /ut paint and /ut sign: the colour of the vehicle one sits in or stands next to, and the words on its signs. */
public final class LookCommands {
    private LookCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ut")
                .then(Commands.literal("paint").then(Commands.argument("color", StringArgument.greedyString())
                        .suggests(UtCommands.live(builder -> {
                            Looks.PAINTS.keySet().forEach(builder::suggest);
                            builder.suggest("元");
                        }))
                        .executes(ctx -> on(ctx, cars -> {
                            int paint = Looks.paint(StringArgument.getString(ctx, "color"));
                            if (paint == -2) return "色は " + String.join("・", Looks.PAINTS.keySet()) + "、#RRGGBB、または「元」で指定してください。";
                            for (VehicleState car : cars) car.paint = paint;
                            return paint == -1 ? "元の色に戻しました。" : "塗り替えました。";
                        }))))
                .then(Commands.literal("sign").then(Commands.argument("words", StringArgument.greedyString())
                        .executes(ctx -> on(ctx, cars -> {
                            if (cars.stream().noneMatch(car -> Looks.hasSigns(car.definitionId))) return "この車両には行先表示がありません。";
                            String words = StringArgument.getString(ctx, "words").strip().replaceAll("\\p{Cntrl}|§", "");
                            if (words.length() > Looks.LONGEST_SIGN) words = words.substring(0, Looks.LONGEST_SIGN);
                            boolean auto = words.equals("自動") || words.equalsIgnoreCase("auto");
                            for (VehicleState car : cars) car.sign = auto ? "" : words;
                            return auto ? "行先表示を自動にしました。" : "行先表示を「" + words + "」にしました。";
                        })))));
    }

    private interface Work {
        String on(List<VehicleState> cars);
    }

    private static int on(CommandContext<CommandSourceStack> ctx, Work work) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        VehicleState v = VehicleManager.INSTANCE.vehicleAboard(player.getUUID());
        double nearest = 6;
        if (v == null) {
            for (VehicleState u : VehicleManager.INSTANCE.in(player.level())) {
                var def = VehicleManager.INSTANCE.definition(u.definitionId);
                double d = u.position.distanceTo(player.position()) - (def == null ? 0 : def.length() / 2);
                if (d < nearest) {
                    nearest = d;
                    v = u;
                }
            }
        }
        if (v == null) {
            ctx.getSource().sendFailure(Component.literal("車両に乗るか、すぐそばに立って使ってください。"));
            return 0;
        }
        // A train is one thing: all its cars change together.
        String result = work.on(VehicleManager.INSTANCE.trainOf(v));
        VehicleManager.INSTANCE.markDirty();
        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
        return 1;
    }
}
