package dev.ut.client.screen;

import dev.ut.network.VehicleInputPayload;
import dev.ut.network.VehicleSyncPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.UUID;

/**
 * Unified transportation control screen: status display (speed, position,
 * direction, doors/lights, energy) + controls (accelerate, brake, stop,
 * doors, lights). Works with mouse, keyboard focus and touch via vanilla
 * button widgets.
 *
 * Improvement session: while an autopilot drives the vehicle (rail or
 * road, per the synced autopilot flag), the manual driving buttons are
 * disabled (item 3); the door/light buttons show the current state in
 * their labels and stay usable.
 *
 * Session 2 taxi improvements: aboard a taxi the player is a pure
 * passenger, so EVERY control (driving, doors, lights) is disabled
 * and the screen says so; the server drops the same inputs, so this
 * is a display of the authoritative state, not the only barrier.
 */
public class VehicleControlScreen extends Screen {
    private final UUID vehicleUuid;
    private final java.util.function.Supplier<VehicleSyncPayload.Entry> stateSupplier;
    private double throttle = 0;
    private double brake = 0;
    private Button accelButton;
    private Button decelButton;
    private Button stopButton;
    private Button doorButton;
    private Button lightButton;

    public VehicleControlScreen(UUID vehicleUuid,
                                java.util.function.Supplier<VehicleSyncPayload.Entry> stateSupplier) {
        super(Component.literal("操作画面"));
        this.vehicleUuid = vehicleUuid;
        this.stateSupplier = stateSupplier;
    }

    /** The first row of buttons: in the middle, but below the two columns of the state and with all rows on the screen. */
    private int buttonsTop() {
        return Math.min(Math.max(92, this.height / 2 - 10), this.height - 104);
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = buttonsTop();
        accelButton = addRenderableWidget(Button.builder(Component.literal("加速 ▲"), b -> {
            throttle = Math.min(1.0, throttle + 0.25);
            brake = 0;
            send(false, false);
        }).bounds(cx - 160, y, 100, 20).build());
        decelButton = addRenderableWidget(Button.builder(Component.literal("減速 ▼"), b -> {
            throttle = Math.max(-1.0, throttle - 0.25);
            send(false, false);
        }).bounds(cx - 50, y, 100, 20).build());
        stopButton = addRenderableWidget(Button.builder(Component.literal("停止 ■"), b -> {
            throttle = 0;
            brake = 1.0;
            send(false, false);
        }).bounds(cx + 60, y, 100, 20).build());
        doorButton = addRenderableWidget(Button.builder(Component.literal("ドア開閉"), b -> send(true, false))
                .bounds(cx - 160, y + 26, 150, 20).build());
        lightButton = addRenderableWidget(Button.builder(Component.literal("ライト"), b -> send(false, true))
                .bounds(cx + 10, y + 26, 150, 20).build());
        VehicleSyncPayload.Entry e = stateSupplier.get();
        addRenderableWidget(Button.builder(Component.literal("塗装を変える ▶"), b -> nextPaint(stateSupplier.get())).bounds(cx - 160, y + 52, 100, 20).build());
        if (e != null && dev.ut.vehicle.Looks.hasSigns(e.definitionId())) {
            net.minecraft.client.gui.components.EditBox words = new net.minecraft.client.gui.components.EditBox(
                    font, cx - 50, y + 52, 118, 20, Component.literal("行先表示"));
            words.setMaxLength(dev.ut.vehicle.Looks.LONGEST_SIGN);
            words.setValue(e.sign());
            addRenderableWidget(words);
            addRenderableWidget(Button.builder(Component.literal("行先を出す"), b ->
                    command("sign " + (words.getValue().isBlank() ? "自動" : words.getValue())))
                    .bounds(cx + 72, y + 52, 88, 20).build());
        }
        if (e != null && dev.ut.vehicle.Horn.of(e.definitionId()) != null) {
            addRenderableWidget(Button.builder(Component.literal("警笛（J）"), b -> ClientPlayNetworking.send(new dev.ut.network.VehicleActionPayload(
                    dev.ut.network.VehicleActionPayload.ACTION_HORN, vehicleUuid.toString(), -1))).bounds(cx - 160, y + 80, 100, 20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("閉じる"), b -> onClose())
                .bounds(cx - 50, y + 80, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("MODの設定"), b -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(new UtSettingsScreen(this)))
                .bounds(cx + 60, y + 80, 100, 20).build());
    }

    /**
     * Item 3: while the synced state says an autopilot is driving, grey
     * out the manual driving buttons (ButtonWidget.active = false also
     * makes them ignore clicks). Re-evaluated every tick so a screen
     * left open across an autopilot start/stop stays correct.
     */
    @Override
    public void tick() {
        super.tick();
        VehicleSyncPayload.Entry e = stateSupplier.get();
        boolean autopilot = e != null && e.autopilot();
        boolean taxi = e != null && "ut:taxi".equals(e.definitionId());
        if (accelButton != null) {
            accelButton.active = !autopilot && !taxi;
            decelButton.active = !autopilot && !taxi;
            stopButton.active = !autopilot && !taxi;
        }
        if (e != null && doorButton != null) {
            doorButton.active = !taxi;
            lightButton.active = !taxi;
            doorButton.setMessage(Component.literal("ドア開閉（現在: " + (e.doorsOpen() ? "開" : "閉") + "）"));
            lightButton.setMessage(Component.literal("ライト（現在: " + (e.lightsOn() ? "ON" : "OFF") + "）"));
        }
    }

    private static void command(String words) {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null) player.connection.sendCommand("ut " + words);
    }

