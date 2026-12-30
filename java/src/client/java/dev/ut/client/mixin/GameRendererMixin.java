package dev.ut.client.mixin;

import dev.ut.client.render.RiderViewSmoother;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Frame-start hook for the rider view smoothing (item 18): runs before
 * the frame's render states (camera included) are extracted, so a
 * seated player's camera and model can be placed on the interpolated
 * seat position for this frame. See {@link RiderViewSmoother}.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(
            method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
            at = @At("HEAD"))
    private void ut$smoothRiderView(DeltaTracker tickCounter, boolean tick,
                                    CallbackInfo ci) {
        RiderViewSmoother.apply();
    }
}
