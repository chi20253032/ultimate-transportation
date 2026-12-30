package dev.ut.client.screen;

import dev.ut.client.oreui.OreUi;
import dev.ut.client.render.GfxSettings;
import dev.ut.client.render.IrisCompat;
import dev.ut.client.render.RtBridge;
import dev.ut.client.render.fsr.FgRuntime;
import dev.ut.client.render.fsr.FsrRuntime;
import dev.ut.client.webui.WebUi;
import dev.ut.vehicle.TpModeSettings;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

// session5-settings
/**
 * The mod's settings screen (improvement session 5, Team G2 —
 * settings GUI-first). One vanilla screen covering every user-facing
 * setting of the mod, opened via {@code /utsettings} or the
 * (unbound-by-default) settings keybind — see
 * {@link UtSettingsAccess}.
 *
 * Every control drives the SAME backing state as the existing
 * commands, so GUI and commands can never disagree:
 *  - graphics toggles / quality / FSR preset / FG mode / RTX request
 *    → {@link GfxSettings} (persisted to
 *    config/ultimate_transportation_graphics.properties), the state
 *    behind /utgfx and /utrt;
 *  - OreUI → {@link OreUi#setEnabled} (persisted to the oreui
 *    properties), the state behind /utoreui;
 *  - autopilot teleport mode → the server command
 *    {@code /ut tpmode on|off} itself, sent as chat command, because
 *    {@link TpModeSettings} is per-player SERVER state. The label
 *    shows a client-side mirror that is re-synced from the real
 *    state on open in single-player (same JVM); in multiplayer the
 *    mirror tracks what this client last set, and the server's chat
 *    reply always states the truth.
 *
 * Read-only lines: RTX runtime state, FSR/FG runtime state, the
 * Iris stand-down status, and the active Web UI backend (backend
 * switching stays with the /utweb commands; this screen only
 * reports which backend is live).
 */
public class UtSettingsScreen extends Screen {
    private static final int CONTENT_W = 320;
    private static final int HALF_W = 156;
    private static final int ROW_H = 20;
    private static final int PITCH = 22;

    private final Screen parent;

    private ButtonWidget enhancedBtn;
    private ButtonWidget shadowsBtn;
    private ButtonWidget poolsBtn;
    private ButtonWidget glassBtn;
    private ButtonWidget qualityBtn;
    private ButtonWidget fsrBtn;
    private ButtonWidget fgBtn;
    private ButtonWidget rtBtn;
    private ButtonWidget rtScaleBtn;
    private ButtonWidget oreBtn;
    private ButtonWidget tpBtn;

    private int statusY;
    private int section2Y;
    private int webY;

    /** Client-side mirror of the server-side teleport mode. */
    private static boolean tpMirror;

