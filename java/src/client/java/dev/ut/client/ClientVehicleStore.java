package dev.ut.client;

import dev.ut.network.VehicleSyncPayload;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side mirror of the server's vehicle data (rendering only).
 *
 * <p>Session 4 (Team M) rework of the interpolation core. The previous
 * scheme kept only two snapshots (previous/current) and a playback
 * clock that advanced in real time but was capped at the newest
 * snapshot's arrival. Measured against real arrival jitter that had
 * three visible defects:
 * <ul>
 *   <li>The lerp denominator was the RAW last arrival interval, so a
 *       late snapshot stretched the next segment and an early one
 *       compressed it — vehicles visibly pulsed in speed at 10 Hz.</li>
 *   <li>When a snapshot arrived while the clock was still mid-segment
 *       (the normal case right after a late one), the rendered
 *       position JUMPED forward to the snapshot point, skipping the
 *       unplayed remainder of the old segment. Alternating lag and
 *       jump is exactly the reported かくかく.</li>
 *   <li>A late snapshot froze the vehicle at the newest point until
 *       the next one arrived (no extrapolation at all).</li>
 * </ul>
 *
 * <p>The store now keeps a short arrival-stamped history per vehicle
 * and renders at a playback time of {@code now - delay}, where the
 * delay is 1.5x a smoothed (EMA) estimate of the snapshot interval,
 * clamped to [100, 300] ms. The playback time is a pure function of
 * the wall clock, so snapshot arrivals never disturb it: the two
 * history entries bracketing it define the segment, arrivals only
 * append future segments, and segment boundaries are continuous by
 * construction (adjacent segments share an endpoint). If the playback
 * time runs past the newest entry (snapshot late by more than the
 * delay), the last segment's velocity is extrapolated for at most
 * ~45 ms instead of freezing. Segments that cannot be real motion —
 * teleports (unstuck recovery, admin TP, spawn relocation): distance
 * far beyond what the reported speed allows over the segment, a
 * heading swing over 120 degrees, or a definition change — are
 * flagged on arrival and rendered as a snap, never a world-crossing
 * sweep.
 *
 * <p>The published current/previous maps are replaced wholesale on
 * every snapshot (never mutated in place): the old clear()+putAll()
 * could be observed mid-replacement by the render thread, dropping
 * the previous entry for one frame and stepping that vehicle straight
 * to its newest position.
 *
 * <p>Session 2's verified behaviours are preserved: the rider camera
 * is placed from this same interpolated transform (see
 * RiderViewSmoother), and yaw always interpolates along the shortest
 * arc. The server-side yaw-follow for seated players is untouched.
 */
public class ClientVehicleStore {
    public static final ClientVehicleStore INSTANCE = new ClientVehicleStore();

    /** Snapshots kept per vehicle (~0.8 s at the 10 Hz cadence). */
    private static final int HISTORY_MAX = 8;
    /** Playback delay = this factor x the smoothed snapshot interval. */
    private static final double DELAY_FACTOR = 1.5;
    private static final long DELAY_MIN_NANOS = 100_000_000L;
    private static final long DELAY_MAX_NANOS = 300_000_000L;
    /** Hard cap on underrun extrapolation past the newest snapshot. */
    private static final long EXTRAP_MAX_NANOS = 45_000_000L;
    private static final long NOMINAL_INTERVAL_NANOS = 100_000_000L;

    /** One arrival-stamped snapshot entry for one vehicle. */
    private record Timed(long atNanos, VehicleSyncPayload.Entry entry, boolean snapFromPrev) {
    }

    private final Object lock = new Object();
    /** Per-vehicle snapshot history, oldest first. Guarded by lock. */
    private final Map<UUID, Deque<Timed>> history = new HashMap<>();
    /** Newest snapshot per vehicle (published by atomic swap). */
    private volatile Map<UUID, VehicleSyncPayload.Entry> vehicles = Map.of();
    /** Second-newest snapshot per vehicle (published by atomic swap). */
    private volatile Map<UUID, VehicleSyncPayload.Entry> previous = Map.of();
    /** EMA of the snapshot arrival interval (nanos). */
    private volatile double smoothedIntervalNanos = NOMINAL_INTERVAL_NANOS;
    private volatile long lastApplyNanos;
    /**
     * Playback time for the current frame, computed once per frame by
     * {@link #advanceFrameClock()} so the renderer, the RT bridge and
     * the rider smoother all sample the exact same instant.
     */
    private volatile long framePlayTimeNanos;

    private ClientVehicleStore() {
    }

