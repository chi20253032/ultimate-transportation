package dev.ut.client;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Another mod may already dress the whole game in Ore UI. Two of them on one button draw it twice and swap each
 * other's title screens, so this mod's own Ore UI steps aside for it.
 */
public final class ForeignOreUi {
    private static final boolean PRESENT = FabricLoader.getInstance().getAllMods().stream()
            .map(mod -> mod.getMetadata().getId().replaceAll("[-_ ]", ""))
            .anyMatch(id -> id.contains("oreui"));

    private ForeignOreUi() {
    }

    public static boolean present() {
        return PRESENT;
    }
}
