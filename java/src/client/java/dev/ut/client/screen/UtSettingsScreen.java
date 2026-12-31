package dev.ut.client.screen;

import dev.ut.client.oreui.OreUi;
import dev.ut.client.render.GfxSettings;
import dev.ut.client.render.IrisCompat;
import dev.ut.client.render.RtBridge;
import dev.ut.client.render.fsr.FgRuntime;
import dev.ut.client.render.fsr.FsrRuntime;
import dev.ut.client.webui.WebUi;
import dev.ut.vehicle.TpModeSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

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

    private Button enhancedBtn;
    private Button shadowsBtn;
    private Button poolsBtn;
    private Button glassBtn;
    private Button qualityBtn;
    private Button fsrBtn;
    private Button fgBtn;
    private Button hudBtn;
    private Button rtBtn;
    private Button rtScaleBtn;
    private Button oreBtn;
    private Button tpBtn;

    private int statusY;
    private int section2Y;
    private int webY;

    /** Client-side mirror of the server-side teleport mode. */
    private static boolean tpMirror;

    public UtSettingsScreen(Screen parent) {
        super(Component.literal("ULTIMATE TRANSPORTATION 設定"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        Minecraft client = Minecraft.getInstance();
        // Re-sync the teleport-mode mirror from the real state when
        // it is directly readable (single-player = same JVM).
        if (client != null && client.player != null && client.isLocalServer()) {
            tpMirror = TpModeSettings.isEnabled(client.player.getUUID());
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

        enhancedBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setEnhanced(!GfxSettings.enhanced()); refreshLabels(); })
                .bounds(x0, y, HALF_W, ROW_H).build());
        shadowsBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setShadows(!GfxSettings.shadows()); refreshLabels(); })
                .bounds(x1, y, HALF_W, ROW_H).build());
        y += pitch;
        poolsBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setPools(!GfxSettings.pools()); refreshLabels(); })
                .bounds(x0, y, HALF_W, ROW_H).build());
        glassBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setGlass(!GfxSettings.glass()); refreshLabels(); })
                .bounds(x1, y, HALF_W, ROW_H).build());
        y += pitch;
        qualityBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setQuality((GfxSettings.quality() + 1) % 3); refreshLabels(); })
                .bounds(x0, y, HALF_W, ROW_H).build());
        hudBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setDriveHud(!GfxSettings.driveHud()); refreshLabels(); })
                .bounds(x1, y, HALF_W, ROW_H).build());
        y += pitch;
        fsrBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setFsrPreset((GfxSettings.fsrPreset() + 1) % 5); refreshLabels(); })
                .bounds(x0, y, CONTENT_W, ROW_H).build());
        y += pitch;
        fgBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setFgMode((GfxSettings.fgMode() + 1) % 3); refreshLabels(); })
                .bounds(x0, y, CONTENT_W, ROW_H).build());
        y += pitch;
        rtBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { GfxSettings.setRtRequested(!GfxSettings.rtRequestedRaw()); refreshLabels(); })
                .bounds(x0, y, HALF_W, ROW_H).build());
        rtScaleBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { cycleRtScale(); refreshLabels(); })
                .bounds(x1, y, HALF_W, ROW_H).build());
        y += statusGap;
        statusY = y;
        y += statusBlock;
        section2Y = y;
        y += sectionGap;
        oreBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> { OreUi.setEnabled(!OreUi.enabled()); refreshLabels(); })
                .bounds(x0, y, HALF_W, ROW_H).build());
        tpBtn = addRenderableWidget(Button.builder(Component.literal(""),
                        b -> toggleTpMode())
                .bounds(x1, y, HALF_W, ROW_H).build());
        y += pitch + 2;
        webY = y;
        addRenderableWidget(Button.builder(Component.literal("閉じる"),
                        b -> onClose())
                .bounds(compact ? this.width - 66 : cx - 70, compact ? 6 : this.height - 26, compact ? 60 : 140, compact ? 18 : ROW_H).build());
        says(enhancedBtn, "乗り物に、影・ライトの光・窓の映りこみを付けます。F8 でも切りかえられます。重いときは OFF に");
        says(shadowsBtn, "乗り物の下に落ちる影。「きれいな描画」が ON のときだけ出ます");
        says(poolsBtn, "前照灯が道を照らす光。「きれいな描画」が ON のときだけ出ます");
        says(glassBtn, "窓に空が映ります。「きれいな描画」が ON のときだけ出ます");
        says(qualityBtn, "遠くの乗り物を、どこまで細かく描くか。重いときは「軽い」に");
        says(hudBtn, "乗っている間、右下に速度などを出します");
        says(fsrBtn, "小さく描いてから大きくします。重いパソコンで軽くなりますが、少しぼやけます");
        says(fgBtn, "コマとコマの間に、計算した絵をはさみます。動きの速い所は、少しにじむことがあります");
        says(rtBtn, "RTX などのグラフィックボードがいります。使えないパソコンでは、いつもの描き方のままです。F7 でも切りかえられます");
        says(rtScaleBtn, "数を下げると軽くなり、少しあらくなります");
        says(oreBtn, "この MOD の画面を、統合版に似た形にします");
        says(tpBtn, "自動運転で、どうしても通れない所だけテレポートで通りぬけます");
        refreshLabels();
    }

    /** What a button is for, for whoever rests the mouse on it. */
    private static void says(Button button, String words) {
        button.setTooltip(Tooltip.create(Component.literal(words)));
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
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null
                || client.getConnection() == null) {
            return;
        }
        boolean next = !tpMirror;
        tpMirror = next;
        client.getConnection().sendCommand("ut tpmode " + (next ? "on" : "off"));
        refreshLabels();
    }

    private void refreshLabels() {
        enhancedBtn.setMessage(Component.literal("きれいな描画: " + onOff(GfxSettings.enhanced())));
        shadowsBtn.setMessage(Component.literal("乗り物の影: " + onOff(GfxSettings.shadows())));
        poolsBtn.setMessage(Component.literal("ライトの光: " + onOff(GfxSettings.pools())));
        glassBtn.setMessage(Component.literal("窓の映りこみ: " + onOff(GfxSettings.glass())));
        qualityBtn.setMessage(Component.literal("描き方: " + switch (GfxSettings.quality()) {
            case 1 -> "ふつう";
            case 2 -> "軽い";
            default -> "きれい";
        }));
        hudBtn.setMessage(Component.literal("速度の表示: " + onOff(GfxSettings.driveHud())));
        fsrBtn.setMessage(Component.literal("軽くする（FSR 1）: " + GfxSettings.fsrPresetName()));
        fgBtn.setMessage(Component.literal("なめらかにする（コマを足す）: " + GfxSettings.fgModeName()));
        rtBtn.setMessage(Component.literal("レイトレーシング: " + onOff(GfxSettings.rtRequestedRaw())));
        rtScaleBtn.setMessage(Component.literal("レイトレの細かさ: "
                + Math.round(GfxSettings.rtScale() * 100) + "%"));
        oreBtn.setMessage(Component.literal(dev.ut.client.ForeignOreUi.present() ? "統合版ふうの画面: 別のMODを使用中" : "統合版ふうの画面: " + onOff(OreUi.enabled())));
        oreBtn.active = !dev.ut.client.ForeignOreUi.present();
        Minecraft client = Minecraft.getInstance();
        boolean inWorld = client != null && client.player != null;
        tpBtn.active = inWorld;
        tpBtn.setMessage(Component.literal(inWorld
                ? "自動運転テレポート: " + onOff(tpMirror)
                : "自動運転テレポート: ワールド内のみ"));
    }

    private static String onOff(boolean v) {
        return v ? "ON" : "OFF";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        super.extractRenderState(context);
        int cx = this.width / 2;
        int x0 = cx - CONTENT_W / 2;
        context.centeredText(this.font, this.title, cx, 12, 0xFFFFFFFF);
        context.text(this.font, "― 描画 ―", x0, 26, 0xFF7ED321);
        boolean standDown = IrisCompat.standDown();
        String fsrState = standDown ? "Iris検出のため停止中" : FsrRuntime.describe();
        String fgState = standDown ? "Iris検出のため停止中" : FgRuntime.describe();
        context.text(this.font,
                "FSR: " + fsrState + " / コマの追加: " + fgState,
                x0, statusY, 0xFFBFBFBF);
        context.text(this.font,
                "レイトレーシング: " + RtBridge.stateLabel() + " / " + IrisCompat.statusLine(),
                x0, statusY + 12, 0xFFBFBFBF);
        context.text(this.font, "― その他 ―", x0, section2Y, 0xFF7ED321);
        context.text(this.font,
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
    public void onClose() {
        Minecraft client = Minecraft.getInstance();
        if (client != null) client.gui.setScreen(parent);
    }
}
