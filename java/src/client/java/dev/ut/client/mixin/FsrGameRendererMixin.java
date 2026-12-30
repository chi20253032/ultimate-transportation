package dev.ut.client.mixin;

import dev.ut.client.render.fsr.FsrRuntime;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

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
    @Inject(method = "render()V", at = @At("HEAD"))
    private void ut$fsrFrameBegin(CallbackInfo ci) {
        FsrRuntime.onFrameBegin();
    }

    @Inject(method = "renderLevel()V", at = @At("HEAD"), cancellable = true)
    private void ut$fsrRenderWorldHead(CallbackInfo ci) {
        FsrRuntime.onRenderWorldHead(ci);
    }

    @Inject(method = "mainRenderTarget()Lcom/mojang/blaze3d/pipeline/RenderTarget;", at = @At("RETURN"), cancellable = true)
    private void ut$fsrScaledFramebuffer(CallbackInfoReturnable<RenderTarget> cir) {
        if (FsrRuntime.redirectActive()) {
            RenderTarget scaled = FsrRuntime.scaledFramebuffer();
            if (scaled != null) cir.setReturnValue(scaled);
        }
    }

    @Inject(method = "renderLevel()V", at = @At("RETURN"))
    private void ut$fsrRenderWorldReturn(CallbackInfo ci) {
        FsrRuntime.onRenderWorldReturn();
    }
}
