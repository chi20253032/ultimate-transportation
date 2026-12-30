package dev.ut.client.webui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.ut.client.screen.NaviScreen;
import dev.ut.network.DestinationListPayload;
import dev.ut.phone.NaviDataPayload;
import dev.ut.phone.NaviRequestPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The car navigation as a web page (improvement session 3, team N;
 * guidance strengthened in session 4):
 * html/navi-facet.html — next + following turn guidance, remaining
 * distance, ETA, a live route mini-map and the destination picker
 * (search, favourites, recents, failure reasons). The page is implemented
 * with React on Mojang's official Ore UI foundation (@react-facet/core
 * + @react-facet/dom-fiber, MIT; source in webui-facet/, bundled into
 * html/navi-facet.js). html/navi.html remains as the plain-JS variant.
 * Data comes from the server-side {@code NaviService} snapshots in {@link NaviClientStore}
 * (subscribed on open, pushed every 10 ticks); the page's buttons send
 * {@link NaviRequestPayload}s. The vanilla {@link NaviScreen} is the
 * fallback and speaks the same protocol.
 */
public class WebNaviScreen extends WebScreen {
    public WebNaviScreen() {
        super(Component.literal("カーナビ"), "navi-facet.html");
    }

    @Override
    protected Screen createFallback() {
        return new NaviScreen();
    }

    @Override
    protected void init() {
        super.init();
        ClientPlayNetworking.send(new NaviRequestPayload("open", -1));
    }

    @Override
    public void removed() {
        try {
            ClientPlayNetworking.send(new NaviRequestPayload("close", -1));
        } catch (RuntimeException ignored) {
            // Already disconnecting; the server drops the subscription
            // with the session anyway.
        }
        super.removed();
    }

    @Override
    protected String buildDataJson() {
        NaviDataPayload p = NaviClientStore.latest();
        JsonObject root = new JsonObject();
        root.addProperty("page", "navi");
        if (p == null) {
            root.addProperty("definitionId", "");
            root.addProperty("speedKmh", 0);
            root.addProperty("driving", false);
            root.addProperty("destLabel", "");
            root.addProperty("remainingM", 0);
            root.addProperty("etaSec", 0);
            root.addProperty("nextTurn", "");
            root.addProperty("nextTurnM", 0);
            root.addProperty("thenTurn", "");
            root.addProperty("thenTurnM", 0);
            root.addProperty("turnRouteIndex", -1);
            root.addProperty("thenRouteIndex", -1);
            root.addProperty("driveState", "idle");
            root.addProperty("rerouted", false);
            root.add("route", new JsonArray());
            root.addProperty("vehicleX", 0);
            root.addProperty("vehicleZ", 0);
            root.addProperty("yaw", 0);
            root.add("destinations", new JsonArray());
            root.addProperty("listIncluded", false);
            root.addProperty("message", "サーバーからの応答を待っています…");
            return root.toString();
        }
        root.addProperty("definitionId", dev.ut.vehicle.Names.of(p.definitionId()));
        root.addProperty("speedKmh", p.speedKmh());
        root.addProperty("driving", p.driving());
        root.addProperty("destLabel", p.destLabel());
        root.addProperty("remainingM", p.remainingM());
        root.addProperty("etaSec", p.etaSec());
        root.addProperty("nextTurn", p.nextTurn());
        root.addProperty("nextTurnM", p.nextTurnM());
        root.addProperty("thenTurn", p.thenTurn());
        root.addProperty("thenTurnM", p.thenTurnM());
        root.addProperty("turnRouteIndex", p.turnRouteIndex());
        root.addProperty("thenRouteIndex", p.thenRouteIndex());
        root.addProperty("driveState", p.driveState());
        root.addProperty("rerouted", p.rerouted());
        JsonArray route = new JsonArray();
        for (DestinationListPayload.RoutePoint rp : p.route()) {
            JsonObject o = new JsonObject();
            o.addProperty("x", rp.x());
            o.addProperty("z", rp.z());
            route.add(o);
        }
        root.add("route", route);
        root.addProperty("vehicleX", p.vehicleX());
        root.addProperty("vehicleZ", p.vehicleZ());
        root.addProperty("yaw", p.yaw());
        JsonArray dests = new JsonArray();
        for (NaviDataPayload.Dest d : p.destinations()) {
            JsonObject o = new JsonObject();
            o.addProperty("label", d.label());
            o.addProperty("distanceM", d.distanceM());
            o.addProperty("reachable", d.reachable());
            o.addProperty("routeKnown", d.routeKnown());
            o.addProperty("failReason", d.failReason());
            o.addProperty("favorite", d.favorite());
            o.addProperty("recent", d.recent());
            dests.add(o);
        }
        root.add("destinations", dests);
        root.addProperty("listIncluded", p.listIncluded());
        root.addProperty("message", p.message());
        return root.toString();
    }

    @Override
    protected void onWebAction(JsonObject message) {
        switch (WebActionHandler.str(message, "action")) {
            case "go" -> ClientPlayNetworking.send(new NaviRequestPayload(
                    "go", WebActionHandler.num(message, "index")));
            case "fav" -> ClientPlayNetworking.send(new NaviRequestPayload(
                    "fav", WebActionHandler.num(message, "index")));
            case "stop" -> ClientPlayNetworking.send(new NaviRequestPayload("stop", -1));
            case "list" -> ClientPlayNetworking.send(new NaviRequestPayload("list", -1));
            default -> {
            }
        }
    }
}
