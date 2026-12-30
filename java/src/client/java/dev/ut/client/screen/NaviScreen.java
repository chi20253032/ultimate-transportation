package dev.ut.client.screen;

import dev.ut.client.webui.NaviClientStore;
import dev.ut.network.DestinationListPayload;
import dev.ut.phone.NaviDataPayload;
import dev.ut.phone.NaviRequestPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * The car navigation, vanilla fallback screen (improvement session 3,
 * team N; strengthened in session 4). Used when the Web UI (Rinku/CEF)
 * is unavailable; speaks the exact same NaviRequest/NaviData protocol
 * as the web navi page: subscribes on open, unsubscribes on close, and
 * renders the server snapshots from {@link NaviClientStore} — next and
 * following turn guidance, remaining distance along the route, ETA
 * from the recent average speed, arrival / reroute / stale states, a
 * schematic route map with turn markers, and a destination list with
 * search filtering, favourite toggles, recents and failure reasons.
 *
 * The destination rows are a fixed set of buttons whose labels,
 * visibility and enabled state are refreshed in place when a new list
 * or a new filter text arrives — the screen itself is never rebuilt,
 * so typing in the search field is never interrupted.
 */
public class NaviScreen extends Screen {
    private static final int MAX_DEST_BUTTONS = 6;
    /** Server pushes every 10 ticks while driving; older = stale. */
    private static final long STALE_MS = 5000;
    // session5-navi: the layout used to hard-code columns at cx±282,
    // which assumes a >= 564 px wide screen. At GUI scale 2 on an
    // 854x480 window the screen is only 427x240, so the info text
    // started off-screen (x = -69) and the destination column ran
    // past the right edge. Columns are now derived from the real size.
    /** Width of the destination column (search field / rows). */
    private static final int RIGHT_W = 190;
    /** Gap between the info column and the destination column. */
    private static final int COL_GAP = 12;

    /** Total content width: at most the historic 564 px, else the screen. */
    private int contentW() {
        return Math.min(564, Math.max(200, this.width - 8));
    }

    /** Left edge of the content area (centred). */
    private int contentX() {
        return Math.max(4, (this.width - contentW()) / 2);
    }

    /** Left edge of the destination column. */
    private int rightX() {
        return contentX() + contentW() - RIGHT_W;
    }

    /** Width available to the info text / map column. */
    private int leftW() {
        return contentW() - RIGHT_W - COL_GAP;
    }

    /** Trims a string to a pixel width, adding an ellipsis when cut. */
    private String trim(String s, int widthPx) {
        if (s == null) return "";
        if (this.textRenderer.getWidth(s) <= widthPx) return s;
        int ell = this.textRenderer.getWidth("…");
        return this.textRenderer.trimToWidth(s, Math.max(0, widthPx - ell)) + "…";
    }

    private final ButtonWidget[] starButtons = new ButtonWidget[MAX_DEST_BUTTONS];
    private final ButtonWidget[] goButtons = new ButtonWidget[MAX_DEST_BUTTONS];
    /** Destination indices (into the payload list) currently shown per row. */
    private final List<Integer> viewIndices = new ArrayList<>();
    private ButtonWidget stopButton;
    private TextFieldWidget searchField;
    private String query = "";
    private String destSignature = "";

    public NaviScreen() {
        super(Text.literal("カーナビ"));
    }