    /** Gives the vehicle the next colour of the list; after the last one its original paint. */
    public static void nextPaint(VehicleSyncPayload.Entry e) {
        java.util.List<String> paints = new java.util.ArrayList<>(dev.ut.vehicle.Looks.PAINTS.keySet());
        paints.add("元");
        int at = paints.size() - 1;
        for (int i = 0; e != null && i < at; i++) if (dev.ut.vehicle.Looks.PAINTS.get(paints.get(i)) == e.paint()) at = i;
        command("paint " + paints.get((at + 1) % paints.size()));
    }

    private void send(boolean toggleDoors, boolean toggleLights) {
        ClientPlayNetworking.send(new VehicleInputPayload(
                vehicleUuid.toString(), throttle, brake, toggleDoors, toggleLights, 0f, 0f));
        if (brake > 0) brake = 0; // one-shot brake pulse; holding is via repeated input
    }

    /** The words have to be readable in front of a bright windscreen too. */
    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
        super.extractBackground(context);
        context.fill(0, 0, this.width, this.height, 0x90101418);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        super.extractRenderState(context);
        VehicleSyncPayload.Entry e = stateSupplier.get();
        int cx = this.width / 2;
        // Two columns, so that the state fits above the buttons in a small window too.
        int top = Math.max(6, buttonsTop() - 86);
        // NOTE: colours must be ARGB with an opaque alpha (0xFF......);
        // 24-bit RGB values have alpha 0 and render fully transparent
        // (the status text was invisible until session 6).
        context.centeredText(this.font, this.title, cx, top, 0xFFFFFFFF);
        if (e == null) {
            context.centeredText(this.font,
                    Component.literal("車両データがありません"), cx, top + 24, 0xFFFF8080);
            return;
        }
        java.util.List<String> lines = new java.util.ArrayList<>(java.util.List.of(
                "車種: " + dev.ut.vehicle.Names.of(e.definitionId()),
                String.format("現在速度: %.1f m/s (%.0f km/h)", e.speed(), e.speed() * 3.6),
                String.format("位置: (%.1f, %.1f, %.1f)", e.x(), e.y(), e.z()),
                "向き: " + compass(e.yaw()),
                "ドア: " + (e.doorsOpen() ? "開" : "閉") + " / ライト: " + (e.lightsOn() ? "ON" : "OFF"),
                throttle < 0 ? String.format("後退: %.0f%%", -throttle * 100) : String.format("アクセル: %.0f%%", throttle * 100)));
        // Road vehicles are EVs (battery charge synced in the snapshot)
        // and carry a key lock; show both in the status block.
        boolean road = e.definitionId().equals("ut:city_car")
                || e.definitionId().equals("ut:city_bus")
                || e.definitionId().equals("ut:freight_truck");
        if (road) {
            lines.add(String.format("バッテリー: %.0f%%", e.energy() * 100.0));
            lines.add("施錠: " + (e.locked() ? "あり（鍵が必要）" : "なし"));
        }
        String notice = null;
        if ("ut:taxi".equals(e.definitionId())) {
            notice = ("タクシー乗車中は操作できません。行き先はスマホで指定してください。");
        } else if (e.autopilot()) {
            notice = "自動運転中です。止めるには X キーを0.5秒押し続けてください。";
        }
        if (notice != null) context.centeredText(this.font, Component.literal(notice), cx, top + 12, 0xFFFFD070);
        for (int i = 0; i < lines.size(); i++) {
            context.text(this.font, Component.literal(lines.get(i)), i % 2 == 0 ? cx - 160 : cx + 10, top + 26 + i / 2 * 13, 0xFFE0E0E0);
        }
    }

    /** The way a vehicle points, in eight directions. */
    private static String compass(float yaw) {
        String[] names = {"南", "南西", "西", "北西", "北", "北東", "東", "南東"};
        return names[Math.floorMod(Math.round(yaw / 45f), 8)];
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
