package dev.ut.vehicle;

import dev.ut.UltimateTransportation;
import dev.ut.block.UtBlocks;
import dev.ut.command.LineCommands;
import dev.ut.command.UtAdmin;
import dev.ut.infra.InfraManager;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A vehicle to carry and to put down: a click on the ground (a ferry: on the water, a train: on a track) places it,
 * and a click with the player sneaking picks it up again. The vehicle itself stays a plain object of data.
 */
public final class VehicleItem extends Item {
    /** The items in the order of the creative tab, by the vehicle they place. */
    public static final Map<String, VehicleItem> ALL = new LinkedHashMap<>();
    /** The kind of train (see LineCommands.TRAINS) an item puts on a track. */
    private static final Map<String, String> TRAINS = Map.of("ut:commuter_train_front", "commuter", "ut:shinkansen_front", "shinkansen",
            "ut:express_front", "express", "ut:maglev_shinkansen", "maglev", "ut:tram", "tram");
    private static final Map<UUID, Picked> PICKED = new HashMap<>();

    private record Picked(UUID vehicle, long at) {
    }

    private final String definition;

    private VehicleItem(Properties properties, String definition) {
        super(properties);
        this.definition = definition;
    }

    public static void register() {
        for (String[] kind : new String[][]{{"city_car", "city_car"}, {"city_bus", "city_bus"}, {"freight_truck", "freight_truck"},
                {"small_plane", "small_plane"}, {"helicopter", "helicopter"}, {"ferry", "ferry"}, {"commuter_train", "commuter_train_front"},
                {"shinkansen", "shinkansen_front"}, {"panorama_express", "express_front"}, {"maglev", "maglev_shinkansen"}, {"tram", "tram"}}) {
            Identifier id = UltimateTransportation.id(kind[0]);
            VehicleItem item = new VehicleItem(new Properties().setId(ResourceKey.create(Registries.ITEM, id)).stacksTo(1), "ut:" + kind[1]);
            ALL.put(item.definition, Registry.register(BuiltInRegistries.ITEM, id, item));
        }
    }

    @Override
    public InteractionResult use(Level level, Player user, InteractionHand hand) {
        VehicleDefinition def = user instanceof ServerPlayer ? VehicleManager.INSTANCE.definition(definition) : null;
        if (!(user instanceof ServerPlayer player) || def == null) return InteractionResult.SUCCESS;
        if (VehicleManager.INSTANCE.vehicleAboard(player.getUUID()) != null) return InteractionResult.PASS;
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.ANY);
        if (hit.getType() != HitResult.Type.BLOCK) return InteractionResult.PASS;
        String refusal = place(player, def, hit, player.getItemInHand(hand));
        player.sendOverlayMessage(Component.literal(refusal != null ? refusal
                : Names.of(definition) + "を置きました。右クリックでドアが開き、もう一度で乗れます。しゃがんで右クリックで片づけます。"));
        return InteractionResult.SUCCESS;
    }

    private String place(ServerPlayer player, VehicleDefinition def, BlockHitResult hit, ItemStack stack) {
        Level level = player.level();
        String train = TRAINS.get(definition);
        if (train != null) {
            InfraManager.Spot spot = level.dimension() == Level.OVERWORLD ? InfraManager.INSTANCE.spotNear(hit.getLocation(), 6) : null;
            if (spot == null) return "電車は線路に置きます。先に「線路づくり」で線路を敷いてください。";
            VehicleState first = InfraManager.INSTANCE.startTrain(spot.lineId(), LineCommands.cars(train, 3), ((ServerPlayer) player).level().getServer());
            if (first == null) return "「" + spot.lineName() + "」の駅がどこもふさがっています。電車が動いてからもう一度置いてください。";
            stack.consume(1, player);
            return "「" + spot.lineName() + "」で" + Names.of(definition).replaceFirst("（.*", "") + "が走りはじめました。";
        }
        boolean water = level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER);
        if ("water".equals(def.category()) != water) return water ? "水の上には置けません。" : "船は水の上に置いてください。";
        float yaw = Math.round(player.getYRot() / 15f) * 15f;
        double rad = Math.toRadians(yaw), ahead = Math.max(0, def.length() / 2 - 1.5);
        Vec3 at = hit.getLocation();
        if (!water && hit.getDirection() != Direction.UP) {
            // Beside a wall: on the ground in front of it.
            at = Vec3.atBottomCenterOf(hit.getBlockPos().relative(hit.getDirection()));
        }
        at = at.add(-Math.sin(rad) * ahead, 0, Math.cos(rad) * ahead);
        VehicleState v = VehicleManager.INSTANCE.place(definition, level, at, yaw);
        if (v == null) return "ここは狭くて置けません。長さ " + Mth.ceil(def.length()) + " m、幅 " + Mth.ceil(def.width()) + " m の場所が必要です。";
        if ("road".equals(def.category())) {
            v.locked = true;
            ItemStack key = UtBlocks.makeKey(v.uuid, definition);
            if (!player.getInventory().add(key)) player.drop(key, false, Prediction.SERVER_ONLY);
        }
        stack.consume(1, player);
        return null;
    }

    /** A click on a vehicle with the player sneaking: the first one asks, the second one within 4 s picks it up. */
    public static String pickUp(ServerPlayer player, VehicleState v) {
        VehicleState head = VehicleManager.INSTANCE.consistHead(v);
        String name = Names.of(head).replaceFirst("（.*", "");
        if (head.locked && !UtBlocks.hasKey(player, head.uuid)) return "施錠されています。片づけるには車両キーが必要です。";
        Picked last = PICKED.remove(player.getUUID());
        long now = System.currentTimeMillis();
        if (last == null || !last.vehicle.equals(head.uuid) || now - last.at > 4000) {
            PICKED.put(player.getUUID(), new Picked(head.uuid, now));
            return "もう一度しゃがんで右クリックすると、" + name + "を片づけます。";
        }
        List<VehicleState> cars = VehicleManager.INSTANCE.trainOf(head);
        UtAdmin.RemoveOutcome out = cars.size() > 1 ? UtAdmin.removeConsist(head) : UtAdmin.removeSafely(head);
        if (!out.ok()) return out.message();
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (head.uuid.equals(UtBlocks.keyVehicle(inventory.getItem(i)))) inventory.setItem(i, ItemStack.EMPTY);
        }
        VehicleItem item = ALL.get(head.definitionId);
        if (item != null && !player.hasInfiniteMaterials()) {
            ItemStack stack = new ItemStack(item);
            if (!inventory.add(stack)) player.drop(stack, false, Prediction.SERVER_ONLY);
        }
        return name + "を片づけました。";
    }
}
