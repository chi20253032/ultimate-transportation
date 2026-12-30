package dev.ut.client.phone;

import dev.ut.client.input.Keys;
import dev.ut.client.webui.AdminClientStore;
import dev.ut.phone.AdminDataPayload;
import dev.ut.phone.PhoneActionPayload;
import dev.ut.phone.PhoneChatDataPayload;
import dev.ut.phone.PhoneDataPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The smartphone screen (improvement session 2, team C; messaging tab
 * added by the session-2 messaging add-on; browser and admin tabs in
 * session 4, team P; SNS tab in session 5, team S): seven tabs, with
 * the same indices as the Web phone so a fallback from it lands on
 * the same tab.
 *
 *  - タクシー: the server-reported taxi status, call / cancel buttons,
 *    and the ride destination picker (session 2 taxi improvements):
 *    the session's destination candidates with paging, the chosen one
 *    highlighted; the ride itself starts with the taxi-start hold key.
 *    Destination rows are full-width buttons (one tap, no aiming at a
 *    small 選択 button) and number keys 1-4 pick a row directly.
 *  - 車両管理: the keyed road vehicles (name, distance, battery, lock
 *    state) with 呼び寄せ (summon) and 施錠/解錠 (lock toggle) buttons.
 *  - お知らせ: the player's recent vehicle notifications. The tab
 *    label carries a (N) badge while there are notices the player
 *    has not viewed yet (tracked client-side in {@link PhoneClient}).
 *  - メッセージ: player-to-player messaging. A list of conversations
 *    (plus the other online players) opens a thread view with the
 *    history and a text field; everything is server state, delivered
 *    in {@link PhoneChatDataPayload}.
 *  - ブラウザ: the text browser ({@link PhoneBrowser}) — real web
 *    pages fetched over HTTP and shown as text with tappable links.
 *    This is the browser for players without the Web UI backend; the
 *    Chromium browser ({@code WebBrowserScreen}) falls back to it
 *    when CEF cannot run.
 *  - 管理: read-only view of the latest admin snapshot (summary
 *    lines). Vehicle operations stay in the Web phone's admin tab
 *    and the /ut admin command; this tab says so instead of
 *    pretending to offer them.
 *  - SNS (session 5, team S): the in-world SNS timeline — the newest
 *    posts from {@code PhoneDataPayload.snsPosts()}, a compose field
 *    with a 投稿 button, per-post いいね toggle buttons and a 削除
 *    button on the player's own posts. Appended as tab 6 so the
 *    existing indices (and PhoneClient's hard-coded browser/admin
 *    tabs) keep their meaning in both UIs.
 *
 * The screen is a pure view of the last payloads; every button sends a
 * {@link PhoneActionPayload} and the server answers with fresh data,
 * which reopens this screen on the same tab. It never pauses the
 * game, so an arriving taxi keeps moving while watched.
 */
public class PhoneScreen extends Screen {
    private static final int PANEL_W = 340;
    private static final int PANEL_H = 240;
    private static final int MAX_ROWS = 6;
    /** Rows scrolled past in the list of vehicles and of people. */
    private static int skipped;
    private static final int MAX_DEST_ROWS = 4;
    private static final PhoneChatDataPayload EMPTY_CHAT =
            new PhoneChatDataPayload(List.of(), List.of(), "", List.of());

    private final PhoneDataPayload data;
    private final PhoneChatDataPayload chat;
    private int tab;

    private Button callTaxiButton;
    private Button cancelTaxiButton;
    private final List<Button> destButtons = new ArrayList<>();
    private Button destPrevButton;
    private Button destNextButton;
    private EditBox coordXField;
    private EditBox coordZField;
    private Button coordSetButton;
    private final List<Button> summonButtons = new ArrayList<>();
    private final List<Button> lockButtons = new ArrayList<>();
    private final List<Button> chestButtons = new ArrayList<>();
    private Button tabTaxiButton;
    private Button tabVehiclesButton;
    private Button tabNoticesButton;
    private Button tabMessagesButton;
    private Button tabBrowserButton;
    private Button tabAdminButton;
    // session5-sns: SNS tab widgets. The feed is paged client-side
    // over data.snsPosts(); the row buttons are a fixed pool whose
    // labels/targets tick() keeps pointed at the current page (the
    // same pattern as the taxi destination rows). Draft and page are
    // statics so a data-refresh rebuild keeps them, like the message
    // draft in PhoneClient.
    private Button tabSnsButton;
    private EditBox snsField;
    private Button snsPostButton;
    private final List<Button> snsLikeButtons = new ArrayList<>();
    private final List<Button> snsDeleteButtons = new ArrayList<>();
    private Button snsPrevButton;
    private Button snsNextButton;
    private static String snsDraft = "";
    private static int snsPage = 0;
    private static final int SNS_ROWS = 4;
    private static final int SNS_ROW_H = 32;
    private static final int SNS_TOP = 48;
    private final List<Button> openThreadButtons = new ArrayList<>();
    private Button backButton;
    private EditBox messageField;
    private Button sendButton;

    // Browser tab (session 4): widgets + the wrapped display lines of
    // the current page, rebuilt when PhoneBrowser's content changes.
    private EditBox browserUrlField;
    private Button browserOpenButton;
    private Button browserBackButton;
    private Button browserForwardButton;
    private Button browserReloadButton;
    private record DisplayLine(FormattedCharSequence text, String link) {
    }
    private final List<DisplayLine> browserDisplay = new ArrayList<>();
    private int browserBuiltVersion = -1;
    private int browserBuiltWidth = -1;
    private static final int BROWSER_TOP = 102;
    private static final int BROWSER_BOTTOM = 204;
    private static final int BROWSER_LINE_H = 11;

    // Admin tab (session 4): the snapshot this screen was built with,
    // so tick() can rebuild when a fresher one lands in the store.
    private AdminDataPayload adminSnapshot;
    private Button adminRefreshButton;

