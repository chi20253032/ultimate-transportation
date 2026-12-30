package dev.ut.client.render;

import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * Bridge between the game and the real ray-tracing runtime
 * (session 3, Team G).
 *
 * The runtime (dev.ut.client.rt.RtRuntime, Vulkan ray tracing) is an
 * optional component: it is loaded reflectively, and only when the
 * LWJGL Vulkan bindings are present. When anything is missing — no
 * bindings, no Vulkan device, no ray-tracing extensions — the bridge
 * reports that state and the ordinary raster renderer keeps drawing
 * the vehicles (fallback). When the RT path is live, it renders the
 * vehicle layer offscreen and this bridge composites the result as a
 * camera-aligned overlay; the raster vehicle pass is then suppressed
 * by VehicleRenderer via {@link #isActive()}.
 *
 * Known v1 compositing limitation (documented in MANUAL): the overlay
 * has no world depth, so a vehicle can show through terrain that
 * should occlude it. The RT image itself is a genuine ray-traced
 * render of the vehicle scene (primary + shadow + reflection rays).
 */
public final class RtBridge {
    /** World-space sun direction shared by the raster shading and RT. */
    public static final float[] SUN = {0.447f, 0.844f, 0.298f};

    public enum State {UNCHECKED, BINDINGS_MISSING, NO_RT_DEVICE, READY, ERROR}

    private static State state = State.UNCHECKED;
    private static String errorDetail = "";
    private static RtApi api;
    private static List<String> detectLines = List.of();
    private static boolean detectDone = false;

    private static int framesProduced = 0;
    private static long lastFrameOkNanos = 0;
    private static NativeImageBackedTexture dynTex;
    private static final Identifier texId = Identifier.of("ultimate_transportation", "rt_overlay_tex");
    private static int texW, texH;

    private RtBridge() {
    }

    public static void register() {
        HudElementRegistry.addLast(Identifier.of("ultimate_transportation", "rt_overlay"),
                (HudElement) RtBridge::drawOverlay);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            lastFrameOkNanos = 0;
            framesProduced = 0;
        });
    }

    // ------------------------------------------------------------------
    // State / detection.
    // ------------------------------------------------------------------
    public static State state() {
        return state;
    }

    public static String stateLabel() {
        if (!GfxSettings.rtRequested()) return "OFF";
        ensureApi();
        return switch (state) {
            case UNCHECKED -> "未検出";
            case BINDINGS_MISSING -> "Vulkanバインディングなし（通常描画にフォールバック中）";
            case NO_RT_DEVICE -> "RT対応GPUなし（通常描画にフォールバック中）";
            case READY -> isActive() ? "有効（RT描画中）" : "対応GPU検出済み（描画待ち）";
            case ERROR -> "エラー: " + errorDetail;
        };
    }

    public static List<String> reportLines() {
        ensureApi();
        List<String> lines = new ArrayList<>();
        lines.add("== RTX レイトレーシング (Vulkan RT) ==");
        lines.add("状態: " + stateLabel());
        lines.addAll(detectLines);
        if (state == State.BINDINGS_MISSING) {
            lines.add("LWJGL Vulkan バインディングが見つかりません。通常描画で動作しています。");
        } else if (state == State.NO_RT_DEVICE) {
            lines.add("レイトレーシング対応の Vulkan デバイスがありません。通常描画で動作しています。");
        } else if (state == State.READY) {
            lines.add("RT 描画フレーム生成数: " + framesProduced);
        }
        return lines;
    }

    /** True while the RT layer is requested, ready and producing frames. */
    public static boolean isActive() {
        if (!GfxSettings.rtRequested() || state != State.READY || framesProduced == 0) {
            return false;
        }
        return System.nanoTime() - lastFrameOkNanos < 2_500_000_000L;
    }

    private static synchronized void ensureApi() {
        if (detectDone) return;
        detectDone = true;
        try {
            Class.forName("org.lwjgl.vulkan.VK10");
        } catch (Throwable t) {
            state = State.BINDINGS_MISSING;
            return;
        }
        try {
            Class<?> clazz = Class.forName("dev.ut.client.rt.RtRuntime");
            api = (RtApi) clazz.getDeclaredConstructor().newInstance();
            detectLines = api.detect();
            state = api.rtDeviceFound() ? State.READY : State.NO_RT_DEVICE;
        } catch (Throwable t) {
            state = State.ERROR;
            errorDetail = t.getClass().getSimpleName() + ": " + t.getMessage();
            api = null;
        }
    }

    // ------------------------------------------------------------------
    // Per-frame RT render + overlay composite (HUD pass, render thread).
    // ------------------------------------------------------------------
    private static void drawOverlay(DrawContext context, net.minecraft.client.render.RenderTickCounter tick) {
        if (!GfxSettings.rtRequested()) return;
        ensureApi();
        if (api == null || state != State.READY) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) return;
        if (ClientVehicleStore.INSTANCE.all().isEmpty()) return;

        // Gather live instances (same interpolation as the raster pass).
        java.util.Collection<VehicleSyncPayload.Entry> entries = ClientVehicleStore.INSTANCE.all();
        String[] defIds = new String[entries.size()];
        float[] flat = new float[entries.size() * 5];
        int i = 0;
        for (VehicleSyncPayload.Entry raw : entries) {
            VehicleSyncPayload.Entry e = ClientVehicleStore.INSTANCE.interpolated(raw);
            defIds[i] = e.definitionId();
            flat[i * 5] = (float) e.x();
            flat[i * 5 + 1] = (float) e.y();
            flat[i * 5 + 2] = (float) e.z();
            flat[i * 5 + 3] = e.yaw();
            flat[i * 5 + 4] = e.pitch();
            i++;
        }
        Camera cam = client.gameRenderer.getCamera();
        float[] camPos = {(float) cam.getCameraPos().x, (float) cam.getCameraPos().y, (float) cam.getCameraPos().z};
        Quaternionf q = cam.getRotation();
        float[] camQuat = {q.x, q.y, q.z, q.w};
        float fov = client.options.getFov().getValue().floatValue();
        int fbW = Math.max(64, (int) (client.getWindow().getFramebufferWidth() * GfxSettings.rtScale()));
        int fbH = Math.max(64, (int) (client.getWindow().getFramebufferHeight() * GfxSettings.rtScale()));

        int[] pixels;
        try {
            pixels = api.renderFrame(defIds, flat, camPos, camQuat, fov, fbW, fbH, false);
        } catch (Throwable t) {
            state = State.ERROR;
            errorDetail = t.getClass().getSimpleName() + ": " + t.getMessage();
            return;
        }
        if (pixels == null) return;
        framesProduced++;
        lastFrameOkNanos = System.nanoTime();
        upload(client, pixels, fbW, fbH);
        context.drawTexture(RenderPipelines.GUI_TEXTURED, texId, 0, 0, 0f, 0f,
                context.getScaledWindowWidth(), context.getScaledWindowHeight(), texW, texH);
    }

    private static void upload(MinecraftClient client, int[] argb, int w, int h) {
        if (dynTex == null || texW != w || texH != h) {
            if (dynTex != null) {
                client.getTextureManager().destroyTexture(texId);
                dynTex = null;
            }
            NativeImage image = new NativeImage(w, h, false);
            dynTex = new NativeImageBackedTexture(() -> "ut_rt", image);
            client.getTextureManager().registerTexture(texId, dynTex);
            texW = w;
            texH = h;
        }
        NativeImage image = dynTex.getImage();
        if (image == null) return;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = argb[y * w + x];
                int abgr = (p & 0xFF00FF00) | ((p >> 16) & 0xFF) | ((p & 0xFF) << 16);
                image.setColor(x, y, abgr);
            }
        }
        dynTex.upload();
    }
}
