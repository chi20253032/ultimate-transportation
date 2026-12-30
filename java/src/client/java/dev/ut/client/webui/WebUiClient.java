package dev.ut.client.webui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.phone.AdminDataPayload;
import dev.ut.phone.NaviDataPayload;
import dev.ut.vehicle.VehicleDefinition;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

/**
 * Client entrypoint for the Web UI layer (improvement session 3,
 * team N): receives the navi/admin data payloads into their stores
 * and binds the N key to the car navigation (road vehicles, any
 * seat). Registered as an additional client entrypoint in
 * fabric.mod.json so the main client class stays untouched here.
 */
public class WebUiClient implements ClientModInitializer {
    private static final Map<String, String> CATEGORY_BY_DEF = new HashMap<>();

    static {
        for (VehicleDefinition def : VehicleDefinition.builtins()) {
            CATEGORY_BY_DEF.put(def.id(), def.category());
        }
    }

    @Override
    public void onInitializeClient() {
        // session5-webui: the session-4 automatic prewarm is REMOVED
        // on the user's order — the built-in engine now starts only
        // when the player explicitly runs /utweb builtin (and only
        // when neither Rinku nor MCEF is installed). Rinku/MCEF need
        // no action here at all: they initialise themselves.
        registerWebCommand();
        ClientPlayNetworking.registerGlobalReceiver(NaviDataPayload.ID,
                (payload, context) -> NaviClientStore.set(payload));
        ClientPlayNetworking.registerGlobalReceiver(AdminDataPayload.ID,
                (payload, context) -> AdminClientStore.set(payload));

        // Reuse the main client's key category WITHOUT registering it
        // again: Category.create() throws when the id is already
        // registered (the main entrypoint registers it first, and the
        // entrypoint order is not guaranteed). Category is a record,
        // so a fresh instance with the same id is equal by value and
        // groups with the registered one.
        KeyMapping.Category category =
                new KeyMapping.Category(Identifier.fromNamespaceAndPath("ultimate_transportation", "category"));
        KeyMapping naviKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ultimate_transportation.navi", InputConstants.Type.KEYBOARD, InputConstants.KEY_N,
                category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (naviKey.consumeClick()) {
                if (client.player == null || client.gui.screen() != null) continue;
                String me = client.player.getUUID().toString();
                boolean aboardRoad = false;
                for (VehicleSyncPayload.Entry entry : ClientVehicleStore.INSTANCE.all()) {
                    if (entry.riders().contains(me)
                            && "road".equals(CATEGORY_BY_DEF.get(entry.definitionId()))) {
                        aboardRoad = true;
                        break;
                    }
                }
                if (aboardRoad) {
                    client.gui.setScreen(WebScreens.navi());
                } else {
                    client.player.sendOverlayMessage(Component.literal(
                            "カーナビは道路車両に乗車中のみ開けます。"));
                }
            }
        });
    }

    // session5-webui: /utweb — Web UI backend control.
    //   /utweb          -> status (same as /utweb status)
    //   /utweb status   -> which backend is active/available and why
    //   /utweb builtin  -> activate the built-in JCEF engine (only
    //                      when neither Rinku nor MCEF is installed;
    //                      otherwise explains their priority)
    //   /utweb vanilla  -> force the vanilla screens
    //   /utweb auto     -> back to automatic backend selection
    private static void registerWebCommand() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommands.literal("utweb")
                    .executes(ctx -> {
                        ctx.getSource().sendFeedback(Component.literal(WebUi.statusText()));
                        return 1;
                    })
                    .then(ClientCommands.literal("status").executes(ctx -> {
                        ctx.getSource().sendFeedback(Component.literal(WebUi.statusText()));
                        return 1;
                    }))
                    .then(ClientCommands.literal("builtin").executes(ctx -> {
                        ctx.getSource().sendFeedback(Component.literal(WebUi.activateBuiltin()));
                        return 1;
                    }))
                    .then(ClientCommands.literal("vanilla").executes(ctx -> {
                        WebUi.setForceVanilla(true);
                        ctx.getSource().sendFeedback(Component.literal(
                                "Web UI を無効化しました（すべての画面が従来の画面で開きます）。"
                                        + "戻すには /utweb auto"));
                        return 1;
                    }))
                    .then(ClientCommands.literal("auto").executes(ctx -> {
                        WebUi.setForceVanilla(false);
                        ctx.getSource().sendFeedback(Component.literal(
                                "Web UI のバックエンド選択を自動に戻しました。"));
                        ctx.getSource().sendFeedback(Component.literal(WebUi.statusText()));
                        return 1;
                    })));
        });
    }
}
