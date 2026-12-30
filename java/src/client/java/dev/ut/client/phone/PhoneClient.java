package dev.ut.client.phone;

import dev.ut.client.webui.WebPhoneScreen;
import dev.ut.client.webui.WebScreens;
import dev.ut.phone.PhoneActionPayload;
import dev.ut.phone.PhoneChatDataPayload;
import dev.ut.phone.PhoneDataPayload;
import dev.ut.phone.PhoneItems;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/**
 * Client side of the smartphone (improvement session 2, team C).
 *
 * Right-clicking the smartphone item sends a "refresh" action to the
 * server; the server answers with a {@link PhoneDataPayload} and this
 * class opens (or refreshes) the phone screen with it. All authority
 * stays server-side — the screen only displays what the server sent
 * and forwards button presses as actions.
 *
 * Registered BEFORE the right-click boarding callback in the client
 * entrypoint, so holding the phone and right-clicking opens the
 * phone — unless the click lands on a vehicle, which the entrypoint's
 * start-of-tick boarding handler claims first (post-session-2 fix:
 * clicking the taxi you just called, phone in hand, must board it).
 */
public final class PhoneClient {
    /**
     * Set when the player right-clicks the phone item and cleared when
     * the answering payload is consumed. Action responses (taxi call,
     * summon, lock toggle) refresh an already-open screen in place but
     * must never RE-open a screen the player has since closed — a late
     * response reopening the phone made the game look haunted during
     * verification (and ate chat input), so only an explicit item use
     * may open the screen.
     */
    private static boolean openRequested;

    /** Latest payloads, paired: the server sends chat data first. */
    private static PhoneDataPayload lastData;
    private static PhoneChatDataPayload lastChat;

    /** The freshest phone payload received, or null before the first. */
    public static PhoneDataPayload lastData() {
        return lastData;
    }

    /** The freshest chat payload received, or null before the first. */
    public static PhoneChatDataPayload lastChat() {
        return lastChat;
    }
    /**
     * True while a receiver is swapping one PhoneScreen for another.
     * PhoneScreen.removed() normally tells the server the open
     * conversation is closed (so unread badges stay truthful), but a
     * data-refresh rebuild is not a close and must not send it.
     */
    static boolean rebuilding;
    /** Tab to open on, set by {@link #openTextBrowser}; -1 = default. */
    private static int pendingTab = -1;

    // -- お知らせ "new" tracking (client-side) -------------------------
    // The server's NotifyLog has no read markers, so the phone
    // remembers the newest notice it has shown on the notices tab;
    // entries newer than that head count as unseen.
    private static boolean noticesSeenInitialized;
    private static String lastSeenNoticeHead = "";

    /** How many of the current notices arrived since the tab was last viewed. */
    public static int unseenNotices(java.util.List<String> notices) {
        if (!noticesSeenInitialized || notices.isEmpty()) return 0;
        for (int i = 0; i < notices.size(); i++) {
            if (notices.get(i).equals(lastSeenNoticeHead)) return i;
        }
        return notices.size();
    }

    /** Record the current notices as seen (the notices tab is on screen). */
    public static void markNoticesSeen(java.util.List<String> notices) {
        noticesSeenInitialized = true;
        lastSeenNoticeHead = notices.isEmpty() ? "" : notices.get(0);
    }
    /** Unsent message draft, kept across screen rebuilds. */
    static String draft = "";
    /** Taxi-tab destination list page, kept across screen rebuilds. */
    static int taxiDestPage = 0;
    /** Taxi-tab coordinate input drafts, kept across screen rebuilds. */
    static String taxiCoordX = "";
    static String taxiCoordZ = "";

    private PhoneClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PhoneChatDataPayload.ID, (payload, context) -> {
            lastChat = payload;
            // A chat-only refresh (e.g. an incoming message while the
            // phone is open) updates the open screen in place; it must
            // never open a closed phone by itself.
            Screen current = context.client().gui.screen();
            if (current instanceof WebPhoneScreen ws && lastData != null) {
                // The web page updates in place (no reload), so drafts
                // and scroll positions survive a refresh.
                ws.updateData(null, payload);
            } else if (current instanceof PhoneScreen ps && lastData != null) {
                rebuilding = true;
                try {
                    context.client().gui.setScreen(new PhoneScreen(lastData, payload, ps.tab()));
                } finally {
                    rebuilding = false;
                }
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(PhoneDataPayload.ID, (payload, context) -> {
            lastData = payload;
            Screen current = context.client().gui.screen();
            if (current instanceof WebPhoneScreen ws) {
                openRequested = false;
                ws.updateData(payload, lastChat);
            } else if (current instanceof PhoneScreen ps) {
                openRequested = false;
                rebuilding = true;
                try {
                    context.client().gui.setScreen(new PhoneScreen(payload, lastChat, ps.tab()));
                } finally {
                    rebuilding = false;
                }
            } else if (openRequested) {
                openRequested = false;
                int tab = pendingTab >= 0 ? pendingTab : 0;
                pendingTab = -1;
                context.client().gui.setScreen(WebScreens.phone(payload, lastChat, tab));
            }
            // Otherwise the response belongs to a screen the player
            // already closed: drop it instead of reopening the phone.
        });

        registerUseCallback();
    }

    /**
     * Open the phone on its text-browser tab showing {@code url}
     * (session 4, team P). Used when the Chromium browser cannot run
     * (no Web UI backend / CEF failure) and from the Web phone's
     * "テキスト版で開く" button. Always opens the vanilla screen
     * directly: the text browser lives there, so this can never loop
     * back into a failing Web screen.
     */
    public static void openTextBrowser(String url) {
        PhoneBrowser.open(url);
        Minecraft client = Minecraft.getInstance();
        if (lastData != null) {
            client.gui.setScreen(new PhoneScreen(lastData, lastChat, 4));
        } else {
            // No phone data yet (the phone was never opened): ask the
            // server for it and let the receiver open the browser tab.
            openRequested = true;
            pendingTab = 4;
            ClientPlayNetworking.send(new PhoneActionPayload("refresh", "", ""));
        }
    }

    private static void registerUseCallback() {
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (!world.isClientSide()) return InteractionResult.PASS;
            if (player != Minecraft.getInstance().player) return InteractionResult.PASS;
            ItemStack stack = player.getItemInHand(hand);
            if (stack.is(PhoneItems.SMARTPHONE)) {
                openRequested = true;
                ClientPlayNetworking.send(new PhoneActionPayload("refresh", "", ""));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }
}
