package dev.ut.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

// session5-settings
/**
 * Access routes to {@link UtSettingsScreen} (improvement session 5,
 * Team G2 — settings GUI-first). Registered from
 * {@code GfxSettings.register()} (marked hook) so no other team's
 * files needed changes.
 *
 * Routes:
 *  - a keybind, UNBOUND by default: every letter the mod already
 *    uses (G/O/K/R/X/V/B/H/U/N/C) and F7–F10 are taken, and vanilla
 *    owns the F-key debug row, so the user binds it themselves in
 *    Options → Controls if they want it;
 *  - the {@code /utsettings} client command — the primary route,
 *    works from anywhere including the title screen.
 *
 * The commands /utgfx, /utrt, /utoreui and /ut tpmode all stay as
 * fallbacks; this screen drives the exact same backing state.
 */
public final class UtSettingsAccess {
    private static KeyMapping settingsKey;
    private static boolean registered;

    /** The command was typed: open the screen with the next tick. */
    private static boolean asked;

    private UtSettingsAccess() {
    }

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.settings",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(),
                new KeyMapping.Category(
                        Identifier.fromNamespaceAndPath("ultimate_transportation", "category"))));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (asked) {
                asked = false;
                client.gui.setScreen(new UtSettingsScreen(null));
            }
            if (settingsKey == null) return;
            while (settingsKey.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.gui.setScreen(new UtSettingsScreen(null));
                }
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("utsettings")
                        .executes(ctx -> {
                            // The chat closes itself after the command, and would take the screen with it.
                            asked = true;
                            return 1;
                        })));
    }
}
