package dev.ut.block;

import dev.ut.UltimateTransportation;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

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

    /** Creative-mode item group holding every UT block and item (item 14). */
    public static ItemGroup ITEM_GROUP;

    private static boolean registered;

    public static void register() {
        if (registered) return;
        registered = true;
        ROAD_BLOCK = registerBlock(ROAD_ID);
        PARKING_BLOCK = registerBlock(PARKING_ID);
        CHARGER_BLOCK = registerBlock(CHARGER_ID);
        RegistryKey<Item> keyKey = RegistryKey.of(RegistryKeys.ITEM, KEY_ID);
        VEHICLE_KEY = Registry.register(Registries.ITEM, KEY_ID,
                new Item(new Item.Settings().registryKey(keyKey).maxCount(1)));
        // Item 14: until now the blocks and the key existed but appeared
        // in no creative tab, so they could only be obtained via /give.
        // They now live in a dedicated UT creative tab.
        ITEM_GROUP = Registry.register(Registries.ITEM_GROUP,
                UltimateTransportation.id("main"),
                FabricItemGroup.builder()
                        .displayName(Text.translatable("itemGroup.ultimate_transportation.main"))
                        .icon(() -> new ItemStack(ROAD_BLOCK))
                        .entries((displayContext, entries) -> {
                            entries.add(ROAD_BLOCK);
                            entries.add(PARKING_BLOCK);
                            // Legacy charger: the parking block charges
                            // by itself since the session-3 merge, but
                            // the charger stays registered and listed
                            // so pre-merge worlds lose nothing.
                            entries.add(CHARGER_BLOCK);
                            entries.add(VEHICLE_KEY);
                            // Improvement session 2, team C: the smartphone
                            // joins the same tab. The lambda runs lazily
                            // (when the creative inventory is built), after
                            // PhoneItems.register() has assigned the field.
                            entries.add(dev.ut.phone.PhoneItems.SMARTPHONE);
                        })
                        .build());
        UltimateTransportation.LOGGER.info("[UT] Registered road/parking/charger blocks and vehicle key item");
    }

    private static Block registerBlock(Identifier id) {
        RegistryKey<Block> blockKey = RegistryKey.of(RegistryKeys.BLOCK, id);
        Block block = Registry.register(Registries.BLOCK, id, new Block(
                AbstractBlock.Settings.create().registryKey(blockKey).strength(1.5f, 6.0f)));
        RegistryKey<Item> itemKey = RegistryKey.of(RegistryKeys.ITEM, id);
        Registry.register(Registries.ITEM, id,
                new BlockItem(block, new Item.Settings().registryKey(itemKey)));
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
    public static boolean chargerWithinRange(ServerWorld world, BlockPos parkingPos) {
        for (int dx = -CHARGER_RANGE; dx <= CHARGER_RANGE; dx++) {
            for (int dz = -CHARGER_RANGE; dz <= CHARGER_RANGE; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (world.getBlockState(parkingPos.add(dx, dy, dz)).isOf(CHARGER_BLOCK)) {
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
    public static boolean isChargingSpot(ServerWorld world, BlockPos parkingPos) {
        if (world.getBlockState(parkingPos).isOf(PARKING_BLOCK)) return true;
        return chargerWithinRange(world, parkingPos);
    }

    // ------------------------------------------------------------------
    // Vehicle key helpers
    // ------------------------------------------------------------------

    /** Create a key item stack bound to the given vehicle. */
    public static ItemStack makeKey(UUID vehicleUuid, String definitionId) {
        ItemStack stack = new ItemStack(VEHICLE_KEY);
        NbtCompound nbt = new NbtCompound();
        nbt.putString("ut_vehicle", vehicleUuid.toString());
        nbt.putString("ut_vehicle_def", definitionId);
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
        stack.set(DataComponentTypes.CUSTOM_NAME,
                Text.literal("車両キー (" + definitionId.replace("ut:", "") + ")"));
        return stack;
    }

    /** The vehicle UUID a stack is a key for, or null if it is not a key. */
    public static UUID keyVehicle(ItemStack stack) {
        if (stack == null || !stack.isOf(VEHICLE_KEY)) return null;
        NbtComponent data = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (data == null) return null;
        NbtCompound nbt = data.copyNbt();
        if (!nbt.contains("ut_vehicle")) return null;
        try {
            return UUID.fromString(nbt.getString("ut_vehicle", ""));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** True when the player's inventory holds the key for this vehicle. */
    public static boolean hasKey(ServerPlayerEntity player, UUID vehicleUuid) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.size(); i++) {
            if (vehicleUuid.equals(keyVehicle(inventory.getStack(i)))) return true;
        }
        return false;
    }
}
