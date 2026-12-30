package dev.ut.client.render.fsr;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.ut.client.render.GfxSettings;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.FloatBuffer;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

/**
 * UT frame generation (UTフレーム生成) — this mod's own frame
 * generation (session 4, Team FSR). It is NOT AMD FSR frame
 * generation: FSR 3's frame generation cannot exist inside this game
 * (see reports/session4-fsr.md for the evidence). This system is a
 * camera-reprojection generator, the family VR runtimes call
 * asynchronous timewarp / reprojection:
 *
 *  - Every real frame, the finished world image (color, after any
 *    FSR1 upscaling) and the world depth (captured at
 *    WorldRenderer.render RETURN, before the hand pass clears depth)
 *    are copied into history textures, together with the exact
 *    view/projection matrices the world was rendered with.
 *  - On the alternate frame, the world render is skipped entirely
 *    and the history image is reprojected with the CURRENT camera
 *    (which the game updates every frame before renderWorld) in one
 *    fullscreen warp pass (ut_fg_reproject.frag).
 *  - The HUD/GUI is drawn by the game after the warp, at native
 *    resolution and full rate — it is never warped.
 *
 * Honest limits (also documented in the report): there are no
 * per-object motion vectors, so anything that moved since the
 * captured frame — vehicles, mobs, players, particles, the hand —
 * is warped as if static and corrects on the next real frame;
 * disoccluded areas fall back to the unwarped history pixel; world
 * edits and lighting changes land one real frame later. The
 * generator only ever engages on the frame immediately after a
 * successful capture, only in-game with no screen open, and only
 * when the camera delta is small (16 blocks / 45 degrees); anything
 * unusual makes it render a real frame instead, and any internal
 * error disables it for the session.
 *
 * If another mod replaces the vanilla WorldRenderer.render seam
 * (e.g. Sodium's renderer), the depth capture simply never fires
 * and generation stays inert — real frames only.
 */
public final class FgRuntime {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-FrameGen");

    private static boolean sessionDisabled = false;
    private static String disabledReason = "";

    private static int frameCounter = 0;
    private static boolean generatedLastFrame = false;
    private static long generatedFrames = 0;

    // ---- history (captured real frame) ----
    private static int histColorTex = 0;
    private static int histDepthTex = 0;
    private static int histColorW = 0;
    private static int histColorH = 0;
    private static int histDepthW = 0;
    private static int histDepthH = 0;
    private static int depthFbo = 0;
    private static int blitSrcFbo = 0;
    private static int blitDstFbo = 0;
    private static int warpTargetFbo = 0;

    private static boolean captureValid = false;
    private static int depthStamp = -1;
    private static int captureFrameStamp = -1;
    private static Matrix4f capVpInv;
    private static Matrix4f capProj;
    private static Vec3 capCamPos;
    private static Quaternionf capQuat;
    private static ClientLevel captureWorld;

    private static int progWarp = 0;
    private static int progDepthCopy = 0;
    private static boolean programsTried = false;

    private static final FloatBuffer matBuf = BufferUtils.createFloatBuffer(16);

    private FgRuntime() {
    }

    public static boolean sessionDisabled() {
        return sessionDisabled;
    }

    public static String describe() {
        if (!GfxSettings.fgEnabled()) return "OFF";
        if (sessionDisabled) return "無効化（" + disabledReason + "）";
        return captureValid ? "動作中（生成 " + generatedFrames + " フレーム）" : "履歴待ち";
    }

    // ------------------------------------------------------------------
    // Hooks.
    // ------------------------------------------------------------------
    static void onFrameBegin() {
        frameCounter++;
    }

