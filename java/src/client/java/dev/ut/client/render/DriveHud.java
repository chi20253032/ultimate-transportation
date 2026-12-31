package dev.ut.client.render;

import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.vehicle.Names;
import dev.ut.vehicle.VehicleDefinition;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * The speed and what else one wants to know on the way, in the lower right corner while aboard: how fast, how much of
 * what the vehicle can do that is, where the train goes, what is left in the battery, how high one flies.
 */
public final class DriveHud {
    private static final int WIDTH = 124, HEIGHT = 46, MARGIN = 6;
    private static final int PLATE = 0xB0101418, WORDS = 0xFFF1F4F8, QUIET = 0xFFAEB9C6, TRACK = 0x50FFFFFF;
    private static final int CALM = 0xFF5BC0EB, FAST = 0xFFF2B632, GOOD = 0xFF6BD08A, LOW = 0xFFEF5B4C;
    private static final Map<String, VehicleDefinition> DEFS = new HashMap<>();

    static {
        for (VehicleDefinition def : VehicleDefinition.builtins()) DEFS.put(def.id(), def);
    }

    private DriveHud() {
    }

    public static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("ultimate_transportation", "drive"), (HudElement) DriveHud::draw);
    }

    /** The vehicle this player is in, or null. */
    private static VehicleSyncPayload.Entry aboard(Minecraft client) {
        if (client.player == null) return null;
        String me = client.player.getUUID().toString();
        for (VehicleSyncPayload.Entry e : ClientVehicleStore.INSTANCE.all()) {
            if (e.riders().contains(me) || e.standing().contains(me)) return e;
        }
        return null;
    }

    private static void draw(GuiGraphicsExtractor context) {
        Minecraft client = Minecraft.getInstance();
        if (!GfxSettings.driveHud() || client.gui.screen() != null) return;
        VehicleSyncPayload.Entry e = aboard(client);
        VehicleDefinition def = e == null ? null : DEFS.get(e.definitionId());
        if (def == null) return;
        Font font = client.font;
        int x = context.guiWidth() - WIDTH - MARGIN, y = context.guiHeight() - HEIGHT - MARGIN;
        // In a narrow window the hotbar reaches into the corner: then above it.
        if (x < context.guiWidth() / 2 + 95) y -= 44;
        context.fill(x, y, x + WIDTH, y + HEIGHT, PLATE);

        String name = Names.of(e.definitionId()).replaceFirst("（.*", "");
        context.text(font, font.plainSubstrByWidth(name, 70), x + 6, y + 5, QUIET);
        if (e.autopilot()) {
            String auto = "自動運転";
            context.text(font, auto, x + WIDTH - 6 - font.width(auto), y + 5, GOOD);
        } else if (e.speed() < -0.05) {
            String back = "バック";
            context.text(font, back, x + WIDTH - 6 - font.width(back), y + 5, LOW);
        }

        String speed = String.valueOf(Math.round(Math.abs(e.speed()) * 3.6));
        context.pose().pushMatrix();
        context.pose().translate(x + 6, y + 16);
        context.pose().scale(2, 2);
        context.text(font, speed, 0, 0, WORDS);
        context.pose().popMatrix();
        context.text(font, "km/h", x + 10 + font.width(speed) * 2, y + 23, QUIET);

        String more = null;
        int color = QUIET;
        if ("road".equals(def.category())) {
            more = "電池 " + Math.round(e.energy() * 100) + "%";
            color = e.energy() < 0.2 ? LOW : GOOD;
        } else if ("air".equals(def.category())) {
            more = "高さ " + Math.round(e.y()) + " m";
        }
        if (more != null) context.text(font, more, x + WIDTH - 6 - font.width(more), y + 23, color);

        double part = def.maxSpeed() > 0 ? Math.min(1, Math.abs(e.speed()) / def.maxSpeed()) : 0;
        boolean sign = "rail".equals(def.category()) && !e.sign().isBlank();
        int bar = y + (sign ? 33 : 38), full = WIDTH - 12;
        context.fill(x + 6, bar, x + 6 + full, bar + 2, TRACK);
        context.fill(x + 6, bar, x + 6 + (int) Math.round(full * part), bar + 2, part > 0.85 ? FAST : CALM);
        if (sign) context.text(font, font.plainSubstrByWidth(e.sign(), full), x + 6, y + 37, WORDS);
    }
}
