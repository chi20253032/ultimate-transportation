package dev.ut.infra;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The track tool: click the ground to lay a line, click the air to finish it or to look after the lines. */
public final class TrackTool extends Item {
    public TrackTool(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            if (context.getLevel().dimension() != Level.OVERWORLD) {
                player.sendOverlayMessage(net.minecraft.network.chat.Component.literal("線路・踏切・信号機は、地上の世界で使えます。"));
                return InteractionResult.SUCCESS;
            }
            Vec3 hit = context.getClickLocation();
            // Half metres are fine enough, and make straight lines easy.
            Vec3 at = new Vec3(Math.floor(hit.x) + 0.5, Math.round(hit.y * 2) / 2.0, Math.floor(hit.z) + 0.5);
            TrackDrafts.INSTANCE.click(player, at, player.isShiftKeyDown());
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer server) TrackDrafts.INSTANCE.air(server, player.isShiftKeyDown());
        return InteractionResult.SUCCESS;
    }
}
