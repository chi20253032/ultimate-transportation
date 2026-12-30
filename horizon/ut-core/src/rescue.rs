//! Last-resort teleport rescue for buried / wedged vehicles, and
//! the autopilot teleport mode (Java edition, session 4, Team T:
//! `VehicleManager` stuck recovery + `TeleportRescue` /
//! `TpModeSettings`).
//!
//! A teleport here only rewrites the vehicle's server-side position
//! data — riders follow through the platform's existing rider-follow,
//! exactly like a push-out. No entity is involved at any point.
//!
//! The world knowledge this logic needs (is this spot free? is the
//! chunk loaded?) belongs to the platform layer, so landing searches
//! take a spot-test closure: given a candidate position (the vehicle
//! body's reference point), it answers whether the vehicle may be
//! placed there — the same test the platform's push-out uses (no
//! blocks inside the body box, no other vehicle there, solid ground
//! below for road vehicles, chunk loaded).

use crate::math::Vec3;
use crate::vehicle::Category;
use std::collections::HashMap;

/// Consecutive failed automatic recoveries required before the
/// teleport may fire (Java: `FAILED_RECOVERIES_BEFORE_TELEPORT`).
pub const FAILED_RECOVERIES_BEFORE_TELEPORT: u32 = 3;
/// Continuous proven-stuck time required before the teleport may
/// fire (Java: `MIN_STUCK_TICKS_BEFORE_TELEPORT` = 60 ticks at
/// 20 Hz = 3.0 s).
pub const MIN_STUCK_S: f64 = 3.0;
/// Consecutive failed manual unstuck presses before the teleport
/// (Java: `MANUAL_UNSTICK_FAILURES_BEFORE_TELEPORT`).
pub const MANUAL_FAILURES_BEFORE_TELEPORT: u32 = 3;
/// How high the rescue search lifts straight up before widening
/// (Java: `RESCUE_LIFT_MAX`).
pub const RESCUE_LIFT_MAX_M: f64 = 16.0;
/// Outermost ring radius of the rescue search (Java:
/// `RESCUE_SEARCH_RADIUS`).
pub const RESCUE_SEARCH_RADIUS_M: f64 = 24.0;
/// Farthest a drive-mode teleport hop may carry a vehicle (Java:
/// `TeleportRescue.MAX_DRIVE_TELEPORT_DISTANCE`).
pub const MAX_DRIVE_TELEPORT_DISTANCE_M: f64 = 48.0;

/// Per-vehicle stuck bookkeeping for the rescue escalation. The
/// platform calls [`StuckTracker::note_failure`] /
/// [`StuckTracker::note_success`] from its push-out / separation
/// attempts and [`StuckTracker::note_stuck_tick`] every tick the
/// vehicle is provably buried or wedged; the teleport fires only
/// when the failure count AND the continuous stuck clock are both
/// past their thresholds — never on a single detection.
#[derive(Debug, Clone, Default)]
pub struct StuckTracker {
    consecutive_failures: u32,
    stuck_s: f64,
    manual_failures: u32,
}

impl StuckTracker {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn consecutive_failures(&self) -> u32 {
        self.consecutive_failures
    }

    pub fn stuck_s(&self) -> f64 {
        self.stuck_s
    }

    /// One tick in a provably stuck state (buried per the platform's
    /// sample test, or deep vehicle overlap).
    pub fn note_stuck_tick(&mut self, dt: f64) {
        self.stuck_s += dt;
    }

    /// One tick NOT stuck: the continuous clock stops (the failure
    /// count is kept — it is about consecutive failed attempts, and
    /// attempts only run while stuck).
    pub fn note_free_tick(&mut self) {
        self.stuck_s = 0.0;
    }

    /// An automatic recovery attempt (push-out / separation) failed.
    pub fn note_failure(&mut self) {
        self.consecutive_failures += 1;
    }

    /// A recovery succeeded, or the vehicle is being driven by an
    /// active autopilot drive (driven vehicles are the drive
    /// manager's responsibility — Java clears the counter while a
    /// drive owns the vehicle, so the escalation re-arms cleanly
    /// when the drive ends).
    pub fn note_success(&mut self) {
        self.consecutive_failures = 0;
        self.stuck_s = 0.0;
    }

    /// May the automatic escalation fire now?
    pub fn should_teleport(&self) -> bool {
        self.consecutive_failures >= FAILED_RECOVERIES_BEFORE_TELEPORT && self.stuck_s >= MIN_STUCK_S
    }

