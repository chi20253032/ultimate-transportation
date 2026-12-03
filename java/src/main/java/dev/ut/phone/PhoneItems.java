package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;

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
        RegistryKey<Item> key = RegistryKey.of(RegistryKeys.ITEM, PHONE_ID);
        SMARTPHONE = Registry.register(Registries.ITEM, PHONE_ID,
                new Item(new Item.Settings().registryKey(key).maxCount(1)));
        UltimateTransportation.LOGGER.info("[UT] Registered smartphone item");
    }
}
