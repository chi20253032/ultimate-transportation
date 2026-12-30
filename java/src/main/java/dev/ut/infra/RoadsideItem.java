package dev.ut.infra;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** A level crossing or a traffic light to put up: right-click the ground; sneaking takes one away again. */
public final class RoadsideItem extends Item {
    private final boolean crossing;

    public RoadsideItem(Properties properties, boolean crossing) {
        super(properties);
        this.crossing = crossing;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            if (context.getLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
                player.sendOverlayMessage(Component.literal("線路・踏切・信号機は、地上の世界で使えます。"));
                return InteractionResult.SUCCESS;
            }
            Vec3 at = context.getClickLocation();
            boolean remove = player.isShiftKeyDown();
            if (!crossing && context.getClickedFace() == Direction.UP) {
                at = new Vec3(Math.floor(at.x) + 0.5, at.y, Math.floor(at.z) + 0.5);
            }
            player.sendOverlayMessage(Component.literal(crossing
                    ? Roadside.INSTANCE.clickCrossing(at, remove)
                    : Roadside.INSTANCE.clickLight(at, player.getYRot() + 180f, remove)));
        }
        return InteractionResult.SUCCESS;
    }
}
