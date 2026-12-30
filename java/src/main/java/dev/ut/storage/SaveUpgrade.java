package dev.ut.storage;

import dev.ut.UltimateTransportation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Takes the mod's data of a world last played before 26.4 along: vehicles, lines, chests and messages were kept in
 * data/ultimate_transportation_NAME.dat, the game now looks in the dimension's folder. The old files stay where
 * they are; nothing that was saved since is replaced.
 */
public final class SaveUpgrade {
    private static final String[] NAMES = {"infra", "sns", "vehicles", "messages", "vehicle_chests"};

    private SaveUpgrade() {
    }

    public static void run(MinecraftServer server) {
        try {
            int taken = run(server.getWorldPath(LevelResource.ROOT));
            if (taken > 0) UltimateTransportation.LOGGER.info("[UT] Took {} files of an older world along", taken);
        } catch (IOException e) {
            UltimateTransportation.LOGGER.error("[UT] The data of the older world could not be taken along", e);
        }
    }

    public static int run(Path world) throws IOException {
        Path home = world.resolve("dimensions/minecraft/overworld/data");
        int taken = 0;
        for (String name : NAMES) {
            Path to = home.resolve("ultimate_transportation").resolve(name + ".dat");
            if (Files.exists(to)) continue;
            for (Path place : new Path[]{home, world.resolve("data")}) {
                Path from = place.resolve("ultimate_transportation_" + name + ".dat");
                if (!Files.isRegularFile(from)) continue;
                Files.createDirectories(to.getParent());
                Files.copy(from, to);
                taken++;
                break;
            }
        }
        return taken;
    }
}
