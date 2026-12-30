package dev.ut.client.render.fsr;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Raw-OpenGL helpers for the FSR1 / UT frame-generation passes
 * (session 4, Team FSR).
 *
 * These passes run between the game's own render passes (after the
 * world pass, before the GUI pass). The game's GL backend tracks
 * state itself, so every pass here is wrapped in a {@link GlState}
 * save/restore: anything this code touches is put back exactly as
 * found, which keeps the backend's cached state truthful.
 */
final class GlSupport {
    private static final Logger LOGGER = LoggerFactory.getLogger("UT-GL");

    private static int fullscreenVao = 0;

    private GlSupport() {
    }

    // ------------------------------------------------------------------
    // Shader programs, loaded from the mod's shader assets.
    // ------------------------------------------------------------------
    static String loadAsset(String name) {
        String path = "/assets/ultimate_transportation/shaders/" + name;
        try (InputStream in = GlSupport.class.getResourceAsStream(path)) {
            if (in == null) {
                LOGGER.error("[UT] shader asset missing: {}", path);
                return null;
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.error("[UT] failed to read shader asset {}", path, e);
            return null;
        }
    }

    static int compileProgram(String vertAsset, String fragAsset) {
        String vs = loadAsset(vertAsset);
        String fs = loadAsset(fragAsset);
        if (vs == null || fs == null) return 0;
        int v = compile(GL20.GL_VERTEX_SHADER, vs, vertAsset);
        int f = compile(GL20.GL_FRAGMENT_SHADER, fs, fragAsset);
        if (v == 0 || f == 0) {
            if (v != 0) GL20.glDeleteShader(v);
            if (f != 0) GL20.glDeleteShader(f);
            return 0;
        }
        int prog = GL20.glCreateProgram();
        GL20.glAttachShader(prog, v);
        GL20.glAttachShader(prog, f);
        GL20.glLinkProgram(prog);
        GL20.glDeleteShader(v);
        GL20.glDeleteShader(f);
        if (GL20.glGetProgrami(prog, GL20.GL_LINK_STATUS) == 0) {
            LOGGER.error("[UT] shader link failed ({}/{}): {}",
                    vertAsset, fragAsset, GL20.glGetProgramInfoLog(prog));
            GL20.glDeleteProgram(prog);
            return 0;
        }
        return prog;
    }

    private static int compile(int type, String source, String name) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            LOGGER.error("[UT] shader compile failed ({}): {}",
                    name, GL20.glGetShaderInfoLog(shader));
            GL20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    static int uniform(int prog, String name) {
        return GL20.glGetUniformLocation(prog, name);
    }

    // ------------------------------------------------------------------
    // Textures / framebuffers owned by the fsr package.
    // ------------------------------------------------------------------
    /** Creates an RGBA8 2D texture; filter is GL_LINEAR or GL_NEAREST. */
    static int createColorTexture(int w, int h, int filter) {
        int tex = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL13.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL13.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL30.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        return tex;
    }

    /** Creates a DEPTH_COMPONENT32F 2D texture, nearest sampled. */
    static int createDepthTexture(int w, int h) {
        int tex = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL13.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL13.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 0);
        // Depth textures must not use a compare mode for plain sampling.
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL30.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        GL30.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT32F, w, h, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        return tex;
    }

    static void deleteTexture(int tex) {
        if (tex != 0) GL11.glDeleteTextures(tex);
    }

    /**
     * Binds {@code fbo} as the draw framebuffer with {@code colorTex}
     * attached as GL_COLOR_ATTACHMENT0. The caller is responsible for
     * state save/restore (see {@link GlState}).
     */
    static void bindColorTarget(int fbo, int colorTex) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, colorTex, 0);
    }

    /** Binds {@code fbo} as a depth-only draw target (no color buffer). */
    static void bindDepthTarget(int fbo, int depthTex) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, depthTex, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
    }

    static int genFbo() {
        return GL30.glGenFramebuffers();
    }

    static void deleteFbo(int fbo) {
        if (fbo != 0) GL30.glDeleteFramebuffers(fbo);
    }

    /** Draws the shared fullscreen triangle (see fsr_fullscreen.vert). */
    static void drawFullscreen() {
        if (fullscreenVao == 0) {
            fullscreenVao = GL30.glGenVertexArrays();
        }
        GL30.glBindVertexArray(fullscreenVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
    }

    /** GL texture id of a game framebuffer attachment, or 0 if the
     *  backend is not the GL one (fail-safe under e.g. a Vulkan mod). */
    static int glTextureId(com.mojang.renderpearl.api.textures.GpuTexture tex) {
        if (tex == null) return 0;
        try {
            // The class is not public, its method is.
            java.lang.reflect.Method glId = tex.getClass().getMethod("glId");
            glId.setAccessible(true);
            return (int) glId.invoke(tex);
        } catch (ReflectiveOperationException | RuntimeException notOpenGl) {
            return 0;
        }
    }

    static final String NEEDS_OPENGL = "ビデオ設定のグラフィックAPIがOpenGLのときだけ使えます";
    private static Boolean available;

    /** Raw GL calls end the game when it draws with Vulkan, the default since 26.2, so this is asked first. */
    static boolean available() {
        if (available == null) {
            try {
                available = org.lwjgl.opengl.GL.getCapabilities() != null;
            } catch (Throwable noContext) {
                available = false;
            }
        }
        return available;
    }

    // ------------------------------------------------------------------
    // State save/restore around a raw-GL pass.
    // ------------------------------------------------------------------
    static final class GlState implements AutoCloseable {
        private final int program;
        private final int vao;
        private final int drawFbo;
        private final int readFbo;
        private final int[] viewport = new int[4];
        private final int activeTexture;
        private final int[] texBindings = new int[4];
        private final boolean depthTest;
        private final boolean blend;
        private final boolean cullFace;
        private final boolean scissorTest;
        private final boolean stencilTest;
        private final boolean[] colorMask = new boolean[4];
        private final boolean depthMask;
        private final int depthFunc;
        private boolean closed;

        GlState() {
            program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            for (int i = 0; i < texBindings.length; i++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
                texBindings[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            }
            GL13.glActiveTexture(activeTexture);
            depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            blend = GL11.glIsEnabled(GL11.GL_BLEND);
            cullFace = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            scissorTest = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            stencilTest = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
            java.nio.ByteBuffer maskBuf = org.lwjgl.BufferUtils.createByteBuffer(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, maskBuf);
            for (int i = 0; i < 4; i++) colorMask[i] = maskBuf.get(i) != 0;
            depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            // Neutral state for a fullscreen post pass.
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(false);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            GL20.glUseProgram(program);
            GL30.glBindVertexArray(vao);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            GL11.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            for (int i = 0; i < texBindings.length; i++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texBindings[i]);
            }
            GL13.glActiveTexture(activeTexture);
            setEnabled(GL11.GL_DEPTH_TEST, depthTest);
            setEnabled(GL11.GL_BLEND, blend);
            setEnabled(GL11.GL_CULL_FACE, cullFace);
            setEnabled(GL11.GL_SCISSOR_TEST, scissorTest);
            setEnabled(GL11.GL_STENCIL_TEST, stencilTest);
            GL11.glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
            GL11.glDepthMask(depthMask);
            GL11.glDepthFunc(depthFunc);
            // A leftover GL error from our own pass must not leak into
            // the game's error checks and be misattributed.
            while (GL11.glGetError() != GL11.GL_NO_ERROR) {
                // drain
            }
        }

        private static void setEnabled(int cap, boolean on) {
            if (on) GL11.glEnable(cap); else GL11.glDisable(cap);
        }
    }
}
