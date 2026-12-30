package dev.ut.client.oreui;

import net.minecraft.client.gui.components.Button;

/**
 * A vanilla plain button carrying an OreUI "primary" marker.
 *
 * In this Minecraft version {@code ButtonWidget} is abstract and the
 * concrete plain button is {@code ButtonWidget.Text}; the button face
 * is drawn by {@code PressableWidget.renderWidget} (final), so the
 * OreUI face cannot be drawn by overriding. Instead the OreUI button
 * mixin draws every button while OreUI is enabled and reads
 * {@link #isPrimary()} from this class to give the main action of a
 * screen the always-green OreUI treatment. Behaviour (press action,
 * narration, focus, keys, and the vanilla rendering used while OreUI
 * is off) is 100% vanilla.
 *
 * Note: the message parameter is fully qualified because the simple
 * name {@code Text} inside a ButtonWidget subclass resolves to the
 * inherited nested class {@code ButtonWidget.Text}.
 */
public class OreButtonWidget extends Button.Plain {
    private final boolean primary;

    public OreButtonWidget(int x, int y, int width, int height,
                           net.minecraft.network.chat.Component message,
                           OnPress onPress, boolean primary) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.primary = primary;
    }

    public static OreButtonWidget of(int x, int y, int width, int height,
                                     net.minecraft.network.chat.Component message,
                                     OnPress onPress) {
        return new OreButtonWidget(x, y, width, height, message, onPress, false);
    }

    public static OreButtonWidget primary(int x, int y, int width, int height,
                                          net.minecraft.network.chat.Component message,
                                          OnPress onPress) {
        return new OreButtonWidget(x, y, width, height, message, onPress, true);
    }

    public boolean isPrimary() {
        return primary;
    }
}