    public PhoneScreen(PhoneDataPayload data, PhoneChatDataPayload chat, int tab) {
        super(Component.literal("スマートフォン"));
        this.data = data;
        this.chat = chat != null ? chat : EMPTY_CHAT;
        // The Web phone's tab indices are shared; clamp defensively
        // so an unexpected value can never render a broken tab.
        // session5-sns: the clamp now ends at the SNS tab (6).
        this.tab = Math.max(0, Math.min(6, tab));
    }

    public int tab() {
        return tab;
    }

    private int x0() {
        return (this.width - PANEL_W) / 2;
    }

    private int y0() {
        return (this.height - PANEL_H) / 2;
    }

    @Override
    protected void init() {
        int x0 = x0(), y0 = y0();
        // Seven tabs with the Web phone's indices (0-6). The active
        // tab is shown by gold label colour (set in
        // applyTabVisibility) instead of a "▶ " prefix, to fit all
        // seven in the panel. session5-sns: the buttons narrowed
        // from 50 to 44 px so the SNS tab (6) fits the same row.
        tabTaxiButton = addRenderableWidget(Button.builder(Component.literal("タクシー"),
                        b -> switchTab(0))
                .bounds(x0 + 6, y0 + 24, 44, 18).build());
        tabVehiclesButton = addRenderableWidget(Button.builder(Component.literal("車両管理"),
                        b -> switchTab(1))
                .bounds(x0 + 53, y0 + 24, 44, 18).build());
        tabNoticesButton = addRenderableWidget(Button.builder(Component.literal("お知らせ"),
                        b -> switchTab(2))
                .bounds(x0 + 100, y0 + 24, 44, 18).build());
        tabMessagesButton = addRenderableWidget(Button.builder(Component.literal("チャット"),
                        b -> switchTab(3))
                .bounds(x0 + 147, y0 + 24, 44, 18).build());
        tabBrowserButton = addRenderableWidget(Button.builder(Component.literal("ブラウザ"),
                        b -> switchTab(4))
                .bounds(x0 + 194, y0 + 24, 44, 18).build());
        tabAdminButton = addRenderableWidget(Button.builder(Component.literal("管理"),
                        b -> switchTab(5))
                .bounds(x0 + 241, y0 + 24, 44, 18).build());
        // session5-sns
        tabSnsButton = addRenderableWidget(Button.builder(Component.literal("SNS"),
                        b -> switchTab(6))
                .bounds(x0 + 288, y0 + 24, 44, 18).build());

        callTaxiButton = addRenderableWidget(Button.builder(Component.literal("タクシーを呼ぶ"),
                        b -> send("call_taxi", ""))
                .bounds(x0 + 10, y0 + 190, 150, 18).build());
        cancelTaxiButton = addRenderableWidget(Button.builder(Component.literal("呼び出しをキャンセル"),
                        b -> send("cancel_taxi", ""))
                .bounds(x0 + 180, y0 + 190, 150, 18).build());

        // Coordinate destination (taxi tab): raw X/Z input. The
        // field texts live in PhoneClient statics so a data refresh
        // rebuilding this screen does not eat what was typed.
        coordXField = addRenderableWidget(new EditBox(this.font,
                x0 + 34, y0 + 166, 64, 16, Component.literal("X")));
        coordXField.setMaxLength(12);
        coordXField.setHint(Component.literal("X"));
        coordXField.setValue(PhoneClient.taxiCoordX);
        coordXField.setResponder(s -> PhoneClient.taxiCoordX = s);
        coordZField = addRenderableWidget(new EditBox(this.font,
                x0 + 106, y0 + 166, 64, 16, Component.literal("Z")));
        coordZField.setMaxLength(12);
        coordZField.setHint(Component.literal("Z"));
        coordZField.setValue(PhoneClient.taxiCoordZ);
        coordZField.setResponder(s -> PhoneClient.taxiCoordZ = s);
        coordSetButton = addRenderableWidget(Button.builder(
                        Component.literal("座標を行き先に設定"),
                        b -> ClientPlayNetworking.send(new PhoneActionPayload(
                                "taxi_coord",
                                coordXField.getValue().trim(),
                                coordZField.getValue().trim())))
                .bounds(x0 + 178, y0 + 166, 154, 16).build());

        // Ride destination rows (taxi tab): full-width row buttons —
        // the whole row is the tap target, its label IS the
        // destination line (session 4: one tap, no small 選択 button
        // to aim at). tick() keeps labels and visibility in sync.
        destButtons.clear();
        for (int r = 0; r < MAX_DEST_ROWS; r++) {
            final int row = r;
            Button b = addRenderableWidget(Button.builder(Component.literal(""),
                            btn -> chooseDestRow(row))
                    .bounds(x0 + 10, y0 + 94 + r * 18, 320, 16).build());
            destButtons.add(b);
        }
        destPrevButton = addRenderableWidget(Button.builder(Component.literal("◀ 前へ"),
                        b -> PhoneClient.taxiDestPage =
                                Math.max(0, PhoneClient.taxiDestPage - 1))
                .bounds(x0 + 226, y0 + 78, 50, 15).build());
        destNextButton = addRenderableWidget(Button.builder(Component.literal("次へ ▶"),
                        b -> PhoneClient.taxiDestPage++)
                .bounds(x0 + 282, y0 + 78, 50, 15).build());

        summonButtons.clear();
        lockButtons.clear();
        chestButtons.clear();
        List<PhoneDataPayload.VehicleEntry> vehicles = shown(data.vehicles());
        for (int i = 0; i < vehicles.size(); i++) {
            PhoneDataPayload.VehicleEntry e = vehicles.get(i);
            int ry = y0 + 52 + i * 24;
            Button summon = addRenderableWidget(Button.builder(Component.literal("呼ぶ"),
                            b -> send("summon", e.uuid()))
                    .bounds(x0 + 232, ry, 32, 18).build());
            summon.active = !e.busy();
            summonButtons.add(summon);
            Button lock = addRenderableWidget(Button.builder(
                            Component.literal(e.locked() ? "解錠" : "施錠"),
                            b -> send("toggle_lock", e.uuid()))
                    .bounds(x0 + 268, ry, 32, 18).build());
            lockButtons.add(lock);
            Button chest = addRenderableWidget(Button.builder(Component.literal("収納"),
                            b -> send("open_chest", e.uuid()))
                    .bounds(x0 + 304, ry, 32, 18).build());
            chestButtons.add(chest);
        }

        openThreadButtons.clear();
        List<PartnerRow> rows = shown(messagePartners());
        for (int i = 0; i < rows.size(); i++) {
            PartnerRow row = rows.get(i);
            int ry = y0 + 52 + i * 24;
            Button open = addRenderableWidget(Button.builder(Component.literal("開く"),
                            b -> send("open_thread", row.uuid()))
                    .bounds(x0 + 288, ry, 44, 18).build());
            openThreadButtons.add(open);
        }
        backButton = addRenderableWidget(Button.builder(Component.literal("戻る"),
                        b -> send("open_thread", ""))
                .bounds(x0 + 282, y0 + 47, 50, 18).build());
        messageField = addRenderableWidget(new EditBox(this.font,
                x0 + 10, y0 + PANEL_H - 52, 240, 18, Component.literal("メッセージを入力")));
        messageField.setMaxLength(200);
        messageField.setValue(PhoneClient.draft);
        messageField.setResponder(s -> PhoneClient.draft = s);
        sendButton = addRenderableWidget(Button.builder(Component.literal("送信"),
                        b -> sendCurrentMessage())
                .bounds(x0 + 258, y0 + PANEL_H - 52, 74, 18).build());

        // Browser tab (session 4): address field + navigation
        // buttons. All state lives in PhoneBrowser (statics), so a
        // data refresh rebuilding this screen keeps the loaded page.
        browserUrlField = addRenderableWidget(new EditBox(this.font,
                x0 + 10, y0 + 48, 248, 18, Component.literal("URL")));
        browserUrlField.setMaxLength(2048);
        browserUrlField.setHint(Component.literal("https://example.com"));
        browserUrlField.setValue(PhoneBrowser.urlDraft);
        browserUrlField.setResponder(s -> PhoneBrowser.urlDraft = s);
        browserOpenButton = addRenderableWidget(Button.builder(Component.literal("開く"),
                        b -> PhoneBrowser.navigate(browserUrlField.getValue()))
                .bounds(x0 + 264, y0 + 48, 66, 18).build());
        browserBackButton = addRenderableWidget(Button.builder(Component.literal("◀"),
                        b -> PhoneBrowser.back())
                .bounds(x0 + 10, y0 + 70, 30, 16).build());
        browserForwardButton = addRenderableWidget(Button.builder(Component.literal("▶"),
                        b -> PhoneBrowser.forward())
                .bounds(x0 + 44, y0 + 70, 30, 16).build());
        browserReloadButton = addRenderableWidget(Button.builder(Component.literal("↻ 再読込"),
                        b -> PhoneBrowser.reload())
                .bounds(x0 + 78, y0 + 70, 58, 16).build());

        // Admin tab (session 4): refresh the snapshot on demand; the
        // tab itself is a read-only summary (see class javadoc).
        adminSnapshot = AdminClientStore.latest();
        adminRefreshButton = addRenderableWidget(Button.builder(
                        Component.literal("管理データを更新"),
                        b -> send("admin_refresh", ""))
                .bounds(x0 + 10, y0 + PANEL_H - 56, 130, 18).build());

        // SNS tab (session 5, team S): a pool of like/delete row
        // buttons (tick() aims them at the current feed page), the
        // feed pager, and the compose field + 投稿 button, laid out
        // like the message tab's input row.
        snsLikeButtons.clear();
        snsDeleteButtons.clear();
        for (int r = 0; r < SNS_ROWS; r++) {
            final int row = r;
            int ry = y0 + SNS_TOP + r * SNS_ROW_H;
            Button like = addRenderableWidget(Button.builder(Component.literal(""),
                            b -> snsLikeRow(row))
                    .bounds(x0 + 264, ry, 68, 15).build());
            snsLikeButtons.add(like);
            Button delete = addRenderableWidget(Button.builder(Component.literal("削除"),
                            b -> snsDeleteRow(row))
                    .bounds(x0 + 264, ry + 16, 68, 13).build());
            snsDeleteButtons.add(delete);
        }
        snsPrevButton = addRenderableWidget(Button.builder(Component.literal("◀ 新しい"),
                        b -> snsPage = Math.max(0, snsPage - 1))
                .bounds(x0 + 10, y0 + 180, 70, 14).build());
        snsNextButton = addRenderableWidget(Button.builder(Component.literal("古い ▶"),
                        b -> snsPage++)
                .bounds(x0 + 86, y0 + 180, 70, 14).build());
        snsField = addRenderableWidget(new EditBox(this.font,
                x0 + 10, y0 + PANEL_H - 52, 240, 18, Component.literal("投稿を入力")));
        snsField.setMaxLength(dev.ut.sns.SnsStore.MAX_TEXT_LENGTH);
        snsField.setHint(Component.literal("いまどうしてる？（140文字まで）"));
        snsField.setValue(snsDraft);
        snsField.setResponder(s -> snsDraft = s);
        snsPostButton = addRenderableWidget(Button.builder(Component.literal("投稿"),
                        b -> sendSnsPost())
                .bounds(x0 + 258, y0 + PANEL_H - 52, 74, 18).build());

        addRenderableWidget(Button.builder(Component.literal("更新"),
                        b -> send("refresh", ""))
                .bounds(x0 + 180, y0 + PANEL_H - 26, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("閉じる"), b -> onClose())
                .bounds(x0 + 260, y0 + PANEL_H - 26, 70, 18).build());
        applyTabVisibility();
        // Landing directly on a tab (e.g. fallback from the Web phone)
        // runs the same entry side effects as switching to it. The
        // admin tab deliberately does NOT auto-refresh here: its
        // snapshot contains live speeds, so refresh-on-init plus
        // tick()'s rebuild-on-change would loop forever while any
        // vehicle moves. switchTab and the 更新 button refresh it.
        if (tab == 2) PhoneClient.markNoticesSeen(data.notices());
        if (tab == 4) PhoneBrowser.ensureStarted();
    }

