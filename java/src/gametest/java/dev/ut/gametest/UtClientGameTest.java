package dev.ut.gametest;

import dev.ut.client.ClientVehicleStore;
import dev.ut.client.oreui.OreUi;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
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
        String role = System.getenv("UT_ROLE");
        if (role != null) {
            TwoPlayers.play(context, role);
            return;
        }
        context.getInput().resizeWindow(1280, 720);
        MixinEnvironment.getCurrentEnvironment().audit();
        context.takeScreenshot("title");
        try (TestSingleplayerContext world = context.worldBuilder()
                .adjustSettings(it -> it.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE)).create()) {
            world.getConnection().waitForChunksRender();
            run(world, "time set 5000");
            run(world, "gamerule minecraft:advance_time false");
            ownLine(context, world);
            ringLine(context, world);
            branchLine(context, world);
            crossingLines(context, world);
            eight(context, world);
            otherWorlds(context, world);
            items(context, world);
            road(context, world);
            everyVehicle(context, world);
            many(context, world);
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
        // At night the lamps go on by themselves, and off again in the morning.
        run(world, "time set 18000");
        context.waitTicks(30);
        check(lamps(world), "the trains drive into the night with their lamps on");
        context.takeScreenshot("line_night");
        run(world, "tp @s 66 -58 213 facing 40 -58 221");
        context.waitTicks(10);
        context.takeScreenshot("line_night_ahead");
        run(world, "time set 5000");
        context.waitTicks(30);
        check(!lamps(world), "the lamps are off by day");
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        context.waitTicks(5);
        int left = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().size() + dev.ut.infra.InfraManager.INSTANCE.ownLines().size());
        check(left == 0, "the line and its train are gone: " + left);
        run(world, "tp @s 0 -57 210 facing 4 -61 216");
        context.waitTicks(20);
        context.takeScreenshot("line_gone");
        int items = world.getServer().computeOnServer(server -> server.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(-60, -64, 180, 160, 0, 420)).size());
        check(items == 0, "nothing falls off when a line is removed: " + items);
    }

    /** A line that closes: two trains run round it one behind the other, always the same way. */
    private static void ringLine(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s 40 -20 200 facing 40 -60 290");
        context.waitTicks(20);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            double[][] clicks = {{0, -60, 220, 1}, {80, -60, 220, 0}, {120, -60, 260, 0}, {120, -60, 320, 1}, {70, -60, 360, 0}, {0, -60, 360, 1},
                    {-40, -60, 320, 0}, {-40, -60, 260, 0}, {1, -60, 221, 0}};
            for (double[] c : clicks) dev.ut.infra.TrackDrafts.INSTANCE.click(player, new Vec3(c[0] + 0.5, c[1], c[2] + 0.5), c[3] > 0);
        });
        context.waitTicks(10);
        String made = world.getServer().computeOnServer(server -> {
            var lines = dev.ut.infra.InfraManager.INSTANCE.ownLines();
            return lines.size() + " " + (lines.isEmpty() ? "" : lines.getFirst().ring() + " " + lines.getFirst().nodes().size());
        });
        check(made.equals("1 true 8"), "the line closes to a ring: " + made);
        run(world, "ut line train 1 commuter 3");
        context.waitTicks(10);
        run(world, "ut line train 1 express 2");
        context.waitTicks(20);
        context.takeScreenshot("ring");
        run(world, "tp @s -16 -57 206 facing 4 -59 220");
        context.waitTicks(10);
        context.takeScreenshot("ring_joint");
        // Until the first train has been at all three stations and is back at the first.
        StringBuilder stops = new StringBuilder();
        double turned = 0, yaw = Double.NaN, closest = 1e9;
        boolean pictured = false;
        for (int i = 0; i < 700 && stops.toString().split(" ").length < 5; i++) {
            context.waitTicks(5);
            Object[] now = world.getServer().computeOnServer(server -> {
                var infra = dev.ut.infra.InfraManager.INSTANCE;
                var heads = infra.trainHeads("own:1");
                var first = heads.stream().filter(v -> v.definitionId.contains("commuter")).findFirst().orElseThrow();
                var other = heads.stream().filter(v -> v.definitionId.contains("express")).findFirst().orElseThrow();
                double near = 1e9;
                String torn = "";
                var cars = VehicleManager.INSTANCE.trainOf(first);
                for (var a : cars) for (var b : VehicleManager.INSTANCE.trainOf(other)) near = Math.min(near, a.position.distanceTo(b.position));
                for (int k = 1; k < cars.size(); k++) {
                    double d = cars.get(k).position.distanceTo(cars.get(k - 1).position);
                    if (d < 17 || d > 21.5) torn = "cars " + (k - 1) + " and " + k + " are " + d + " m apart";
                }
                String at = "";
                if (first.doorsOpen && first.speed == 0) for (var s : infra.stationPlaces().entrySet()) if (s.getValue().distanceTo(first.position) < 3) at = s.getKey();
                return new Object[]{at, (double) first.yaw, near, torn, dev.ut.vehicle.Looks.sign(first)};
            });
            check(((String) now[3]).isEmpty(), (String) now[3]);
            check(now[4].equals("環状線"), "the sign on the front: " + now[4]);
            closest = Math.min(closest, (double) now[2]);
            String at = ((String) now[0]).replace(" ", "");
            if (!at.isEmpty() && !stops.toString().endsWith(at + " ")) stops.append(at).append(' ');
            if (!Double.isNaN(yaw)) turned += Math.IEEEremainder((double) now[1] - yaw, 360);
            yaw = (double) now[1];
            if (!pictured && stops.toString().split(" ").length == 4) {
                pictured = true;
                run(world, "tp @s 14 -57 212 facing -4 -58 221");
                context.waitTicks(3);
                context.takeScreenshot("ring_train");
            }
        }
        System.out.println("UTTEST ring: stops " + stops + "turned " + turned + ", trains never closer than " + closest);
        String[] seen = stops.toString().split(" ");
        check(seen.length >= 5 && seen[0].equals(seen[3]) && seen[1].equals(seen[4]), "round and round: " + stops);
        check(Math.abs(turned) > 350, "it never turns back: " + turned);
        check(closest > 18, "the trains keep apart: " + closest);
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        context.waitTicks(5);
    }

    private static void clicks(TestSingleplayerContext world, double[]... clicks) {
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            for (double[] c : clicks) dev.ut.infra.TrackDrafts.INSTANCE.click(player, new Vec3(c[0] + 0.5, c[1], c[2] + 0.5), c[3] > 0);
        });
    }

    /** Two lines cross on the level: their trains arrive together, and one lets the other pass. */
    /** A ring that crosses itself, with two trains on it. */
    private static void eight(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s -30 -25 880 facing 20 -60 930");
        context.waitTicks(20);
        clicks(world, new double[]{0, -60, 840, 1}, new double[]{0, -60, 900, 0}, new double[]{0, -60, 960, 0}, new double[]{40, -60, 1000, 0}, new double[]{80, -60, 960, 1},
                new double[]{40, -60, 920, 0}, new double[]{-20, -60, 920, 0}, new double[]{-80, -60, 920, 1}, new double[]{-120, -60, 860, 0}, new double[]{-60, -60, 790, 0}, new double[]{1, -60, 841, 0});
        context.waitTicks(10);
        String made = world.getServer().computeOnServer(server -> {
            var lines = dev.ut.infra.InfraManager.INSTANCE.ownLines();
            return lines.size() + " " + (lines.isEmpty() ? "" : lines.getFirst().ring());
        });
        check(made.equals("1 true"), "the figure of eight closes: " + made);
        run(world, "ut line train 1 commuter 2");
        context.waitTicks(10);
        run(world, "ut line train 1 express 2");
        double closest = 1e9;
        int[] calls = new int[2];
        boolean[] stood = new boolean[2];
        boolean pictured = false;
        for (int i = 0; i < 1400 && (calls[0] < 7 || calls[1] < 7); i++) {
            context.waitTicks(5);
            Object[] now = world.getServer().computeOnServer(server -> {
                var infra = dev.ut.infra.InfraManager.INSTANCE;
                var heads = infra.trainHeads("own:1").stream().sorted(java.util.Comparator.comparing(v -> v.definitionId)).toList();
                double near = 1e9;
                for (var p : VehicleManager.INSTANCE.trainOf(heads.get(0))) for (var q : VehicleManager.INSTANCE.trainOf(heads.get(1))) near = Math.min(near, p.position.distanceTo(q.position));
                boolean waits = infra.trainNotes(server).contains("交差");
                return new Object[]{near, heads.get(0).doorsOpen, heads.get(1).doorsOpen, waits};
            });
            closest = Math.min(closest, (double) now[0]);
            for (int k = 0; k < 2; k++) {
                boolean stands = (boolean) now[1 + k];
                if (stands && !stood[k]) calls[k]++;
                stood[k] = stands;
            }
            if (!pictured && (double) now[0] < 40 && (boolean) now[3]) {
                pictured = true;
                context.takeScreenshot("eight");
            }
        }
        System.out.println("UTTEST eight: stops " + calls[0] + " and " + calls[1] + ", never closer than " + closest);
        check(calls[0] >= 7 && calls[1] >= 7, "both go round and round: " + calls[0] + " " + calls[1]);
        check(closest > 12, "they never touch where the ring crosses itself: " + closest);
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        context.waitTicks(3);
    }

    private static void crossingLines(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s 60 -50 470 facing 84 -60 502");
        context.waitTicks(20);
        clicks(world, new double[]{0, -60, 500, 1}, new double[]{160, -60, 500, 1});
        run(world, "ut line finish");
        clicks(world, new double[]{80, -60, 420, 1}, new double[]{80, -60, 580, 1});
        run(world, "ut line finish");
        run(world, "ut line train 1 commuter 2");
        run(world, "ut line train 2 commuter 2");
        double closest = 1e9;
        java.util.Set<String> ends = new java.util.TreeSet<>();
        boolean pictured = false;
        for (int i = 0; i < 400 && ends.size() < 4; i++) {
            context.waitTicks(5);
            Object[] now = world.getServer().computeOnServer(server -> {
                var infra = dev.ut.infra.InfraManager.INSTANCE;
                var a = infra.trainHeads("own:1").getFirst();
                var b = infra.trainHeads("own:2").getFirst();
                double near = 1e9;
                for (var p : VehicleManager.INSTANCE.trainOf(a)) for (var q : VehicleManager.INSTANCE.trainOf(b)) near = Math.min(near, p.position.distanceTo(q.position));
                String at = (a.doorsOpen ? a.position.x < 80 ? "west " : "east " : "") + (b.doorsOpen ? b.position.z < 500 ? "north" : "south" : "");
                return new Object[]{near, at, infra.trainNotes(server).contains("交差")};
            });
            closest = Math.min(closest, (double) now[0]);
            for (String s : ((String) now[1]).split(" ")) if (!s.isEmpty()) ends.add(s);
            if (!pictured && (boolean) now[2] && (double) now[0] < 25) {
                pictured = true;
                context.takeScreenshot("crossing_lines");
            }
        }
        System.out.println("UTTEST crossing lines: " + ends + ", never closer than " + closest);
        check(ends.size() == 4, "both trains get to both ends: " + ends);
        check(closest > 12, "they never touch where the tracks cross: " + closest);
        for (int line = 2; line >= 1; line--) {
            run(world, "ut line clear " + line);
            run(world, "ut line remove " + line);
        }
        context.waitTicks(3);
    }

    /** A branch leaves a line at its middle station; a train on each, and both keep running through the shared one. */
    private static void branchLine(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s 100 -30 190 facing 120 -60 240");
        context.waitTicks(20);
        clicks(world, new double[]{0, -60, 220, 1}, new double[]{100, -60, 220, 1}, new double[]{200, -60, 220, 1});
        run(world, "ut line finish");
        String before = stationBlocks(world);
        clicks(world, new double[]{100, -60, 220, 0}, new double[]{160, -60, 256, 0}, new double[]{170, -60, 330, 1});
        run(world, "ut line finish");
        String made = world.getServer().computeOnServer(server -> {
            var infra = dev.ut.infra.InfraManager.INSTANCE;
            var lines = infra.ownLines();
            return lines.size() + " " + lines.getLast().nodes().size() + " " + infra.routes().getLast().stop(0).id().equals(infra.routes().get(2).stop(1).id());
        });
        check(made.equals("2 7 true"), "the branch begins at the station of the first line: " + made);
        run(world, "ut line train 1 commuter 2");
        run(world, "ut line train 2 tram");
        context.waitTicks(30);
        run(world, "tp @s 96 -48 204 facing 132 -60 232");
        context.waitTicks(10);
        context.takeScreenshot("branch");
        java.util.Set<String> stops = new java.util.TreeSet<>();
        double closest = 1e9;
        for (int i = 0; i < 800 && stops.size() < 5 || i < 300; i++) {
            context.waitTicks(5);
            if (i % 40 == 0) System.out.println("UTTEST trains: " + world.getServer().computeOnServer(server -> dev.ut.infra.InfraManager.INSTANCE.trainNotes(server)));
            Object[] now = world.getServer().computeOnServer(server -> {
                var infra = dev.ut.infra.InfraManager.INSTANCE;
                StringBuilder at = new StringBuilder();
                var a = infra.trainHeads("own:1").getFirst();
                var b = infra.trainHeads("own:2").getFirst();
                for (var head : List.of(a, b)) if (head.doorsOpen && head.speed == 0) {
                    String line = head == a ? "路線1 " : "路線2 ";
                    for (var s : infra.stationPlaces().entrySet()) if (s.getKey().startsWith(line) && s.getValue().distanceTo(head.position) < 25) at.append(s.getKey()).append(',');
                }
                double near = 1e9;
                for (var p : VehicleManager.INSTANCE.trainOf(a)) for (var q : VehicleManager.INSTANCE.trainOf(b)) near = Math.min(near, p.position.distanceTo(q.position));
                return new Object[]{at.toString(), near};
            });
            for (String s : ((String) now[0]).split(",")) if (!s.isEmpty()) stops.add(s);
            closest = Math.min(closest, (double) now[1]);
        }
        System.out.println("UTTEST branch: " + stops + ", never closer than " + closest);
        check(stops.size() == 5, "both trains call at all their stations: " + stops);
        check(closest > 6, "they never meet in the shared station: " + closest);
        // The branch goes; the station it shared stays as it is.
        run(world, "ut line clear 2");
        run(world, "ut line remove 2");
        context.waitTicks(3);
        check(!before.equals("0") && before.equals(stationBlocks(world)), "the shared station still stands: " + before + ", now " + stationBlocks(world));
        // A new name is no reason for a train to stop, and a crossing stays where it is when the line gets longer.
        double[] moving = world.getServer().computeOnServer(server -> {
            var infra = dev.ut.infra.InfraManager.INSTANCE;
            dev.ut.infra.Roadside.INSTANCE.clickCrossing(new Vec3(40.5, -60, 220.5), false);
            var own = infra.ownLines().getFirst();
            infra.tick(server);
            double was = dev.ut.infra.Roadside.INSTANCE.crossingEntries().getFirst().x();
            var longer = new java.util.ArrayList<>(own.nodes().reversed());
            longer.add(new dev.ut.infra.OwnLine.Node(new Vec3(-80.5, -60, 220.5), "先の駅"));
            infra.putLine(own.withNodes(longer));
            infra.tick(server);
            return new double[]{was, dev.ut.infra.Roadside.INSTANCE.crossingEntries().getFirst().x()};
        });
        check(Math.abs(moving[0] - moving[1]) < 0.5, "the crossing stays: " + moving[0] + " " + moving[1]);
        world.getServer().runOnServer(server -> dev.ut.infra.Roadside.INSTANCE.clickCrossing(new Vec3(40.5, -60, 220.5), true));
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        context.waitTicks(5);
    }

    /** How many blocks stand around the middle station of the first line. */
    private static String stationBlocks(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            int n = 0;
            for (var pos : net.minecraft.core.BlockPos.betweenClosed(80, -60, 205, 120, -54, 235)) if (!server.overworld().getBlockState(pos).isAir()) n++;
            return "" + n;
        });
    }

    /** An aircraft under a roof stays there; a car comes along into the Nether and back, and each world shows its own vehicles only. */
    private static void otherWorlds(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s 300 -57 312 facing 300 -58 300");
        context.waitTicks(20);
        run(world, "fill 290 -52 290 310 -52 308 stone");
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.spawn("ut:helicopter", new Vec3(300.5, -60, 299.5), 0));
        context.waitTicks(20);
        double y = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().iterator().next().position.y);
        context.takeScreenshot("hangar");
        check(Math.abs(y + 60) < 0.1, "the helicopter stands in its hangar, not at " + y);
        world.getServer().runOnServer(server -> {
            var nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
            for (var pos : net.minecraft.core.BlockPos.betweenClosed(276, 79, 276, 324, 92, 324)) {
                nether.setBlock(pos, (pos.getY() == 79 ? net.minecraft.world.level.block.Blocks.BLACKSTONE : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState(), 2);
            }
            ServerPlayer player = world.getConnection().getServerPlayer();
            VehicleState car = VehicleManager.INSTANCE.spawn("ut:city_car", new Vec3(320.5, -60, 300.5), 0);
            VehicleManager.INSTANCE.board(player, car, 0);
        });
        context.waitTicks(5);
        run(world, "execute in minecraft:the_nether run tp @s 300.5 80 300.5 0 0");
        context.waitTicks(60);
        check(whereabouts(world).equals("minecraft:the_nether aboard near"), "the car comes along into the Nether: " + whereabouts(world));
        int seen = context.computeOnClient(client -> dev.ut.client.ClientVehicleStore.INSTANCE.all().size());
        check(seen == 1, "in the Nether only the car is to be seen: " + seen);
        double[] drive = new double[2];
        for (int i = 0; i < 2; i++) {
            final int at = i;
            drive[i] = world.getServer().computeOnServer(server -> {
                VehicleState car = VehicleManager.INSTANCE.vehicleOf(world.getConnection().getServerPlayer().getUUID());
                car.brake = 0;
                car.throttle = at == 0 ? 0.6 : 0;
                return car.position.z;
            });
            context.waitTicks(at == 0 ? 40 : 1);
        }
        context.takeScreenshot("nether_car");
        check(drive[1] - drive[0] > 2, "it drives there: " + drive[0] + " " + drive[1]);
        run(world, "execute in minecraft:overworld run tp @s 340 -60 300 0 0");
        context.waitTicks(40);
        check(whereabouts(world).equals("minecraft:overworld aboard near"), "and back again: " + whereabouts(world));
        seen = context.computeOnClient(client -> dev.ut.client.ClientVehicleStore.INSTANCE.all().size());
        check(seen == 2, "back home both are there: " + seen);
        // Whoever dies at the wheel does not wake up in it.
        run(world, "gamerule immediate_respawn true");
        run(world, "kill @s");
        context.waitTicks(40);
        String after = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.vehicleOf(world.getConnection().getServerPlayer().getUUID()) == null ? "out" : "in");
        check(after.equals("out"), "a driver who died is no longer aboard");
        world.getServer().runOnServer(server -> List.copyOf(VehicleManager.INSTANCE.all()).forEach(v -> VehicleManager.INSTANCE.remove(v.uuid)));
        run(world, "fill 290 -52 290 310 -52 308 air");
        context.waitTicks(5);
    }

    private static String whereabouts(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            VehicleState car = VehicleManager.INSTANCE.vehicleOf(player.getUUID());
            if (car == null) return "nowhere";
            return car.world.identifier() + (car.world == player.level().dimension() ? " aboard" : " elsewhere") + (player.position().distanceTo(car.position) < 5 ? " near" : " far");
        });
    }

    private static void withHud(ClientGameTestContext context, String picture) {
        context.runOnClient(client -> client.gui.hud.toggle());
        context.waitTicks(3);
        context.takeScreenshot(picture);
        context.runOnClient(client -> client.gui.hud.toggle());
        context.waitTicks(1);
    }

    /** Whoever holds the brake at a stand goes backwards, and stands again soon after letting go. */
    private static void backsUp(ClientGameTestContext context, TestSingleplayerContext world, String picture) {
        double start = along(world);
        context.getInput().holdKey(options -> options.keyDown);
        context.waitTicks(6);
        double stands = along(world) - start;
        context.waitTicks(30);
        withHud(context, picture);
        context.getInput().releaseKey(options -> options.keyDown);
        double back = along(world) - start;
        double before = along(world);
        context.getInput().holdKey(options -> options.keyUp);
        for (int i = 0; i < 200 && along(world) <= before; i++) {
            before = along(world);
            context.waitTicks(2);
        }
        context.getInput().releaseKey(options -> options.keyUp);
        double forth = along(world) - before;
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.vehicleAboard(world.getConnection().getServerPlayer().getUUID()).speed = 0);
        context.waitTicks(3);
        System.out.println("UTTEST backs up: " + stands + " " + back + " " + forth);
        check(Math.abs(stands) < 0.01 && back < -0.3 && forth > 0, "it stands first, then backs up, and W drives on again: " + stands + " " + back + " " + forth);
    }

    /** How far along its own heading the vehicle of the player is. */
    private static double along(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            VehicleState v = VehicleManager.INSTANCE.vehicleAboard(world.getConnection().getServerPlayer().getUUID());
            double rad = Math.toRadians(v.yaw);
            return -Math.sin(rad) * v.position.x + Math.cos(rad) * v.position.z;
        });
    }

    /** Everything can be made and put down without a command, and be picked up again. */
    private static void items(ClientGameTestContext context, TestSingleplayerContext world) {
        String data = world.getServer().computeOnServer(server -> {
            long recipes = server.getRecipeManager().getRecipes().stream().filter(r -> r.id().identifier().getNamespace().equals("ultimate_transportation")).count();
            var road = dev.ut.block.UtBlocks.ROAD_BLOCK.defaultBlockState();
            int drops = net.minecraft.world.level.block.Block.getDrops(road, server.overworld(), new net.minecraft.core.BlockPos(0, -60, 0), null, null, net.minecraft.world.item.ItemStack.EMPTY).size();
            return recipes + " " + drops;
        });
        check(data.equals("17 1"), "seventeen recipes, and a road block drops itself: " + data);
        run(world, "clear @s");
        run(world, "gamemode survival @s");
        run(world, "tp @s 400.5 -60 300.5 0 35");
        for (String item : List.of("city_car", "city_bus", "helicopter", "ferry", "commuter_train", "shinkansen", "panorama_express", "maglev", "tram")) run(world, "give @s ultimate_transportation:" + item);
        context.waitTicks(20);
        context.runOnClient(client -> client.gui.hud.toggle());
        context.waitTicks(3);
        context.takeScreenshot("items_hotbar");
        context.runOnClient(client -> client.gui.hud.toggle());
        String put = use(world, 0);
        context.waitTicks(20);
        run(world, "tp @s 404.5 -60 298.5 facing 400.5 -59 303");
        context.waitTicks(10);
        context.takeScreenshot("items_car");
        check(put.equals("[ut:city_car] true true"), "the car stands there, its item is used up and its key in the bag: " + put);
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.board(world.getConnection().getServerPlayer(), VehicleManager.INSTANCE.all().iterator().next(), 0));
        context.waitTicks(10);
        int heard = context.computeOnClient(client -> dev.ut.client.sound.HornSound.heard());
        context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_J);
        context.waitTicks(10);
        String horns = context.computeOnClient(client -> (dev.ut.client.sound.HornSound.heard() - heard) + " " + dev.ut.vehicle.VehicleItem.ALL.keySet().stream()
                .map(dev.ut.vehicle.Horn::of).filter(java.util.Objects::nonNull).filter(horn -> client.getSoundManager().getSoundEvent(horn.location()) != null).count());
        check(horns.equals("1 9"), "J sounds the horn, and every vehicle but the two that fly has one: " + horns);
        withHud(context, "hud_car");
        backsUp(context, world, "hud_back");
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.disembark(world.getConnection().getServerPlayer()));
        context.waitTicks(5);
        String gone = world.getServer().computeOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            VehicleState car = VehicleManager.INSTANCE.all().iterator().next();
            String asks = dev.ut.vehicle.VehicleItem.pickUp(player, car);
            int before = VehicleManager.INSTANCE.all().size();
            String done = dev.ut.vehicle.VehicleItem.pickUp(player, car);
            boolean key = dev.ut.block.UtBlocks.hasKey(player, car.uuid);
            boolean back = player.getInventory().contains((net.minecraft.world.item.ItemStack stack) -> stack.is(dev.ut.vehicle.VehicleItem.ALL.get("ut:city_car")));
            return before + " " + VehicleManager.INSTANCE.all().size() + " " + key + " " + back + (asks.equals(done) ? " same words" : "");
        });
        check(gone.equals("1 0 false true"), "picked up with the second click: " + gone);
        // What sets a bus apart comes along in its item, and it keeps its key from strangers.
        run(world, "tp @s 400.5 -60 300.5 0 35");
        context.waitTicks(5);
        String set = use(world, 1);
        check(set.equals("[ut:city_bus] true true"), "the bus stands there: " + set);
        String bus = world.getServer().computeOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            VehicleState v = VehicleManager.INSTANCE.all().iterator().next();
            v.paint = 0xC62F2F;
            v.sign = "海ゆき";
            v.energy = 0.4;
            boolean mine = dev.ut.command.UtCommands.mayHaveKey(player, v);
            java.util.UUID me = v.owner;
            v.owner = new java.util.UUID(1, 2);
            boolean holder = dev.ut.command.UtCommands.mayHaveKey(player, v);
            v.owner = me;
            dev.ut.vehicle.VehicleItem.pickUp(player, v);
            dev.ut.vehicle.VehicleItem.pickUp(player, v);
            int slot = -1;
            for (int i = 0; i < 9; i++) if (player.getInventory().getItem(i).is(dev.ut.vehicle.VehicleItem.ALL.get("ut:city_bus"))) slot = i;
            var lore = slot < 0 ? null : player.getInventory().getItem(slot).get(net.minecraft.core.component.DataComponents.LORE);
            return slot + " " + mine + " " + holder + " " + (lore == null ? "" : String.join("/", lore.lines().stream().map(net.minecraft.network.chat.Component::getString).toList()));
        });
        check(bus.endsWith(" true true 色: 赤/行き先: 海ゆき/バッテリー: 40%"), "the bus's item says what it is like: " + bus);
        use(world, Integer.parseInt(bus.substring(0, bus.indexOf(' '))));
        String again = world.getServer().computeOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            VehicleState v = VehicleManager.INSTANCE.all().iterator().next();
            String looks = Integer.toHexString(v.paint) + " " + v.sign + " " + Math.round(v.energy * 100) + " " + player.getUUID().equals(v.owner);
            var tag = v.toNbt();
            boolean kept = player.getUUID().equals(VehicleState.fromNbt(tag).owner);
            VehicleManager.INSTANCE.remove(v.uuid);
            return looks + " " + kept;
        });
        check(again.equals("c62f2f 海ゆき 40 true true"), "put down again it is the same bus: " + again);
        // A ferry stays off the land, a train off the grass; on a track it sets off.
        String land = use(world, 3) + use(world, 6);
        check(land.equals("[] false false[] false false"), "neither ferry nor train stands on the grass: " + land);
        run(world, "gamemode creative @s");
        clicks(world, new double[]{420, -60, 340, 1}, new double[]{520, -60, 340, 1});
        run(world, "ut line finish");
        run(world, "tp @s 440.5 -60 336.5 0 45");
        context.waitTicks(10);
        String train = use(world, 6);
        check(train.split("ut:express_front").length == 3 && train.split("ut:express_car").length == 2, "the express is on the track: " + train);
        context.waitTicks(40);
        context.takeScreenshot("items_train");
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.board(world.getConnection().getServerPlayer(), VehicleManager.INSTANCE.all().stream().filter(v -> v.definitionId.equals("ut:express_front")).findFirst().orElseThrow(), 1));
        context.waitTicks(60);
        withHud(context, "hud_train");
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.disembark(world.getConnection().getServerPlayer()));
        context.waitTicks(5);
        run(world, "ut line clear 1");
        run(world, "ut line remove 1");
        // A ferry with its bow at the bank gets away again.
        run(world, "fill 440 -61 260 470 -61 325 minecraft:water");
        run(world, "tp @s 455.5 -58 300.5");
        context.waitTicks(10);
        world.getServer().runOnServer(server -> {
            VehicleState ferry = VehicleManager.INSTANCE.spawn("ut:ferry", new Vec3(455.5, -61, 308), 0);
            VehicleManager.INSTANCE.board(world.getConnection().getServerPlayer(), ferry, 0);
        });
        context.waitTicks(20);
        context.getInput().holdKey(options -> options.keyUp);
        context.waitTicks(80);
        context.getInput().releaseKey(options -> options.keyUp);
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.vehicleAboard(world.getConnection().getServerPlayer().getUUID()).speed = 0);
        context.waitTicks(3);
        backsUp(context, world, "hud_ferry");
        world.getServer().runOnServer(server -> {
            VehicleState ferry = VehicleManager.INSTANCE.vehicleAboard(world.getConnection().getServerPlayer().getUUID());
            VehicleManager.INSTANCE.disembark(world.getConnection().getServerPlayer());
            VehicleManager.INSTANCE.remove(ferry.uuid);
        });
        run(world, "fill 440 -61 260 470 -61 325 minecraft:grass_block");
        run(world, "clear @s");
        context.waitTicks(5);
    }

    /** Uses what lies in a slot of the hotbar, looking where the player looks. What there is then, whether the item is gone, whether there is a key. */
    private static String use(TestSingleplayerContext world, int slot) {
        return world.getServer().computeOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            player.getInventory().setSelectedSlot(slot);
            player.getItemInHand(hand).use(player.level(), player, hand);
            var there = VehicleManager.INSTANCE.all();
            return there.stream().map(v -> v.definitionId).toList() + " " + player.getItemInHand(hand).isEmpty() + " "
                    + there.stream().anyMatch(v -> dev.ut.block.UtBlocks.hasKey(player, v.uuid));
        });
    }

    private static boolean lamps(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().stream().allMatch(v -> v.lightsOn));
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

    /** Roads out to where nobody is: the command for it only reaches what is loaded. */
    static void pave(net.minecraft.server.MinecraftServer server, int x0, int z0, int x1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                server.overworld().setBlockAndUpdate(new net.minecraft.core.BlockPos(x, -61, z), dev.ut.block.UtBlocks.ROAD_BLOCK.defaultBlockState());
            }
        }
    }

    /** Whether the light of the road, or the crossing, holds the cars back now. */
    private static boolean stops(TestSingleplayerContext world, boolean light) {
        return world.getServer().computeOnServer(server -> {
            var side = dev.ut.infra.Roadside.INSTANCE;
            return light ? side.lightEntries().getFirst().aspect() == 2 : side.crossingEntries().getFirst().closed();
        });
    }

    /** A junction with lights and a crossing: a car drives itself along the road and waits where it has to. */
    private static void road(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s 60 -58 600 -90 0");
        context.waitTicks(40);
        world.getServer().runOnServer(server -> {
            pave(server, 0, 600, 160, 604);
            pave(server, 60, 560, 64, 640);
        });
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            for (double[] c : new double[][]{{110, -60, 540}, {110, -60, 602}, {110, -60, 670}}) {
                dev.ut.infra.TrackDrafts.INSTANCE.click(player, new Vec3(c[0] + 0.5, c[1], c[2] + 0.5), false);
            }
        });
        run(world, "ut line finish");
        check(world.getServer().computeOnServer(server -> server.overworld().getBlockState(new net.minecraft.core.BlockPos(80, -61, 602))
                .is(dev.ut.block.UtBlocks.ROAD_BLOCK)), "a road to drive on");
        String made = world.getServer().computeOnServer(server -> {
            var side = dev.ut.infra.Roadside.INSTANCE;
            side.clickCrossing(new Vec3(110.5, -60, 602.5), false);
            // A light for each way into the junction, on the left before it.
            side.clickLight(new Vec3(57.5, -60, 599.5), 90, false);
            side.clickLight(new Vec3(67.5, -60, 605.5), 270, false);
            side.clickLight(new Vec3(59.5, -60, 607.5), 0, false);
            side.clickLight(new Vec3(65.5, -60, 597.5), 180, false);
            return side.crossings() + " " + side.lights();
        });
        check(made.equals("1 4"), "a crossing and four lights: " + made);
        run(world, "ut line train 1 tram");
        // A car comes to a light that has just turned red, and another one to a crossing that has just closed.
        for (int leg = 0; leg < 2; leg++) {
            boolean light = leg == 0;
            boolean was = true, now = true;
            for (int i = 0; i < 1500 && !(now && !was); i++) {
                context.waitTicks(1);
                was = now;
                now = stops(world, light);
            }
            check(now && !was, light ? "the light turns red" : "the crossing closes");
            double from = light ? 36 : 84, line = light ? 57.5 : 106.9, to = light ? 80 : 150;
            String started = world.getServer().computeOnServer(server -> {
                ServerPlayer player = world.getConnection().getServerPlayer();
                for (var v : List.copyOf(VehicleManager.INSTANCE.all())) if (v.definitionId.equals("ut:city_car")) VehicleManager.INSTANCE.remove(v.uuid);
                player.teleportTo(from, -60, 606);
                var car = VehicleManager.INSTANCE.spawn("ut:city_car", new Vec3(from, -60, 602.5), -90);
                VehicleManager.INSTANCE.board(player, car, 0);
                return dev.ut.road.RoadDriveManager.INSTANCE.startDrive(server, player, car,
                        new dev.ut.road.RoadDriveManager.Destination("この先", new Vec3(to, -60, 602.5), false, false));
            });
            int waited = 0;
            StringBuilder trace = new StringBuilder();
            boolean ran = false, pictured = false;
            double x = from;
            for (int i = 0; i < 1000 && x < to - 5; i++) {
                context.waitTicks(1);
                boolean closed = stops(world, light);
                double[] car = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.all().stream()
                        .filter(v -> v.definitionId.equals("ut:city_car")).map(v -> new double[]{v.position.x, v.speed}).findFirst().orElseThrow());
                if (x + 2.2 < line && car[0] + 2.2 >= line && closed) ran = true;
                x = car[0];
                if (i % 10 == 0) trace.append(String.format("%.0f/%.1f%s ", x, car[1], closed ? "!" : ""));
                if (car[1] < 0.1 && x + 2.2 < line && x > line - 14) waited++;
                if (!pictured && waited > 15) {
                    pictured = true;
                    context.takeScreenshot(light ? "road_red_light" : "road_closed_crossing");
                }
            }
            System.out.println("UTTEST waited " + waited + " ticks at the " + (light ? "light" : "crossing") + ", got to " + x + ": " + started + " " + trace);
            check(x >= to - 5, "the car arrives, not only to " + x + ": " + started);
            check(!ran && waited > 15, "the car waits, it did for " + waited + (ran ? " and drove on" : ""));
        }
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
            player.teleportTo(car.position.x, car.position.y, car.position.z + 4);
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
        run(world, "tp @s 209 -59.5 606.5 facing 205 -57.5 605");
        context.waitTicks(10);
        context.takeScreenshot("road_bus_front");
        run(world, "time set 18000");
        context.waitTicks(10);
        context.takeScreenshot("road_bus_night");
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.all().forEach(v -> v.lightsOn = true));
        context.waitTicks(10);
        context.takeScreenshot("road_bus_night_lamps");
        run(world, "tp @s 206 -57 613 facing 201 -59 606");
        context.waitTicks(10);
        context.takeScreenshot("road_bus_night_side");
        run(world, "tp @s 200 -60 602 -90 0");
        run(world, "ut spawn ut:city_car");
        world.getServer().runOnServer(server -> VehicleManager.INSTANCE.all().forEach(v -> v.lightsOn = true));
        run(world, "tp @s 195 -57 612 facing 204 -60 603");
        context.waitTicks(10);
        context.takeScreenshot("road_car_night_lamps");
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
            if (!ids.get(i).equals("ut:express_front") && !ids.get(i).equals("ut:helicopter")) continue;
            run(world, "tp @s %d -58 24 facing %d -58 11".formatted(i * 30 + 4, i * 30));
            context.waitTicks(12);
            context.takeScreenshot("front_" + ids.get(i).replace(':', '_'));
        }
    }

    /** 200 vehicles around the player, every second one on the move: what that costs the server and the drawing. */
    private static void many(ClientGameTestContext context, TestSingleplayerContext world) {
        run(world, "tp @s 0 -45 1000 0 25");
        context.waitTicks(60);
        double before = tickMs(context, world);
        world.getServer().runOnServer(server -> {
            for (var v : List.copyOf(VehicleManager.INSTANCE.all())) VehicleManager.INSTANCE.remove(v.uuid);
            List<String> ids = VehicleDefinition.builtins().stream().map(VehicleDefinition::id).toList();
            for (int i = 0; i < 200; i++) {
                var v = VehicleManager.INSTANCE.spawn(ids.get(i % ids.size()), new Vec3((i % 20 - 10) * 12, -60, 1020 + i / 20 * 34), 0);
                if (i % 2 == 0) v.throttle = 0.15;
            }
        });
        context.waitTicks(20);
        double with = tickMs(context, world);
        context.runOnClient(client -> dev.ut.client.render.VehicleRenderer.takeCost());
        context.waitTicks(40);
        double plain = context.computeOnClient(client -> dev.ut.client.render.VehicleRenderer.takeCost());
        context.takeScreenshot("many_vehicles");
        context.runOnClient(client -> dev.ut.client.render.GfxSettings.setEnhanced(true));
        context.waitTicks(10);
        context.runOnClient(client -> dev.ut.client.render.VehicleRenderer.takeCost());
        context.waitTicks(40);
        double rich = context.computeOnClient(client -> dev.ut.client.render.VehicleRenderer.takeCost());
        context.takeScreenshot("many_vehicles_enhanced");
        context.runOnClient(client -> dev.ut.client.render.GfxSettings.setEnhanced(false));
        // FSR: the same view from a smaller picture. Then every second frame made from the one before while the camera turns.
        context.runOnClient(client -> {
            System.out.println("UTTEST drawn with " + com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName());
            dev.ut.client.render.GfxSettings.setFsrPreset(3);
        });
        context.waitTicks(10);
        context.takeScreenshot("fsr");
        String fsr = context.computeOnClient(client -> dev.ut.client.render.fsr.FsrRuntime.describe());
        context.runOnClient(client -> {
            dev.ut.client.render.GfxSettings.setFsrPreset(0);
            dev.ut.client.render.GfxSettings.setFgMode(1);
        });
        for (int i = 0; i < 20; i++) {
            context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 2));
            context.waitTicks(1);
        }
        context.takeScreenshot("frames");
        String frames = context.computeOnClient(client -> dev.ut.client.render.fsr.FgRuntime.describe());
        context.runOnClient(client -> dev.ut.client.render.GfxSettings.setFgMode(0));
        System.out.println("UTTEST FSR " + fsr + ", frames " + frames);
        check(fsr.contains("→"), "FSR runs: " + fsr);
        check(frames.contains("動作中") && !frames.contains("生成 0 "), "frames are made: " + frames);
        System.out.printf("UTTEST 200 vehicles: a server tick %.2f ms instead of %.2f; drawing %.2f ms a frame, enhanced %.2f ms%n", with, before, plain, rich);
        check(with < 25, "the server keeps up with 200 vehicles");
    }

    private static double tickMs(ClientGameTestContext context, TestSingleplayerContext world) {
        context.waitTicks(100);
        return world.getServer().computeOnServer(server -> server.getAverageTickTimeNanos() / 1e6);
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
        smallWindow(context, world);
    }

    /** Every screen of the MOD in the window the game opens with, which is the smallest anybody plays in. */
    private static void smallWindow(ClientGameTestContext context, TestSingleplayerContext world) {
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        run(world, "tp @s 0 -60 700 0 20");
        run(world, "clear @s");
        run(world, "ut phone");
        context.waitTicks(20);
        world.getServer().runOnServer(server -> {
            ServerPlayer player = world.getConnection().getServerPlayer();
            for (int i = 0; i < 8; i++) {
                VehicleState car = VehicleManager.INSTANCE.spawn(i % 2 == 0 ? "ut:city_car" : "ut:city_bus", new Vec3(-20.5 + i * 6, -60, 712.5), 0);
                player.getInventory().add(dev.ut.block.UtBlocks.makeKey(car.uuid, car.definitionId));
            }
            for (int i = 0; i < 6; i++) server.overworld().setBlock(new net.minecraft.core.BlockPos(-30 + i * 12, -61, 740 + i), dev.ut.block.UtBlocks.PARKING_BLOCK.defaultBlockState(), 3);
        });
        context.waitTicks(10);
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(40);
        int at = 0;
        for (String tab : List.of("タクシー", "車両管理", "お知らせ", "チャット", "ブラウザ", "管理", "SNS")) {
            press(context, tab);
            context.waitTicks(10);
            context.takeScreenshot("small_phone_" + at++);
        }
        context.setScreen(() -> null);
        world.getServer().runOnServer(server -> {
            VehicleState car = VehicleManager.INSTANCE.all().iterator().next();
            VehicleManager.INSTANCE.board(world.getConnection().getServerPlayer(), car, 0);
        });
        context.waitTicks(10);
        String car = world.getServer().computeOnServer(server -> VehicleManager.INSTANCE.vehicleOf(world.getConnection().getServerPlayer().getUUID()).uuid.toString());
        context.setScreen(() -> new dev.ut.client.screen.VehicleControlScreen(java.util.UUID.fromString(car),
                () -> dev.ut.client.ClientVehicleStore.INSTANCE.all().stream().filter(v -> v.uuid().toString().equals(car)).findFirst().orElse(null)));
        context.waitTicks(5);
        context.takeScreenshot("small_control");
        press(context, "MODの設定");
        context.waitTicks(3);
        check(context.computeOnClient(client -> client.gui.screen() instanceof dev.ut.client.screen.UtSettingsScreen), "the settings open from the controls");
        context.setScreen(() -> null);
        context.getInput().pressKey(options -> options.keyChat);
        context.waitTicks(3);
        context.getInput().typeChars("/utsettings");
        context.waitTicks(2);
        context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
        context.waitTicks(5);
        check(context.computeOnClient(client -> client.gui.screen() instanceof dev.ut.client.screen.UtSettingsScreen), "the settings stay open after the command");
        context.setScreen(() -> null);
        context.setScreen(dev.ut.client.screen.NaviScreen::new);
        context.waitTicks(80);
        context.takeScreenshot("small_navi");
        context.setScreen(() -> null);
        run(world, "ut drive menu");
        context.waitTicks(80);
        context.takeScreenshot("small_map");
        context.setScreen(() -> null);
        run(world, "ut leave");
        clicks(world, new double[]{0, -60, 760, 1}, new double[]{80, -60, 760, 1});
        run(world, "ut line finish");
        context.waitTicks(5);
        context.setScreen(dev.ut.client.screen.LinesScreen::new);
        context.waitTicks(5);
        context.takeScreenshot("small_lines");
        context.setScreen(() -> new dev.ut.client.screen.UtSettingsScreen(null));
        context.waitTicks(3);
        context.takeScreenshot("small_settings");
        context.setScreen(() -> null);
        run(world, "ut line remove 1");
    }

    private static void press(ClientGameTestContext context, String words) {
        context.runOnClient(client -> {
            var screen = client.gui.screen();
            for (var child : screen.children()) {
                if (child instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().replace("•", "").equals(words)) {
                    screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(b.getX() + 5, b.getY() + 5, new net.minecraft.client.input.MouseButtonInfo(1, 0)), false);
                    return;
                }
            }
            throw new AssertionError("no button " + words);
        });
    }

    static void check(boolean fine, String otherwise) {
        if (!fine) throw new AssertionError(otherwise);
    }
}
