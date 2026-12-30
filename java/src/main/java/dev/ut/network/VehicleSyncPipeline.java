package dev.ut.network;

import dev.ut.infra.InfraManager;
import dev.ut.parallel.UtExecutors;
import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Vehicle snapshot pipeline (session 3, Team U — multi-core sync).
 *
 * Building a {@link VehicleSyncPayload} from live vehicle states used
 * to happen entirely on the server thread (string building for every
 * rider UUID, list assembly, manager queries — measured at ~0.7 ms for
 * 200 vehicles on the dev VM, every 2 ticks). The pipeline splits it:
 *
 * <ol>
 *   <li>{@link #capture} — MAIN THREAD ONLY. Copies every value the
 *       payload needs out of the live states into immutable
 *       {@link Sample} records. This is the only step that touches
 *       shared state, and it is deliberately cheap: primitive field
 *       reads and small map copies, no string building.</li>
 *   <li>{@link #build} / {@link #buildAsync} — pure functions of the
 *       samples (UUID string conversion, entry assembly). Safe to run
 *       on {@link UtExecutors} workers; the result is handed back and
 *       SENT from the main thread by the caller.</li>
 * </ol>
 *
 * Samples are deep copies: {@link Vec3d}-free primitives, immutable
 * lists, and the rider/standing UUID sets copied into lists. A worker
 * can therefore never observe a half-updated vehicle, and two builds
 * can never interleave writes — there are no writes to share.
 */
public final class VehicleSyncPipeline {
    private VehicleSyncPipeline() {
    }

    /** Immutable per-vehicle snapshot input (main-thread capture). */
    public record Sample(UUID uuid, String definitionId,
                         double x, double y, double z,
                         float yaw, float pitch, double speed,
                         boolean doorsOpen, boolean lightsOn,
                         double energy, boolean locked, boolean autopilot,
                         List<UUID> riderIds, List<Integer> riderSeats,
                         List<UUID> standingIds, int paint, String sign) {
    }

    /**
     * Capture samples from live states. MUST be called on the server
     * thread — it reads VehicleState fields and manager maps.
     */
    public static List<Sample> capture(Collection<VehicleState> states) {
        List<Sample> out = new ArrayList<>(states.size());
        for (VehicleState v : states) {
            boolean autopilot = InfraManager.INSTANCE.isAutopilot(VehicleManager.INSTANCE.consistHead(v).uuid)
                    || RoadDriveManager.INSTANCE.isDriving(v.uuid);
            List<UUID> riderIds = new ArrayList<>(v.riders.size());
            List<Integer> riderSeats = new ArrayList<>(v.riders.size());
            for (Map.Entry<UUID, Integer> r : v.riders.entrySet()) {
                riderIds.add(r.getKey());
                riderSeats.add(r.getValue());
            }
            List<UUID> standing = new ArrayList<>(VehicleManager.INSTANCE.standingAboard(v.uuid));
            out.add(new Sample(v.uuid, v.definitionId,
                    v.position.x, v.position.y, v.position.z,
                    v.yaw, v.pitch, v.speed, v.doorsOpen, v.lightsOn,
                    v.energy, v.locked, autopilot,
                    List.copyOf(riderIds), List.copyOf(riderSeats), List.copyOf(standing), v.paint,
                    dev.ut.vehicle.Looks.sign(v)));
        }
        return out;
    }

    /** Assemble one payload entry from a sample (pure, any thread). */
    public static VehicleSyncPayload.Entry toEntry(Sample s) {
        List<String> riders = new ArrayList<>(s.riderIds().size());
        for (UUID u : s.riderIds()) riders.add(u.toString());
        List<String> standing = new ArrayList<>(s.standingIds().size());
        for (UUID u : s.standingIds()) standing.add(u.toString());
        return new VehicleSyncPayload.Entry(s.uuid(), s.definitionId(),
                s.x(), s.y(), s.z(), s.yaw(), s.pitch(), s.speed(),
                s.doorsOpen(), s.lightsOn(), s.energy(), s.locked(), s.autopilot(),
                riders, s.riderSeats(), standing, s.paint(), s.sign());
    }

    /** Build a payload from samples sequentially (pure, any thread). */
    public static VehicleSyncPayload build(List<Sample> samples) {
        List<VehicleSyncPayload.Entry> entries = new ArrayList<>(samples.size());
        for (Sample s : samples) entries.add(toEntry(s));
        return new VehicleSyncPayload(entries);
    }

    /**
     * Build a payload from samples on the worker pool: the sample list
     * is chunked across the pool and re-merged in order. Small inputs
     * build inline — the thread hop costs more than the work.
     */
    public static CompletableFuture<VehicleSyncPayload> buildAsync(List<Sample> samples) {
        if (samples.size() < 32) {
            return CompletableFuture.completedFuture(build(samples));
        }
        return UtExecutors.mapAsync(samples, VehicleSyncPipeline::toEntry)
                .thenApply(VehicleSyncPayload::new);
    }
}