    /** One row of the message partner list: a conversation or an online player. */
    private record PartnerRow(String uuid, String name, String detail, int unread) {
    }

    /**
     * Conversations first (most recent first, as the server ordered
     * them), then the other online players who have no conversation
     * yet — the full set of people this player can message.
     */
    private List<PartnerRow> messagePartners() {
        List<PartnerRow> rows = new ArrayList<>();
        List<String> threaded = new ArrayList<>();
        for (PhoneChatDataPayload.ThreadEntry t : chat.threads()) {
            rows.add(new PartnerRow(t.partnerUuid(), t.partnerName(),
                    t.time() + "  " + t.preview(), t.unread()));
            threaded.add(t.partnerUuid());
        }
        for (PhoneChatDataPayload.PlayerEntry p : chat.players()) {
            if (!threaded.contains(p.uuid())) {
                rows.add(new PartnerRow(p.uuid(), p.name(), "オンライン", 0));
            }
        }
        return rows;
    }

    private boolean threadOpen() {
        return !chat.openPartner().isEmpty();
    }

    private String openPartnerName() {
        for (PhoneChatDataPayload.ThreadEntry t : chat.threads()) {
            if (t.partnerUuid().equals(chat.openPartner())) return t.partnerName();
        }
        for (PhoneChatDataPayload.PlayerEntry p : chat.players()) {
            if (p.uuid().equals(chat.openPartner())) return p.name();
        }
        return "相手";
    }

