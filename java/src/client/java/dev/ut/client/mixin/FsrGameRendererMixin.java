package dev.ut.client.mixin;

import dev.ut.client.render.fsr.FsrRuntime;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// session4-fsr
/**
 * Frame hooks for FSR1 upscaling and UT frame generation:
 *  - render HEAD: defensive reset of the per-frame flags.
 *  - renderWorld HEAD: the frame generator may cancel the world
 *    render and present a reprojected frame instead; otherwise the
 *    FSR scaled world pass begins.
 *  - renderWorld RETURN: FSR EASU+RCAS upscale into the main
 *    framebuffer, then the frame generator captures the finished
 *    world image as history. The GUI renders after this, natively.
 */
@Mixin(GameRenderer.class)
public abstract class FsrGameRendererMixin {
    @Inject(method = "render(Lnet/minecraft/client/render/RenderTickCounter;Z)V", at = @At("HEAD"))
    private void ut$fsrFrameBegin(RenderTickCounter tickCounter, boolean tick,
                                  CallbackInfo ci) {
        FsrRuntime.onFrameBegin();
    }

    @Inject(method = "renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V", at = @At("HEAD"), cancellable = true)
    private void ut$fsrRenderWorldHead(RenderTickCounter tickCounter, CallbackInfo ci) {
        FsrRuntime.onRenderWorldHead(ci);
    }

    @Inject(method = "renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V", at = @At("RETURN"))
    private void ut$fsrRenderWorldReturn(RenderTickCounter tickCounter, CallbackInfo ci) {
        FsrRuntime.onRenderWorldReturn();
    }
}
