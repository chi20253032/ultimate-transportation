package dev.ut.gametest;

import dev.ut.client.ClientVehicleStore;
import dev.ut.client.oreui.OreUi;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.MixinEnvironment;
import java.util.List;

/** Starts the real game, lets every vehicle stand in a world, looks at it and at the screens, and takes pictures. */
public final class UtClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1280, 720);
        MixinEnvironment.getCurrentEnvironment().audit();
        context.takeScreenshot("title");
        try (TestSingleplayerContext world = context.worldBuilder()
                .adjustSettings(it -> it.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE)).create()) {
            world.getConnection().waitForChunksRender();
            everyVehicle(context, world);
            screens(context, world);
        }
    }

    private static void run(TestSingleplayerContext world, String command) {
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
        });
    }

    private static void everyVehicle(ClientGameTestContext context, TestSingleplayerContext world) {
        List<String> ids = VehicleDefinition.builtins().stream().map(VehicleDefinition::id).toList();
        for (int i = 0; i < ids.size(); i++) {
            run(world, "tp @s %d -60 0 0 0".formatted(i * 30));
            context.waitTicks(3);
            run(world, "ut spawn " + ids.get(i));
        }
        context.waitTicks(20);
        int there = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().size());
        check(there == ids.size(), "vehicles on the server: " + there + " of " + ids.size());
        int seen = context.computeOnClient(client -> ClientVehicleStore.INSTANCE.all().size());
        check(seen > 0, "the client sees no vehicle");
        for (int i = 0; i < ids.size(); i++) {
            run(world, "tp @s %d -56 -8 25 18".formatted(i * 30 + 7));
            context.waitTicks(12);
            context.takeScreenshot("vehicle_" + ids.get(i).replace(':', '_'));
        }
    }

    private static void screens(ClientGameTestContext context, TestSingleplayerContext world) {
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitTicks(5);
        context.takeScreenshot("inventory");
        context.setScreen(() -> null);
        context.runOnClient(client -> OreUi.setEnabled(true));
        context.waitTicks(3);
        context.takeScreenshot("ore_hud");
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitTicks(5);
        context.takeScreenshot("ore_inventory");
        context.setScreen(() -> null);
        context.runOnClient(client -> client.gui.setPauseScreen(false, false));
        context.waitTicks(5);
        context.takeScreenshot("ore_pause");
        context.setScreen(() -> null);
        context.runOnClient(client -> OreUi.setEnabled(false));
        context.setScreen(() -> new dev.ut.client.screen.UtSettingsScreen(null));
        context.waitTicks(3);
        context.takeScreenshot("settings");
        context.setScreen(() -> null);
        run(world, "ut phone");
        context.waitTicks(3);
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(40);
        context.takeScreenshot("phone");
        context.setScreen(() -> null);
    }

    static void check(boolean fine, String otherwise) {
        if (!fine) throw new AssertionError(otherwise);
    }
}
