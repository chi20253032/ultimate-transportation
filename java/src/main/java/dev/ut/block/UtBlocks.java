package dev.ut.block;

import dev.ut.UltimateTransportation;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import java.util.UUID;

/**
 * Blocks and items added by this mod (session: road autopilot / EV / key).
 *
 * These are ordinary registered blocks and one item — NOT entities of any
 * kind. None of them uses a block entity either: road / parking / charger
 * blocks are stateless markers that the server recognises by block type
 * when scanning the world, and the vehicle key is a plain item whose
 * binding lives in its CUSTOM_DATA component.
 *
 *  - road_block:    asphalt block. Road vehicles' autopilot treats a
 *                   connected run of these as the road network.
 *  - parking_block: marks a parking spot AND charges (improvement
 *                   session 3 merge): a road vehicle whose autopilot
 *                   destination is a parking block aligns and stops on
 *                   it, and a stopped road EV standing on it recharges
 *                   with no other equipment. Parking + charging are
 *                   complete in this single block; the canonical rule
 *                   lives in {@link #isChargingSpot}.
 *  - charger_block: LEGACY EV charger, kept registered so worlds built
 *                   before the merge keep working exactly as before (a
 *                   missing registration would silently delete placed
 *                   blocks). A charger within 2 blocks of a parking
 *                   block still marks that spot as a charging spot —
 *                   it is simply no longer required, because the
 *                   parking block charges by itself now.
 *  - vehicle_key:   item bound to one road vehicle (UUID in custom data).
 *                   A locked vehicle can only be driven by a player whose
 *                   inventory holds its key.
 */
public final class UtBlocks {
    private UtBlocks() {
    }

    public static final Identifier ROAD_ID = UltimateTransportation.id("road_block");
    public static final Identifier PARKING_ID = UltimateTransportation.id("parking_block");
    public static final Identifier CHARGER_ID = UltimateTransportation.id("charger_block");
    public static final Identifier KEY_ID = UltimateTransportation.id("vehicle_key");

    public static Block ROAD_BLOCK;
    public static Block PARKING_BLOCK;
    public static Block CHARGER_BLOCK;
    public static Item VEHICLE_KEY;
    /** Lays rail lines (see TrackTool). */
    public static Item TRACK_TOOL;
    public static Item LEVEL_CROSSING;
    public static Item TRAFFIC_LIGHT;

    /** Creative-mode item group holding every UT block and item (item 14). */
    public static CreativeModeTab ITEM_GROUP;

    private static boolean registered;

