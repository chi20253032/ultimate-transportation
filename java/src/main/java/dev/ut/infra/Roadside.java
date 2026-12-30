package dev.ut.infra;

import dev.ut.network.InfraSyncPayload;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Level crossings and traffic lights: where they stand, what they show, and where the cars that drive themselves
 * have to stop for them. Data only, like everything else of this mod.
 */
public final class Roadside {
    public static final Roadside INSTANCE = new Roadside();
    private static final int MOST = 400;

    /** A crossing: on which line, and how far along it. */
    public record Crossing(String lineId, double arc) {
    }

    /** A crossing as it stands in the world this tick. */
    private record Placed(Vec3 at, float yaw, boolean closed) {
    }

    private final List<Crossing> crossings = new ArrayList<>();
    private final List<LightPhases.Light> lights = new ArrayList<>();
    private List<Placed> placed = List.of();
    private int[] shown = new int[0];
    /** Cars that stand still for a light or a crossing; the ones behind them queue instead of going round. */
    private final Set<UUID> waiting = new HashSet<>();

    private Roadside() {
    }

    public void clear() {
        crossings.clear();
        lights.clear();
        placed = List.of();
        shown = new int[0];
        waiting.clear();
    }

    public int crossings() {
        return crossings.size();
    }

    public int lights() {
        return lights.size();
    }

    // -- Putting up and taking down ---------------------------------------

    /** A click with the crossing in hand: puts one across the nearest track, or, sneaking, takes one away. */
    public String clickCrossing(Vec3 at, boolean remove) {
        InfraManager infra = InfraManager.INSTANCE;
        for (int i = 0; i < crossings.size(); i++) {
            Vec3 there = infra.placeOn(crossings.get(i).lineId(), crossings.get(i).arc());
            if (there == null || there.distanceTo(at) > 6) continue;
            if (!remove) return "ここにはもう踏切があります。しゃがんで右クリックすると外せます。";
            crossings.remove(i);
            infra.changed();
            return "踏切を外しました。";
        }
        if (remove) return "近くに踏切がありません。";
        InfraManager.Spot spot = infra.spotNear(at, 6.0);
        if (spot == null) return "線路のそば（6 m以内）で使ってください。";
        if (crossings.size() >= MOST) return "踏切は" + MOST + "か所までです。";
        crossings.add(new Crossing(spot.lineId(), spot.arc()));
        infra.changed();
        return "「" + spot.lineName() + "」に踏切を作りました。";
    }

    /** A line was laid anew: its crossings stay where they are in the world, at another place along it. */
    void moved(String lineId, java.util.function.DoubleUnaryOperator place) {
        crossings.replaceAll(c -> c.lineId().equals(lineId) ? new Crossing(lineId, place.applyAsDouble(c.arc())) : c);
    }

    /** A click with the traffic light in hand. Its lamps face whoever puts it up. */
    public String clickLight(Vec3 at, float facing, boolean remove) {
        for (int i = 0; i < lights.size(); i++) {
            LightPhases.Light l = lights.get(i);
            if (Math.hypot(l.x() - at.x, l.z() - at.z) > (remove ? 2.5 : 0.8) || Math.abs(l.y() - at.y) > 3) continue;
            if (!remove) return "ここにはもう信号機があります。しゃがんで右クリックすると外せます。";
            lights.remove(i);
            InfraManager.INSTANCE.changed();
            return "信号機を外しました。";
        }
        if (remove) return "近くに信号機がありません。";
        if (lights.size() >= MOST) return "信号機は" + MOST + "本までです。";
        lights.add(new LightPhases.Light(at.x, at.y, at.z, Math.round(facing / 15f) * 15f));
        InfraManager.INSTANCE.changed();
        return "信号機を立てました。近くの信号機とは自動で交互に変わります。交差点の手前に、来る車の方を向けて置いてください。";
    }

