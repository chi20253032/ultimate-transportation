package dev.ut.infra;

import net.minecraft.util.math.Vec3d;

/**
 * A station/stop on a route (data model). `arcM` is the stop's arc-length
 * position along its route, used by {@link SignalLogic} and timetable math;
 * `travelOffsetS` is the scheduled running time from the route origin,
 * used by {@link DepartureBoard}.
 */
public record Station(String id, String routeId, String name, Vec3d position,
                      double arcM, double travelOffsetS) {
}
