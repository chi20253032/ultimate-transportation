package dev.ut.client.screen;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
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
    private static KeyBinding settingsKey;
    private static boolean registered;

    private UtSettingsAccess() {
    }

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.ultimate_transportation.settings",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN,
                new KeyBinding.Category(
                        Identifier.of("ultimate_transportation", "category"))));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (settingsKey == null) return;
            while (settingsKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new UtSettingsScreen(null));
                }
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("utsettings")
                        .executes(ctx -> {
                            MinecraftClient client = MinecraftClient.getInstance();
                            client.execute(() ->
                                    client.setScreen(new UtSettingsScreen(null)));
                            return 1;
                        })));
    }
}
