package dev.ut.client.webui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.ut.client.phone.PhoneClient;
import dev.ut.client.phone.PhoneScreen;
import dev.ut.phone.AdminDataPayload;
import dev.ut.phone.PhoneActionPayload;
import dev.ut.phone.PhoneChatDataPayload;
import dev.ut.phone.PhoneDataPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The smartphone as a web page (improvement session 3, team N):
 * html/phone.html renders the same server data as the vanilla
 * {@link PhoneScreen} — taxi, vehicle management, notices, messages —
 * plus two web-only apps: a Chromium browser and the whole-mod admin
 * app (the phone counterpart of /ut admin).
 *
 * Every button on the page becomes a {@link PhoneActionPayload}, the
 * exact same actions the vanilla screen sends, so all authority and
 * validation stay server-side in PhoneService. Data reaches the page
 * as one JSON document merging PhoneDataPayload, PhoneChatDataPayload
 * and the latest AdminDataPayload.
 */
public class WebPhoneScreen extends WebScreen {
    private PhoneDataPayload data;
    private PhoneChatDataPayload chat;
    private int tab;

    public WebPhoneScreen(PhoneDataPayload data, PhoneChatDataPayload chat, int tab) {
        super(Component.literal("スマートフォン"), "phone.html");
        this.data = data;
        this.chat = chat;
        this.tab = tab;
    }

    /** The vanilla fallback is built from the freshest payloads. */
    @Override
    protected net.minecraft.client.gui.screens.Screen createFallback() {
        return new PhoneScreen(data, chat, tab);
    }

    /**
     * When this screen comes back (e.g. returning from the browser),
     * adopt any payloads that arrived while it was not the current
     * screen — the receivers only push into the CURRENT screen, so
     * without this the phone would reopen one step stale.
     */
    @Override
    protected void init() {
        PhoneDataPayload freshData = PhoneClient.lastData();
        if (freshData != null) this.data = freshData;
        PhoneChatDataPayload freshChat = PhoneClient.lastChat();
        if (freshChat != null) this.chat = freshChat;
        super.init();
    }

    public int tab() {
        return tab;
    }

    /** Called by PhoneClient when a fresh payload pair arrives. */
    public void updateData(PhoneDataPayload data, PhoneChatDataPayload chat) {
        if (data != null) this.data = data;
        if (chat != null) this.chat = chat;
    }

    @Override
    protected String buildDataJson() {
        if (data == null) return null;
        JsonObject root = new JsonObject();
        root.addProperty("page", "phone");
        root.addProperty("initialTab", tab);
        root.addProperty("taxiStatus", data.taxiStatus());
        root.addProperty("taxiChosen", data.taxiChosen());
        JsonArray dests = new JsonArray();
        for (PhoneDataPayload.TaxiDestEntry e : data.taxiDestinations()) {
            JsonObject o = new JsonObject();
            o.addProperty("label", e.label());
            o.addProperty("distance", e.distance());
            o.addProperty("chosen", e.chosen());
            dests.add(o);
        }
        root.add("taxiDests", dests);
        JsonArray vehicles = new JsonArray();
        for (PhoneDataPayload.VehicleEntry e : data.vehicles()) {
            JsonObject o = new JsonObject();
            o.addProperty("uuid", e.uuid());
            o.addProperty("label", e.label());
            o.addProperty("distance", e.distance());
            o.addProperty("battery", e.battery());
            o.addProperty("locked", e.locked());
            o.addProperty("busy", e.busy());
            vehicles.add(o);
        }
        root.add("vehicles", vehicles);
        JsonArray notices = new JsonArray();
        for (String n : data.notices()) notices.add(n);
        root.add("notices", notices);
        // session5-sns: the SNS timeline for the web phone's SNS tab.
        JsonArray sns = new JsonArray();
        if (data.snsPosts() != null) {
            for (PhoneDataPayload.SnsPostEntry e : data.snsPosts()) {
                JsonObject o = new JsonObject();
                o.addProperty("id", e.id());
                o.addProperty("author", e.author());
                o.addProperty("time", e.time());
                o.addProperty("text", e.text());
                o.addProperty("likes", e.likes());
                o.addProperty("liked", e.liked());
                o.addProperty("mine", e.mine());
                sns.add(o);
            }
        }
        root.add("sns", sns);
        // Unseen-notice count for the tab badge (session 4, team P):
        // tracked client-side in PhoneClient, like the vanilla phone.
        root.addProperty("noticesUnseen", PhoneClient.unseenNotices(data.notices()));

        JsonObject chatJson = new JsonObject();
        if (chat != null) {
            JsonArray players = new JsonArray();
            for (PhoneChatDataPayload.PlayerEntry p : chat.players()) {
                JsonObject o = new JsonObject();
                o.addProperty("uuid", p.uuid());
                o.addProperty("name", p.name());
                players.add(o);
            }
            chatJson.add("players", players);
            JsonArray threads = new JsonArray();
            for (PhoneChatDataPayload.ThreadEntry t : chat.threads()) {
                JsonObject o = new JsonObject();
                o.addProperty("partnerUuid", t.partnerUuid());
                o.addProperty("partnerName", t.partnerName());
                o.addProperty("preview", t.preview());
                o.addProperty("time", t.time());
                o.addProperty("unread", t.unread());
                threads.add(o);
            }
            chatJson.add("threads", threads);
            chatJson.addProperty("openPartner", chat.openPartner());
            JsonArray messages = new JsonArray();
            for (PhoneChatDataPayload.ChatEntry m : chat.openMessages()) {
                JsonObject o = new JsonObject();
                o.addProperty("senderName", m.senderName());
                o.addProperty("mine", m.mine());
                o.addProperty("time", m.time());
                o.addProperty("text", m.text());
                messages.add(o);
            }
            chatJson.add("openMessages", messages);
        }
        root.add("chat", chatJson);

        AdminDataPayload admin = AdminClientStore.latest();
        if (admin != null) {
            JsonObject a = new JsonObject();
            a.addProperty("isOp", admin.isOp());
            JsonArray summary = new JsonArray();
            for (String s : admin.summary()) summary.add(s);
            a.add("summary", summary);
            JsonArray av = new JsonArray();
            for (AdminDataPayload.VehicleEntry e : admin.vehicles()) {
                JsonObject o = new JsonObject();
                o.addProperty("uuid", e.uuid());
                o.addProperty("label", e.label());
                o.addProperty("category", e.category());
                o.addProperty("state", e.state());
                o.addProperty("autopilot", e.autopilot());
                o.addProperty("locked", e.locked());
                av.add(o);
            }
            a.add("vehicles", av);
            root.add("admin", a);
        }
        return root.toString();
    }

