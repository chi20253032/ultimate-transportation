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
            run(world, "time set 5000");
            run(world, "gamerule minecraft:advance_time false");
            ownLine(context, world);
            road(context, world);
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
        context.runOnClient(client -> client.gui.hud.toggle());
        run(world, "tp @s 0 -40 200 facing 60 -60 240");
        context.waitTicks(20);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            double[][] clicks = {{0, -60, 220, 1}, {60, -60, 220, 0}, {110, -54, 250, 0}, {120, -50, 310, 1}, {80, -56, 370, 0}, {10, -60, 390, 1}};
            for (double[] c : clicks) dev.ut.infra.TrackDrafts.INSTANCE.click(player, new Vec3(c[0] + 0.5, c[1], c[2] + 0.5), c[3] > 0);
        });
        context.waitTicks(10);
        run(world, "tp @s 40 -36 180 facing 80 -56 270");
        context.waitTicks(20);
        context.takeScreenshot("line_laying");
        run(world, "ut line finish");
        run(world, "ut line train 1 commuter 4");
        context.waitTicks(30);
        context.takeScreenshot("line_done");
        run(world, "tp @s 24 -56 209 facing 46 -58 222");
        context.waitTicks(10);
        context.takeScreenshot("line_station");
        String before = train(world);
        context.waitTicks(260);
        String after = train(world);
        check(!before.equals(after), "the train did not leave: " + before);
        run(world, "tp @s 150 -46 250 facing 112 -52 280");
        context.waitTicks(60);
        context.takeScreenshot("line_viaduct");
        for (int i = 0; i < 30; i++) {
            context.waitTicks(20);
            gaps(world);
        }
        run(world, "tp @s 100 -44 330 facing 122 -49 308");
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
        // The last car looks back, and the whole train changes its paint and its signs together.
        run(world, "tp @s 24 -57 211 facing 46 -58 222");
        context.waitTicks(3);
        String far = awaitStop(context, world);
        check(!far.isEmpty(), "the train reaches a stop");
        run(world, "ut line train 1 express 3");
        context.waitTicks(20);
        context.takeScreenshot("line_two_trains");
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        context.waitTicks(5);
        int left = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().size() + dev.ut.infra.InfraManager.INSTANCE.ownLines().size());
        check(left == 0, "the line and its train are gone: " + left);
    }

    /** Waits until the first train stands with open doors somewhere, at most 40 seconds. */
    private static String awaitStop(ClientGameTestContext context, TestSingleplayerContext world) {
        for (int i = 0; i < 40; i++) {
            String at = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().stream()
                    .filter(v -> v.speed == 0 && v.doorsOpen).map(v -> v.position.toString()).findFirst().orElse(""));
            if (!at.isEmpty()) return at;
            context.waitTicks(20);
        }
        return "";
    }

    /** A junction with lights and a crossing: a car drives itself along the road and waits where it has to. */
    private static void road(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "fill 0 -61 600 160 -61 604 ultimate_transportation:road_block");
        run(world, "fill 60 -61 560 64 -61 640 ultimate_transportation:road_block");
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            for (double[] c : new double[][]{{110, -60, 540}, {110, -60, 602}, {110, -60, 670}}) {
                dev.ut.infra.TrackDrafts.INSTANCE.click(player, new Vec3(c[0] + 0.5, c[1], c[2] + 0.5), false);
            }
        });
        run(world, "ut line finish");
        run(world, "tp @s 0 -60 602 -90 0");
        context.waitTicks(20);
        String made = world.getServer().computeOnServer(server -> {
            var side = dev.ut.infra.Roadside.INSTANCE;
            side.clickCrossing(new Vec3(110.5, -60, 602.5), false);
            // A light for each way into the junction, on the left before it.
            side.clickLight(new Vec3(57.5, -60, 599.5), 90, false);
            side.clickLight(new Vec3(67.5, -60, 605.5), 270, false);
            side.clickLight(new Vec3(59.5, -60, 607.5), 0, false);
            side.clickLight(new Vec3(65.5, -60, 597.5), 180, false);
            ServerPlayer player = world.getConnection().getServerPlayer();
            var car = VehicleManager.INSTANCE.spawn("ut:city_car", new Vec3(4, -60, 602.5), -90);
            VehicleManager.INSTANCE.board(player, car, 0);
            return side.crossings() + " " + side.lights() + " " + dev.ut.road.RoadDriveManager.INSTANCE.startDrive(server, player, car,
                    new dev.ut.road.RoadDriveManager.Destination("端", new Vec3(150, -60, 602.5), false, false));
        });
        check(made.startsWith("1 4 自動運転を開始"), "a car on its way past a crossing and four lights: " + made);
        run(world, "ut line train 1 tram");
        int waitedForLight = 0, waitedForTrain = 0;
        boolean crossedClosed = false, ranRed = false, pictured = false, picturedLight = false;
        double before = 4;
        for (int i = 0; i < 900; i++) {
            context.waitTicks(2);
            double[] now = world.getServer().computeOnServer(server -> {
                var car = VehicleManager.INSTANCE.all().stream().filter(v -> v.definitionId.equals("ut:city_car")).findFirst().orElseThrow();
                var side = dev.ut.infra.Roadside.INSTANCE;
                return new double[]{car.position.x, car.speed, side.crossingEntries().getFirst().closed() ? 1 : 0, side.lightEntries().getFirst().aspect()};
            });
            double front = now[0] + 2.2;
            if (now[1] < 0.1 && front < 58) waitedForLight++;
            if (now[1] < 0.1 && front > 95 && front < 110) waitedForTrain++;
            if (before + 2.2 < 57.5 && front >= 57.5 && now[3] == 2) ranRed = true;
            if (before + 2.2 < 106.8 && front >= 106.8 && now[2] == 1) crossedClosed = true;
            if (!picturedLight && waitedForLight > 5) {
                picturedLight = true;
                context.takeScreenshot("road_red_light");
            }
            if (!pictured && waitedForTrain > 40) {
                pictured = true;
                context.takeScreenshot("road_crossing");
            }
            before = now[0];
            if (now[0] > 146) break;
        }
        check(before > 146, "the car arrives, not only to " + before);
        check(!ranRed, "the car ran the red light");
        check(!crossedClosed, "the car drove into the closed crossing");
        System.out.println("UTTEST waited " + waitedForLight + " for the light and " + waitedForTrain + " for the train");
        run(world, "ut leave");
        for (String[] view : new String[][]{{"road_crossing_near", "104 -57 594 facing 111 -58 603"}, {"road_junction", "44 -53 590 facing 62 -57 602"}}) {
            run(world, "tp @s " + view[1]);
            context.waitTicks(15);
            context.takeScreenshot(view[0]);
        }
        // The ride goes on after leaving and coming back.
        String back = world.getServer().computeOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            var car = VehicleManager.INSTANCE.all().stream().filter(v -> v.definitionId.equals("ut:city_car")).findFirst().orElseThrow();
            VehicleManager.INSTANCE.board(player, car, 0);
            dev.ut.road.RoadDriveManager.INSTANCE.startDrive(server, player, car,
                    new dev.ut.road.RoadDriveManager.Destination("始まり", new Vec3(80, -60, 602.5), false, false));
            dev.ut.vehicle.RideMemory.leave(player);
            VehicleManager.INSTANCE.disembark(player);
            dev.ut.road.RoadDriveManager.INSTANCE.cancel(car.uuid, true);
            dev.ut.vehicle.RideMemory.join(server, player);
            return car.riders.containsKey(player.getUUID()) + " " + dev.ut.road.RoadDriveManager.INSTANCE.isDriving(car.uuid);
        });
        check(back.equals("true true"), "back in the seat and driving on: " + back);
        run(world, "ut leave");
        // Paint, words on the signs.
        run(world, "tp @s 200 -60 602 -90 0");
        run(world, "ut spawn ut:city_bus");
        run(world, "ut paint 紫");
        run(world, "ut sign 動物園 ゆき");
        run(world, "tp @s 206 -58 613 facing 201 -59 606");
        context.waitTicks(15);
        context.takeScreenshot("road_bus");
        run(world, "time set 18000");
        context.waitTicks(10);
        context.takeScreenshot("road_bus_night");
        run(world, "time set 5000");
        world.getServer().runOnServer(server -> {
            for (var v : List.copyOf(VehicleManager.INSTANCE.all())) VehicleManager.INSTANCE.remove(v.uuid);
        });
        run(world, "ut line remove 1");
        context.waitTicks(5);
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
        context.runOnClient(client -> client.gui.hud.toggle());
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
