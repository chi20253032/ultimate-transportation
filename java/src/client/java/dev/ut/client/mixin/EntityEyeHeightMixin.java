package dev.ut.client.mixin;

import dev.ut.client.render.RiderViewSmoother;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sitting eye height for UT passengers (improvement session 2,
 * low-ceiling fix).
 *
 * A player seated in a UT vehicle is not vanilla-riding anything, so
 * the game keeps using the standing eye height (1.62) for their
 * camera — inside a low cabin (city car) that placed the camera
 * above the vehicle's roof. While the LOCAL player is seated in a UT
 * vehicle, this mixin substitutes the per-vehicle sitting eye height
 * computed by {@link RiderViewSmoother#sittingEyeHeight}: tall
 * vehicles keep the vanilla value, low cabins get a camera that
 * actually fits under their (also raised) ceiling.
 *
 * Two targets, because the render camera does not call
 * getEyeHeight(pose) per frame: Camera.updateEyeHeight() reads the
 * CACHED value through getStandingEyeHeight(). Both are covered so
 * the cached field (refreshed from getEyeHeight) and every direct
 * reader agree.
 *
 * The filter is deliberately narrow: only the local client player,
 * only while seated per the synced rider lists. Every other entity —
 * including the server-side player object of the same user in
 * single-player, which is a different instance — is untouched.
 */
@Mixin(Entity.class)
public abstract class EntityEyeHeightMixin {
    @Inject(
            method = "getEyeHeight(Lnet/minecraft/entity/EntityPose;)F",
            at = @At("HEAD"),
            cancellable = true)
    private void ut$sittingEyeHeight(EntityPose pose,
                                     CallbackInfoReturnable<Float> cir) {
        Float h = ut$sittingHeight();
        if (h != null) cir.setReturnValue(h);
    }

    @Inject(
            method = "getStandingEyeHeight()F",
            at = @At("HEAD"),
            cancellable = true)
    private void ut$sittingStandingEyeHeight(
            CallbackInfoReturnable<Float> cir) {
        Float h = ut$sittingHeight();
        if (h != null) cir.setReturnValue(h);
    }

    private Float ut$sittingHeight() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null) return null;
        if ((Object) this != client.player) return null;
        return RiderViewSmoother.sittingEyeHeight(client.player);
    }
}
