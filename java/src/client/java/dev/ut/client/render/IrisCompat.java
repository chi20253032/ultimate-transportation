package dev.ut.client.render;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

// session5-settings
/**
 * Iris (shader mod) compatibility (improvement session 5, Team G2).
 *
 * The problem: this mod has three features that manage or replace
 * the framebuffer behind the world pass —
 *   1. FSR 1 upscaling (redirects {@code MinecraftClient.getFramebuffer()}
 *      during renderWorld and upscales into the main target),
 *   2. UT frame generation (captures the world colour/depth and can
 *      cancel the world render to present a reprojected frame),
 *   3. the Vulkan RT side-path (renders the world into its own
 *      target and composites it back).
 * Iris replaces the whole framebuffer pipeline when a shader pack
 * is active, so all three fight Iris for the same targets and lose
 * (or corrupt the frame). The vehicle renderer itself is safe: it
 * only submits custom quads into the world pass
 * (WorldRenderEvents.AFTER_ENTITIES + RenderLayers.debugQuads) and
 * never touches framebuffers or raw GL state.
 *
 * The fix: while an Iris shader pack is in use, the three features
 * stand down. Every one of them gates on a GfxSettings accessor
 * (fsrEnabled / fgEnabled / rtRequested) on every frame, so
 * GfxSettings folds {@link #standDown()} into those three
 * accessors — one choke point, no changes needed in the runtimes.
 * The stored settings are NOT modified: disable the shader pack
 * and the features come back exactly as configured.
 *
 * Detection is reflection-only (the stable Iris API v0 entry point
 * {@code net.irisshaders.iris.api.v0.IrisApi#getInstance()
 * .isShaderPackInUse()}), so the mod has no compile-time or
 * hard runtime dependency on Iris. If Iris is loaded but its API
 * cannot be queried, the features stand down conservatively —
 * a shader pipeline we cannot interrogate is treated as active.
 */
public final class IrisCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-IrisCompat");
    /** Re-query the Iris API at most once per second. */
    private static final long RECHECK_MS = 1000;

    private static long lastCheckMs = -1;
    private static boolean standDown;
    private static boolean apiBroken;
    private static Object irisApi;
    private static Method isShaderPackInUse;
    private static boolean noticeShown;

    private IrisCompat() {
    }

    /** True when the Iris mod is installed (any version). */
    public static boolean irisLoaded() {
        return FabricLoader.getInstance().isModLoaded("iris");
    }

    /** True when Sodium is installed (informational; co-install is
     *  supported since session 3 and must not regress). */
    public static boolean sodiumLoaded() {
        return FabricLoader.getInstance().isModLoaded("sodium");
    }

    /**
     * True while an Iris shader pack is active (or Iris is loaded
     * and its state cannot be determined). Polled at most once per
     * second; transitions are logged, and the first activation that
     * actually suppresses a requested feature also notifies the
     * player in chat, once per session.
     */
    public static synchronized boolean standDown() {
        if (!irisLoaded()) return false;
        long now = System.currentTimeMillis();
        if (lastCheckMs < 0 || now - lastCheckMs >= RECHECK_MS) {
            lastCheckMs = now;
            refresh();
        }
        return standDown;
    }

    private static void refresh() {
        boolean active;
        if (apiBroken) {
            active = true;
        } else {
            try {
                if (irisApi == null) {
                    Class<?> apiClass =
                            Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    Object instance = apiClass.getMethod("getInstance").invoke(null);
                    if (instance == null) {
                        throw new IllegalStateException("IrisApi.getInstance() returned null");
                    }
                    irisApi = instance;
                    isShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
                }
                active = Boolean.TRUE.equals(isShaderPackInUse.invoke(irisApi));
            } catch (Throwable t) {
                apiBroken = true;
                active = true;
                LOGGER.warn("[UT] Iris is loaded but its API could not be queried ({}); "
                        + "treating the shader pipeline as active.", t.toString());
            }
        }
        if (active && !standDown) {
            standDown = true;
            LOGGER.info("[UT] Iris shader pack active: FSR 1 / UT frame generation / "
                    + "Vulkan RT stand down until the pack is disabled "
                    + "(stored settings are unchanged).");
            if (!noticeShown && anyFeatureRequested()) {
                noticeShown = true;
                try {
                    Minecraft client = Minecraft.getInstance();
                    if (client != null && client.player != null) {
                        client.player.displayClientMessage(Component.literal(
                                "Irisのシェーダーパックを検出しました。競合回避のため "
                                        + "FSR / UTフレーム生成 / RTX は自動で停止します"
                                        + "（設定値は保持され、パックを切ると戻ります）。"), false);
                    }
                } catch (Throwable ignored) {
                    // Notification is best-effort; the log line above is the record.
                }
            }
        } else if (!active && standDown) {
            standDown = false;
            LOGGER.info("[UT] Iris shader pack no longer active: framebuffer features "
                    + "are live again per the stored settings.");
        }
    }

    private static boolean anyFeatureRequested() {
        try {
            return GfxSettings.fsrPreset() != 0
                    || GfxSettings.fgMode() != 0
                    || GfxSettings.rtRequestedRaw();
        } catch (Throwable t) {
            return false;
        }
    }

    /** One-line status for the settings GUI / logs. */
    public static String statusLine() {
        if (!irisLoaded()) return "Iris: 未導入";
        if (apiBroken) return "Iris: 導入済み（状態を取得できないため競合回避が有効）";
        return standDown()
                ? "Iris: シェーダーパック使用中（FSR/フレーム生成/RTは自動停止中）"
                : "Iris: 導入済み（パック未使用）";
    }
}
