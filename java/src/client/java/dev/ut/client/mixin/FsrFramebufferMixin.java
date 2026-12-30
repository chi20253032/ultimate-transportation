package dev.ut.client.mixin;

import dev.ut.client.render.fsr.FsrRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// session4-fsr
/**
 * FSR1 render scaling seam: while the world pass is being rendered
 * (between GameRenderer.renderWorld HEAD and RETURN, controlled by
 * {@link FsrRuntime}), {@code MinecraftClient.getFramebuffer()}
 * returns the scaled world framebuffer, so the whole world pass —
 * terrain, entities, weather, hand — renders at the FSR render
 * resolution. At all other times (GUI/HUD, menus, present) the real
 * native framebuffer is returned untouched.
 */
@Mixin(MinecraftClient.class)
public abstract class FsrFramebufferMixin {
    @Inject(method = "getFramebuffer()Lnet/minecraft/client/gl/Framebuffer;", at = @At("RETURN"), cancellable = true)
    private void ut$fsrScaledFramebuffer(CallbackInfoReturnable<Framebuffer> cir) {
        if (FsrRuntime.redirectActive()) {
            Framebuffer scaled = FsrRuntime.scaledFramebuffer();
            if (scaled != null) {
                cir.setReturnValue(scaled);
            }
        }
    }
}
