package dev.ut.gametest;

import dev.ut.client.ClientInfraStore;
import dev.ut.client.ClientVehicleStore;
import dev.ut.infra.TrackDrafts;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.List;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * A server with two people on it, each in a game of their own: started twice, once with UT_ROLE=host and once with
 * UT_ROLE=guest. The host drives, the guest rides along, falls off the network and comes back into the same seat.
 */
final class TwoPlayers {
    private static final String ADDRESS = "localhost:25565";

    private TwoPlayers() {
    }

    static void play(ClientGameTestContext context, String role) {
        context.getInput().resizeWindow(640, 360);
        if (role.equals("host")) host(context);
        else guest(context);
    }

    /** Waits by the clock on the wall, since the two games do not tick together. */
    private static void await(ClientGameTestContext context, String what, int seconds, BooleanSupplier until) {
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        while (!until.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("waited in vain: " + what);
            context.waitTicks(2);
        }
        System.out.println("UTTEST " + System.getenv("UT_ROLE") + ": " + what);
    }

    private static void host(ClientGameTestContext context) {
        Properties properties = new Properties();
        properties.setProperty("max-players", "4");
        properties.setProperty("server-port", "25565");
        properties.setProperty("gamemode", "creative");
        properties.setProperty("level-type", "minecraft:flat");
        try (TestDedicatedServerContext server = context.worldBuilder().createServer(properties); var me = server.connect()) {
            me.waitForChunksDownload();
            // The test's own server lets in only its own player otherwise.
            server.runOnServer(s -> s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "whitelist off"));
            await(context, "two people are here", 240, () -> server.computeOnServer(s -> s.getPlayerList().getPlayers().size() == 2));
            String mine = context.computeOnClient(client -> client.getGameProfile().name());
            server.runOnServer(s -> {
                ServerPlayer driver = s.getPlayerList().getPlayerByName(mine), other = other(s, mine);
                UtClientGameTest.pave(s, 0, 0, 150, 4);
                driver.teleportTo(4, -60, 6);
                other.teleportTo(6, -60, 6);
                for (double[] c : new double[][]{{20, 20}, {70, 24}, {130, 20}}) TrackDrafts.INSTANCE.click(driver, new Vec3(c[0], -60, c[1]), false);
                s.getCommands().performPrefixedCommand(driver.createCommandSourceStack(), "ut line finish");
                s.getCommands().performPrefixedCommand(driver.createCommandSourceStack(), "ut line train 1 commuter 2");
                VehicleState car = VehicleManager.INSTANCE.spawn("ut:city_car", new Vec3(4, -60, 2.5), -90);
                car.locked = true;
                car.owner = driver.getUUID();
                boolean stranger = dev.ut.command.UtCommands.mayHaveKey(other, car), owner = dev.ut.command.UtCommands.mayHaveKey(driver, car);
                car.locked = false;
                check(owner && !stranger && dev.ut.command.UtCommands.mayHaveKey(other, car), "a locked car gives its key only to its owner");
                check(VehicleManager.INSTANCE.board(driver, car, 0) == null, "the host sits down");
                check(VehicleManager.INSTANCE.board(other, car, 1) == null, "the guest sits down");
                System.out.println("UTTEST host: " + RoadDriveManager.INSTANCE.startDrive(s, driver, car,
                        new RoadDriveManager.Destination("端", new Vec3(140, -60, 2.5), false, false)));
            });
            await(context, "the car is on its way", 60, () -> server.computeOnServer(s -> car().position.x > 60));
            server.runOnServer(s -> check(dev.ut.vehicle.Horn.sound(s.getPlayerList().getPlayerByName(mine)) == null, "the driver sounds the horn"));
            await(context, "the guest has left", 120, () -> server.computeOnServer(s -> s.getPlayerList().getPlayers().size() == 1));
            check(server.computeOnServer(s -> car().riders.size() == 1), "the seat is free while the guest is away");
            await(context, "the guest is back", 120, () -> server.computeOnServer(s -> s.getPlayerList().getPlayers().size() == 2));
            await(context, "and sits in the same seat", 30, () -> server.computeOnServer(s -> {
                Integer seat = car().riders.get(other(s, mine).getUUID());
                return seat != null && seat == 1;
            }));
            context.takeScreenshot("two_players_host");
            server.runOnServer(s -> List.copyOf(VehicleManager.INSTANCE.all()).stream()
                    .filter(v -> !v.definitionId.equals("ut:city_car")).forEach(v -> VehicleManager.INSTANCE.remove(v.uuid)));
            await(context, "the guest has seen enough", 120, () -> server.computeOnServer(s -> s.getPlayerList().getPlayers().size() == 1));
        }
    }

    private static ServerPlayer other(net.minecraft.server.MinecraftServer server, String mine) {
        return server.getPlayerList().getPlayers().stream().filter(p -> !p.getGameProfile().name().equals(mine)).findFirst().orElseThrow();
    }

    private static VehicleState car() {
        return VehicleManager.INSTANCE.all().stream().filter(v -> v.definitionId.equals("ut:city_car")).findFirst().orElseThrow();
    }

    private static void guest(ClientGameTestContext context) {
        connect(context, 240);
        await(context, "the guest sees the car with two people in it", 60, () -> seen(context) != null && seen(context).riders().size() == 2);
        double from = seen(context).x();
        await(context, "the guest sees it drive", 60, () -> seen(context).x() > from + 40);
        check(context.computeOnClient(client -> client.player.position().distanceTo(
                new Vec3(seen(context).x(), client.player.getY(), seen(context).z())) < 6), "the guest rides along");
        check(context.computeOnClient(client -> ClientVehicleStore.INSTANCE.all().size()) == 3, "the guest sees the train as well");
        check(context.computeOnClient(client -> !ClientInfraStore.INSTANCE.signals().isEmpty()), "the guest sees the signals of the line");
        context.takeScreenshot("two_players_guest");
        await(context, "the guest hears the horn", 60, () -> context.computeOnClient(client -> dev.ut.client.sound.HornSound.heard()) == 1);
        await(context, "the car has arrived", 60, () -> seen(context).speed() == 0 && seen(context).x() > 100);
        leave(context);
        connect(context, 60);
        await(context, "the guest is in the car again", 40, () -> seen(context) != null && seen(context).riders().size() == 2);
        // A vehicle that is taken away goes away here too, though only changes are sent.
        await(context, "the train is gone for the guest too", 30, () -> context.computeOnClient(client -> ClientVehicleStore.INSTANCE.all().size()) == 1);
        leave(context);
        context.setScreen(TitleScreen::new);
    }

    private static VehicleSyncPayload.Entry seen(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientVehicleStore.INSTANCE.all().stream()
                .filter(e -> e.definitionId().equals("ut:city_car")).findFirst().orElse(null));
    }

    /** Tries until the server is there. */
    private static void connect(ClientGameTestContext context, int seconds) {
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        while (System.nanoTime() < end) {
            context.runOnClient(client -> {
                var data = new ServerData("localhost", ADDRESS, ServerData.Type.OTHER);
                ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(ADDRESS), data, false, null);
            });
            for (int i = 0; i < 100; i++) {
                context.waitTicks(2);
                if (context.computeOnClient(client -> client.level != null && client.player != null)) return;
            }
            sleep(2);
        }
        throw new AssertionError("no way onto the server");
    }

    private static void leave(ClientGameTestContext context) {
        context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("bye")));
        await(context, "the guest is out", 30, () -> context.computeOnClient(client -> client.level == null));
        sleep(3);
    }

    private static void sleep(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean ok, String what) {
        UtClientGameTest.check(ok, what);
    }
}
