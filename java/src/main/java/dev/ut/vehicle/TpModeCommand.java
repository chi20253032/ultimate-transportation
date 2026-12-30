package dev.ut.vehicle;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /ut tpmode on|off} (improvement session 4, Team T): toggles
 * the caller's autopilot teleport mode ({@link TpModeSettings}).
 *
 * This class deliberately lives outside UtCommands (owned by another
 * team this session). The integrator registers it with ONE added line
 * next to the existing command registration in
 * UltimateTransportation:
 *
 * <pre>
 * CommandRegistrationCallback.EVENT.register(TpModeCommand::register);
 * </pre>
 *
 * (immediately after the existing
 * {@code CommandRegistrationCallback.EVENT.register(UtCommands::register);}
 * line). Registering a second {@code ut} literal is safe: Brigadier
 * merges literal children across registrations, exactly as if the
 * {@code tpmode} branch had been declared inside UtCommands.
 */
public final class TpModeCommand {

    private TpModeCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
                                CommandBuildContext registryAccess,
                                Commands.CommandSelection environment) {
        dispatcher.register(Commands.literal("ut")
                .then(Commands.literal("tpmode")
                        .executes(ctx -> show(ctx.getSource()))
                        .then(Commands.literal("on")
                                .executes(ctx -> set(ctx.getSource(), true)))
                        .then(Commands.literal("off")
                                .executes(ctx -> set(ctx.getSource(), false)))));
    }

    private static int show(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendSuccess(() -> Component.literal("テレポートモードはプレイヤー専用の設定です。"), false);
            return 0;
        }
        boolean on = TpModeSettings.isEnabled(player.getUUID());
        source.sendSuccess(() -> Component.literal("自動運転テレポートモード: " + (on ? "ON" : "OFF")
                + "（/ut tpmode on|off で切替）"), false);
        return 1;
    }

    private static int set(CommandSourceStack source, boolean enabled) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendSuccess(() -> Component.literal("テレポートモードはプレイヤー専用の設定です。"), false);
            return 0;
        }
        TpModeSettings.setEnabled(player.getUUID(), enabled);
        source.sendSuccess(() -> Component.literal(enabled
                ? "自動運転テレポートモードを ON にしました。自動運転が計画し尽くしても通れない区間は、テレポートで通過します。"
                : "自動運転テレポートモードを OFF にしました。"), false);
        return 1;
    }
}
