package dev.ut.client.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.ut.client.render.fsr.FgRuntime;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// session4-fsr
/**
 * UT frame generation capture seam: at WorldRenderer.render RETURN
 * the world has been fully drawn with the given view (rotation-only)
 * and projection matrices, and the world framebuffer still holds the
 * world depth (the hand pass inside renderWorld clears the main
 * depth immediately after). {@link FgRuntime} snapshots the matrices
 * and the depth there.
 *
 * If a mod replaces this method's implementation (e.g. Sodium), the
 * capture simply never fires and frame generation stays inert.
 */
@Mixin(LevelRenderer.class)
public abstract class FsrWorldRendererMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Z)V", at = @At("RETURN"))
    private void ut$fgWorldRendered(GraphicsResourceAllocator allocator, boolean renderBlockOutline,
                                    CameraRenderState camera, GpuBufferSlice fogBuffer, boolean renderSky,
                                    CallbackInfo ci) {
        FgRuntime.onWorldRendered(camera);
    }
}
