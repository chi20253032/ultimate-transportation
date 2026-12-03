package dev.ut.infra;

import java.util.ArrayList;
import java.util.List;

/**
 * Departure-board computation (data layer, mirrored from ut-core's
 * `signal` module). Services leave the origin at firstS + k * headwayS;
 * reaching a given stop adds that stop's travel offset. The board renders
 * whatever rows this class returns; it holds no rendering code itself.
 */
public final class DepartureBoard {
    /** One row of a station departure board. */
    public record Row(double timeS, String destination, long minutesUntil) {
    }

    private DepartureBoard() {
    }

    /** Next `count` departure times (service-clock seconds) at one stop, >= nowS. */
    public static List<Double> nextDepartures(double firstS, double headwayS,
                                              double travelOffsetS, double nowS, int count) {
        List<Double> result = new ArrayList<>();
        if (headwayS <= 0 || count <= 0) return result;
        double base = firstS + travelOffsetS;
        double k0 = nowS <= base ? 0 : Math.ceil((nowS - base) / headwayS);
        for (int i = 0; i < count; i++) {
            result.add(base + (k0 + i) * headwayS);
        }
        return result;
    }

    /** Rows a station departure board should display right now. */
    public static List<Row> board(double firstS, double headwayS, double travelOffsetS,
                                  String destination, double nowS, int count) {
        List<Row> rows = new ArrayList<>();
        for (double t : nextDepartures(firstS, headwayS, travelOffsetS, nowS, count)) {
            rows.add(new Row(t, destination, (long) Math.floor((t - nowS) / 60.0)));
        }
        return rows;
    }
}