    @Override
    protected void onWebAction(JsonObject message) {
        String action = WebActionHandler.str(message, "action");
        String target = WebActionHandler.str(message, "target");
        String text = WebActionHandler.str(message, "text");
        if ("tab".equals(action)) {
            // Page-local bookkeeping (not a server action): remember
            // the visible tab for rebuilds and the vanilla fallback.
            tab = WebActionHandler.num(message, "index");
            return;
        }
        if ("notices_seen".equals(action)) {
            // Page-local (session 4): the player is looking at the
            // notices tab, so its badge clears. Client-side only —
            // the server's NotifyLog has no read markers.
            if (data != null) PhoneClient.markNoticesSeen(data.notices());
            return;
        }
        switch (action) {
            case "call_taxi", "cancel_taxi", "refresh", "admin_refresh" ->
                    send(action, "", "");
            case "taxi_dest", "summon", "toggle_lock", "open_thread",
                    "admin_stop", "admin_lock", "admin_remove" ->
                    send(action, target, "");
            case "taxi_coord", "send_message" ->
                    send(action, target, text);
            // session5-sns: SNS actions (post id travels in target,
            // the post body in text — same fields as messaging).
            case "sns_post" ->
                    send(action, "", text);
            case "sns_like", "sns_delete" ->
                    send(action, target, "");
            case "open_browser" -> {
                String url = text.isEmpty() ? "https://example.com" : text;
                // Pass this screen so closing the browser returns to
                // the phone instead of dropping into the game.
                Minecraft.getInstance().gui.setScreen(new WebBrowserScreen(url, this));
            }
            case "open_text_browser" -> {
                // The lightweight text browser (vanilla phone tab 4).
                String url = text.isEmpty() ? "https://example.com" : text;
                PhoneClient.openTextBrowser(url);
            }
            default -> {
            }
        }
    }

    /**
     * Same badge-accuracy fix as the vanilla phone (session 4): when
     * this screen really goes away, the conversation the server
     * thinks is open is closed, so new messages stop being silently
     * auto-marked read. (Data refreshes update this screen in place,
     * so they never pass through here.)
     */
    @Override
    public void removed() {
        try {
            if (chat != null && chat.openPartner() != null && !chat.openPartner().isEmpty()
                    && Minecraft.getInstance().getConnection() != null) {
                send("open_thread", "", "");
            }
        } catch (Throwable ignored) {
        }
        super.removed();
    }

    private void send(String action, String target, String text) {
        ClientPlayNetworking.send(new PhoneActionPayload(action, target, text));
    }
}