    // -- Every tick ---------------------------------------------------------

    public void tick(long time) {
        InfraManager infra = InfraManager.INSTANCE;
        waiting.removeIf(uuid -> VehicleManager.INSTANCE.get(uuid) == null);
        crossings.removeIf(c -> !infra.knows(c.lineId()));
        if (crossings.isEmpty()) {
            placed = List.of();
        } else {
            List<Placed> next = new ArrayList<>(crossings.size());
            java.util.Map<String, List<InfraManager.Body>> trains = new java.util.HashMap<>();
            for (Crossing c : crossings) {
                Vec3 at = infra.placeOn(c.lineId(), c.arc());
                if (at == null) continue;
                boolean closed = false;
                for (InfraManager.Body body : trains.computeIfAbsent(c.lineId(), infra::bodies)) closed |= body.comes(c.arc());
                next.add(new Placed(at, infra.yawOn(c.lineId(), c.arc()), closed));
            }
            placed = next;
        }
        shown = LightPhases.at(lights, time);
    }

    /**
     * How fast a car that drives itself may go now, given what stands ahead of it: 0 at the stop line of a red light
     * or a closed crossing, and behind a car that waits there. Infinity when nothing holds it.
     */
    public double limit(VehicleState v, VehicleDefinition def) {
        double brake = Math.max(1.5, def.brakeDeceleration() * 0.5);
        double rad = Math.toRadians(v.yaw), fx = -Math.sin(rad), fz = Math.cos(rad), half = def.length() / 2;
        double free = Double.POSITIVE_INFINITY;
        boolean held = false;
        boolean here = v.world == Level.OVERWORLD;
        if (here) for (Placed p : placed) {
            if (!p.closed || Math.abs(p.at.y - v.position.y) > 4) continue;
            double dx = p.at.x - v.position.x, dz = p.at.z - v.position.z, along = dx * fx + dz * fz;
            if (along < half - 1 || along > 60 || Math.abs(dx * fz - dz * fx) > 5) continue;
            double track = Math.toRadians(p.yaw), across = Math.abs(fx * Math.cos(track) + fz * Math.sin(track));
            double gap = along - half - 4.8 / Math.max(0.35, across);
            // Already between the barriers: drive on.
            if (gap < -2.2) continue;
            free = Math.min(free, Math.max(0, gap));
            held = true;
        }
        if (here) for (int i = 0; i < lights.size() && i < shown.length; i++) {
            if (shown[i] == LightPhases.GREEN) continue;
            LightPhases.Light l = lights.get(i);
            double dx = l.x() - v.position.x, dz = l.z() - v.position.z, along = dx * fx + dz * fz;
            if (Math.abs(l.y() - v.position.y) > 6 || along < half - 1 || along > 60 || Math.abs(dx * fz - dz * fx) > 9) continue;
            double lamp = Math.toRadians(l.yaw());
            if (-Math.sin(lamp) * fx + Math.cos(lamp) * fz > -0.7) continue; // its lamps face another street
            double gap = along - half - 2.5;
            if (gap < -1.5) continue;
            // On yellow only who can still stop does.
            if (shown[i] == LightPhases.YELLOW && gap < v.speed * v.speed / (2 * brake)) continue;
            free = Math.min(free, Math.max(0, gap));
            held = true;
        }
        for (UUID uuid : waiting) {
            if (uuid.equals(v.uuid)) continue;
            VehicleState u = VehicleManager.INSTANCE.get(uuid);
            VehicleDefinition ud = u == null ? null : VehicleManager.INSTANCE.definition(u.definitionId);
            if (ud == null || u.world != v.world || Math.abs(Math.IEEEremainder(u.yaw - v.yaw, 360)) > 40 || Math.abs(u.position.y - v.position.y) > 4) continue;
            double dx = u.position.x - v.position.x, dz = u.position.z - v.position.z, along = dx * fx + dz * fz;
            if (along < 1 || along > 60 || Math.abs(dx * fz - dz * fx) > 2.2) continue;
            free = Math.min(free, Math.max(0, along - half - ud.length() / 2 - 1.8));
            held = true;
        }
        if (held && free < 40) waiting.add(v.uuid);
        else waiting.remove(v.uuid);
        double limit = !held ? Double.POSITIVE_INFINITY : free < 0.4 ? 0 : Math.sqrt(2 * brake * 0.8 * (free - 0.3));
        // Behind a car that drives the same way: as fast as it does, at a distance that grows with the speed.
        for (VehicleState u : VehicleManager.INSTANCE.all()) {
            if (u == v || u.speed < 1 || u.world != v.world) continue;
            double dx = u.position.x - v.position.x, dz = u.position.z - v.position.z, along = dx * fx + dz * fz;
            if (along < 1 || along > 45 || Math.abs(dx * fz - dz * fx) > 2.2 || Math.abs(u.position.y - v.position.y) > 4) continue;
            VehicleDefinition ud = VehicleManager.INSTANCE.definition(u.definitionId);
            if (ud == null || Math.abs(Math.IEEEremainder(u.yaw - v.yaw, 360)) > 40) continue;
            double gap = along - half - ud.length() / 2 - 2 - 0.7 * Math.abs(v.speed);
            limit = Math.min(limit, gap > 0 ? Math.sqrt(u.speed * u.speed + 2 * brake * 0.7 * gap) : Math.max(1, u.speed + gap * 0.5));
        }
        return limit;
    }

