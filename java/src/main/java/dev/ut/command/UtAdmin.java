package dev.ut.command;

import dev.ut.infra.InfraManager;
import dev.ut.phone.RemoteDriveManager;
import dev.ut.phone.TaxiService;
import dev.ut.road.RoadDriveManager;
import dev.ut.vehicle.Names;
import dev.ut.vehicle.VehicleDefinition;
import dev.ut.vehicle.VehicleManager;
import dev.ut.vehicle.VehicleState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Server-side foundation for mod-wide management (improvement
 * session 3, team P). Everything here is plain static logic over the
 * existing managers — no state of its own — so both the /ut admin
 * commands (UtCommands) and the smartphone's management tab
 * (team N, phone/) build on exactly the same behaviour:
 *
 *  - {@link #describe} / {@link #statsText} / {@link #listText}:
 *    read-only reporting (counts, per-vehicle one-liners, state flags).
 *  - {@link #find} / {@link #findMatches}: resolve a full UUID or a
 *    unique UUID prefix to a vehicle.
 *  - {@link #removalBlockers} / {@link #removeSafely} /
 *    {@link #removeConsist}: the safe vehicle-removal path. A vehicle
 *    is never deleted while a player is aboard (seated or standing),
 *    while a taxi session owns it, or — for single removal — while it
 *    belongs to a multi-car consist. Automation attached to the
 *    vehicle (rail autopilot, road autopilot, remote drive, parking
 *    assist) is stopped first, so no manager keeps driving a ghost.
 *    VehicleManager.remove() then drops it from the persistent state,
 *    so a removed vehicle stays removed across restarts.
 *  - {@link #stopAllAutomation}: the global "stop everything" switch.
 *
 * No entities are involved anywhere: vehicles are data objects.
 */
public final class UtAdmin {
    private UtAdmin() {
    }

    // ------------------------------------------------------------------
    // Reporting
    // ------------------------------------------------------------------

    /** One-line description of a vehicle for lists and confirmations. */
    public static String describe(VehicleState v) {
        StringBuilder sb = new StringBuilder();
        sb.append(Names.of(v)).append(" [").append(shortId(v.uuid)).append("]");
        sb.append(String.format(" @ (%.1f, %.1f, %.1f) 速度 %.1f m/s",
                v.position.x, v.position.y, v.position.z, v.speed));
        VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
        if (def != null && "road".equals(def.category())) {
            sb.append(String.format(" バッテリー %.0f%%", v.energy * 100.0));
            if ("battery".equals(def.powerType())) sb.append(v.locked ? " 施錠中" : " 解錠");
        }
        if (!v.riders.isEmpty()) sb.append(" 乗員 ").append(v.riders.size()).append("名");
        List<String> flags = stateFlags(v);
        if (!flags.isEmpty()) sb.append(" [").append(String.join(" / ", flags)).append("]");
        return sb.toString();
    }

    /** Live state flags of a vehicle （自動運転中, タクシーセッション中, 編成 …). */
    public static List<String> stateFlags(VehicleState v) {
        List<String> flags = new ArrayList<>();
        VehicleState head = VehicleManager.INSTANCE.consistHead(v);
        if (InfraManager.INSTANCE.isAutopilot(head.uuid)) flags.add("自動運転中（鉄道）");
        if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) flags.add("自動運転中（道路）");
        if (RemoteDriveManager.INSTANCE.isActive(v.uuid)) flags.add("呼び寄せ・迎車中");
        if (TaxiService.INSTANCE.isTaxiBusy(v.uuid)) flags.add("タクシーセッション中");
        if (VehicleManager.INSTANCE.isParkAssisting(v.uuid)) flags.add("駐車アシスト中");
        if (v.consistId != null) {
            List<VehicleState> members = consistMembers(v);
            flags.add("編成 " + members.size() + "両中 " + (v.consistIndex + 1) + "両目");
        }
        return flags;
    }

    /** Mod-wide statistics as a multi-line text block. */
    public static String statsText() {
        List<VehicleState> all = new ArrayList<>(VehicleManager.INSTANCE.all());
        Map<String, Integer> byCategory = new TreeMap<>();
        Map<String, Integer> byDefinition = new TreeMap<>();
        int riders = 0, standing = 0, locked = 0;
        int railAuto = 0, roadAuto = 0, remote = 0, taxiBusy = 0;
        double batterySum = 0;
        int batteryCount = 0;
        for (VehicleState v : all) {
            VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
            String category = def != null ? def.category() : "unknown";
            byCategory.merge(category, 1, Integer::sum);
            byDefinition.merge(v.definitionId, 1, Integer::sum);
            riders += v.riders.size();
            standing += VehicleManager.INSTANCE.standingAboard(v.uuid).size();
            if (v.locked) locked++;
            VehicleState head = VehicleManager.INSTANCE.consistHead(v);
            if (head == v && InfraManager.INSTANCE.isAutopilot(v.uuid)) railAuto++;
            if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) roadAuto++;
            if (RemoteDriveManager.INSTANCE.isActive(v.uuid)) remote++;
            if (TaxiService.INSTANCE.isTaxiBusy(v.uuid)) taxiBusy++;
            if (def != null && "battery".equals(def.powerType())) {
                batterySum += v.energy;
                batteryCount++;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("ULTIMATE TRANSPORTATION 管理 — 統計\n");
        sb.append("車両総数: ").append(all.size()).append("\n");
        sb.append("カテゴリ別: ");
        if (byCategory.isEmpty()) sb.append("なし");
        boolean first = true;
        for (Map.Entry<String, Integer> e : byCategory.entrySet()) {
            if (!first) sb.append(" / ");
            sb.append(e.getKey()).append(" ").append(e.getValue());
            first = false;
        }
        sb.append("\n");
        sb.append("車種別: ");
        if (byDefinition.isEmpty()) sb.append("なし");
        first = true;
        for (Map.Entry<String, Integer> e : byDefinition.entrySet()) {
            if (!first) sb.append(" / ");
            sb.append(e.getKey().replace("ut:", "")).append(" ").append(e.getValue());
            first = false;
        }
        sb.append("\n");
        sb.append("乗員: ").append(riders).append("名（車内立ち ").append(standing).append("名）\n");
        sb.append("自動運転: 鉄道 ").append(railAuto).append(" / 道路 ").append(roadAuto)
                .append(" / 呼び寄せ・迎車 ").append(remote).append("\n");
        sb.append("タクシーセッション中: ").append(taxiBusy).append(" / 施錠中: ").append(locked).append("\n");
        if (batteryCount > 0) {
            sb.append(String.format("バッテリー平均: %.0f%%（%d台）\n",
                    batterySum / batteryCount * 100.0, batteryCount));
        }
        sb.append("鉄道ネットワーク: ").append(InfraManager.INSTANCE.anchorSet()
                ? "アンカー設定済み（" + InfraManager.INSTANCE.routes().size() + "路線）"
                : "アンカー未設定");
        return sb.toString();
    }

    /** Detailed vehicle list, optionally filtered by category (rail/road/air/water). */
    public static String listText(String category) {
        List<VehicleState> all = new ArrayList<>(VehicleManager.INSTANCE.all());
        all.sort((a, b) -> a.definitionId.compareTo(b.definitionId));
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (VehicleState v : all) {
            if (category != null) {
                VehicleDefinition def = VehicleManager.INSTANCE.definition(v.definitionId);
                if (def == null || !category.equals(def.category())) continue;
            }
            sb.append("- ").append(describe(v)).append(" ").append(v.uuid).append("\n");
            shown++;
        }
        if (shown == 0) return "車両がありません。";
        return "車両一覧（" + shown + "台）:\n" + sb.toString().stripTrailing();
    }

    // ------------------------------------------------------------------
    // Lookup
    // ------------------------------------------------------------------

    public static String shortId(UUID uuid) {
        String s = uuid.toString();
        return s.substring(0, 8);
    }

    /**
     * All vehicles whose UUID starts with the given text (case
     * insensitive), or the exact vehicle when a full UUID is given.
     */
    public static List<VehicleState> findMatches(String text) {
        List<VehicleState> out = new ArrayList<>();
        if (text == null) return out;
        String needle = text.trim().toLowerCase();
        if (needle.isEmpty()) return out;
        try {
            VehicleState exact = VehicleManager.INSTANCE.get(UUID.fromString(needle));
            if (exact != null) {
                out.add(exact);
                return out;
            }
        } catch (IllegalArgumentException ignored) {
            // Not a full UUID: fall through to prefix matching.
        }
        if (needle.length() < 4) return out;
        for (VehicleState v : VehicleManager.INSTANCE.all()) {
            if (v.uuid.toString().startsWith(needle)) out.add(v);
        }
        return out;
    }

    /** The unique vehicle matching a full UUID or prefix, or null. */
    public static VehicleState find(String text) {
        List<VehicleState> matches = findMatches(text);
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /** All surviving vehicles sharing the consist of {@code v} (itself included). */
    public static List<VehicleState> consistMembers(VehicleState v) {
        List<VehicleState> out = new ArrayList<>();
        if (v.consistId == null) {
            out.add(v);
            return out;
        }
        for (VehicleState other : VehicleManager.INSTANCE.all()) {
            if (v.consistId.equals(other.consistId)) out.add(other);
        }
        out.sort((a, b) -> Integer.compare(a.consistIndex, b.consistIndex));
        return out;
    }

    // ------------------------------------------------------------------
    // Safe removal
    // ------------------------------------------------------------------

    public record RemoveOutcome(boolean ok, String message) {
    }

    /**
     * Reasons a vehicle must not be deleted right now (empty = safe).
     * Single removal also refuses multi-car consist members; consist
     * removal passes {@code wholeConsist} and checks every car instead.
     */
    public static List<String> removalBlockers(VehicleState v, boolean wholeConsist) {
        List<String> reasons = new ArrayList<>();
        if (!v.riders.isEmpty()) {
            reasons.add("乗員がいます（" + v.riders.size() + "名）");
        }
        if (!VehicleManager.INSTANCE.standingAboard(v.uuid).isEmpty()) {
            reasons.add("車内に立っているプレイヤーがいます");
        }
        if (TaxiService.INSTANCE.isTaxiBusy(v.uuid)) {
            reasons.add("タクシーセッション中です");
        }
        if (!wholeConsist && v.consistId != null && consistMembers(v).size() > 1) {
            reasons.add("編成（" + consistMembers(v).size()
                    + "両）に属しています。編成ごと削除は /ut remove consist <uuid> を使ってください");
        }
        return reasons;
    }

    /** Stop every automation attached to one vehicle (never its riders). */
    private static void stopAutomation(VehicleState v) {
        VehicleState head = VehicleManager.INSTANCE.consistHead(v);
        if (InfraManager.INSTANCE.isAutopilot(head.uuid)) {
            InfraManager.INSTANCE.stopAutopilot(head);
        }
        if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
            RoadDriveManager.INSTANCE.cancel(v.uuid, true);
        }
        if (RemoteDriveManager.INSTANCE.isActive(v.uuid)) {
            RemoteDriveManager.INSTANCE.cancel(v.uuid, true);
        }
        VehicleManager.INSTANCE.cancelParkAssist(v.uuid);
    }

    /**
     * Remove one vehicle safely: refuses (with reasons) while blocked,
     * otherwise stops its automation first and removes it from the
     * manager — which also removes it from the persistent state, so it
     * does not come back after a restart.
     */
    public static RemoveOutcome removeSafely(VehicleState v) {
        List<String> blockers = removalBlockers(v, false);
        if (!blockers.isEmpty()) {
            return new RemoveOutcome(false,
                    "削除できません: " + describe(v) + " — " + String.join("、", blockers));
        }
        String desc = describe(v);
        stopAutomation(v);
        boolean ok = VehicleManager.INSTANCE.remove(v.uuid);
        return ok
                ? new RemoveOutcome(true, "削除しました: " + desc)
                : new RemoveOutcome(false, "削除に失敗しました（既に存在しません）: " + desc);
    }

    /** Remove the whole consist {@code member} belongs to, atomically checked first. */
    public static RemoveOutcome removeConsist(VehicleState member) {
        List<VehicleState> members = consistMembers(member);
        if (members.size() <= 1) {
            return removeSafely(member);
        }
        for (VehicleState car : members) {
            List<String> blockers = removalBlockers(car, true);
            if (!blockers.isEmpty()) {
                return new RemoveOutcome(false, "編成を削除できません: " + describe(car)
                        + " — " + String.join("、", blockers));
            }
        }
        VehicleState head = members.get(0);
        String headDesc = describe(head); // capture before removal (consist links vanish after)
        if (InfraManager.INSTANCE.isAutopilot(head.uuid)) {
            InfraManager.INSTANCE.stopAutopilot(head);
        }
        int removed = 0;
        for (VehicleState car : members) {
            stopAutomation(car);
            if (VehicleManager.INSTANCE.remove(car.uuid)) removed++;
        }
        return new RemoveOutcome(true,
                "編成ごと削除しました（" + removed + "両）: 先頭 " + headDesc);
    }

    // ------------------------------------------------------------------
    // Global switches
    // ------------------------------------------------------------------

    /** Stop every autopilot / remote drive / parking assist in the world. */
    public static String stopAllAutomation() {
        int rail = 0, road = 0, remote = 0, assist = 0;
        for (VehicleState v : new ArrayList<>(VehicleManager.INSTANCE.all())) {
            VehicleState head = VehicleManager.INSTANCE.consistHead(v);
            if (head == v && InfraManager.INSTANCE.isAutopilot(v.uuid)) {
                InfraManager.INSTANCE.stopAutopilot(v);
                rail++;
            }
            if (RoadDriveManager.INSTANCE.isDriving(v.uuid)) {
                RoadDriveManager.INSTANCE.cancel(v.uuid, true);
                road++;
            }
            if (RemoteDriveManager.INSTANCE.isActive(v.uuid)) {
                RemoteDriveManager.INSTANCE.cancel(v.uuid, true);
                remote++;
            }
            if (VehicleManager.INSTANCE.isParkAssisting(v.uuid)) {
                VehicleManager.INSTANCE.cancelParkAssist(v.uuid);
                assist++;
            }
        }
        return String.format(
                "全ての自動運転を停止しました（鉄道 %d / 道路 %d / 呼び寄せ・迎車 %d / 駐車アシスト %d）。",
                rail, road, remote, assist);
    }
}