    private void sendCurrentMessage() {
        if (messageField == null || !threadOpen()) return;
        String text = messageField.getValue().trim();
        if (text.isEmpty()) return;
        PhoneClient.draft = "";
        ClientPlayNetworking.send(new PhoneActionPayload(
                "send_message", chat.openPartner(), text));
    }

    /** The part of a list that is on the screen. */
    private static <T> List<T> shown(List<T> all) {
        int from = Math.max(0, Math.min(skipped, all.size() - MAX_ROWS));
        return all.subList(from, Math.min(all.size(), from + MAX_ROWS));
    }

    private static String where(int all) {
        int from = Math.max(0, Math.min(skipped, all - MAX_ROWS));
        return (from + 1) + "〜" + Math.min(all, from + MAX_ROWS) + " / " + all;
    }

    private void switchTab(int t) {
        if (skipped != 0) {
            skipped = 0;
            this.tab = t;
            rebuildWidgets();
        }
        this.tab = t;
        if (t == 2) PhoneClient.markNoticesSeen(data.notices());
        if (t == 4) PhoneBrowser.ensureStarted();
        if (t == 5) send("admin_refresh", "");
        // session5-sns: entering the SNS tab refreshes the feed.
        // (Not done in init(): a data refresh rebuilds this screen,
        // and refreshing from init would loop.)
        if (t == 6) send("refresh", "");
        applyTabVisibility();
    }

    // session5-sns --------------------------------------------------

    /** The SNS feed of the current payload (never null). */
    private List<PhoneDataPayload.SnsPostEntry> snsPosts() {
        return data.snsPosts() != null ? data.snsPosts() : List.of();
    }

    private int snsPages() {
        return Math.max(1, (snsPosts().size() + SNS_ROWS - 1) / SNS_ROWS);
    }

    /** The post shown on feed row {@code row} of the current page, or null. */
    private PhoneDataPayload.SnsPostEntry snsRowPost(int row) {
        int index = snsPage * SNS_ROWS + row;
        return index >= 0 && index < snsPosts().size() ? snsPosts().get(index) : null;
    }

    private void snsLikeRow(int row) {
        PhoneDataPayload.SnsPostEntry e = snsRowPost(row);
        if (e != null) send("sns_like", Long.toString(e.id()));
    }

    private void snsDeleteRow(int row) {
        PhoneDataPayload.SnsPostEntry e = snsRowPost(row);
        if (e != null && e.mine()) send("sns_delete", Long.toString(e.id()));
    }

    private void sendSnsPost() {
        if (snsField == null) return;
        String text = snsField.getValue().trim();
        if (text.isEmpty()) return;
        snsDraft = "";
        ClientPlayNetworking.send(new PhoneActionPayload("sns_post", "", text));
    }

    /** A tab button label: gold on the active tab, with count badges. */
    private Component tabLabel(String name, boolean active, int badge) {
        // The number would not fit on the button: a red dot says that there is something new.
        var label = Component.literal(name);
        if (active) label.withStyle(ChatFormatting.GOLD);
        return badge > 0 ? label.append(Component.literal("•").withStyle(ChatFormatting.RED)) : label;
    }

    private void applyTabVisibility() {
        if (callTaxiButton == null) return;
        callTaxiButton.setVisible(tab == 0);
        cancelTaxiButton.setVisible(tab == 0);
        for (Button b : destButtons) b.setVisible(tab == 0);
        if (destPrevButton != null) {
            destPrevButton.setVisible(tab == 0);
            destNextButton.setVisible(tab == 0);
        }
        if (coordXField != null) {
            coordXField.setVisible(tab == 0);
            coordZField.setVisible(tab == 0);
            coordSetButton.setVisible(tab == 0);
        }
        for (Button b : summonButtons) b.setVisible(tab == 1);
        for (Button b : lockButtons) b.setVisible(tab == 1);
        for (Button b : chestButtons) b.setVisible(tab == 1);
        for (Button b : openThreadButtons) b.setVisible(tab == 3 && !threadOpen());
        backButton.setVisible(tab == 3 && threadOpen());
        messageField.setVisible(tab == 3 && threadOpen());
        sendButton.setVisible(tab == 3 && threadOpen());
        if (browserUrlField != null) {
            browserUrlField.setVisible(tab == 4);
            browserOpenButton.setVisible(tab == 4);
            browserBackButton.setVisible(tab == 4);
            browserForwardButton.setVisible(tab == 4);
            browserReloadButton.setVisible(tab == 4);
        }
        if (adminRefreshButton != null) {
            adminRefreshButton.setVisible(tab == 5);
        }
        // session5-sns: SNS widget visibility (row buttons are
        // refined per page in tick()).
        if (snsField != null) {
            snsField.setVisible(tab == 6);
            snsPostButton.setVisible(tab == 6);
            snsPrevButton.setVisible(tab == 6);
            snsNextButton.setVisible(tab == 6);
            for (Button b : snsLikeButtons) b.setVisible(tab == 6);
            for (Button b : snsDeleteButtons) b.setVisible(tab == 6);
        }
        int unread = 0;
        for (PhoneChatDataPayload.ThreadEntry t : chat.threads()) unread += t.unread();
        tabTaxiButton.setMessage(tabLabel("タクシー", tab == 0, 0));
        tabVehiclesButton.setMessage(tabLabel("車両管理", tab == 1, 0));
        tabNoticesButton.setMessage(tabLabel("お知らせ", tab == 2,
                PhoneClient.unseenNotices(data.notices())));
        tabMessagesButton.setMessage(tabLabel("チャット", tab == 3, unread));
        tabBrowserButton.setMessage(tabLabel("ブラウザ", tab == 4, 0));
        tabAdminButton.setMessage(tabLabel("管理", tab == 5, 0));
        // session5-sns
        tabSnsButton.setMessage(tabLabel("SNS", tab == 6, 0));
    }