    /**
     * WorldRenderer.render RETURN: the world has just been drawn.
     * Capture the matrices it was drawn with and copy the world
     * depth (the hand pass inside renderWorld clears the main depth
     * right after this, so the depth must be taken here).
     */
    public static void onWorldRendered(CameraRenderState camera) {
        if (sessionDisabled || !GfxSettings.fgEnabled()) return;
        if (!GlSupport.available()) {
            failSafe(GlSupport.NEEDS_OPENGL, null);
            return;
        }
        try {
            Minecraft client = Minecraft.getInstance();
            if (client == null || client.level == null || camera == null) return;
            RenderTarget worldFb = client.gameRenderer.mainRenderTarget();
            if (worldFb == null || worldFb.getDepthTexture() == null) return;
            int depthTex = GlSupport.glTextureId(worldFb.getDepthTexture());
            if (depthTex == 0) {
                failSafe("深度テクスチャIDを取得できないバックエンド", null);
                return;
            }
            if (!ensurePrograms()) return;
            int w = worldFb.width;
            int h = worldFb.height;
            if (w <= 0 || h <= 0) return;
            ensureHistoryDepth(w, h);
            try (GlSupport.GlState ignored = new GlSupport.GlState()) {
                GlSupport.bindDepthTarget(depthFbo, histDepthTex);
                GL11.glViewport(0, 0, w, h);
                GL20.glUseProgram(progDepthCopy);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTex);
                GL20.glUniform1i(GlSupport.uniform(progDepthCopy, "uDepth"), 0);
                // The depth copy pass writes depth, unlike the
                // color passes; GlState restores the game's values.
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glDepthFunc(GL11.GL_ALWAYS);
                GL11.glDepthMask(true);
                GlSupport.drawFullscreen();
            }
            Matrix4f vp = new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix);
            if (Math.abs(vp.determinant()) < 1e-12f) return;
            capVpInv = new Matrix4f(vp).invert();
            capProj = new Matrix4f(camera.projectionMatrix);
            capCamPos = camera.pos;
            capQuat = new Quaternionf(camera.orientation);
            captureWorld = client.level;
            depthStamp = frameCounter;
        } catch (Throwable t) {
            failSafe("深度キャプチャ例外", t);
        }
    }

    /**
     * GameRenderer.renderWorld RETURN (via FsrRuntime): the world
     * image is complete in the main framebuffer (post-FSR upscale,
     * hand and in-world overlays included). Copy its color into the
     * history texture if this frame's depth was captured.
     */
    static void captureColorAfterWorld() {
        if (sessionDisabled || !GfxSettings.fgEnabled()) return;
        if (depthStamp != frameCounter) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null) return;
        RenderTarget main = client.gameRenderer.mainRenderTarget();
        if (main == null || main.getColorTexture() == null) return;
        int colorTex = GlSupport.glTextureId(main.getColorTexture());
        if (colorTex == 0) {
            failSafe("カラーテクスチャIDを取得できないバックエンド", null);
            return;
        }
        int w = main.width;
        int h = main.height;
        if (w <= 0 || h <= 0) return;
        ensureHistoryColor(w, h);
        if (blitSrcFbo == 0) blitSrcFbo = GlSupport.genFbo();
        if (blitDstFbo == 0) blitDstFbo = GlSupport.genFbo();
        try (GlSupport.GlState ignored = new GlSupport.GlState()) {
            GlSupport.bindColorTarget(blitDstFbo, histColorTex);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, blitSrcFbo);
            GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER,
                    GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTex, 0);
            GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        }
        captureValid = true;
        captureFrameStamp = frameCounter;
        generatedLastFrame = false;
    }

    /**
     * GameRenderer.renderWorld HEAD (via FsrRuntime): if this frame
     * should be a generated one, draw the reprojected history into
     * the main framebuffer and return true (the caller cancels the
     * real world render; the GUI still draws afterwards, natively).
     */
    static boolean tryGenerateFrame() {
        if (sessionDisabled || !GfxSettings.fgEnabled()) return false;
        if (generatedLastFrame) return false;
        if (!captureValid) return false;
        // Only ever generate on the frame right after the capture.
        if (frameCounter - captureFrameStamp != 1) return false;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null || client.player == null) return false;
        if (client.gui.screen() != null) return false;
        if (captureWorld != client.level) {
            captureValid = false;
            return false;
        }
        RenderTarget main = client.gameRenderer.mainRenderTarget();
        if (main == null || main.width != histColorW || main.height != histColorH) {
            return false;
        }
        Camera camera = client.gameRenderer.mainCamera();
        if (camera == null || !camera.isInitialized()) return false;
        Vec3 curPos = camera.position();
        double dx = capCamPos.x - curPos.x;
        double dy = capCamPos.y - curPos.y;
        double dz = capCamPos.z - curPos.z;
        if (dx * dx + dy * dy + dz * dz > 16.0 * 16.0) return false;
        Quaternionf curQuat = camera.rotation();
        double dot = Math.abs((double) capQuat.x * curQuat.x + (double) capQuat.y * curQuat.y
                + (double) capQuat.z * curQuat.z + (double) capQuat.w * curQuat.w);
        if (dot < 0.7071) return false; // >45 degrees in one frame
        if (!ensurePrograms()) return false;
        int dstTex = GlSupport.glTextureId(main.getColorTexture());
        if (dstTex == 0) {
            failSafe("カラーテクスチャIDを取得できないバックエンド", null);
            return false;
        }
        if (warpTargetFbo == 0) warpTargetFbo = GlSupport.genFbo();

        // Current view-projection: captured projection (adjacent
        // frames share FOV/bob to sub-pixel accuracy) times the
        // current camera rotation, exactly as renderWorld builds it.
        Quaternionf conj = camera.rotation().conjugate(new Quaternionf());
        Matrix4f vpCur = new Matrix4f(capProj).mul(new Matrix4f().rotation(conj));
        boolean performance = GfxSettings.fgMode() == 2;
        try (GlSupport.GlState ignored = new GlSupport.GlState()) {
            GlSupport.bindColorTarget(warpTargetFbo, dstTex);
            GL11.glViewport(0, 0, histColorW, histColorH);
            GL20.glUseProgram(progWarp);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, histColorTex);
            GL20.glUniform1i(GlSupport.uniform(progWarp, "uColor"), 0);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, histDepthTex);
            GL20.glUniform1i(GlSupport.uniform(progWarp, "uDepth"), 1);
            GL20.glUniformMatrix4fv(GlSupport.uniform(progWarp, "uInvVpPrev"),
                    false, capVpInv.get(0, matBuf));
            GL20.glUniformMatrix4fv(GlSupport.uniform(progWarp, "uVpCur"),
                    false, vpCur.get(0, matBuf));
            GL20.glUniform3f(GlSupport.uniform(progWarp, "uCamDelta"),
                    (float) dx, (float) dy, (float) dz);
            GL20.glUniform1i(GlSupport.uniform(progWarp, "uIterations"),
                    performance ? 1 : 3);
            GL20.glUniform1f(GlSupport.uniform(progWarp, "uResidualTol"),
                    performance ? 0.06f : 0.03f);
            GlSupport.drawFullscreen();
        }
        generatedLastFrame = true;
        generatedFrames++;
        return true;
    }

    // ------------------------------------------------------------------
    // History texture management.
    // ------------------------------------------------------------------
    private static void ensureHistoryColor(int w, int h) {
        if (histColorTex != 0 && histColorW == w && histColorH == h) return;
        if (histColorTex != 0) GlSupport.deleteTexture(histColorTex);
        histColorTex = GlSupport.createColorTexture(w, h, GL11.GL_LINEAR);
        histColorW = w;
        histColorH = h;
        captureValid = false;
    }

    private static void ensureHistoryDepth(int w, int h) {
        if (histDepthTex != 0 && histDepthW == w && histDepthH == h) return;
        if (histDepthTex != 0) GlSupport.deleteTexture(histDepthTex);
        if (depthFbo == 0) depthFbo = GlSupport.genFbo();
        histDepthTex = GlSupport.createDepthTexture(w, h);
        histDepthW = w;
        histDepthH = h;
    }

    private static boolean ensurePrograms() {
        if (programsTried) return progWarp != 0 && progDepthCopy != 0;
        programsTried = true;
        progWarp = GlSupport.compileProgram("fsr_fullscreen.vert", "ut_fg_reproject.frag");
        progDepthCopy = GlSupport.compileProgram("fsr_fullscreen.vert", "ut_fg_depth_copy.frag");
        if (progWarp == 0 || progDepthCopy == 0) {
            failSafe("フレーム生成シェーダのコンパイルに失敗", null);
            return false;
        }
        return true;
    }

    static void failSafe(String reason, Throwable t) {
        if (!sessionDisabled) {
            sessionDisabled = true;
            disabledReason = reason;
            if (t != null) {
                LOGGER.error("[UT] frame generation disabled for this session: {}", reason, t);
            } else {
                LOGGER.error("[UT] frame generation disabled for this session: {}", reason);
            }
        }
    }
}
