package dev.ut.client.render.fsr;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import dev.ut.client.render.GfxSettings;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AMD FSR 1 upscaling for the world pass (session 4, Team FSR).
 *
 * Genuine FSR 1: the world renders into a scaled framebuffer, then
 * the two published FSR1 passes run — EASU (edge-adaptive spatial
 * upsampling) followed by RCAS (robust contrast-adaptive sharpening)
 * — implemented as GLSL ports of AMD's ffx_fsr1.h (MIT, GPUOpen;
 * see the shader assets for the license text and port notes).
 *
 * How it integrates (all seams verified against the 1.21.11 client):
 *  - {@code Minecraft.getFramebuffer()} is redirected to a
 *    scaled {@link TextureTarget} only between
 *    {@code GameRenderer.renderWorld} HEAD and RETURN — exactly the
 *    window in which the world (terrain, entities, weather, hand,
 *    in-world overlays) is drawn. Everything else — GUI/HUD, menus,
 *    the final present blit — keeps using the native framebuffer, so
 *    the UI is never upscaled.
 *  - At renderWorld RETURN the scaled color is upscaled into the
 *    real main framebuffer (EASU into an intermediate target, RCAS
 *    into the main framebuffer), both as pipelines of the game, so
 *    it works with Vulkan and with OpenGL.
 *  - The RT side-path (RtBridge) composites its overlay in the HUD
 *    pass at native resolution and is untouched; FSR scaling and RT
 *    can be requested at the same time.
 *  - Sodium renders the world through the same getFramebuffer()
 *    seam, so scaling applies to it the same way; if another mod
 *    replaces the framebuffer machinery wholesale, this runtime
 *    disables itself for the session instead of breaking rendering.
 *
 * Fail-safe: any error in these hooks disables FSR (and reports via
 * {@link #describe()}) rather than risking the game's frame.
 */
public final class FsrRuntime {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-FSR");

    private static boolean sessionDisabled = false;
    private static String disabledReason = "";

    private static TextureTarget scaledFb;
    private static boolean redirect = false;
    private static boolean worldPassOpen = false;

    private static TextureTarget grown;

    private static int scaledW = 0;
    private static int scaledH = 0;
    private static int nativeW = 0;
    private static int nativeH = 0;

    private FsrRuntime() {
    }

    // ------------------------------------------------------------------
    // Mixin-facing state.
    // ------------------------------------------------------------------
    public static boolean redirectActive() {
        return redirect && !sessionDisabled;
    }

    public static RenderTarget scaledFramebuffer() {
        return scaledFb;
    }

    public static boolean sessionDisabled() {
        return sessionDisabled;
    }

    public static String describe() {
        if (!GfxSettings.fsrEnabled()) return "OFF";
        if (sessionDisabled) return "無効化（" + disabledReason + "）";
        if (scaledW > 0 && nativeW > 0) {
            return scaledW + "×" + scaledH + " → " + nativeW + "×" + nativeH;
        }
        return "待機中";
    }

    // ------------------------------------------------------------------
    // Hooks (called from the fsr mixins only).
    // ------------------------------------------------------------------
    /** GameRenderer.render HEAD: defensive reset of per-frame flags. */
    public static void onFrameBegin() {
        redirect = false;
        worldPassOpen = false;
        FgRuntime.onFrameBegin();
    }

    /** GameRenderer.renderWorld HEAD. UT frame generation gets first
     *  say: a generated frame cancels the world render entirely. */
    public static void onRenderWorldHead(CallbackInfo ci) {
        try {
            if (FgRuntime.tryGenerateFrame()) {
                ci.cancel();
                return;
            }
        } catch (Throwable t) {
            FgRuntime.failSafe("生成フレーム例外", t);
        }
        try {
            beginWorldPass();
        } catch (Throwable t) {
            failSafe("world pass 開始例外", t);
        }
    }

    /** GameRenderer.renderWorld RETURN: upscale, then let the frame
     *  generator capture the finished world image. */
    public static void onRenderWorldReturn() {
        boolean wasRedirect = redirect;
        redirect = false;
        if (worldPassOpen) {
            worldPassOpen = false;
            if (wasRedirect && !sessionDisabled) {
                try {
                    upscaleToMain();
                } catch (Throwable t) {
                    failSafe("アップスケール例外", t);
                }
            }
        }
        try {
            FgRuntime.captureColorAfterWorld();
        } catch (Throwable t) {
            FgRuntime.failSafe("履歴キャプチャ例外", t);
        }
    }

    // ------------------------------------------------------------------
    // World-pass begin: size the scaled framebuffer, arm the redirect.
    // ------------------------------------------------------------------
    private static void beginWorldPass() {
        if (sessionDisabled || !GfxSettings.fsrEnabled()) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null || client.player == null) return;
        Window window = client.getWindow();
        int w = window.getWidth();
        int h = window.getHeight();
        if (w <= 0 || h <= 0) return;
        float scale = GfxSettings.fsrScale();
        int sw = Math.max(64, Math.round(w * scale));
        int sh = Math.max(64, Math.round(h * scale));
        if (scaledFb == null) {
            RenderTarget main = client.gameRenderer.mainRenderTarget();
            scaledFb = new TextureTarget("ut_fsr_world", sw, sh, main.getColorTexture().getFormat(), main.getDepthTexture().getFormat());
        } else if (scaledFb.width != sw || scaledFb.height != sh) {
            scaledFb.resize(sw, sh);
        }
        scaledW = sw;
        scaledH = sh;
        nativeW = w;
        nativeH = h;
        worldPassOpen = true;
        redirect = true;
    }

    // ------------------------------------------------------------------
    // The two FSR1 passes.
    // ------------------------------------------------------------------
    private static void upscaleToMain() {
        Minecraft client = Minecraft.getInstance();
        RenderTarget main = client.gameRenderer.mainRenderTarget();
        if (main == null || scaledFb == null) return;
        int outW = main.width;
        int outH = main.height;
        if (outW <= 0 || outH <= 0) return;
        if (grown == null) {
            grown = new TextureTarget("ut_fsr_grown", outW, outH, main.getColorTexture().getFormat(), null);
        } else if (grown.width != outW || grown.height != outH) {
            grown.resize(outW, outH);
        }
        ScreenPass.draw(ScreenPass.EASU, scaledFb.getColorTextureView(), grown.getColorTextureView());
        ScreenPass.draw(ScreenPass.RCAS, grown.getColorTextureView(), main.getColorTextureView());
        nativeW = outW;
        nativeH = outH;
    }

    private static void failSafe(String reason, Throwable t) {
        redirect = false;
        worldPassOpen = false;
        if (!sessionDisabled) {
            sessionDisabled = true;
            disabledReason = reason;
            if (t != null) {
                LOGGER.error("[UT] FSR disabled for this session: {}", reason, t);
            } else {
                LOGGER.error("[UT] FSR disabled for this session: {}", reason);
            }
        }
    }
}