    private void send(String action, String vehicleUuid) {
        ClientPlayNetworking.send(new PhoneActionPayload(action, vehicleUuid, ""));
    }

    /** Pages in the taxi destination list (at least one). */
    private int destPages() {
        return Math.max(1, (data.taxiDestinations().size() + MAX_DEST_ROWS - 1) / MAX_DEST_ROWS);
    }

    private void chooseDestRow(int row) {
        int index = PhoneClient.taxiDestPage * MAX_DEST_ROWS + row;
        if (index < 0 || index >= data.taxiDestinations().size()) return;
        send("taxi_dest", Integer.toString(index));
    }

    /**
     * Keep the destination paging consistent with the latest data:
     * clamp the page, point the row buttons at the page's entries and
     * mark the chosen one. Runs every tick so a screen left open
     * across a data refresh stays correct.
     */
    @Override
    public void tick() {
        super.tick();
        int pages = destPages();
        if (PhoneClient.taxiDestPage >= pages) PhoneClient.taxiDestPage = pages - 1;
        if (PhoneClient.taxiDestPage < 0) PhoneClient.taxiDestPage = 0;
        for (int r = 0; r < destButtons.size(); r++) {
            Button b = destButtons.get(r);
            int index = PhoneClient.taxiDestPage * MAX_DEST_ROWS + r;
            PhoneDataPayload.TaxiDestEntry e = index < data.taxiDestinations().size()
                    ? data.taxiDestinations().get(index) : null;
            b.setVisible(tab == 0 && e != null);
            if (e != null) {
                // The row button carries the whole destination line.
                String label = (e.chosen() ? "✓ " : (index + 1) + ". ")
                        + e.label() + "（約" + e.distance() + "m）"
                        + (e.chosen() ? "（選択中）" : "");
                b.setMessage(Component.literal(this.font.plainSubstrByWidth(label, 312)));
                b.active = !e.chosen();
            }
        }
        if (destPrevButton != null) {
            destPrevButton.setVisible(tab == 0 && pages > 1);
            destPrevButton.active = PhoneClient.taxiDestPage > 0;
            destNextButton.setVisible(tab == 0 && pages > 1);
            destNextButton.active = PhoneClient.taxiDestPage < pages - 1;
        }
        if (tab == 4 && browserBackButton != null) {
            browserBackButton.active = PhoneBrowser.canBack();
            browserForwardButton.active = PhoneBrowser.canForward();
            browserReloadButton.active = PhoneBrowser.status != PhoneBrowser.Status.LOADING;
            browserOpenButton.active = PhoneBrowser.status != PhoneBrowser.Status.LOADING;
        }
        // session5-sns: keep the SNS pager in range and aim the
        // row buttons at the current page's posts (like the taxi
        // destination rows above).
        if (snsPrevButton != null) {
            // (Named snsPageCount: tick() already has a taxi "pages".)
            int snsPageCount = snsPages();
            if (snsPage >= snsPageCount) snsPage = snsPageCount - 1;
            if (snsPage < 0) snsPage = 0;
            for (int r = 0; r < SNS_ROWS; r++) {
                PhoneDataPayload.SnsPostEntry e = snsRowPost(r);
                Button like = snsLikeButtons.get(r);
                like.setVisible(tab == 6 && e != null);
                if (e != null) {
                    like.setMessage(Component.literal(
                            (e.liked() ? "♥ " : "♡ ") + e.likes()));
                }
                Button delete = snsDeleteButtons.get(r);
                delete.setVisible(tab == 6 && e != null && e.mine());
            }
            snsPrevButton.setVisible(tab == 6 && snsPageCount > 1);
            snsPrevButton.active = snsPage > 0;
            snsNextButton.setVisible(tab == 6 && snsPageCount > 1);
            snsNextButton.active = snsPage < snsPageCount - 1;
        }
        if (tab == 5) {
            // A fresher admin snapshot landed: rebuild so the tab
            // shows it (admin payloads do not rebuild this screen
            // through PhoneClient like the phone payloads do).
            AdminDataPayload current = AdminClientStore.latest();
            if (!Objects.equals(current, adminSnapshot)) {
                PhoneClient.rebuilding = true;
                try {
                    Minecraft.getInstance().gui.setScreen(
                            new PhoneScreen(data, chat, 5));
                } finally {
                    PhoneClient.rebuilding = false;
                }
            }
        }
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent input) {
        if (tab == 3 && threadOpen()
                && (Keys.key(input.key()) == GLFW.GLFW_KEY_ENTER || Keys.key(input.key()) == GLFW.GLFW_KEY_KP_ENTER)) {
            sendCurrentMessage();
            return true;
        }
        // session5-sns: Enter in the compose field posts.
        if (tab == 6 && snsField != null && snsField.isFocused()
                && (Keys.key(input.key()) == GLFW.GLFW_KEY_ENTER || Keys.key(input.key()) == GLFW.GLFW_KEY_KP_ENTER)) {
            sendSnsPost();
            return true;
        }
        if (tab == 4 && browserUrlField != null && browserUrlField.isFocused()
                && (Keys.key(input.key()) == GLFW.GLFW_KEY_ENTER || Keys.key(input.key()) == GLFW.GLFW_KEY_KP_ENTER)) {
            PhoneBrowser.navigate(browserUrlField.getValue());
            browserUrlField.setFocused(false);
            return true;
        }
        // Taxi tab shortcut: number keys 1-4 pick the destination row
        // directly (while no text field is being edited).
        if (tab == 0 && !anyFieldFocused()
                && Keys.key(input.key()) >= GLFW.GLFW_KEY_1 && Keys.key(input.key()) <= GLFW.GLFW_KEY_4) {
            chooseDestRow(Keys.key(input.key()) - GLFW.GLFW_KEY_1);
            return true;
        }
        return super.keyPressed(input);
    }

