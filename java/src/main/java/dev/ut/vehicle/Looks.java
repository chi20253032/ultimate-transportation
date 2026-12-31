package dev.ut.vehicle;

import dev.ut.infra.InfraManager;
import dev.ut.road.RoadDriveManager;
import java.util.LinkedHashMap;
import java.util.Map;

/** What a vehicle looks like: its paint, and the words on its destination signs. */
public final class Looks {
    public static final Map<String, Integer> PAINTS = new LinkedHashMap<>();

    static {
        PAINTS.put("赤", 0xC62F2F);
        PAINTS.put("オレンジ", 0xE8782A);
        PAINTS.put("黄", 0xE9B824);
        PAINTS.put("黄緑", 0x7FB53A);
        PAINTS.put("緑", 0x2E8B57);
        PAINTS.put("水色", 0x3FA9D6);
        PAINTS.put("青", 0x2456A6);
        PAINTS.put("紫", 0x7A4FB0);
        PAINTS.put("ピンク", 0xE0709A);
        PAINTS.put("茶", 0x7A5233);
        PAINTS.put("黒", 0x2A2D33);
        PAINTS.put("白", 0xF1F2F4);
        PAINTS.put("金", 0xC9A227);
    }

    public static final int LONGEST_SIGN = 24;

    private Looks() {
    }

    /** The colour for a name or #RRGGBB; -1 for the original paint, -2 for nothing known. */
    public static int paint(String word) {
        String w = word.strip();
        if (w.equals("元") || w.equalsIgnoreCase("off")) return -1;
        Integer known = PAINTS.get(w);
        if (known != null) return known;
        return w.matches("#?[0-9A-Fa-f]{6}") ? Integer.parseInt(w.replace("#", ""), 16) : -2;
    }

    /** The name of a colour, or #RRGGBB when it has none. */
    public static String paintName(int paint) {
        for (Map.Entry<String, Integer> known : PAINTS.entrySet()) if (known.getValue() == paint) return known.getKey();
        return String.format("#%06X", paint);
    }

    public static boolean hasSigns(String definitionId) {
        return switch (definitionId) {
            case "ut:commuter_train_front", "ut:commuter_train_car", "ut:shinkansen_front", "ut:shinkansen_car",
                 "ut:express_front", "ut:express_car", "ut:tram", "ut:city_bus" -> true;
            default -> false;
        };
    }

    /** The words on the signs: what the player set, else where the vehicle is going by itself. */
    public static String sign(VehicleState v) {
        if (!hasSigns(v.definitionId)) return "";
        VehicleState head = VehicleManager.INSTANCE.consistHead(v);
        if (!head.sign.isEmpty()) return head.sign;
        if (!v.sign.isEmpty()) return v.sign;
        String to = "ut:city_bus".equals(v.definitionId)
                ? RoadDriveManager.INSTANCE.goalOf(v.uuid) : InfraManager.INSTANCE.goalOf(head.uuid);
        if (to == null) return "回送";
        if (to.equals(InfraManager.AROUND)) return to;
        String name = to.replaceAll("\\s*\\([^)]*\\)", "").replaceFirst("^駅: ", "").replace(" Station", "").strip();
        String words = name.isEmpty() ? "臨時" : name + " ゆき";
        return words.length() > LONGEST_SIGN ? words.substring(0, LONGEST_SIGN) : words;
    }
}
