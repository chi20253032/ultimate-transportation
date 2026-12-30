package dev.ut.vehicle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/**
 * Train consist coupling via the "trail follower" model (same algorithm as
 * the Rust ut-core): the head car records a position trail; each follower is
 * placed on the trail at (car length + gap) * index behind the head, so
 * coupled cars follow curves and switches naturally.
 */
public class Consist {
    public final UUID id;
    /** vehicle uuids, head first */
    public final List<UUID> carUuids = new ArrayList<>();
    private final Deque<Sample> trail = new ArrayDeque<>();
    private static final int MAX_TRAIL_POINTS = 4096;
    private static final double MIN_POINT_SPACING = 0.25;
    public static final double COUPLING_GAP = 0.8;

    private record Sample(Vec3 pos, float yaw) {
    }

    public Consist(UUID id) {
        this.id = id;
    }

    /** Forgets the way the train came; it is laid out anew from where the cars stand. */
    public void forgetTrail() {
        trail.clear();
    }

    /** Lays the trail through the cars where they stand (last car first), for a train that has not moved yet. */
    public void layTrail(List<VehicleState> carsHeadFirst) {
        if (!trail.isEmpty() || carsHeadFirst.size() < 2) return;
        VehicleState tail = carsHeadFirst.getLast();
        double rad = Math.toRadians(tail.yaw);
        // Straight on behind the last car, so that every car finds its place at once.
        trail.addLast(new Sample(tail.position.add(Math.sin(rad) * 60, 0, -Math.cos(rad) * 60), tail.yaw));
        for (int i = carsHeadFirst.size() - 1; i >= 0; i--) {
            VehicleState car = carsHeadFirst.get(i);
            trail.addLast(new Sample(car.position, car.yaw));
        }
    }

    public void pushHead(Vec3 pos, float yaw) {
        Sample last = trail.peekLast();
        if (last != null && last.pos().distanceTo(pos) < MIN_POINT_SPACING) return;
        trail.addLast(new Sample(pos, yaw));
        while (trail.size() > MAX_TRAIL_POINTS) trail.removeFirst();
    }

    /** Position/yaw at {@code distance} metres behind the newest trail point, or null. */
    public Sample sampleBehind(double distance) {
        if (trail.size() < 2) return trail.peekLast();
        double remaining = distance;
        List<Sample> pts = new ArrayList<>(trail);
        for (int i = pts.size() - 1; i > 0; i--) {
            Sample cur = pts.get(i);
            Sample next = pts.get(i - 1);
            double seg = cur.pos().distanceTo(next.pos());
            if (remaining <= seg) {
                double t = seg < 1e-9 ? 0 : remaining / seg;
                Vec3 p = cur.pos().lerp(next.pos(), t);
                return new Sample(p, next.yaw());
            }
            remaining -= seg;
        }
        return null;
    }

    public static double offsetFor(int index, double carLength) {
        return index * (carLength + COUPLING_GAP);
    }

    // Accessors used by VehicleManager (Sample is private; expose plain data).
    public Vec3 samplePosBehind(double distance) {
        Sample s = sampleBehind(distance);
        return s == null ? null : s.pos();
    }

    public float sampleYawBehind(double distance) {
        Sample s = sampleBehind(distance);
        return s == null ? 0f : s.yaw();
    }
}
