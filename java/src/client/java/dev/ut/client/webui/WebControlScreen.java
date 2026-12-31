package dev.ut.client.webui;

import com.google.gson.JsonObject;
import dev.ut.client.ClientVehicleStore;
import dev.ut.client.screen.VehicleControlScreen;
import dev.ut.network.VehicleInputPayload;
import dev.ut.network.VehicleSyncPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The vehicle control screen (G key) as a web page (improvement
 * session 3, team N): html/control.html. Mirrors the vanilla
 * {@link VehicleControlScreen} exactly — same throttle/brake state
 * kept client-side, same {@link VehicleInputPayload} sends, same
 * autopilot/taxi button lockouts (display-side; the server drops the
 * same inputs authoritatively).
 */
public class WebControlScreen extends WebScreen {
    private final UUID vehicleUuid;
    private final Supplier<VehicleSyncPayload.Entry> stateSupplier;
    private double throttle = 0;
    private double brake = 0;

    public WebControlScreen(UUID vehicleUuid,
                            Supplier<VehicleSyncPayload.Entry> stateSupplier) {
        super(Component.literal("ULTIMATE TRANSPORTATION — Control"), "control.html");
        this.vehicleUuid = vehicleUuid;
        this.stateSupplier = stateSupplier;
    }

    @Override
    protected Screen createFallback() {
        return new VehicleControlScreen(vehicleUuid, stateSupplier);
    }

    @Override
    protected String buildDataJson() {
        VehicleSyncPayload.Entry e = stateSupplier.get();
        JsonObject root = new JsonObject();
        root.addProperty("page", "control");
        if (e == null) {
            root.addProperty("empty", true);
            return root.toString();
        }
        root.addProperty("empty", false);
        root.addProperty("definitionId", dev.ut.vehicle.Names.of(e.definitionId()));
        root.addProperty("speed", e.speed());
        root.addProperty("speedKmh", (int) Math.round(Math.abs(e.speed()) * 3.6));
        root.addProperty("x", e.x());
        root.addProperty("y", e.y());
        root.addProperty("z", e.z());
        root.addProperty("yaw", e.yaw());
        root.addProperty("doorsOpen", e.doorsOpen());
        root.addProperty("lightsOn", e.lightsOn());
        root.addProperty("energy", e.energy());
        root.addProperty("locked", e.locked());
        boolean road = e.definitionId().equals("ut:city_car")
                || e.definitionId().equals("ut:city_bus")
                || e.definitionId().equals("ut:freight_truck");
        root.addProperty("road", road);
        root.addProperty("autopilot", e.autopilot());
        root.addProperty("taxi", "ut:taxi".equals(e.definitionId()));
        root.addProperty("throttle", throttle);
        root.addProperty("horn", dev.ut.vehicle.Horn.of(e.definitionId()) != null);
        return root.toString();
    }

    @Override
    protected void onWebAction(JsonObject message) {
        switch (WebActionHandler.str(message, "action")) {
            case "accel" -> {
                throttle = Math.min(1.0, throttle + 0.25);
                brake = 0;
                send(false, false);
            }
            case "decel" -> {
                throttle = Math.max(-1.0, throttle - 0.25);
                send(false, false);
            }
            case "stop" -> {
                throttle = 0;
                brake = 1.0;
                send(false, false);
            }
            case "doors" -> send(true, false);
            case "lights" -> send(false, true);
            case "paint" -> dev.ut.client.screen.VehicleControlScreen.nextPaint(ClientVehicleStore.INSTANCE.get(vehicleUuid));
            case "horn" -> ClientPlayNetworking.send(new dev.ut.network.VehicleActionPayload(
                    dev.ut.network.VehicleActionPayload.ACTION_HORN, vehicleUuid.toString(), -1));
            case "settings" -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(new dev.ut.client.screen.UtSettingsScreen(null));
            default -> {
            }
        }
    }

    private void send(boolean toggleDoors, boolean toggleLights) {
        ClientPlayNetworking.send(new VehicleInputPayload(
                vehicleUuid.toString(), throttle, brake, toggleDoors, toggleLights, 0f, 0f));
        if (brake > 0) brake = 0; // one-shot brake pulse, as in the vanilla screen
    }
}
