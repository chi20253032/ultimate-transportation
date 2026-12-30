package dev.ut.storage;

import dev.ut.block.UtBlocks;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.collection.DefaultedList;

import java.util.UUID;

/**
 * Server authority for the in-vehicle storage (improvement session 4,
 * team C): payload registration, the open request with its validation,
 * and the once-a-second reconciler that drops a removed vehicle's
 * stored items where the vehicle last was.
 *
 * Access rule (identical spirit to boarding): the player must be
 * riding the vehicle — any seat, seated or standing inside — or
 * standing within reach of it, and a locked road vehicle refuses
 * anyone not holding its key. The same check runs again inside
 * {@link VehicleChestInventory#canPlayerUse} for as long as the
 * screen is open, so access cannot be kept by opening the screen and
 * walking away.
 */
public final class VehicleChestService {
    private VehicleChestService() {
    }

    /** Reach slack beyond the vehicle's half length, as for boarding. */
    private static final double REACH_SLACK = 8.0;

    private static int tickCounter;

    /** Payload type + receiver registration (called from the mod init). */
    public static void register() {
        PayloadTypeRegistry.playC2S().register(OpenVehicleChestPayload.ID, OpenVehicleChestPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(OpenVehicleChestPayload.ID, (payload, context) ->
                open(context.player(), payload.vehicleUuid()));
    }

    /** Drop runtime state (server stop / world switch). */
    public static void clear() {
        tickCounter = 0;
    }

    /**
     * Why {@code player} may not use {@code v}'s storage, or null when
     * access is allowed. Shared by the open request and the open
     * screen's per-tick re-validation.
     */
    static String accessRefusal(ServerPlayerEntity player, VehicleState v) {
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        if (def == null) return "車両データが見つかりません。";
        if (!VehicleManager.INSTANCE.isAboard(player, v)) {
            double maxDist = def.length() / 2.0 + REACH_SLACK;
            if (player.getEntityPos().distanceTo(v.position) > maxDist) {
                return "車両が遠すぎて収納を開けません。";
            }
        }
        // The boarding lock rule, verbatim: only road vehicles lock,
        // and the key must be bound to exactly this vehicle.
        if ("road".equals(def.category()) && v.locked
                && !UtBlocks.hasKey(player, v.uuid)) {
            return "施錠されています。対応する車両キーが必要です。";
        }
        return null;
    }

    /** Handle one open request (already on the server thread). */
    public static void open(ServerPlayerEntity player, String vehicleUuidText) {
        UUID uuid;
        try {
            uuid = UUID.fromString(vehicleUuidText);
        } catch (IllegalArgumentException e) {
            return;
        }
        VehicleState v = VehicleManager.INSTANCE.get(uuid);
        if (v == null) return;
        String refusal = accessRefusal(player, v);
        if (refusal != null) {
            player.sendMessage(Text.literal(refusal), true);
            return;
        }
        VehicleChestStore.notePosition(v.uuid, v.position);
        DefaultedList<ItemStack> stacks = VehicleChestStore.inventoryFor(v.uuid);
        VehicleChestInventory inventory = new VehicleChestInventory(v.uuid, stacks);
        player.openHandledScreen(new SimpleNamedScreenHandlerFactory(
                (syncId, playerInventory, p) -> new GenericContainerScreenHandler(
                        ScreenHandlerType.GENERIC_9X3, syncId, playerInventory, inventory, 3),
                Text.literal("車両収納（" + v.definitionId + "）")));
    }

    /**
     * Once a second: refresh the last known position of every vehicle
     * that has storage, and drop + forget the storage of any vehicle
     * that no longer exists (removed by command, admin action or any
     * other path — this watches the manager, so it does not matter
     * which one). Runs from the server tick; cheap (storage entries
     * only exist for vehicles whose chest was opened at least once).
     */
    public static void tick(MinecraftServer server) {
        if (++tickCounter % 20 != 0) return;
        for (UUID uuid : VehicleChestStore.knownVehicles()) {
            VehicleState v = VehicleManager.INSTANCE.get(uuid);
            if (v != null) {
                VehicleChestStore.notePosition(uuid, v.position);
            } else {
                VehicleChestStore.dropAndForget(server, uuid);
            }
        }
    }
}