    public void apply(VehicleSyncPayload payload) {
        long now = System.nanoTime();
        // What did not change is still there, and counts as seen again now, so that it does not run on.
        Map<UUID, VehicleSyncPayload.Entry> next = payload.full() ? new HashMap<>() : new HashMap<>(vehicles);
        payload.gone().forEach(next::remove);
        for (VehicleSyncPayload.Entry e : payload.vehicles()) {
            next.put(e.uuid(), e);
        }
        synchronized (lock) {
            if (lastApplyNanos != 0) {
                long gap = now - lastApplyNanos;
                // Ignore absurd gaps (world load, long pause): the EMA
                // describes the steady cadence, not the interruptions.
                if (gap > 20_000_000L && gap < 1_000_000_000L) {
                    smoothedIntervalNanos += 0.25 * (gap - smoothedIntervalNanos);
                }
            }
            // Despawned vehicles lose their history immediately, so a
            // UUID can never resurrect a stale segment later.
            history.keySet().retainAll(next.keySet());
            for (VehicleSyncPayload.Entry e : next.values()) {
                Deque<Timed> dq = history.computeIfAbsent(e.uuid(), k -> new ArrayDeque<>());
                Timed prev = dq.peekLast();
                boolean snap = prev != null && isSnapSegment(prev, e, now);
                dq.addLast(new Timed(now, e, snap));
                while (dq.size() > HISTORY_MAX) dq.pollFirst();
            }
            previous = vehicles;
            vehicles = next;
            lastApplyNanos = now;
        }
    }

    /**
     * True when the segment from the previous snapshot to {@code e}
     * cannot be continuous motion and must be rendered as a snap:
     * a teleport / relocation rather than travel.
     */
    private static boolean isSnapSegment(Timed prev, VehicleSyncPayload.Entry e, long now) {
        VehicleSyncPayload.Entry p = prev.entry();
        if (!p.definitionId().equals(e.definitionId())) return true;
        double dtSec = Math.max(0.001, (now - prev.atNanos()) / 1_000_000_000.0);
        double dx = e.x() - p.x(), dy = e.y() - p.y(), dz = e.z() - p.z();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        // Plausible travel over this segment, from the faster of the
        // two reported speeds, with generous headroom for acceleration
        // and for arrival jitter stretching the segment. Anything far
        // beyond it is a teleport (maglev at full speed covers ~14 m
        // per nominal segment; its threshold lands near 50 m).
        double speed = Math.max(Math.abs(p.speed()), Math.abs(e.speed()));
        double plausible = Math.max(24.0, speed * dtSec * 3.0 + 10.0);
        if (dist > plausible) return true;
        double dyaw = Math.abs(((e.yaw() - p.yaw() + 540.0) % 360.0) - 180.0);
        return dyaw > 120.0;
    }

    /**
     * Compute this frame's playback time. Called once per frame from
     * the GameRenderer mixin (via RiderViewSmoother), before any
     * interpolated entry is read for that frame.
     */
    public void advanceFrameClock() {
        long delay = (long) (smoothedIntervalNanos * DELAY_FACTOR);
        if (delay < DELAY_MIN_NANOS) delay = DELAY_MIN_NANOS;
        if (delay > DELAY_MAX_NANOS) delay = DELAY_MAX_NANOS;
        framePlayTimeNanos = System.nanoTime() - delay;
    }

    /** Forget everything (item 1: no stale vehicles across worlds). */
    public void clear() {
        synchronized (lock) {
            history.clear();
            vehicles = Map.of();
            previous = Map.of();
            lastApplyNanos = 0;
            smoothedIntervalNanos = NOMINAL_INTERVAL_NANOS;
            framePlayTimeNanos = 0;
        }
    }

    public Collection<VehicleSyncPayload.Entry> all() {
        return vehicles.values();
    }

    public VehicleSyncPayload.Entry get(UUID uuid) {
        return vehicles.get(uuid);
    }

    public VehicleSyncPayload.Entry previous(UUID uuid) {
        return previous.get(uuid);
    }

