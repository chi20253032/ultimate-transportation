package dev.ut.vehicle;

import java.util.Map;

/** What the vehicles are called on the screens and in the chat. */
public final class Names {
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("ut:commuter_train_front", "通勤電車（先頭車）"),
            Map.entry("ut:commuter_train_car", "通勤電車（中間車）"),
            Map.entry("ut:shinkansen_front", "新幹線（先頭車）"),
            Map.entry("ut:shinkansen_car", "新幹線（中間車）"),
            Map.entry("ut:maglev_shinkansen", "リニア新幹線"),
            Map.entry("ut:express_front", "展望特急（先頭車）"),
            Map.entry("ut:express_car", "展望特急（中間車）"),
            Map.entry("ut:tram", "路面電車"),
            Map.entry("ut:city_car", "乗用車"),
            Map.entry("ut:taxi", "タクシー"),
            Map.entry("ut:city_bus", "路線バス"),
            Map.entry("ut:freight_truck", "トラック"),
            Map.entry("ut:small_plane", "軽飛行機"),
            Map.entry("ut:helicopter", "ヘリコプター"),
            Map.entry("ut:ferry", "フェリー"));

    private Names() {
    }

    public static String of(String definitionId) {
        String name = NAMES.get(definitionId);
        return name != null ? name : definitionId.startsWith("ut:") ? definitionId.substring(3) : definitionId;
    }

    public static String of(VehicleState v) {
        return of(v.definitionId);
    }
}
