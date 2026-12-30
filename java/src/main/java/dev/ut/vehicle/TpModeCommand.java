package dev.ut.vehicle;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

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

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher,
                                CommandRegistryAccess registryAccess,
                                CommandManager.RegistrationEnvironment environment) {
        dispatcher.register(CommandManager.literal("ut")
                .then(CommandManager.literal("tpmode")
                        .executes(ctx -> show(ctx.getSource()))
                        .then(CommandManager.literal("on")
                                .executes(ctx -> set(ctx.getSource(), true)))
                        .then(CommandManager.literal("off")
                                .executes(ctx -> set(ctx.getSource(), false)))));
    }

    private static int show(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendFeedback(() -> Text.literal("テレポートモードはプレイヤー専用の設定です。"), false);
            return 0;
        }
        boolean on = TpModeSettings.isEnabled(player.getUuid());
        source.sendFeedback(() -> Text.literal("自動運転テレポートモード: " + (on ? "ON" : "OFF")
                + "（/ut tpmode on|off で切替）"), false);
        return 1;
    }

    private static int set(ServerCommandSource source, boolean enabled) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendFeedback(() -> Text.literal("テレポートモードはプレイヤー専用の設定です。"), false);
            return 0;
        }
        TpModeSettings.setEnabled(player.getUuid(), enabled);
        source.sendFeedback(() -> Text.literal(enabled
                ? "自動運転テレポートモードを ON にしました。自動運転が計画し尽くしても通れない区間は、テレポートで通過します。"
                : "自動運転テレポートモードを OFF にしました。"), false);
        return 1;
    }
}