    public static void register() {
        if (registered) return;
        registered = true;
        ROAD_BLOCK = registerBlock(ROAD_ID);
        PARKING_BLOCK = registerBlock(PARKING_ID);
        CHARGER_BLOCK = registerBlock(CHARGER_ID);
        ResourceKey<Item> keyKey = ResourceKey.create(Registries.ITEM, KEY_ID);
        VEHICLE_KEY = Registry.register(BuiltInRegistries.ITEM, KEY_ID,
                new Item(new Item.Properties().setId(keyKey).stacksTo(1)));
        Identifier toolId = UltimateTransportation.id("track_tool");
        TRACK_TOOL = Registry.register(BuiltInRegistries.ITEM, toolId, new dev.ut.infra.TrackTool(
                new Item.Properties().setId(ResourceKey.create(Registries.ITEM, toolId)).stacksTo(1)));
        Identifier crossingId = UltimateTransportation.id("level_crossing"), lightId = UltimateTransportation.id("traffic_light");
        LEVEL_CROSSING = Registry.register(BuiltInRegistries.ITEM, crossingId, new dev.ut.infra.RoadsideItem(
                new Item.Properties().setId(ResourceKey.create(Registries.ITEM, crossingId)), true));
        TRAFFIC_LIGHT = Registry.register(BuiltInRegistries.ITEM, lightId, new dev.ut.infra.RoadsideItem(
                new Item.Properties().setId(ResourceKey.create(Registries.ITEM, lightId)), false));
        dev.ut.vehicle.VehicleItem.register();
        // Item 14: until now the blocks and the key existed but appeared
        // in no creative tab, so they could only be obtained via /give.
        // They now live in a dedicated UT creative tab.
        ITEM_GROUP = Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,
                UltimateTransportation.id("main"),
                FabricCreativeModeTab.builder()
                        .title(Component.translatable("itemGroup.ultimate_transportation.main"))
                        .icon(() -> new ItemStack(ROAD_BLOCK))
                        .displayItems((displayContext, entries) -> {
                            entries.accept(ROAD_BLOCK);
                            entries.accept(PARKING_BLOCK);
                            // Legacy charger: the parking block charges
                            // by itself since the session-3 merge, but
                            // the charger stays registered and listed
                            // so pre-merge worlds lose nothing.
                            entries.accept(CHARGER_BLOCK);
                            dev.ut.vehicle.VehicleItem.ALL.values().forEach(entries::accept);
                            entries.accept(VEHICLE_KEY);
                            entries.accept(TRACK_TOOL);
                            entries.accept(LEVEL_CROSSING);
                            entries.accept(TRAFFIC_LIGHT);
                            // Improvement session 2, team C: the smartphone
                            // joins the same tab. The lambda runs lazily
                            // (when the creative inventory is built), after
                            // PhoneItems.register() has assigned the field.
                            entries.accept(dev.ut.phone.PhoneItems.SMARTPHONE);
                        })
                        .build());
        UltimateTransportation.LOGGER.info("[UT] Registered road/parking/charger blocks and vehicle key item");
    }

    private static Block registerBlock(Identifier id) {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, id, new Block(
                BlockBehaviour.Properties.of().setId(blockKey).strength(1.5f, 6.0f)));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(BuiltInRegistries.ITEM, id,
                new BlockItem(block, new Item.Properties().setId(itemKey)));
        return block;
    }

    // ------------------------------------------------------------------
    // Charging rule (canonical — improvement session 3 block merge)
    // ------------------------------------------------------------------

    /** Horizontal distance (blocks) from a parking block to a legacy charger that still counts. */
    public static final int CHARGER_RANGE = 2;

    /**
     * True when a legacy charger block sits within {@link #CHARGER_RANGE}
     * blocks of the given position horizontally (one block of vertical
     * tolerance). This is the pre-merge charging rule, kept intact so
     * existing parking + charger setups behave exactly as before.
     */
    public static boolean chargerWithinRange(ServerLevel world, BlockPos parkingPos) {
        for (int dx = -CHARGER_RANGE; dx <= CHARGER_RANGE; dx++) {
            for (int dz = -CHARGER_RANGE; dz <= CHARGER_RANGE; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (world.getBlockState(parkingPos.offset(dx, dy, dz)).is(CHARGER_BLOCK)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * The merged charging rule, and the single definition every caller
     * (EV charging, parking assist spot choice, taxi "充電スポット"
     * labels, taxi return targets) must share: a parking block IS a
     * charging spot by itself — parking and charging complete in one
     * block. A legacy charger block within range also marks the spot,
     * which keeps pre-merge worlds charging identically (their parking
     * blocks are charging spots under both clauses anyway).
     */
    public static boolean isChargingSpot(ServerLevel world, BlockPos parkingPos) {
        if (world.getBlockState(parkingPos).is(PARKING_BLOCK)) return true;
        return chargerWithinRange(world, parkingPos);
    }

    // ------------------------------------------------------------------
    // Vehicle key helpers
    // ------------------------------------------------------------------

    /** Create a key item stack bound to the given vehicle. */
    public static ItemStack makeKey(UUID vehicleUuid, String definitionId) {
        ItemStack stack = new ItemStack(VEHICLE_KEY);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("ut_vehicle", vehicleUuid.toString());
        nbt.putString("ut_vehicle_def", definitionId);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        stack.set(DataComponents.CUSTOM_NAME,
                Component.literal("車両キー（" + dev.ut.vehicle.Names.of(definitionId) + "）"));
        return stack;
    }

    /** The vehicle UUID a stack is a key for, or null if it is not a key. */
    public static UUID keyVehicle(ItemStack stack) {
        if (stack == null || !stack.is(VEHICLE_KEY)) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag nbt = data.copyTag();
        if (!nbt.contains("ut_vehicle")) return null;
        try {
            return UUID.fromString(nbt.getStringOr("ut_vehicle", ""));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** True when the player's inventory holds the key for this vehicle. */
    public static boolean hasKey(ServerPlayer player, UUID vehicleUuid) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (vehicleUuid.equals(keyVehicle(inventory.getItem(i)))) return true;
        }
        return false;
    }
}
