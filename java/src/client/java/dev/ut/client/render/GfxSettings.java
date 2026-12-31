package dev.ut.client.render;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.FloatArgumentType;
import dev.ut.client.render.fsr.FgRuntime;
import dev.ut.client.render.fsr.FsrRuntime;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Graphics settings hub (session 3, Team G).
 *
 * Two clearly separated feature families live here:
 *
 *  1. Raster enhancement ("enhanced" rendering) — extra shading,
 *     contact shadows, headlight pools and glass treatment computed
 *     by the existing box renderer. This is a rasterization effect
 *     pack; it is NOT ray tracing and is never labelled as such.
 *
 *  2. Real ray tracing ("RTX") — a Vulkan ray-tracing pipeline
 *     (VK_KHR_ray_tracing_pipeline) implemented in dev.ut.client.rt
 *     and reached through {@link RtBridge}. It only activates when a
 *     ray-tracing-capable Vulkan device is actually present; on any
 *     other machine the request is remembered but the raster path
 *     keeps drawing (fallback). DLSS is intentionally not part of
 *     this: it needs NVIDIA's closed NGX SDK and native DLLs that
 *     cannot be bundled with a mod (see docs/MANUAL.md).
 *
 *  3. Resolution scaling and frame generation (session 4, Team FSR)
 *     — implemented in dev.ut.client.render.fsr. FSR is genuine
 *     AMD FSR 1 (EASU + RCAS, GPUOpen/MIT) applied to the world pass
 *     only; the GUI/HUD always renders at native resolution. Frame
 *     generation is NOT FSR: FSR 3 frame generation cannot run
 *     inside an OpenGL Java mod (DX12/Vulkan-only SDK, proxy
 *     swapchain, motion vectors — see reports/session4-fsr.md), so
 *     the mod ships its own camera-reprojection generator,
 *     "UT frame generation" (UTフレーム生成), and labels it as such
 *     everywhere.
 *
 * Settings persist in config/ultimate_transportation_graphics.properties.
 * The whole-mod management menu (smartphone / commands) can drive the
 * same state through the public static accessors below.
 */
public final class GfxSettings {
    // ---- raster enhancement ----
    private static boolean enhanced = false;
    private static boolean shadows = true;
    private static boolean pools = true;
    private static boolean glass = true;
    /** 0 = high (64/160/320 m), 1 = balanced, 2 = performance. */
    private static int quality = 0;
    // ---- real ray tracing ----
    private static boolean rtRequested = false;
    private static float rtScale = 0.5f;
    // ---- FSR 1 upscaling + UT frame generation (session4-fsr) ----
    /** 0 = OFF (native), 1 = Ultra Quality 77%, 2 = Quality 67%,
     *  3 = Balanced 59%, 4 = Performance 50%. */
    private static int fsrPreset = 0;
    /** 0 = OFF, 1 = ON (quality), 2 = ON (performance). This is the
     *  mod's own reprojection generator, never FSR frame generation. */
    private static int fgMode = 0;
    /** The panel with the speed while aboard. */
    private static boolean driveHud = true;

    private static KeyMapping enhanceKey;
    private static KeyMapping rtKey;
    private static KeyMapping fsrKey;
    private static KeyMapping fgKey;
    private static boolean loaded = false;

    private GfxSettings() {
    }

    // ------------------------------------------------------------------
    // Public state (also the management-menu API).
    // ------------------------------------------------------------------
    public static boolean enhanced() { return enhanced; }
    public static boolean shadows() { return shadows; }
    public static boolean pools() { return pools; }
    public static boolean glass() { return glass; }
    public static boolean driveHud() { return driveHud; }
    public static void setDriveHud(boolean v) { driveHud = v; save(); }
    public static int quality() { return quality; }
    // session5-settings: rtRequested() is the EFFECTIVE state the RT
    // render path consults every frame, so it folds in the Iris
    // stand-down (IrisCompat). rtRequestedRaw() is the stored user
    // setting, for the settings GUI / status displays that must show
    // what the user actually chose.
    public static boolean rtRequestedRaw() { return rtRequested; }
    public static boolean rtRequested() { return rtRequested && !IrisCompat.standDown(); }
    public static float rtScale() { return rtScale; }

