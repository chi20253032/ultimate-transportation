package dev.ut.client.mixin;

import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sitting pose for UT passengers (improvement session item 5).
 *
 * UT vehicles are data objects, so a seated player has no vanilla
 * vehicle entity and {@code LivingEntity.hasVehicle()} is always
 * false — the biped model therefore never takes the riding pose and
 * passengers render standing inside their seats. The model decides
 * the pose from {@code BipedEntityRenderState.hasVehicle}; this mixin
 * sets that flag on the render state whenever the rendered player is
 * a seated UT rider (per the synced rider lists), which produces
 * exactly the vanilla minecart-style seated pose (legs forward, arms
 * resting) through the vanilla model code itself. No entity is
 * created or referenced at any point.
 */
@Mixin(AvatarRenderer.class)
public abstract class PlayerEntityRendererMixin {
    @Inject(
            method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN"))
    private void ut$sittingPose(Avatar player,
                                AvatarRenderState state, float tickDelta,
                                CallbackInfo ci) {
        if (state.isPassenger) return;
        String uuid = player.getUUID().toString();
        for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
            if (e.riders().contains(uuid)) {
                state.isPassenger = true;
                return;
            }
        }
    }
}
