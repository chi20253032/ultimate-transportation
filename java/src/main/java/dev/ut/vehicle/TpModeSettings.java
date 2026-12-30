package dev.ut.vehicle;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Autopilot teleport mode (improvement session 4, Team T): a
 * per-player opt-in, default OFF. While ON, a road autopilot drive
 * whose planning escalation is fully exhausted (replans, retreats and
 * the destination fallback all failed) may teleport the vehicle past
 * the impassable section instead of ending the drive in failure —
 * see {@link TeleportRescue} and the hook specification in
 * reports/session4-teleport.md.
 *
 * Runtime-only state, mirroring the other session-scoped settings in
 * this mod: it is NOT written to the world save, so it resets to OFF
 * when the server (or the single-player session) restarts. Only
 * players who explicitly enabled it are in the set, so "absent" and
 * "OFF" are the same thing.
 */
public final class TpModeSettings {

    /** Players who currently have teleport mode ON. */
    private static final Set<UUID> ENABLED = new HashSet<>();

    private TpModeSettings() {
    }

    /** True when the player has teleport mode ON (default OFF). */
    public static boolean isEnabled(UUID playerUuid) {
        return playerUuid != null && ENABLED.contains(playerUuid);
    }

    /** Set the player's teleport mode; returns the new state. */
    public static boolean setEnabled(UUID playerUuid, boolean enabled) {
        if (playerUuid == null) return false;
        if (enabled) {
            ENABLED.add(playerUuid);
        } else {
            ENABLED.remove(playerUuid);
        }
        return enabled;
    }

    /** Forget a player's setting (back to the OFF default). */
    public static void clear(UUID playerUuid) {
        if (playerUuid != null) ENABLED.remove(playerUuid);
    }
}