    public static void setEnhanced(boolean v) { enhanced = v; save(); }
    public static void setShadows(boolean v) { shadows = v; save(); }
    public static void setPools(boolean v) { pools = v; save(); }
    public static void setGlass(boolean v) { glass = v; save(); }
    public static void setQuality(int v) { quality = Math.max(0, Math.min(2, v)); save(); }
    public static void setRtRequested(boolean v) { rtRequested = v; save(); }
    public static void setRtScale(float v) { rtScale = Math.max(0.25f, Math.min(1.0f, v)); save(); }

    // ---- FSR 1 / UT frame generation state (session4-fsr) ----
    public static int fsrPreset() { return fsrPreset; }
    // session5-settings: effective gate — FsrRuntime consults this
    // every frame, so folding in the Iris stand-down here disables
    // the framebuffer redirect while a shader pack is active. The
    // stored preset (fsrPreset()) is untouched.
    public static boolean fsrEnabled() { return fsrPreset != 0 && !IrisCompat.standDown(); }

    /** Render scale of the current FSR preset (1.0 when OFF). The
     *  percentages are AMD's published FSR 1 preset scales. */
    public static float fsrScale() {
        return switch (fsrPreset) {
            case 1 -> 0.77f;
            case 2 -> 0.67f;
            case 3 -> 0.59f;
            case 4 -> 0.50f;
            default -> 1.0f;
        };
    }

    public static String fsrPresetName() {
        return switch (fsrPreset) {
            case 1 -> "Ultra Quality (77%)";
            case 2 -> "Quality (67%)";
            case 3 -> "Balanced (59%)";
            case 4 -> "Performance (50%)";
            default -> "OFF";
        };
    }

    public static void setFsrPreset(int v) {
        fsrPreset = Math.max(0, Math.min(4, v));
        save();
    }

    public static int fgMode() { return fgMode; }
    // session5-settings: effective gate, same reasoning as
    // fsrEnabled() above — FgRuntime consults this every frame.
    public static boolean fgEnabled() { return fgMode != 0 && !IrisCompat.standDown(); }

    public static String fgModeName() {
        return switch (fgMode) {
            case 1 -> "ON（高品質）";
            case 2 -> "ON（パフォーマンス）";
            default -> "OFF";
        };
    }

    public static void setFgMode(int v) {
        fgMode = Math.max(0, Math.min(2, v));
        save();
    }

    /** LOD distance thresholds {near, mid, far} for the current quality. */
    public static int[] lodDistances() {
        return switch (quality) {
            case 1 -> new int[]{48, 120, 240};
            case 2 -> new int[]{32, 80, 160};
            default -> new int[]{64, 160, 320};
        };
    }

