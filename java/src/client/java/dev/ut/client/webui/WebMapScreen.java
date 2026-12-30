package dev.ut.client.webui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.ut.client.screen.DestinationMapScreen;
import dev.ut.network.DestinationListPayload;
import dev.ut.network.DriveGoPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The autopilot destination map as a web page (improvement session 3,
 * team N): html/map.html draws the same schematic as the vanilla
 * {@link DestinationMapScreen} on a canvas — destinations, hovered
 * route preview (green/red), the active route — and a click sends the
 * same {@link DriveGoPayload} the vanilla map sends (the server
 * re-validates driver, vehicle and key, and replans authoritatively).
 */
public class WebMapScreen extends WebScreen {
    private final DestinationListPayload payload;

    public WebMapScreen(DestinationListPayload payload) {
        super(Component.literal("自動運転 — 目的地マップ"), "map.html");
        this.payload = payload;
    }

    @Override
    protected Screen createFallback() {
        return new DestinationMapScreen(payload);
    }

    @Override
    protected String buildDataJson() {
        JsonObject root = new JsonObject();
        root.addProperty("page", "map");
        root.addProperty("originX", payload.originX());
        root.addProperty("originZ", payload.originZ());
        JsonArray dests = new JsonArray();
        for (DestinationListPayload.Entry e : payload.destinations()) {
            JsonObject o = new JsonObject();
            o.addProperty("label", e.label());
            o.addProperty("x", e.x());
            o.addProperty("y", e.y());
            o.addProperty("z", e.z());
            o.addProperty("parking", e.parking());
            o.addProperty("heightSensitive", e.heightSensitive());
            o.add("route", pointsJson(e.route()));
            o.addProperty("routeKnown", e.routeKnown());
            o.addProperty("reachable", e.reachable());
            dests.add(o);
        }
        root.add("destinations", dests);
        root.add("activeRoute", pointsJson(payload.activeRoute()));
        return root.toString();
    }

    private static JsonArray pointsJson(java.util.List<DestinationListPayload.RoutePoint> points) {
        JsonArray arr = new JsonArray();
        for (DestinationListPayload.RoutePoint p : points) {
            JsonObject o = new JsonObject();
            o.addProperty("x", p.x());
            o.addProperty("z", p.z());
            arr.add(o);
        }
        return arr;
    }

    @Override
    protected void onWebAction(JsonObject message) {
        if (!"go".equals(WebActionHandler.str(message, "action"))) return;
        int index = WebActionHandler.num(message, "index");
        if (index < 0 || index >= payload.destinations().size()) return;
        DestinationListPayload.Entry e = payload.destinations().get(index);
        ClientPlayNetworking.send(new DriveGoPayload(
                e.label(), e.x(), e.y(), e.z(), e.parking(), e.heightSensitive()));
        onClose();
    }
}
