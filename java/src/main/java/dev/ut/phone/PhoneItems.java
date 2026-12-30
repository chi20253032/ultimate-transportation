package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

/**
 * The smartphone item (improvement session 2, team C).
 *
 * A plain registered item — NOT an entity of any kind. Right-clicking it
 * (handled client-side in {@code PhoneClient}) asks the server for the
 * phone data payload and opens the phone screen; every action on that
 * screen is a server-bound payload, so the same flow works in
 * multiplayer. Registered here, in its own class; the item joins the
 * UT creative tab through one added line in {@code UtBlocks}' group
 * builder (the same vanilla entries callback the blocks and the key
 * use). An earlier version used Fabric's ItemGroupEvents instead,
 * which crashed the client with NoSuchMethodError when the creative
 * inventory opened in this build environment — found and fixed during
 * in-world verification.
 */
public final class PhoneItems {
    private PhoneItems() {
    }

    public static final Identifier PHONE_ID = UltimateTransportation.id("smartphone");

    public static Item SMARTPHONE;

    private static boolean registered;

    public static void register() {
        if (registered) return;
        registered = true;
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, PHONE_ID);
        SMARTPHONE = Registry.register(BuiltInRegistries.ITEM, PHONE_ID,
                new Item(new Item.Properties().setId(key).stacksTo(1)));
        UltimateTransportation.LOGGER.info("[UT] Registered smartphone item");
    }
}