    @Override
    protected void init() {
        super.init();
        try {
            ClientPlayNetworking.send(new NaviRequestPayload("open", -1));
        } catch (RuntimeException ignored) {
        }
        int cx = this.width / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("目的地リストを更新"),
                        b -> ClientPlayNetworking.send(new NaviRequestPayload("list", -1)))
                .dimensions(cx - 160, this.height - 30, 150, 20).build());
        stopButton = addDrawableChild(ButtonWidget.builder(Text.literal("自動運転を停止"),
                        b -> ClientPlayNetworking.send(new NaviRequestPayload("stop", -1)))
                .dimensions(cx + 10, this.height - 30, 150, 20).build());
        searchField = addDrawableChild(new TextFieldWidget(this.textRenderer,
                rightX(), 34, RIGHT_W, 16, Text.literal("目的地を検索")));
        searchField.setPlaceholder(Text.literal("目的地を検索（名前の一部）"));
        searchField.setMaxLength(40);
        searchField.setChangedListener(s -> {
            query = s.trim().toLowerCase();
            updateRows();
        });
        for (int row = 0; row < MAX_DEST_BUTTONS; row++) {
            final int r = row;
            starButtons[row] = addDrawableChild(ButtonWidget.builder(Text.literal("☆"),
                            b -> sendIndexed("fav", r))
                    .dimensions(rightX(), 72 + row * 24, 20, 20).build());
            goButtons[row] = addDrawableChild(ButtonWidget.builder(Text.literal("出発"),
                            b -> sendIndexed("go", r))
                    .dimensions(rightX() + 24, 72 + row * 24, RIGHT_W - 24, 20).build());
        }
        destSignature = "";
        updateRows();
    }

    /** Sends an action for the destination shown on the given row, if any. */
    private void sendIndexed(String action, int row) {
        if (row < viewIndices.size()) {
            ClientPlayNetworking.send(new NaviRequestPayload(action, viewIndices.get(row)));
        }
    }

    /** Recomputes which destinations the rows show (list + search filter). */
    private void updateRows() {
        viewIndices.clear();
        NaviDataPayload p = NaviClientStore.latest();
        if (p != null && p.listIncluded()) {
            for (int i = 0; i < p.destinations().size()
                    && viewIndices.size() < MAX_DEST_BUTTONS; i++) {
                NaviDataPayload.Dest d = p.destinations().get(i);
                if (!query.isEmpty() && !d.label().toLowerCase().contains(query)) continue;
                viewIndices.add(i);
            }
        }
        for (int row = 0; row < MAX_DEST_BUTTONS; row++) {
            boolean shown = row < viewIndices.size();
            starButtons[row].visible = shown;
            goButtons[row].visible = shown;
            if (shown && p != null) {
                NaviDataPayload.Dest d = p.destinations().get(viewIndices.get(row));
                starButtons[row].setMessage(Text.literal(d.favorite() ? "★" : "☆"));
                // session5-navi: ButtonWidget never clips its label, so
                // a long destination name spilled out of the button on
                // both sides; trim it to the button's inner width.
                goButtons[row].setMessage(Text.literal(
                        trim("出発: " + d.label(), RIGHT_W - 24 - 8)));
                goButtons[row].active = !d.routeKnown() || d.reachable();
            }
        }
        if (p != null) destSignature = signature(p);
    }

    private static String signature(NaviDataPayload p) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.listIncluded()).append('/').append(p.destinations().size());
        for (NaviDataPayload.Dest d : p.destinations()) {
            sb.append('/').append(d.label()).append(':').append(d.reachable())
                    .append(':').append(d.favorite()).append(':').append(d.recent());
        }
        return sb.toString();
    }

    @Override
    public void tick() {
        super.tick();
        NaviDataPayload p = NaviClientStore.latest();
        if (stopButton != null) {
            stopButton.active = p != null && p.driving();
        }
        if (p != null && p.listIncluded() && !signature(p).equals(destSignature)) {
            updateRows();
        }
    }

    @Override
    public void removed() {
        try {
            ClientPlayNetworking.send(new NaviRequestPayload("close", -1));
        } catch (RuntimeException ignored) {
        }
        super.removed();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int cx = this.width / 2;
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, 12, 0xFFFFFFFF);
        NaviDataPayload p = NaviClientStore.latest();
        if (p == null) {
            // session5-integration: y 40 -> 64 — at 427px wide the
            // centred waiting text ran underneath the search field
            // on the same row; the null-data state draws nothing
            // else at y 64.
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.literal("サーバーからの応答を待っています…"), cx, 64, 0xFF9FB4C4);
            return;
        }
        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        lines.add("車種: " + p.definitionId() + " ・ 速度: " + p.speedKmh() + " km/h");
        colors.add(0xFFE8E8E8);
        if (p.driving()) {
            lines.add("目的地: " + p.destLabel());
            colors.add(0xFFE8E8E8);
            lines.add("残り距離: " + formatDist(p.remainingM())
                    + " ・ 到着予測: " + formatEta(p.etaSec()));
            colors.add(0xFFE8E8E8);
            lines.add("次の案内: " + p.nextTurn() + "（" + formatDist(p.nextTurnM()) + "先）");
            colors.add(0xFFE8E8E8);
            if (!p.thenTurn().isEmpty()) {
                lines.add("その先: " + p.thenTurn() + "（" + formatDist(p.thenTurnM()) + "先）");
                colors.add(0xFF9FB4C4);
            }
            if (p.rerouted()) {
                lines.add("ルートを再計算しました");
                colors.add(0xFFFFA040);
            }
            if (NaviClientStore.ageMs() > STALE_MS) {
                lines.add("（データが古くなっています）");
                colors.add(0xFFE05050);
            }
        } else if ("arrived".equals(p.driveState())) {
            lines.add("目的地に到着しました");
            colors.add(0xFF50E080);
        } else if ("ended".equals(p.driveState())) {
            lines.add("自動運転は終了しました（目的地には到達していません）");
            colors.add(0xFFFFA040);
            lines.add("右のボタンから目的地を選んでください。");
            colors.add(0xFFE8E8E8);
        } else {
            lines.add("自動運転は停止中です。右のボタンから目的地を選んでください。");
            colors.add(0xFFE8E8E8);
        }
        if (!p.message().isEmpty()) {
            lines.add(p.message());
            colors.add(0xFFFFD070);
        }
        // session5-navi: info lines are trimmed to the info column so a
        // long destination label or server message can no longer run
        // underneath the search field / destination list.
        for (int i = 0; i < lines.size(); i++) {
            context.drawTextWithShadow(this.textRenderer,
                    Text.literal(trim(lines.get(i), leftW())),
                    contentX(), 40 + i * 13, colors.get(i));
        }
        if (p.listIncluded()) {
            context.drawTextWithShadow(this.textRenderer,
                    Text.literal("目的地（☆/★ボタンでお気に入り切替）"),
                    rightX(), 54, 0xFF9FB4C4);
            for (int row = 0; row < viewIndices.size(); row++) {
                if (viewIndices.get(row) >= p.destinations().size()) continue;
                NaviDataPayload.Dest d = p.destinations().get(viewIndices.get(row));
                // session5-navi: the detail used the raw metre count
                // ("約123456m") and was never trimmed, so far-away
                // destinations pushed it past the screen's right edge.
                StringBuilder s = new StringBuilder("約" + formatDist(d.distanceM()) + " ・ ");
                if (d.routeKnown()) {
                    s.append(d.reachable() ? "到達可能"
                            : "到達不可" + (d.failReason().isEmpty()
                                    ? "" : "（" + truncate(d.failReason(), 18) + "）"));
                } else {
                    s.append("ルート未計算");
                }
                if (d.favorite()) s.append(" ・ ★お気に入り");
                if (d.recent()) s.append(" ・ 最近");
                context.drawTextWithShadow(this.textRenderer,
                        Text.literal(trim(s.toString(), RIGHT_W)),
                        rightX(), 60 + row * 24, 0xFF9FB4C4);
            }
            if (viewIndices.isEmpty()) {
                context.drawTextWithShadow(this.textRenderer,
                        Text.literal(query.isEmpty()
                                ? "目的地がありません"
                                : "検索に一致する目的地がありません"),
                        rightX(), 60, 0xFF9FB4C4);
            }
        }
        // session5-navi: the map used to start at a fixed y=132, so with
        // the full set of info lines (8) the last line overlapped the
        // map's top border; it now starts below the text and is capped
        // by the bottom button row and the info column width.
        int mapY = 40 + lines.size() * 13 + 6;
        int mapSize = Math.min(170, Math.min(leftW(), this.height - 38 - mapY));
        drawRouteMap(context, p, contentX(), mapY, Math.max(30, mapSize));
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** Schematic remaining-route map, drawn like the destination map. */
    private void drawRouteMap(DrawContext context, NaviDataPayload p,
                              int x0, int y0, int size) {
        context.fill(x0, y0, x0 + size, y0 + size, 0xFF14202A);
        context.fill(x0, y0, x0 + size, y0 + 1, 0xFF4A6B84);
        context.fill(x0, y0 + size - 1, x0 + size, y0 + size, 0xFF4A6B84);
        context.fill(x0, y0, x0 + 1, y0 + size, 0xFF4A6B84);
        context.fill(x0 + size - 1, y0, x0 + size, y0 + size, 0xFF4A6B84);
        if (p.route().isEmpty()) {
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.literal("ルートなし"), x0 + size / 2, y0 + size / 2 - 4, 0xFF9FB4C4);
            return;
        }
        double minX = p.vehicleX(), maxX = p.vehicleX();
        double minZ = p.vehicleZ(), maxZ = p.vehicleZ();
        for (DestinationListPayload.RoutePoint rp : p.route()) {
            minX = Math.min(minX, rp.x());
            maxX = Math.max(maxX, rp.x());
            minZ = Math.min(minZ, rp.z());
            maxZ = Math.max(maxZ, rp.z());
        }
        double spanX = Math.max(30, maxX - minX), spanZ = Math.max(30, maxZ - minZ);
        double scale = Math.min(size / spanX, size / spanZ) * 0.92;
        double cxW = (minX + maxX) / 2, czW = (minZ + maxZ) / 2;
        int prevX = x0 + size / 2 + (int) ((p.vehicleX() - cxW) * scale);
        int prevY = y0 + size / 2 + (int) ((p.vehicleZ() - czW) * scale);
        int startX = prevX, startY = prevY;
        int turnX = -1, turnY = -1, thenX = -1, thenY = -1;
        for (int i = 0; i < p.route().size(); i++) {
            DestinationListPayload.RoutePoint rp = p.route().get(i);
            int px = x0 + size / 2 + (int) ((rp.x() - cxW) * scale);
            int py = y0 + size / 2 + (int) ((rp.z() - czW) * scale);
            drawSegment(context, prevX, prevY, px, py, 0xFF7FD4FF);
            prevX = px;
            prevY = py;
            if (i == p.turnRouteIndex()) {
                turnX = px;
                turnY = py;
            }
            if (i == p.thenRouteIndex()) {
                thenX = px;
                thenY = py;
            }
        }
        // Destination (green), following turn (pale), next turn (orange),
        // vehicle (white).
        context.fill(prevX - 3, prevY - 3, prevX + 4, prevY + 4, 0xFF50E080);
        if (thenX >= 0) context.fill(thenX - 2, thenY - 2, thenX + 3, thenY + 3, 0xFFFFD070);
        if (turnX >= 0) context.fill(turnX - 3, turnY - 3, turnX + 4, turnY + 4, 0xFFFFA040);
        context.fill(startX - 3, startY - 3, startX + 4, startY + 4, 0xFFFFFFFF);
    }

    private void drawSegment(DrawContext context, int x1, int y1, int x2, int y2, int color) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        if (steps == 0) {
            context.fill(x1 - 1, y1 - 1, x1 + 1, y1 + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int px = x1 + (x2 - x1) * i / steps;
            int py = y1 + (y2 - y1) * i / steps;
            context.fill(px - 1, py - 1, px + 1, py + 1, color);
        }
    }

    private static String formatDist(int m) {
        return m >= 1000 ? String.format("%.1f km", m / 1000.0) : m + " m";
    }

    private static String formatEta(int sec) {
        // session5-navi: minutes were printed unbounded (a long route
        // at low speed read "約2083分"); switch to hours past 60 min.
        if (sec < 60) return "約" + Math.max(1, sec) + "秒";
        if (sec < 3600) return "約" + Math.round(sec / 60.0) + "分";
        long h = sec / 3600;
        long m = Math.round((sec % 3600) / 60.0);
        if (m == 60) {
            h++;
            m = 0;
        }
        return m == 0 ? "約" + h + "時間" : "約" + h + "時間" + m + "分";
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