    private boolean anyFieldFocused() {
        return (coordXField != null && coordXField.isFocused())
                || (coordZField != null && coordZField.isFocused())
                || (messageField != null && messageField.isFocused())
                || (browserUrlField != null && browserUrlField.isFocused())
                // session5-sns
                || (snsField != null && snsField.isFocused());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY,
                                 double horizontalAmount, double verticalAmount) {
        if (tab == 4 && mouseX >= x0() && mouseX < x0() + PANEL_W
                && mouseY >= y0() && mouseY < y0() + PANEL_H) {
            int maxScroll = Math.max(0, browserDisplay.size() - browserVisibleRows());
            PhoneBrowser.scroll = Math.max(0, Math.min(maxScroll,
                    PhoneBrowser.scroll + (verticalAmount > 0 ? -3 : 3)));
            return true;
        }
        int all = tab == 1 ? data.vehicles().size() : tab == 3 && !threadOpen() ? messagePartners().size() : 0;
        if (all > MAX_ROWS && verticalAmount != 0) {
            skipped = Math.max(0, Math.min(all - MAX_ROWS, skipped - (int) Math.signum(verticalAmount)));
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (tab == 4) {
            int top = y0() + BROWSER_TOP;
            int bottom = y0() + BROWSER_BOTTOM;
            if (click.x() >= x0() + 10 && click.x() < x0() + PANEL_W - 10
                    && click.y() >= top && click.y() < bottom) {
                int row = (int) ((click.y() - top) / BROWSER_LINE_H) + PhoneBrowser.scroll;
                if (row >= 0 && row < browserDisplay.size()) {
                    String link = browserDisplay.get(row).link();
                    if (link != null) {
                        PhoneBrowser.navigate(link);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * When the phone really closes (not a data-refresh rebuild), the
     * conversation the server thinks is open must close too —
     * otherwise {@code MessageStore} keeps auto-marking new messages
     * as read and the unread badges silently under-report (session 4
     * badge-accuracy fix).
     */
    @Override
    public void removed() {
        if (!PhoneClient.rebuilding && !chat.openPartner().isEmpty()) {
            try {
                if (Minecraft.getInstance().getConnection() != null) {
                    ClientPlayNetworking.send(new PhoneActionPayload("open_thread", "", ""));
                }
            } catch (Throwable ignored) {
            }
        }
        super.removed();
    }

    private int browserVisibleRows() {
        return (BROWSER_BOTTOM - BROWSER_TOP) / BROWSER_LINE_H;
    }

    /** (Re)build the wrapped display lines for the browser tab. */
    private void buildBrowserDisplay() {
        int width = PANEL_W - 20;
        if (browserBuiltVersion == PhoneBrowser.contentVersion
                && browserBuiltWidth == width) {
            return;
        }
        browserBuiltVersion = PhoneBrowser.contentVersion;
        browserBuiltWidth = width;
        browserDisplay.clear();
        for (PhoneBrowser.Line line : PhoneBrowser.lines) {
            String prefix = line.link() != null ? "» " : "";
            for (FormattedCharSequence seg : this.font.split(
                    Component.literal(prefix + line.text()), width)) {
                browserDisplay.add(new DisplayLine(seg, line.link()));
            }
        }
        int maxScroll = Math.max(0, browserDisplay.size() - browserVisibleRows());
        if (PhoneBrowser.scroll > maxScroll) PhoneBrowser.scroll = maxScroll;
        if (PhoneBrowser.scroll < 0) PhoneBrowser.scroll = 0;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        context.fill(0, 0, this.width, this.height, 0xC0101418);
        int x0 = x0(), y0 = y0();
        context.fill(x0, y0, x0 + PANEL_W, y0 + PANEL_H, 0xFF1C2733);
        context.fill(x0, y0, x0 + PANEL_W, y0 + 1, 0xFF4A6B84);
        context.fill(x0, y0 + PANEL_H - 1, x0 + PANEL_W, y0 + PANEL_H, 0xFF4A6B84);
        context.fill(x0, y0, x0 + 1, y0 + PANEL_H, 0xFF4A6B84);
        context.fill(x0 + PANEL_W - 1, y0, x0 + PANEL_W, y0 + PANEL_H, 0xFF4A6B84);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        float delta = context.partialTicks();
        super.extractRenderState(context);
        int x0 = x0(), y0 = y0();
        context.text(this.font, Component.literal("スマートフォン"),
                x0 + 10, y0 + 9, 0xFFFFFFFF);
        if (tab == 0) {
            drawWrapped(context, data.taxiStatus(), x0 + 10, y0 + 48, PANEL_W - 20, 0xFFE8E8E8);
            // The chosen ride destination and how to depart.
            String chosenLine;
            if (!data.taxiChosen().isEmpty()) {
                chosenLine = "行き先: " + data.taxiChosen() + "（乗車後、発進キーを0.5秒長押しで出発）";
            } else if (!data.taxiDestinations().isEmpty()) {
                chosenLine = "行き先: 未選択 — 下のリストから選んでください";
            } else {
                chosenLine = "行き先: タクシーが到着すると、ここで選べます";
            }
            context.text(this.font,
                    Component.literal(this.font.plainSubstrByWidth(chosenLine, PANEL_W - 20)),
                    x0 + 10, y0 + 64, 0xFFFFD76A);
            if (!data.taxiDestinations().isEmpty()) {
                int pages = destPages();
                String header = "行き先一覧（行をクリック、またはキー 1〜4）" + (pages > 1
                        ? "（" + (PhoneClient.taxiDestPage + 1) + "/" + pages + " ページ）" : "");
                context.text(this.font, Component.literal(header),
                        x0 + 10, y0 + 82, 0xFF9FB4C4);
                // The rows themselves are the full-width buttons
                // created in init(); tick() keeps their labels current.
            }
            context.text(this.font, Component.literal("座標"),
                    x0 + 10, y0 + 170, 0xFF9FB4C4);
        } else if (tab == 1) {
            if (data.vehicles().isEmpty()) {
                context.text(this.font,
                        Component.literal("鍵を持つ車両がありません。"),
                        x0 + 10, y0 + 56, 0xFFB0B0B0);
            }
            List<PhoneDataPayload.VehicleEntry> vehicles = shown(data.vehicles());
            for (int i = 0; i < vehicles.size(); i++) {
                PhoneDataPayload.VehicleEntry e = vehicles.get(i);
                int ry = y0 + 52 + i * 24;
                String line = e.label() + "  " + e.distance() + "m  バッテリー" + e.battery() + "%  "
                        + (e.busy() ? "移動中" : e.locked() ? "施錠中" : "解錠中");
                context.text(this.font,
                        Component.literal(this.font.plainSubstrByWidth(line, 222)),
                        x0 + 10, ry + 5, 0xFFE8E8E8);
            }
            if (data.vehicles().size() > MAX_ROWS) {
                context.text(this.font,
                        Component.literal(where(data.vehicles().size()) + " 台目（近い順。ホイールで送る）"),
                        x0 + 10, y0 + 52 + MAX_ROWS * 24 + 2, 0xFF9FB4C4);
            }
        } else if (tab == 2) {
            if (data.notices().isEmpty()) {
                context.text(this.font,
                        Component.literal("お知らせはありません。"),
                        x0 + 10, y0 + 56, 0xFFB0B0B0);
            }
            int ly = y0 + 52;
            for (String notice : data.notices()) {
                for (FormattedCharSequence line : this.font.split(Component.literal(notice), PANEL_W - 20)) {
                    if (ly > y0 + PANEL_H - 40) break;
                    context.text(this.font, line, x0 + 10, ly, 0xFFE8E8E8);
                    ly += 11;
                }
                if (ly > y0 + PANEL_H - 40) break;
            }
        } else if (tab == 3) {
            renderMessagesTab(context, x0, y0);
        } else if (tab == 4) {
            renderBrowserTab(context, x0, y0);
        } else if (tab == 6) {
            // session5-sns
            renderSnsTab(context, x0, y0);
        } else {
            renderAdminTab(context, x0, y0);
        }
    }

    // session5-sns: the SNS timeline. Rows are fixed-height: the
    // author/time line, then the post text wrapped to at most two
    // lines (the like/delete buttons live on the right, aimed by
    // tick()). The pager label sits next to the pager buttons.
    private void renderSnsTab(GuiGraphicsExtractor context, int x0, int y0) {
        List<PhoneDataPayload.SnsPostEntry> posts = snsPosts();
        if (posts.isEmpty()) {
            drawWrapped(context,
                    "まだ投稿がありません。下の欄に書いて「投稿」を押すと、このサーバーの全員のタイムラインに表示されます。",
                    x0 + 10, y0 + SNS_TOP + 4, PANEL_W - 20, 0xFFB0B0B0);
            return;
        }
        for (int r = 0; r < SNS_ROWS; r++) {
            PhoneDataPayload.SnsPostEntry e = snsRowPost(r);
            if (e == null) break;
            int ry = y0 + SNS_TOP + r * SNS_ROW_H;
            String head = e.author() + "  " + e.time() + (e.mine() ? "（自分）" : "");
            context.text(this.font,
                    Component.literal(this.font.plainSubstrByWidth(head, 248)),
                    x0 + 10, ry, e.mine() ? 0xFF9FD8FF : 0xFFFFFFFF);
            List<FormattedCharSequence> lines = this.font.split(
                    Component.literal(e.text()), 248);
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                context.text(this.font, lines.get(i),
                        x0 + 10, ry + 10 + i * 10, 0xFFE8E8E8);
            }
            if (r < SNS_ROWS - 1) {
                context.fill(x0 + 10, ry + SNS_ROW_H - 3, x0 + PANEL_W - 10,
                        ry + SNS_ROW_H - 2, 0xFF33424F);
            }
        }
        int pages = snsPages();
        if (pages > 1) {
            context.text(this.font,
                    Component.literal((snsPage + 1) + " / " + pages + " ページ"),
                    x0 + 164, y0 + 183, 0xFF9FB4C4);
        }
    }

    private void renderBrowserTab(GuiGraphicsExtractor context, int x0, int y0) {
        // Title next to the navigation buttons, status under them.
        String titleLine = PhoneBrowser.title.isEmpty()
                ? "テキストブラウザ" : PhoneBrowser.title;
        context.text(this.font,
                Component.literal(this.font.plainSubstrByWidth(titleLine, 186)),
                x0 + 142, y0 + 74, 0xFFFFFFFF);
        int statusColor = switch (PhoneBrowser.status) {
            case ERROR -> 0xFFFF8080;
            case LOADING -> 0xFFFFD76A;
            default -> 0xFF9FB4C4;
        };
        context.text(this.font,
                Component.literal(this.font.plainSubstrByWidth(PhoneBrowser.statusText, PANEL_W - 20)),
                x0 + 10, y0 + 90, statusColor);
        if (PhoneBrowser.status == PhoneBrowser.Status.IDLE) {
            drawWrapped(context,
                    "URLを入力して「開く」を押してください。本文がテキストで表示され、» の行をクリックするとリンク先へ移動します。JavaScriptは動作しません（テキスト表示専用）。",
                    x0 + 10, y0 + BROWSER_TOP + 4, PANEL_W - 20, 0xFFB0B0B0);
            return;
        }
        buildBrowserDisplay();
        int rows = browserVisibleRows();
        int ly = y0 + BROWSER_TOP;
        for (int i = 0; i < rows; i++) {
            int index = PhoneBrowser.scroll + i;
            if (index >= browserDisplay.size()) break;
            DisplayLine line = browserDisplay.get(index);
            int color = line.link() != null ? 0xFF7FD4FF : 0xFFE8E8E8;
            context.text(this.font, line.text(), x0 + 10, ly + 1, color);
            ly += BROWSER_LINE_H;
        }
        if (browserDisplay.size() > rows) {
            context.text(this.font,
                    Component.literal("（マウスホイールでスクロール）"),
                    x0 + 10, y0 + BROWSER_BOTTOM + 2, 0xFF9FB4C4);
        }
    }

    private void renderAdminTab(GuiGraphicsExtractor context, int x0, int y0) {
        AdminDataPayload admin = AdminClientStore.latest();
        if (admin == null) {
            drawWrapped(context,
                    "管理データを取得中です。表示されない場合はOP権限（権限レベル2以上）が必要です。",
                    x0 + 10, y0 + 52, PANEL_W - 20, 0xFFB0B0B0);
        } else if (!admin.isOp()) {
            drawWrapped(context,
                    "管理機能にはOP権限（権限レベル2以上）が必要です。コマンド版は /ut admin です。",
                    x0 + 10, y0 + 52, PANEL_W - 20, 0xFFB0B0B0);
            return;
        } else {
            int ly = y0 + 52;
            for (String s : admin.summary()) {
                for (FormattedCharSequence line : this.font.split(
                        Component.literal(s), PANEL_W - 20)) {
                    if (ly > y0 + PANEL_H - 108) break;
                    context.text(this.font, line, x0 + 10, ly, 0xFFE8E8E8);
                    ly += 11;
                }
                if (ly > y0 + PANEL_H - 108) break;
            }
        }
        drawWrapped(context,
                "車両の停止・施錠・削除の操作は、Web UI版スマホの管理タブ、または /ut admin コマンドから行えます（この画面は概要表示のみ）。",
                x0 + 10, y0 + PANEL_H - 100, PANEL_W - 20, 0xFF9FB4C4);
    }

    private void renderMessagesTab(GuiGraphicsExtractor context, int x0, int y0) {
        if (!threadOpen()) {
            List<PartnerRow> rows = messagePartners();
            if (rows.isEmpty()) {
                drawWrapped(context,
                        "メッセージできる相手がいません。ほかのプレイヤーがオンラインのとき、または会話履歴がある相手がここに表示されます。",
                        x0 + 10, y0 + 56, PANEL_W - 20, 0xFFB0B0B0);
            }
            List<PartnerRow> onScreen = shown(rows);
            for (int i = 0; i < onScreen.size(); i++) {
                PartnerRow row = onScreen.get(i);
                int ry = y0 + 52 + i * 24;
                String name = row.name() + (row.unread() > 0 ? "（未読" + row.unread() + "）" : "");
                context.text(this.font,
                        Component.literal(this.font.plainSubstrByWidth(name, 270)),
                        x0 + 10, ry, row.unread() > 0 ? 0xFFFFD76A : 0xFFFFFFFF);
                context.text(this.font,
                        Component.literal(this.font.plainSubstrByWidth(row.detail(), 270)),
                        x0 + 10, ry + 10, 0xFF9FB4C4);
            }
            if (rows.size() > MAX_ROWS) {
                context.text(this.font,
                        Component.literal(where(rows.size()) + " 人目（ホイールで送る）"),
                        x0 + 10, y0 + 52 + MAX_ROWS * 24 + 2, 0xFF9FB4C4);
            }
            return;
        }
        // Conversation view: partner name, then the newest messages
        // that fit, oldest of the shown window first.
        context.text(this.font,
                Component.literal(this.font.plainSubstrByWidth(openPartnerName() + " さんとの会話", 260)),
                x0 + 10, y0 + 52, 0xFFFFFFFF);
        int areaTop = y0 + 70;
        int areaBottom = y0 + PANEL_H - 58;
        if (chat.openMessages().isEmpty()) {
            context.text(this.font,
                    Component.literal("まだメッセージがありません。下の欄に入力して送信してください。"),
                    x0 + 10, areaTop + 4, 0xFFB0B0B0);
        }
        List<List<FormattedCharSequence>> blocks = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        for (PhoneChatDataPayload.ChatEntry m : chat.openMessages()) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            lines.addAll(this.font.split(
                    Component.literal(m.senderName() + "  " + m.time()), PANEL_W - 20));
            for (FormattedCharSequence l : this.font.split(Component.literal(m.text()), PANEL_W - 32)) {
                lines.add(l);
            }
            blocks.add(lines);
            colors.add(m.mine() ? 0xFF9FD8FF : 0xFFE8E8E8);
        }
        // Walk newest -> oldest, keeping whole messages while they fit.
        int used = 0;
        int start = blocks.size();
        for (int i = blocks.size() - 1; i >= 0; i--) {
            int h = blocks.get(i).size() * 11 + 4;
            if (used + h > areaBottom - areaTop && i < blocks.size() - 1) break;
            used += h;
            start = i;
        }
        int ly = areaTop;
        for (int i = start; i < blocks.size(); i++) {
            List<FormattedCharSequence> lines = blocks.get(i);
            for (int j = 0; j < lines.size(); j++) {
                context.text(this.font, lines.get(j),
                        x0 + (j == 0 ? 10 : 18), ly, colors.get(i));
                ly += 11;
            }
            ly += 4;
        }
    }

    private void drawWrapped(GuiGraphicsExtractor context, String text, int x, int y, int width, int color) {
        int ly = y;
        for (FormattedCharSequence line : this.font.split(Component.literal(text), width)) {
            context.text(this.font, line, x, ly, color);
            ly += 11;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
