package dev.ut.client.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import dev.ut.client.render.fsr.FgRuntime;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.ObjectAllocator;
import org.joml.Matrix4f;
import org.joml.Vector4f;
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
@Mixin(WorldRenderer.class)
public abstract class FsrWorldRendererMixin {
    @Inject(method = "render(Lnet/minecraft/client/util/ObjectAllocator;Lnet/minecraft/client/render/RenderTickCounter;ZLnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V", at = @At("RETURN"))
    private void ut$fgWorldRendered(ObjectAllocator allocator, RenderTickCounter tickCounter,
                                    boolean renderBlockOutline, Camera camera,
                                    Matrix4f viewMatrix, Matrix4f projectionMatrix,
                                    Matrix4f basicProjectionMatrix, GpuBufferSlice fogBuffer,
                                    Vector4f fogColor, boolean fogThickened,
                                    CallbackInfo ci) {
        FgRuntime.onWorldRendered(viewMatrix, projectionMatrix, camera);
    }
}