    // -- For the players' screens and the save --------------------------------

    public List<InfraSyncPayload.CrossingEntry> crossingEntries() {
        List<InfraSyncPayload.CrossingEntry> out = new ArrayList<>(placed.size());
        for (Placed p : placed) out.add(new InfraSyncPayload.CrossingEntry(p.at.x, p.at.y, p.at.z, p.yaw, p.closed));
        return out;
    }

    public List<InfraSyncPayload.LightEntry> lightEntries() {
        List<InfraSyncPayload.LightEntry> out = new ArrayList<>(lights.size());
        for (int i = 0; i < lights.size(); i++) {
            LightPhases.Light l = lights.get(i);
            out.add(new InfraSyncPayload.LightEntry(l.x(), l.y(), l.z(), l.yaw(), i < shown.length ? shown[i] : LightPhases.RED));
        }
        return out;
    }

    public void save(CompoundTag nbt) {
        ListTag c = new ListTag(), l = new ListTag();
        for (Crossing crossing : crossings) {
            CompoundTag tag = new CompoundTag();
            tag.putString("line", crossing.lineId());
            tag.putDouble("arc", crossing.arc());
            c.add(tag);
        }
        for (LightPhases.Light light : lights) {
            CompoundTag tag = new CompoundTag();
            tag.putDouble("x", light.x());
            tag.putDouble("y", light.y());
            tag.putDouble("z", light.z());
            tag.putFloat("yaw", light.yaw());
            l.add(tag);
        }
        nbt.put("crossings", c);
        nbt.put("lights", l);
    }

    public void load(CompoundTag nbt) {
        ListTag c = nbt.getListOrEmpty("crossings"), l = nbt.getListOrEmpty("lights");
        for (int i = 0; i < c.size() && i < MOST; i++) {
            CompoundTag tag = c.getCompoundOrEmpty(i);
            crossings.add(new Crossing(tag.getStringOr("line", ""), tag.getDoubleOr("arc", 0)));
        }
        for (int i = 0; i < l.size() && i < MOST; i++) {
            CompoundTag tag = l.getCompoundOrEmpty(i);
            lights.add(new LightPhases.Light(tag.getDoubleOr("x", 0), tag.getDoubleOr("y", 64), tag.getDoubleOr("z", 0), tag.getFloatOr("yaw", 0)));
        }
    }
}