    // ------------------------------------------------------------------
    // Registration: config load, keybinds, client commands.
    // ------------------------------------------------------------------
    public static void register() {
        load();
        KeyMapping.Category category =
                new KeyMapping.Category(Identifier.fromNamespaceAndPath("ultimate_transportation", "category"));
        enhanceKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.render_enhance",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_F8, category));
        rtKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.rtx_toggle",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_F7, category));
        // session4-fsr: F9 cycles the FSR 1 preset, F10 cycles UT
        // frame generation (the mod's own reprojection system).
        fsrKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.fsr_cycle",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_F9, category));
        fgKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.fg_cycle",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_F10, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            if (enhanceKey.consumeClick()) {
                setEnhanced(!enhanced);
                client.player.sendOverlayMessage(Component.literal(
                        "ラスタ描画強化: " + (enhanced ? "ON" : "OFF")));
            }
            if (rtKey.consumeClick()) {
                setRtRequested(!rtRequested);
                client.player.sendOverlayMessage(Component.literal(
                        "RTXレイトレーシング: " + (rtRequested
                                ? "ON（対応GPUがある場合のみ有効）" : "OFF")));
            }
            if (fsrKey.consumeClick()) {
                setFsrPreset((fsrPreset + 1) % 5);
                client.player.sendOverlayMessage(Component.literal(
                        "FSR 1 アップスケーリング: " + fsrPresetName()));
            }
            if (fgKey.consumeClick()) {
                setFgMode((fgMode + 1) % 3);
                client.player.sendOverlayMessage(Component.literal(
                        "UTフレーム生成（独自方式）: " + fgModeName()));
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommands.literal("utgfx")
                    .executes(ctx -> {
                        ctx.getSource().sendFeedback(Component.literal(statusLine()));
                        return 1;
                    })
                    .then(ClientCommands.literal("on").executes(ctx -> {
                        setEnhanced(true);
                        ctx.getSource().sendFeedback(Component.literal("ラスタ描画強化: ON"));
                        return 1;
                    }))
                    .then(ClientCommands.literal("off").executes(ctx -> {
                        setEnhanced(false);
                        ctx.getSource().sendFeedback(Component.literal("ラスタ描画強化: OFF"));
                        return 1;
                    }))
                    .then(ClientCommands.literal("shadows")
                            .then(ClientCommands.argument("v", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                    .executes(ctx -> {
                                        setShadows(com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "v"));
                                        ctx.getSource().sendFeedback(Component.literal("接触シャドウ: " + shadows));
                                        return 1;
                                    })))
                    .then(ClientCommands.literal("pools")
                            .then(ClientCommands.argument("v", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                    .executes(ctx -> {
                                        setPools(com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "v"));
                                        ctx.getSource().sendFeedback(Component.literal("ヘッドライト光だまり: " + pools));
                                        return 1;
                                    })))
                    .then(ClientCommands.literal("glass")
                            .then(ClientCommands.argument("v", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                    .executes(ctx -> {
                                        setGlass(com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "v"));
                                        ctx.getSource().sendFeedback(Component.literal("ガラス表現: " + glass));
                                        return 1;
                                    })))
                    .then(ClientCommands.literal("quality")
                            .then(ClientCommands.literal("high").executes(ctx -> {
                                setQuality(0);
                                ctx.getSource().sendFeedback(Component.literal("描画品質: high"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("balanced").executes(ctx -> {
                                setQuality(1);
                                ctx.getSource().sendFeedback(Component.literal("描画品質: balanced"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("performance").executes(ctx -> {
                                setQuality(2);
                                ctx.getSource().sendFeedback(Component.literal("描画品質: performance"));
                                return 1;
                            })))
                    // session4-fsr
                    .then(ClientCommands.literal("fsr")
                            .executes(ctx -> {
                                ctx.getSource().sendFeedback(Component.literal(
                                        "FSR 1: " + fsrPresetName() + " / 状態: "
                                                + FsrRuntime.describe()));
                                return 1;
                            })
                            .then(ClientCommands.literal("off").executes(ctx -> {
                                setFsrPreset(0);
                                ctx.getSource().sendFeedback(Component.literal("FSR 1: OFF（ネイティブ解像度）"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("ultra").executes(ctx -> {
                                setFsrPreset(1);
                                ctx.getSource().sendFeedback(Component.literal("FSR 1: Ultra Quality (77%)"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("quality").executes(ctx -> {
                                setFsrPreset(2);
                                ctx.getSource().sendFeedback(Component.literal("FSR 1: Quality (67%)"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("balanced").executes(ctx -> {
                                setFsrPreset(3);
                                ctx.getSource().sendFeedback(Component.literal("FSR 1: Balanced (59%)"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("performance").executes(ctx -> {
                                setFsrPreset(4);
                                ctx.getSource().sendFeedback(Component.literal("FSR 1: Performance (50%)"));
                                return 1;
                            })))
                    .then(ClientCommands.literal("fg")
                            .executes(ctx -> {
                                ctx.getSource().sendFeedback(Component.literal(
                                        "UTフレーム生成（独自方式・FSRではありません）: " + fgModeName()
                                                + " / 状態: " + FgRuntime.describe()));
                                return 1;
                            })
                            .then(ClientCommands.literal("off").executes(ctx -> {
                                setFgMode(0);
                                ctx.getSource().sendFeedback(Component.literal("UTフレーム生成: OFF"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("quality").executes(ctx -> {
                                setFgMode(1);
                                ctx.getSource().sendFeedback(Component.literal("UTフレーム生成: ON（高品質）"));
                                return 1;
                            }))
                            .then(ClientCommands.literal("performance").executes(ctx -> {
                                setFgMode(2);
                                ctx.getSource().sendFeedback(Component.literal("UTフレーム生成: ON（パフォーマンス）"));
                                return 1;
                            }))));
            dispatcher.register(ClientCommands.literal("utrt")
                    .executes(ctx -> {
                        for (String line : RtBridge.reportLines()) {
                            ctx.getSource().sendFeedback(Component.literal(line));
                        }
                        return 1;
                    })
                    .then(ClientCommands.literal("on").executes(ctx -> {
                        setRtRequested(true);
                        ctx.getSource().sendFeedback(Component.literal(
                                "RTXレイトレーシング: ON（対応GPU検出時のみ描画が切り替わります）"));
                        return 1;
                    }))
                    .then(ClientCommands.literal("off").executes(ctx -> {
                        setRtRequested(false);
                        ctx.getSource().sendFeedback(Component.literal("RTXレイトレーシング: OFF"));
                        return 1;
                    }))
                    .then(ClientCommands.literal("scale")
                            .then(ClientCommands.argument("v", FloatArgumentType.floatArg(0.25f, 1.0f))
                                    .executes(ctx -> {
                                        setRtScale(FloatArgumentType.getFloat(ctx, "v"));
                                        ctx.getSource().sendFeedback(Component.literal("RT解像度スケール: " + rtScale));
                                        return 1;
                                    }))));
        });
        // session5-settings: GUI-first settings — register the
        // settings keybind (unbound by default) and the /utsettings
        // client command that open UtSettingsScreen.
        dev.ut.client.screen.UtSettingsAccess.register();
    }

    private static String statusLine() {
        return "描画設定: ラスタ強化=" + enhanced + " 影=" + shadows + " 光だまり=" + pools
                + " ガラス=" + glass + " 品質=" + quality
                + " / RTX=" + rtRequested + " (状態: " + RtBridge.stateLabel() + ")"
                + " / FSR1=" + fsrPresetName() + " (状態: " + FsrRuntime.describe() + ")"
                + " / UTフレーム生成=" + fgModeName() + " (状態: " + FgRuntime.describe() + ")";
    }

    // ------------------------------------------------------------------
    // Persistence.
    // ------------------------------------------------------------------
    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("ultimate_transportation_graphics.properties");
    }

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path p = configPath();
            if (!Files.exists(p)) return;
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(p)) {
                props.load(in);
            }
            enhanced = Boolean.parseBoolean(props.getProperty("raster.enhanced", "false"));
            shadows = Boolean.parseBoolean(props.getProperty("raster.shadows", "true"));
            pools = Boolean.parseBoolean(props.getProperty("raster.pools", "true"));
            glass = Boolean.parseBoolean(props.getProperty("raster.glass", "true"));
            quality = Integer.parseInt(props.getProperty("raster.quality", "0"));
            driveHud = Boolean.parseBoolean(props.getProperty("hud.drive", "true"));
            rtRequested = Boolean.parseBoolean(props.getProperty("rt.requested", "false"));
            rtScale = Float.parseFloat(props.getProperty("rt.scale", "0.5"));
            fsrPreset = Math.max(0, Math.min(4,
                    Integer.parseInt(props.getProperty("fsr.preset", "0"))));
            fgMode = Math.max(0, Math.min(2,
                    Integer.parseInt(props.getProperty("fg.mode", "0"))));
        } catch (Exception ignored) {
            // Corrupt config: keep defaults.
        }
    }

    private static synchronized void save() {
        try {
            Properties props = new Properties();
            props.setProperty("raster.enhanced", Boolean.toString(enhanced));
            props.setProperty("hud.drive", Boolean.toString(driveHud));
            props.setProperty("raster.shadows", Boolean.toString(shadows));
            props.setProperty("raster.pools", Boolean.toString(pools));
            props.setProperty("raster.glass", Boolean.toString(glass));
            props.setProperty("raster.quality", Integer.toString(quality));
            props.setProperty("rt.requested", Boolean.toString(rtRequested));
            props.setProperty("rt.scale", Float.toString(rtScale));
            props.setProperty("fsr.preset", Integer.toString(fsrPreset));
            props.setProperty("fg.mode", Integer.toString(fgMode));
            Path p = configPath();
            Files.createDirectories(p.getParent());
            try (OutputStream out = Files.newOutputStream(p)) {
                props.store(out, "ULTIMATE TRANSPORTATION graphics settings");
            }
        } catch (IOException ignored) {
            // Non-fatal: settings just won't persist.
        }
    }
}