    public UtSettingsScreen(Screen parent) {
        super(Text.literal("ULTIMATE TRANSPORTATION 設定"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        MinecraftClient client = MinecraftClient.getInstance();
        // Re-sync the teleport-mode mirror from the real state when
        // it is directly readable (single-player = same JVM).
        if (client != null && client.player != null && client.isInSingleplayer()) {
            tpMirror = TpModeSettings.isEnabled(client.player.getUuid());
        }
        int cx = this.width / 2;
        int x0 = cx - CONTENT_W / 2;
        int x1 = x0 + HALF_W + (CONTENT_W - HALF_W * 2);
        int y = 38;
        // session5-integration: compact layout for short screens
        // (e.g. 427x240 logical at GUI scale 2): the fixed pitch
        // pushed the last button row and the Web UI line off the
        // bottom and under the close button. In compact mode the
        // close button moves to the top-right corner instead.
        boolean compact = this.height < 280;
        int pitch = compact ? 19 : PITCH;
        int statusGap = compact ? 20 : PITCH + 2;
        int statusBlock = compact ? 23 : 36;
        int sectionGap = compact ? 11 : 14;

        enhancedBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setEnhanced(!GfxSettings.enhanced()); refreshLabels(); })
                .dimensions(x0, y, HALF_W, ROW_H).build());
        shadowsBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setShadows(!GfxSettings.shadows()); refreshLabels(); })
                .dimensions(x1, y, HALF_W, ROW_H).build());
        y += pitch;
        poolsBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setPools(!GfxSettings.pools()); refreshLabels(); })
                .dimensions(x0, y, HALF_W, ROW_H).build());
        glassBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setGlass(!GfxSettings.glass()); refreshLabels(); })
                .dimensions(x1, y, HALF_W, ROW_H).build());
        y += pitch;
        qualityBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setQuality((GfxSettings.quality() + 1) % 3); refreshLabels(); })
                .dimensions(x0, y, CONTENT_W, ROW_H).build());
        y += pitch;
        fsrBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setFsrPreset((GfxSettings.fsrPreset() + 1) % 5); refreshLabels(); })
                .dimensions(x0, y, CONTENT_W, ROW_H).build());
        y += pitch;
        fgBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setFgMode((GfxSettings.fgMode() + 1) % 3); refreshLabels(); })
                .dimensions(x0, y, CONTENT_W, ROW_H).build());
        y += pitch;
        rtBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { GfxSettings.setRtRequested(!GfxSettings.rtRequestedRaw()); refreshLabels(); })
                .dimensions(x0, y, HALF_W, ROW_H).build());
        rtScaleBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { cycleRtScale(); refreshLabels(); })
                .dimensions(x1, y, HALF_W, ROW_H).build());
        y += statusGap;
        statusY = y;
        y += statusBlock;
        section2Y = y;
        y += sectionGap;
        oreBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> { OreUi.setEnabled(!OreUi.enabled()); refreshLabels(); })
                .dimensions(x0, y, HALF_W, ROW_H).build());
        tpBtn = addDrawableChild(ButtonWidget.builder(Text.literal(""),
                        b -> toggleTpMode())
                .dimensions(x1, y, HALF_W, ROW_H).build());
        y += pitch + 2;
        webY = y;
        addDrawableChild(ButtonWidget.builder(Text.literal("閉じる"),
                        b -> close())
                .dimensions(compact ? this.width - 66 : cx - 70, compact ? 6 : this.height - 26, compact ? 60 : 140, compact ? 18 : ROW_H).build());
        refreshLabels();
    }

    private void cycleRtScale() {
        float[] steps = {0.25f, 0.5f, 0.75f, 1.0f};
        float cur = GfxSettings.rtScale();
        float next = steps[0];
        for (float s : steps) {
            if (s > cur + 0.001f) {
                next = s;
                break;
            }
        }
        if (cur >= steps[steps.length - 1] - 0.001f) next = steps[0];
        GfxSettings.setRtScale(next);
    }

    private void toggleTpMode() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null
                || client.getNetworkHandler() == null) {
            return;
        }
        boolean next = !tpMirror;
        tpMirror = next;
        client.getNetworkHandler().sendChatCommand("ut tpmode " + (next ? "on" : "off"));
        refreshLabels();
    }

    private void refreshLabels() {
        enhancedBtn.setMessage(Text.literal("ラスタ描画強化: " + onOff(GfxSettings.enhanced())));
        shadowsBtn.setMessage(Text.literal("接触シャドウ: " + onOff(GfxSettings.shadows())));
        poolsBtn.setMessage(Text.literal("光だまり: " + onOff(GfxSettings.pools())));
        glassBtn.setMessage(Text.literal("ガラス表現: " + onOff(GfxSettings.glass())));
        qualityBtn.setMessage(Text.literal("描画品質: " + switch (GfxSettings.quality()) {
            case 1 -> "バランス";
            case 2 -> "パフォーマンス";
            default -> "高";
        }));
        fsrBtn.setMessage(Text.literal("FSR 1: " + GfxSettings.fsrPresetName()));
        fgBtn.setMessage(Text.literal("UTフレーム生成: " + GfxSettings.fgModeName()));
        rtBtn.setMessage(Text.literal("RTX要求: " + onOff(GfxSettings.rtRequestedRaw())));
        rtScaleBtn.setMessage(Text.literal("RTスケール: "
                + Float.toString(GfxSettings.rtScale())));
        oreBtn.setMessage(Text.literal("OreUI: " + onOff(OreUi.enabled())));
        MinecraftClient client = MinecraftClient.getInstance();
        boolean inWorld = client != null && client.player != null;
        tpBtn.active = inWorld;
        tpBtn.setMessage(Text.literal(inWorld
                ? "自動運転テレポート: " + onOff(tpMirror)
                : "自動運転テレポート: ワールド内のみ"));
    }

    private static String onOff(boolean v) {
        return v ? "ON" : "OFF";
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int cx = this.width / 2;
        int x0 = cx - CONTENT_W / 2;
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, 12, 0xFFFFFFFF);
        context.drawTextWithShadow(this.textRenderer, "― 描画 ―", x0, 26, 0xFF7ED321);
        boolean standDown = IrisCompat.standDown();
        String fsrState = standDown ? "Iris検出のため停止中" : FsrRuntime.describe();
        String fgState = standDown ? "Iris検出のため停止中" : FgRuntime.describe();
        context.drawTextWithShadow(this.textRenderer,
                "FSR状態: " + fsrState + " / FG状態: " + fgState,
                x0, statusY, 0xFFBFBFBF);
        context.drawTextWithShadow(this.textRenderer,
                "RT状態: " + RtBridge.stateLabel() + " / " + IrisCompat.statusLine(),
                x0, statusY + 12, 0xFFBFBFBF);
        context.drawTextWithShadow(this.textRenderer, "― その他 ―", x0, section2Y, 0xFF7ED321);
        context.drawTextWithShadow(this.textRenderer,
                webBackendLine() + "（切替は /utweb コマンド）",
                x0, webY, 0xFFBFBFBF);
    }

    /**
     * Which Web UI backend is live, read-only. Team W2's selection
     * logic owns switching (/utweb); this maps the live backend
     * instance to a display name and degrades to the class name for
     * backends added later, so the line stays truthful without this
     * screen depending on backend internals.
     */
    private static String webBackendLine() {
        try {
            Object backend = WebUi.backend();
            if (backend == null) return "Web UI: バニラUI（バックエンドなし）";
            String name = switch (backend.getClass().getSimpleName()) {
                case "UtWebBackend" -> "内蔵エンジン (JCEF)";
                case "RinkuWebBackend" -> "Rinku";
                case "McefWebBackend", "MCEFWebBackend", "McefBackend" -> "MCEF";
                default -> backend.getClass().getSimpleName();
            };
            return "Web UIバックエンド: " + name
                    + (WebUi.isAvailable() ? "（利用可能）" : "（準備中 / 利用不可）");
        } catch (Throwable t) {
            return "Web UI: 状態を取得できませんでした";
        }
    }

    @Override
    public void close() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) client.setScreen(parent);
    }
}
