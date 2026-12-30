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
import net.minecraft.world.phys.Vec3;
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
            ownLine(context, world);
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

    /** Lays a line over flat land and a dip, runs a train of four on it, and watches it for a while. */
    private static void ownLine(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> client.options.hideGui = true);
        run(world, "tp @s 0 -40 200 0 60");
        context.waitTicks(20);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            double[][] clicks = {{0, -60, 220, 1}, {60, -60, 220, 0}, {110, -54, 250, 0}, {120, -50, 310, 1}, {80, -56, 370, 0}, {10, -60, 390, 1}};
            for (double[] c : clicks) dev.ut.infra.TrackDrafts.INSTANCE.click(player, new Vec3(c[0] + 0.5, c[1], c[2] + 0.5), c[3] > 0);
        });
        context.waitTicks(10);
        run(world, "tp @s 60 -30 190 0 35");
        context.waitTicks(20);
        context.takeScreenshot("line_laying");
        run(world, "ut line finish");
        run(world, "ut line train 1 commuter 4");
        context.waitTicks(30);
        context.takeScreenshot("line_done");
        run(world, "tp @s 14 -57 212 -35 8");
        context.waitTicks(10);
        context.takeScreenshot("line_station");
        String before = train(world);
        context.waitTicks(260);
        String after = train(world);
        check(!before.equals(after), "the train did not leave: " + before);
        run(world, "tp @s 130 -52 262 90 5");
        context.waitTicks(60);
        context.takeScreenshot("line_viaduct");
        for (int i = 0; i < 30; i++) {
            context.waitTicks(20);
            gaps(world);
        }
        run(world, "tp @s 105 -46 300 -60 12");
        context.waitTicks(10);
        context.takeScreenshot("line_second_station");
        context.setScreen(() -> new dev.ut.client.screen.LinesScreen());
        context.waitTicks(3);
        context.takeScreenshot("line_screen");
        context.setScreen(() -> null);
        // What was saved comes back the same.
        String saved = world.getServer().computeOnServer(server -> {
            net.minecraft.nbt.CompoundTag nbt = dev.ut.infra.InfraManager.INSTANCE.toNbt();
            return dev.ut.infra.OwnLine.fromNbt(nbt.getListOrEmpty("ownLines").getCompoundOrEmpty(0))
                    .equals(dev.ut.infra.InfraManager.INSTANCE.ownLines().getFirst()) ? "" : nbt.toString();
        });
        check(saved.isEmpty(), "the line is not saved as it is: " + saved);
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        context.waitTicks(5);
        int left = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().size() + dev.ut.infra.InfraManager.INSTANCE.ownLines().size());
        check(left == 0, "the line and its train are gone: " + left);
    }

    private static String train(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().stream().map(v -> "%.0f %.0f %.0f".formatted(v.position.x, v.position.y, v.position.z)).toList().toString());
    }

    /** The cars stay coupled: neighbours are a car's length apart, wherever the train is. */
    private static void gaps(TestSingleplayerContext world) {
        String wrong = world.getServer().computeOnServer(server -> {
            var cars = VehicleManager.INSTANCE.trainOf(VehicleManager.INSTANCE.consistHead(VehicleManager.INSTANCE.all().iterator().next()));
            for (int i = 1; i < cars.size(); i++) {
                double d = cars.get(i).position.distanceTo(cars.get(i - 1).position);
                if (d < 18 || d > 21.5) return "cars " + (i - 1) + " and " + i + " are " + d + " m apart";
            }
            return cars.size() == 4 ? "" : cars.size() + " cars";
        });
        check(wrong.isEmpty(), wrong);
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
            run(world, "tp @s %d -56 -11 28 14".formatted(i * 30 + 12));
            context.waitTicks(12);
            context.takeScreenshot("vehicle_" + ids.get(i).replace(':', '_'));
        }
    }

    private static void screens(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> client.options.hideGui = false);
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
        run(world, "clear @s");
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