    /// A manual unstuck press on a provably stuck vehicle failed.
    /// Returns how many more presses are needed before the manual
    /// escalation fires (0 = fire now), so the platform can tell the
    /// player ("あとN回押すとテレポート復旧を試みます").
    pub fn note_manual_failure(&mut self) -> u32 {
        self.manual_failures += 1;
        MANUAL_FAILURES_BEFORE_TELEPORT.saturating_sub(self.manual_failures)
    }

    pub fn manual_should_teleport(&self) -> bool {
        self.manual_failures >= MANUAL_FAILURES_BEFORE_TELEPORT
    }

    /// A manual press on a vehicle that turns out NOT to be stuck
    /// resets the manual count (the escalation can only build on a
    /// provably trapped vehicle). Also called after any successful
    /// teleport, which clears all bookkeeping (Java: applyTeleport).
    pub fn clear(&mut self) {
        self.consecutive_failures = 0;
        self.stuck_s = 0.0;
        self.manual_failures = 0;
    }
}

/// Find a rescue landing for a buried vehicle (Java:
/// `findTeleportLanding`): straight up at the same x/z first
/// (0.5 m steps to [`RESCUE_LIFT_MAX_M`]), then expanding horizontal
/// rings (2 m steps to [`RESCUE_SEARCH_RADIUS_M`], 16 directions),
/// each column tried at the lifts 0, 2, 4, 8, 16 m. Rail vehicles
/// only ever lift straight up — their x/z belongs to the route.
/// `spot_free` is the platform's placement test.
pub fn find_rescue_landing(
    pos: Vec3,
    category: Category,
    spot_free: &dyn Fn(Vec3) -> bool,
) -> Option<Vec3> {
    // Straight up first, for every category.
    let mut lift = 0.5;
    while lift <= RESCUE_LIFT_MAX_M {
        let cand = Vec3::new(pos.x, pos.y + lift, pos.z);
        if spot_free(cand) {
            return Some(cand);
        }
        lift += 0.5;
    }
    if category == Category::Rail {
        return None;
    }
    // Expanding rings.
    let mut radius = 2.0;
    while radius <= RESCUE_SEARCH_RADIUS_M {
        for i in 0..16 {
            let ang = (i as f64) * std::f64::consts::TAU / 16.0;
            let cx = pos.x + ang.cos() * radius;
            let cz = pos.z + ang.sin() * radius;
            for lift in [0.0, 2.0, 4.0, 8.0, 16.0] {
                let cand = Vec3::new(cx, pos.y + lift, cz);
                if spot_free(cand) {
                    return Some(cand);
                }
            }
        }
        radius += 2.0;
    }
    None
}

/// Find a drive-mode teleport landing (Java:
/// `TeleportRescue.findDriveLanding`): step from the vehicle toward
/// the destination (3 m, then every 2 m, up to
/// [`MAX_DRIVE_TELEPORT_DISTANCE_M`]) with lateral offsets
/// 0, ±2, ±4, ±8 m, and return the FIRST fit that is strictly closer
/// to the destination than the current position — by construction
/// "just past the impassable section". `None` when nothing sane
/// exists; the drive then ends with its usual failure.
pub fn find_drive_landing(
    pos: Vec3,
    destination: Vec3,
    spot_free: &dyn Fn(Vec3) -> bool,
) -> Option<Vec3> {
    let dx = destination.x - pos.x;
    let dz = destination.z - pos.z;
    let dist = dx.hypot(dz);
    if dist < 1e-9 {
        return None;
    }
    let (ux, uz) = (dx / dist, dz / dist);
    // Lateral axis (perpendicular, horizontal).
    let (lx, lz) = (uz, -ux);
    let current = dist;
    let mut step = 3.0;
    loop {
        for off in [0.0, 2.0, -2.0, 4.0, -4.0, 8.0, -8.0] {
            let cand = Vec3::new(pos.x + ux * step + lx * off, pos.y, pos.z + uz * step + lz * off);
            let remaining = (destination.x - cand.x).hypot(destination.z - cand.z);
            if remaining < current && spot_free(cand) {
                return Some(cand);
            }
        }
        if step >= MAX_DRIVE_TELEPORT_DISTANCE_M {
            return None;
        }
        step = (step + 2.0).min(MAX_DRIVE_TELEPORT_DISTANCE_M);
    }
}

