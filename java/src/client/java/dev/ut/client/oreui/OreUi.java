package dev.ut.client.oreui;

import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * OreUI feature module (session 3, Team U): restyles the Java edition's
 * screens into the Bedrock OreUI layout/look — flat dark panels, light
 * flat buttons that turn green on hover, green primary actions — as a
 * feature of this mod, not a mod-in-a-mod.
 *
 * Everything is driven from this one switch. When disabled (the
 * default), every OreUI mixin no-ops and the game is byte-for-byte
 * vanilla. Toggle in game with {@code /utoreui on|off} (client command)
 * or by editing {@code config/ultimate_transportation-oreui.properties}.
 *
 * Coverage (all guarded by {@link #enabled()}): title / pause / death
 * screens are replaced by OreUI screens replicating the vanilla
 * actions; every other screen keeps its vanilla widgets and logic but
 * has its buttons, sliders, checkboxes, text fields and background
 * drawn the OreUI way; plain container screens get a flat panel +
 * slot frames instead of the textured background; the HUD hotbar,
 * crosshair and experience bar are drawn flat.
 *
 * Session 5 additions (Team O2): cycling buttons (the options
 * screens' "Name: Value" controls) get the OreUI face too; every
 * EntryListWidget (world / server / option / pack lists) gets the
 * flat panel background without its dirt separators; tab buttons
 * (Create World screen) get the OreUI face with the current tab in
 * green. Layout fixes: the title screen's button block no longer
 * reaches the footer texts at small GUI sizes, and the pause
 * screen's title no longer sits under its first button.
 */
public final class OreUi {
    private OreUi() {
    }

    // ------------------------------------------------------------------
    // Palette (ARGB)
    // ------------------------------------------------------------------
    public static final int MENU_BG_TOP = 0xFF2E2E2E;
    public static final int MENU_BG_BOTTOM = 0xFF141414;
    public static final int WORLD_OVERLAY = 0xC0121212;
    public static final int PANEL_BG = 0xFF26282B;
    public static final int PANEL_EDGE = 0xFF060606;
    public static final int PANEL_LINE = 0xFF50545A;
    public static final int SLOT_BG = 0xFF1B1B1B;
    public static final int SLOT_EDGE = 0xFF565656;
    public static final int BTN_FACE = 0xFFD6D6D6;
    public static final int BTN_FACE_HOVER = 0xFF3E9C35;
    public static final int BTN_FACE_PRIMARY = 0xFF3C8527;
    public static final int BTN_FACE_PRIMARY_HOVER = 0xFF4CA832;
    public static final int BTN_FACE_DISABLED = 0xFF595959;
    public static final int BTN_EDGE = 0xFF0E0E0E;
    public static final int BTN_TEXT = 0xFF1E1E1E;
    public static final int BTN_TEXT_LIGHT = 0xFFFFFFFF;
    public static final int BTN_TEXT_DISABLED = 0xFF9C9C9C;
    public static final int ACCENT = 0xFF3C8527;
    public static final int XP_GREEN = 0xFF7ED321;
    public static final int FIELD_EDGE = 0xFF7A7A7A;
    public static final int TEXT_MAIN = 0xFFFFFFFF;
    public static final int TEXT_SUB = 0xFFBFBFBF;

    // ------------------------------------------------------------------
    // Switch + persistence
    // ------------------------------------------------------------------
    private static boolean loaded;
    private static boolean enabled;

    public static boolean enabled() {
        if (!loaded) load();
        return enabled && !dev.ut.client.ForeignOreUi.present();
    }

    public static void setEnabled(boolean on) {
        enabled = on;
        loaded = true;
        save();
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("ultimate_transportation-oreui.properties");
    }

    private static void load() {
        loaded = true;
        enabled = false;
        try {
            Path p = configPath();
            if (Files.exists(p)) {
                Properties props = new Properties();
                try (InputStream in = Files.newInputStream(p)) {
                    props.load(in);
                }
                enabled = Boolean.parseBoolean(props.getProperty("oreui.enabled", "false"));
            }
        } catch (IOException ignored) {
            // A broken config must never break the game: stay disabled.
        }
    }

    private static void save() {
        try {
            Properties props = new Properties();
            props.setProperty("oreui.enabled", Boolean.toString(enabled));
            Path p = configPath();
            Files.createDirectories(p.getParent());
            try (OutputStream out = Files.newOutputStream(p)) {
                props.store(out, "ULTIMATE TRANSPORTATION - OreUI feature");
            }
        } catch (IOException ignored) {
            // Non-fatal: the in-game state still applies for the session.
        }
    }

    /** Register the /utoreui client command. Called once from the client initializer. */
    public static void init() {
        load();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(ClientCommands.literal("utoreui")
                        .executes(ctx -> {
                            ctx.getSource().sendFeedback(Component.literal(
                                    "OreUI は現在 " + (enabled() ? "ON" : "OFF")
                                            + " です。（/utoreui on | off）"));
                            return 1;
                        })
                        .then(ClientCommands.literal("on").executes(ctx -> {
                            setEnabled(true);
                            ctx.getSource().sendFeedback(Component.literal(
                                    "OreUI を ON にしました。開いている画面は開き直すと反映されます。"));
                            return 1;
                        }))
                        .then(ClientCommands.literal("off").executes(ctx -> {
                            setEnabled(false);
                            ctx.getSource().sendFeedback(Component.literal("OreUI を OFF にしました。"));
                            return 1;
                        }))));
    }

    /** True for this mod's own screens, which OreUI never restyles. */
    public static boolean isOwnScreen(Object screen) {
        return screen != null && screen.getClass().getName().startsWith("dev.ut.");
    }

    /**
     * Save-and-exit to the title screen, exactly like the vanilla game
     * menu: {@code Minecraft.disconnect(Text)} itself branches
     * between the single-player saving flow and the multiplayer
     * progress flow and lands on the title / server-list / Realms
     * screen that matches where the player came from (verified against
     * the 1.21.11 GameMenuScreen / Minecraft bytecode).
     */
    public static void exitToTitle(Minecraft client) {
        client.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
    }

    // ------------------------------------------------------------------
    // Shared drawing helpers
    // ------------------------------------------------------------------

    /** Full-screen OreUI menu background: dark vertical gradient + green foot line. */
    public static void drawMenuBackground(GuiGraphicsExtractor ctx, int width, int height) {
        ctx.fillGradient(0, 0, width, height, MENU_BG_TOP, MENU_BG_BOTTOM);
        ctx.fill(0, height - 3, width, height - 2, ACCENT);
    }

    /** Flat panel with a dark outline and a lighter inner top line. */
    public static void drawPanel(GuiGraphicsExtractor ctx, int x, int y, int w, int h) {
        ctx.fill(x, y, x + w, y + h, PANEL_EDGE);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL_BG);
        ctx.fill(x + 1, y + 1, x + w - 1, y + 2, PANEL_LINE);
    }

    /** One container slot: dark inset square with a light edge. */
    public static void drawSlot(GuiGraphicsExtractor ctx, int x, int y) {
        ctx.fill(x, y, x + 18, y + 18, SLOT_EDGE);
        ctx.fill(x + 1, y + 1, x + 17, y + 17, SLOT_BG);
    }

    /**
     * Flat OreUI replacement for a container screen's textured panel:
     * the panel plus one slot frame per handler slot, at the exact
     * positions the vanilla texture uses (slot x/y are relative to the
     * panel origin; the frame is drawn 1 px around the 16x16 item).
     */
    public static void drawContainerPanel(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                                          net.minecraft.world.inventory.AbstractContainerMenu handler) {
        drawPanel(ctx, x, y, w, h);
        if (handler != null) {
            for (net.minecraft.world.inventory.Slot slot : handler.slots) {
                drawSlot(ctx, x + slot.x - 1, y + slot.y - 1);
            }
        }
    }

    /**
     * OreUI button face (no label; callers draw the text so the global
     * widget mixin and the OreUI screens share exactly one look).
     * Hover turns the face green, a primary button is always green,
     * focus adds a white outline.
     */
    public static void drawButtonFace(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                                      boolean active, boolean hovered, boolean focused,
                                      boolean primary) {
        int face;
        if (!active) face = BTN_FACE_DISABLED;
        else if (primary) face = hovered ? BTN_FACE_PRIMARY_HOVER : BTN_FACE_PRIMARY;
        else face = hovered ? BTN_FACE_HOVER : BTN_FACE;
        ctx.fill(x, y, x + w, y + h, BTN_EDGE);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, face);
        // OreUI bevel: light strip on the top edge of the face.
        ctx.fill(x + 1, y + 1, x + w - 1, y + 2, 0x2EFFFFFF);
        if (focused) {
            ctx.fill(x - 1, y - 1, x + w + 1, y, 0xFFFFFFFF);
            ctx.fill(x - 1, y + h, x + w + 1, y + h + 1, 0xFFFFFFFF);
            ctx.fill(x - 1, y, x, y + h, 0xFFFFFFFF);
            ctx.fill(x + w, y, x + w + 1, y + h, 0xFFFFFFFF);
        }
    }

    /** Text colour matching a button face drawn by {@link #drawButtonFace}. */
    public static int buttonTextColor(boolean active, boolean hovered, boolean primary) {
        if (!active) return BTN_TEXT_DISABLED;
        if (primary || hovered) return BTN_TEXT_LIGHT;
        return BTN_TEXT;
    }
}
