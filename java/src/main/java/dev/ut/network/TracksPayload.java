package dev.ut.network;

import dev.ut.UltimateTransportation;
import dev.ut.infra.InfraManager;
import dev.ut.infra.OwnLine;
import dev.ut.infra.RouteNetwork;
import dev.ut.infra.Station;
import dev.ut.infra.TrackCurve;
import dev.ut.infra.TrackDrafts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Server -> client: every track there is, and the one this player is just laying. Sent when something changed.
 * The rails are drawn from this; nothing of them exists in the world.
 */
public record TracksPayload(List<Line> lines) implements CustomPacketPayload {
    public static final Type<TracksPayload> ID = new Type<>(UltimateTransportation.id("tracks"));

    public static final int BUILT_IN = 0;
    public static final int OWN = 1;
    public static final int DRAFT = 2;

    public record Stop(String name, int point) {
    }

    /** @param xyz the points of the track, three numbers each, from {@code origin} */
    public record Line(String id, String name, int color, int kind, Vec3 origin, float[] xyz, List<Stop> stops, int trains) {
        public int size() {
            return xyz.length / 3;
        }

        public Vec3 at(int i) {
            return new Vec3(origin.x + xyz[i * 3], origin.y + xyz[i * 3 + 1], origin.z + xyz[i * 3 + 2]);
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, TracksPayload> CODEC = StreamCodec.ofMember(
            (payload, buf) -> {
                buf.writeVarInt(payload.lines.size());
                for (Line line : payload.lines) {
                    buf.writeUtf(line.id);
                    buf.writeUtf(line.name);
                    buf.writeInt(line.color);
                    buf.writeByte(line.kind);
                    buf.writeDouble(line.origin.x);
                    buf.writeDouble(line.origin.y);
                    buf.writeDouble(line.origin.z);
                    buf.writeVarInt(line.xyz.length);
                    for (float f : line.xyz) buf.writeFloat(f);
                    buf.writeVarInt(line.stops.size());
                    for (Stop stop : line.stops) {
                        buf.writeUtf(stop.name);
                        buf.writeVarInt(stop.point);
                    }
                    buf.writeVarInt(line.trains);
                }
            },
            buf -> {
                int n = buf.readVarInt();
                List<Line> lines = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    String id = buf.readUtf(), name = buf.readUtf();
                    int color = buf.readInt(), kind = buf.readByte();
                    Vec3 origin = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
                    float[] xyz = new float[buf.readVarInt()];
                    for (int k = 0; k < xyz.length; k++) xyz[k] = buf.readFloat();
                    int m = buf.readVarInt();
                    List<Stop> stops = new ArrayList<>();
                    for (int k = 0; k < m; k++) stops.add(new Stop(buf.readUtf(), buf.readVarInt()));
                    lines.add(new Line(id, name, color, kind, origin, xyz, List.copyOf(stops), buf.readVarInt()));
                }
                return new TracksPayload(List.copyOf(lines));
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }

    private static Line line(String id, String name, int color, int kind, List<Vec3> points, List<Stop> stops, int trains) {
        Vec3 origin = points.getFirst();
        float[] xyz = new float[points.size() * 3];
        for (int i = 0; i < points.size(); i++) {
            Vec3 p = points.get(i);
            xyz[i * 3] = (float) (p.x - origin.x);
            xyz[i * 3 + 1] = (float) (p.y - origin.y);
            xyz[i * 3 + 2] = (float) (p.z - origin.z);
        }
        return new Line(id, name, color, kind, origin, xyz, stops, trains);
    }

    private static List<Line> finished() {
        InfraManager infra = InfraManager.INSTANCE;
        List<Line> out = new ArrayList<>();
        for (OwnLine own : infra.ownLines()) {
            TrackCurve.Curve curve = own.curve();
            List<Stop> stops = new ArrayList<>();
            for (int i = 0; i < own.nodes().size(); i++) {
                if (own.nodes().get(i).isStation()) stops.add(new Stop(own.nodes().get(i).station(), curve.nodeIndex()[i]));
            }
            out.add(line(own.id(), own.name(), own.color(), OWN, world(curve), stops, infra.trainsOn(own.id())));
        }
        if (infra.builtInPlaced()) {
            for (RouteNetwork route : infra.routes()) {
                if (route.id().startsWith("own:")) continue;
                List<Stop> stops = new ArrayList<>();
                for (Station s : route.stops()) stops.add(new Stop(s.name(), route.points().indexOf(s.position())));
                out.add(line(route.id(), route.name(), 0x8A93A0, BUILT_IN,
                        route.points().stream().map(infra::toWorld).toList(), stops, infra.trainsOn(route.id())));
            }
        }
        return out;
    }

    private static List<Vec3> world(TrackCurve.Curve curve) {
        return curve.points().stream().map(p -> new Vec3(p.x(), p.y(), p.z())).toList();
    }

    private static Line draft(TrackDrafts.Draft draft) {
        List<OwnLine.Node> nodes = draft.nodes();
        List<Stop> stops = new ArrayList<>();
        if (nodes.size() < 2) {
            return line("", "", 0xFFFFFF, DRAFT, List.of(nodes.getFirst().at()), List.of(new Stop(nodes.getFirst().station(), 0)), 0);
        }
        TrackCurve.Curve curve = OwnLine.curve(nodes, false);
        for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).isStation()) stops.add(new Stop(nodes.get(i).station(), curve.nodeIndex()[i]));
        return line(draft.id(), "", 0xFFFFFF, DRAFT, world(curve), stops, 0);
    }

    /** What each player's client has: the connection it went to, and the state it shows. */
    private record Sent(Object connection, String state) {
    }

    private static final Map<UUID, Sent> SENT = new HashMap<>();
    private static String madeFor = "";
    private static List<Line> made = List.of();

    public static void forget() {
        SENT.clear();
        madeFor = "";
        made = List.of();
    }

    /** Called every tick; sends each player the tracks when they changed since they last got them. */
    public static void tick(MinecraftServer server) {
        InfraManager infra = InfraManager.INSTANCE;
        String state = infra.tracksState();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            TrackDrafts.Draft draft = TrackDrafts.INSTANCE.of(player.getUUID());
            String mine = state + "/" + (draft == null ? "" : TrackDrafts.INSTANCE.version());
            Sent before = SENT.get(player.getUUID());
            if (before != null && before.connection == player.connection && before.state.equals(mine)) continue;
            if (!state.equals(madeFor)) {
                made = finished();
                madeFor = state;
            }
            List<Line> lines = new ArrayList<>(made);
            if (draft != null) {
                // The line being changed shows as it will be.
                lines.removeIf(line -> !draft.id().isEmpty() && line.id.equals(draft.id()));
                lines.add(draft(draft));
            }
            ServerPlayNetworking.send(player, new TracksPayload(lines));
            SENT.put(player.getUUID(), new Sent(player.connection, mine));
        }
        SENT.keySet().removeIf(uuid -> server.getPlayerList().getPlayer(uuid) == null);
    }
}
