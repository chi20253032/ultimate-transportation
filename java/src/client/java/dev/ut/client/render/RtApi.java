package dev.ut.client.render;

import java.util.List;

/**
 * Interface to the real ray-tracing runtime (session 3, Team G).
 *
 * The implementation lives in dev.ut.client.rt.RtRuntime and is loaded
 * reflectively by {@link RtBridge} only when the LWJGL Vulkan bindings
 * are actually present at runtime (they ship as a nested jar inside
 * the mod; Minecraft itself does not provide them). Every signature
 * here deliberately uses plain Java types so this interface — and the
 * bridge — never reference Vulkan classes.
 *
 * The runtime renders ONLY the vehicle layer (the mod's own models)
 * through a Vulkan ray-tracing pipeline (VK_KHR_ray_tracing_pipeline):
 * per-type BLAS built from the exact triangle data the rasterizer
 * draws, a per-frame TLAS from the live synced vehicles, shadow rays
 * toward the sun and reflection rays on glass/metal materials.
 */
public interface RtApi {
    /** Instance/device level detection. Returns human-readable lines. */
    List<String> detect();

    /** True when detection found a ray-tracing-capable device. */
    boolean rtDeviceFound();

    /** Display name of the chosen device, or "" when none. */
    String deviceName();

    /**
     * Render one frame of the vehicle layer.
     *
     * @param defIds   definition id per instance (parallel to flat)
     * @param flat     per instance: x, y, z, yawDeg, pitchDeg (world space)
     * @param camPos   camera world position (3)
     * @param camQuat  camera orientation quaternion (x, y, z, w)
     * @param fovDeg   vertical field of view in degrees
     * @param width    output width in pixels
     * @param height   output height in pixels
     * @param withGround when true, a ground plane is added at the lowest
     *        instance's height so shadows land on it (self-test and
     *        diagnostics; the in-game overlay passes false so the real
     *        terrain is not covered by a flat plane)
     * @return ARGB pixels, row-major, width*height entries, or null on failure.
     *         Pixels the primary ray missed have alpha 0 (the raster
     *         world shows through when composited).
     */
    int[] renderFrame(String[] defIds, float[] flat, float[] camPos, float[] camQuat,
                      float fovDeg, int width, int height, boolean withGround);

    /** Release all Vulkan objects. Safe to call more than once. */
    void shutdown();
}