/// Per-player autopilot teleport-mode flags (Java:
/// `TpModeSettings`). Default OFF for everyone; runtime-only —
/// resets on restart, the same treatment the Java edition gives its
/// session-scoped settings. The mode is consulted ONLY at the points
/// where a drive is about to end in failure because planning is
/// exhausted (Java hook spec): never earlier, never on a successful
/// replan.
#[derive(Debug, Clone, Default)]
pub struct TpModeSettings {
    enabled: HashMap<String, bool>,
}

impl TpModeSettings {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn is_enabled(&self, player_id: &str) -> bool {
        self.enabled.get(player_id).copied().unwrap_or(false)
    }

    pub fn set_enabled(&mut self, player_id: &str, on: bool) {
        self.enabled.insert(player_id.to_string(), on);
    }

    pub fn clear(&mut self, player_id: &str) {
        self.enabled.remove(player_id);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn free_only_above_5m(p: Vec3) -> bool {
        p.y >= 64.0 + 5.0
    }

    #[test]
    fn escalation_needs_failures_and_sustained_stuck_together() {
        let mut t = StuckTracker::new();
        // Failures alone (no sustained stuck clock): no teleport.
        for _ in 0..5 {
            t.note_failure();
        }
        assert!(!t.should_teleport());
        // Stuck clock alone: no teleport.
        let mut t2 = StuckTracker::new();
        t2.note_stuck_tick(10.0);
        assert!(!t2.should_teleport());
        // Both together: fire.
        t.note_stuck_tick(MIN_STUCK_S);
        assert!(t.should_teleport());
        // A free tick stops the clock; a success clears everything.
        t.note_free_tick();
        assert!(!t.should_teleport());
        t.note_stuck_tick(MIN_STUCK_S);
        t.note_success();
        assert!(!t.should_teleport());
        assert_eq!(t.consecutive_failures(), 0);
    }

    #[test]
    fn manual_presses_count_down_to_the_escalation() {
        let mut t = StuckTracker::new();
        assert_eq!(t.note_manual_failure(), 2);
        assert!(!t.manual_should_teleport());
        assert_eq!(t.note_manual_failure(), 1);
        assert_eq!(t.note_manual_failure(), 0);
        assert!(t.manual_should_teleport());
        t.clear();
        assert!(!t.manual_should_teleport());
    }

    #[test]
    fn rescue_landing_lifts_straight_up_first() {
        let pos = Vec3::new(10.0, 64.0, 10.0);
        let landing = find_rescue_landing(pos, Category::Road, &free_only_above_5m).unwrap();
        assert_eq!(landing.x, 10.0);
        assert_eq!(landing.z, 10.0);
        assert_eq!(landing.y, 64.0 + 5.0);
        // Nothing free anywhere: no landing.
        assert_eq!(find_rescue_landing(pos, Category::Road, &|_| false), None);
    }

    #[test]
    fn rail_rescue_never_leaves_the_route_column() {
        let pos = Vec3::new(10.0, 64.0, 10.0);
        // Free spots exist only 10 m to the side: a road vehicle
        // finds one, a rail vehicle does not (its x/z is the route).
        let side_free = |p: Vec3| (p.x - 20.0).abs() < 0.01 && p.z == 10.0;
        assert!(find_rescue_landing(pos, Category::Road, &side_free).is_some());
        assert_eq!(find_rescue_landing(pos, Category::Rail, &side_free), None);
    }

    #[test]
    fn drive_landing_steps_past_the_blockage_toward_the_destination() {
        let pos = Vec3::new(0.0, 64.0, 0.0);
        let dest = Vec3::new(40.0, 64.0, 0.0);
        // Blocked for the first 10 m ahead, free beyond.
        let free = |p: Vec3| p.x > 10.0;
        let landing = find_drive_landing(pos, dest, &free).unwrap();
        assert!(landing.x > 10.0 && landing.x <= MAX_DRIVE_TELEPORT_DISTANCE_M);
        assert!(landing.x < dest.x, "lands before the destination, closer than start");
        // Nothing free within range: no hop.
        assert_eq!(find_drive_landing(pos, dest, &|_| false), None);
        // A fit that is NOT closer to the destination never counts:
        // free only behind the vehicle.
        let behind = |p: Vec3| p.x < -5.0;
        assert_eq!(find_drive_landing(pos, dest, &behind), None);
    }

    #[test]
    fn tp_mode_defaults_off_and_is_per_player() {
        let mut s = TpModeSettings::new();
        assert!(!s.is_enabled("alice"));
        s.set_enabled("alice", true);
        assert!(s.is_enabled("alice"));
        assert!(!s.is_enabled("bob"), "flags are per player");
        s.clear("alice");
        assert!(!s.is_enabled("alice"));
    }
}
