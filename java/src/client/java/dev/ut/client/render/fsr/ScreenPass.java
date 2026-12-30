package dev.ut.client.render.fsr;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.ut.UltimateTransportation;
import java.util.function.Consumer;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;

/**
 * Whole-screen passes through the game's own pipelines, so that they run with Vulkan, its default since 26.2, as well
 * as with OpenGL.
 */
final class ScreenPass {
    /** FSR 1, first pass: the smaller picture grows along its edges. */
    static final RenderPipeline EASU = pipeline("fsr_easu", false).build();
    /** FSR 1, second pass: sharpens. 0.2 stops is what AMD's own sample ships with. */
    static final RenderPipeline RCAS = pipeline("fsr_rcas", false).withShaderDefine("SHARPNESS", (float) Math.pow(2, -0.2)).build();
    /** The last picture as seen from where the camera is now. */
    static final RenderPipeline WARP = pipeline("frame_warp", true).build();

    private static final int WARP_BYTES = 64 + 64 + 16 + 16;
    private static MappableRingBuffer warpNumbers;

    private ScreenPass() {
    }

    private static RenderPipeline.Builder pipeline(String name, boolean warp) {
        BindGroupLayout.Builder inputs = BindGroupLayout.builder().withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        if (warp) inputs.withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Warp", UniformType.UNIFORM_BUFFER);
        return RenderPipeline.builder()
                .withLocation(UltimateTransportation.id("pipeline/" + name))
                .withVertexShader("core/screentriangle")
                .withFragmentShader(UltimateTransportation.id("core/" + name))
                .withBindGroupLayout(inputs.build())
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false);
    }

    static void draw(RenderPipeline pipeline, GpuTextureView from, GpuTextureView to) {
        draw(pipeline, from, to, pass -> { });
    }

    static void warp(GpuTextureView from, GpuTextureView depth, GpuTextureView to, Consumer<Std140Builder> numbers) {
        if (warpNumbers == null) {
            warpNumbers = new MappableRingBuffer(() -> "UT frame warp", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, WARP_BYTES);
        }
        try (GpuBufferSlice.MappedView view = warpNumbers.currentBuffer().map(false, true)) {
            numbers.accept(Std140Builder.intoBuffer(view.data()));
        }
        draw(WARP, from, to, pass -> {
            pass.setUniform("DepthSampler", depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("Warp", warpNumbers.currentBuffer());
        });
        warpNumbers.rotate();
    }

    private static void draw(RenderPipeline pipeline, GpuTextureView from, GpuTextureView to, Consumer<RenderPass> more) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
                .createRenderPass(() -> "UT " + pipeline.getLocation().getPath(), RenderPassLayouts.COLOR_ONLY, to)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("InSampler", from, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            more.accept(pass);
            pass.draw(3, 1, 0, 0);
        }
    }
}