    /**
     * The entry to render THIS frame: position / yaw / pitch sampled
     * from the vehicle's snapshot history at the frame's playback
     * time (see the class doc). Discrete state (doors, lights, speed,
     * riders, ...) is taken from the active segment's newer endpoint,
     * so it changes in step with the rendered motion. Falls back to
     * the current entry when no usable history exists (first sight).
     */
    public VehicleSyncPayload.Entry interpolated(VehicleSyncPayload.Entry curr) {
        long playTime = framePlayTimeNanos;
        if (playTime == 0) { // no frame hook yet (early frames)
            long delay = (long) (smoothedIntervalNanos * DELAY_FACTOR);
            playTime = System.nanoTime() - Math.min(DELAY_MAX_NANOS,
                    Math.max(DELAY_MIN_NANOS, delay));
        }
        synchronized (lock) {
            Deque<Timed> dq = history.get(curr.uuid());
            if (dq == null || dq.isEmpty()) return curr;
            Timed newest = dq.peekLast();
            if (dq.size() == 1) return newest.entry();
            if (playTime <= dq.peekFirst().atNanos()) {
                // Playback older than the buffer (startup): the oldest
                // known transform, with the newest discrete state.
                return withTransform(newest.entry(), dq.peekFirst().entry());
            }
            if (playTime >= newest.atNanos()) {
                return extrapolate(dq, newest, playTime);
            }
            // Find the bracketing segment: the first entry at or after
            // the playback time, paired with its predecessor.
            Timed before = null;
            for (Timed t : dq) {
                if (t.atNanos() >= playTime) {
                    if (before == null) return t.entry();
                    if (t.snapFromPrev()) return t.entry(); // teleport: snap
                    long span = t.atNanos() - before.atNanos();
                    if (span <= 0) return t.entry();
                    double alpha = (playTime - before.atNanos()) / (double) span;
                    return lerp(before.entry(), t.entry(), alpha);
                }
                before = t;
            }
            return newest.entry();
        }
    }

    /**
     * Playback ran past the newest snapshot (it is late arriving):
     * continue along the last segment's velocity for a short, capped
     * time instead of freezing in place. The cap keeps the overshoot
     * on a sudden stop small (and braking is already reflected in the
     * last segment's velocity, so the error there is second-order).
     */
    private static VehicleSyncPayload.Entry extrapolate(Deque<Timed> dq, Timed newest, long playTime) {
        long extra = playTime - newest.atNanos();
        if (extra > EXTRAP_MAX_NANOS) extra = EXTRAP_MAX_NANOS;
        if (extra <= 0 || newest.snapFromPrev()) return newest.entry();
        // The entry before the newest defines the velocity.
        Timed before = null;
        for (Timed t : dq) {
            if (t == newest) break;
            before = t;
        }
        if (before == null) return newest.entry();
        long span = newest.atNanos() - before.atNanos();
        if (span <= 0) return newest.entry();
        // Never extrapolate more than 40% of the segment it extends.
        long capBySegment = (long) (span * 0.4);
        if (extra > capBySegment) extra = capBySegment;
        if (extra <= 0) return newest.entry();
        double alpha = 1.0 + extra / (double) span;
        return lerp(before.entry(), newest.entry(), alpha);
    }

    /** {@code base}'s discrete state carried on {@code t}'s transform. */
    private static VehicleSyncPayload.Entry withTransform(VehicleSyncPayload.Entry base,
                                                          VehicleSyncPayload.Entry t) {
        return new VehicleSyncPayload.Entry(base.uuid(), base.definitionId(), t.x(), t.y(), t.z(),
                t.yaw(), t.pitch(), base.speed(), base.doorsOpen(), base.lightsOn(),
                base.energy(), base.locked(), base.autopilot(), base.riders(),
                base.riderSeats(), base.standing(), base.paint(), base.sign());
    }

    /** Linear position/pitch + shortest-arc yaw blend; alpha may exceed 1 (extrapolation). */
    private static VehicleSyncPayload.Entry lerp(VehicleSyncPayload.Entry prev,
                                                 VehicleSyncPayload.Entry curr, double alpha) {
        double x = prev.x() + (curr.x() - prev.x()) * alpha;
        double y = prev.y() + (curr.y() - prev.y()) * alpha;
        double z = prev.z() + (curr.z() - prev.z()) * alpha;
        // Shortest-arc yaw interpolation (wrap at ±180).
        double dyaw = ((curr.yaw() - prev.yaw() + 540.0) % 360.0) - 180.0;
        float yaw = (float) (prev.yaw() + dyaw * alpha);
        float pitch = (float) (prev.pitch() + (curr.pitch() - prev.pitch()) * alpha);
        return new VehicleSyncPayload.Entry(curr.uuid(), curr.definitionId(), x, y, z,
                yaw, pitch, curr.speed(), curr.doorsOpen(), curr.lightsOn(),
                curr.energy(), curr.locked(), curr.autopilot(), curr.riders(),
                curr.riderSeats(), curr.standing(), curr.paint(), curr.sign());
    }
}
