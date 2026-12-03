//! Multi-train separation on one line: block occupancy from consist
//! spans, per-train movement limits and the departure guard.
//!
//! Independent Rust implementation of the conflict avoidance the Java
//! edition runs in `dev.ut.infra.InfraManager` (session 16). Every train
//! on a line is reduced to the arc interval (span) its consist occupies;
//! each autopilot step then binds a train by two limits computed from a
//! tick-start snapshot of all spans:
//!
//! * the aspect of the block ahead — RED stops the train at the block
//!   boundary, YELLOW caps it at [`YELLOW_CAP_MPS`];
//! * the nearest train ahead — the train must stop [`MIN_GAP_M`] behind
//!   it, approached on a braking curve of [`CONFLICT_BRAKE_A`] m/s^2 with
//!   a hard position clamp on top, so passing through another train is
//!   structurally impossible.
//!
//! Occupancy for the aspects excludes the train's own consist, exactly
//! as in the Java manager. Pure data and math — no game objects.
//!
//! The retreat/yield manoeuvre (session 16, second half) is ported as
//! well: [`departure_blocker`] identifies the train holding a departure
//! (not just whether one does), [`MovementLimit::blocker`] identifies
//! the train causing the binding movement limit, and [`yield_release`]
//! decides when a train that retreated to a refuge station may leave
//! it. The state machine that acts on these decisions lives in
//! [`crate::autopilot`] (`Autopilot::step_conflict`).

use crate::signal::{aspect_for, Aspect, Block};

/// Minimum gap (m) kept behind the nearest train ahead (Java:
/// `MIN_GAP_M`).
pub const MIN_GAP_M: f64 = 3.0;
/// Speed cap (m/s) when the block ahead shows YELLOW (Java:
/// `YELLOW_CAP_MPS`).
pub const YELLOW_CAP_MPS: f64 = 6.0;
/// Braking-curve deceleration (m/s^2) for approaching a limit point
/// (Java: `CONFLICT_BRAKE_A`).
pub const CONFLICT_BRAKE_A: f64 = 1.2;

/// The arc interval one consist occupies on a line, plus the facts the
/// departure guard needs: its direction of travel and, while it stands
/// at a station, which stop index it is dwelling at.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct TrainSpan {
    pub lo: f64,
    pub hi: f64,
    /// +1 towards larger arc, -1 towards smaller arc.
    pub dir: i32,
    pub dwelling_stop: Option<usize>,
}

impl TrainSpan {
    /// Span of a consist whose head vehicle's centre is at `head_arc`,
    /// facing `dir`, the head vehicle being `head_length` long and the
    /// whole consist `total_length` long (the head centre sits
    /// head_length/2 behind the front; the rest trails behind).
    pub fn of_consist(head_arc: f64, dir: i32, head_length: f64, total_length: f64) -> Self {
        let front = head_arc + dir as f64 * head_length / 2.0;
        let rear = front - dir as f64 * total_length;
        Self {
            lo: front.min(rear),
            hi: front.max(rear),
            dir,
            dwelling_stop: None,
        }
    }

    /// Does this span overlap the arc interval [start, end)?
    pub fn overlaps(&self, start: f64, end: f64) -> bool {
        self.lo < end && self.hi > start
    }
}

/// Block occupancy derived from consist spans. `exclude` drops one span
/// (the asking train's own consist), mirroring the Java manager's
/// occupancy-excluding-self used for signal aspects.
pub fn span_occupancy(blocks: &[Block], spans: &[TrainSpan], exclude: Option<usize>) -> Vec<bool> {
    blocks
        .iter()
        .map(|b| {
            spans
                .iter()
                .enumerate()
                .any(|(i, s)| Some(i) != exclude && s.overlaps(b.start_m, b.end_m))
        })
        .collect()
}

/// The binding movement limit for one train this step: how far its
/// centre may still travel (`limit_dist`, `f64::INFINITY` when
/// unbounded) and whether the block ahead shows YELLOW. `blocker` is
/// the index (into the span snapshot the limit was computed from) of
/// the train causing the binding limit, when one could be identified
/// — the retreat logic needs to know whom it is yielding to (Java:
/// `Constraint.blocker`).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct MovementLimit {
    pub limit_dist: f64,
    pub yellow: bool,
    pub blocker: Option<usize>,
}

impl MovementLimit {
    pub const NONE: MovementLimit =
        MovementLimit { limit_dist: f64::INFINITY, yellow: false, blocker: None };

    pub fn is_limited(&self) -> bool {
        self.limit_dist.is_finite()
    }
}

/// Bind `limit` to a candidate distance `d` (with its causing train),
/// when it is nearer than the current binding (Java: the same
/// strictly-smaller replacement in `constraintFor`, signal first, then
/// the train-ahead loop).
fn bind(limit: &mut MovementLimit, d: f64, blocker: Option<usize>) {
    if d < limit.limit_dist {
        limit.limit_dist = d;
        limit.blocker = blocker;
    }
}

/// First span (other than the asking train's own) intersecting
/// `block` — the train responsible for a RED aspect there (Java:
/// `spanInBlock`).
fn span_in_block(spans: &[TrainSpan], self_index: usize, block: &Block) -> Option<usize> {
    spans
        .iter()
        .enumerate()
        .find(|(i, s)| *i != self_index && s.overlaps(block.start_m, block.end_m))
        .map(|(i, _)| i)
}

/// Index of the block containing arc position `arc` (clamped to the
/// block list).
fn block_index(blocks: &[Block], arc: f64) -> usize {
    for (i, b) in blocks.iter().enumerate() {
        if arc < b.end_m {
            return i;
        }
    }
    blocks.len().saturating_sub(1)
}

/// Compute the movement limit for the train whose centre is at `arc`,
/// travelling in direction `dir`, with head-vehicle half length
/// `head_half`. `spans` is the tick-start snapshot of every train on
/// the line and `self_index` identifies this train's own span in it.
/// Mirrors `InfraManager.constraintFor`.
pub fn movement_limit(
    blocks: &[Block],
    spans: &[TrainSpan],
    self_index: usize,
    arc: f64,
    dir: i32,
    head_half: f64,
) -> MovementLimit {
    let mut limit = MovementLimit::NONE;
    if blocks.is_empty() || spans.is_empty() {
        return limit;
    }
    let occ = span_occupancy(blocks, spans, Some(self_index));
    let idx = block_index(blocks, arc);
    // (a) Signal for the block ahead.
    if dir > 0 {
        if idx + 1 < blocks.len() {
            match aspect_for(idx + 1, &occ) {
                Aspect::Red => {
                    let d = ((blocks[idx + 1].start_m - head_half) - arc).max(0.0);
                    let blocker = span_in_block(spans, self_index, &blocks[idx + 1]);
                    bind(&mut limit, d, blocker);
                }
                Aspect::Yellow => limit.yellow = true,
                Aspect::Green => {}
            }
        }
    } else if idx >= 1 {
        // Entering block idx-1: red if it is occupied, yellow if the
        // block beyond it is (same rule as `aspect_for`, mirrored).
        if occ[idx - 1] {
            let d = (arc - (blocks[idx - 1].end_m + head_half)).max(0.0);
            let blocker = span_in_block(spans, self_index, &blocks[idx - 1]);
            bind(&mut limit, d, blocker);
        } else if idx >= 2 && occ[idx - 2] {
            limit.yellow = true;
        }
    }
    // (b) Nearest train ahead (gap keeping). A train entirely behind
    // never limits; a train straddling the front limits to a stop.
    let front = arc + dir as f64 * head_half;
    for (i, s) in spans.iter().enumerate() {
        if i == self_index {
            continue;
        }
        let d = if dir > 0 {
            if s.hi <= front {
                continue;
            }
            ((s.lo - MIN_GAP_M - head_half) - arc).max(0.0)
        } else {
            if s.lo >= front {
                continue;
            }
            (arc - (s.hi + MIN_GAP_M + head_half)).max(0.0)
        };
        bind(&mut limit, d, Some(i));
    }
    limit
}

/// Speed (m/s) the braking curve allows with `limit_dist` metres left
/// to the limit point: 0 at the point, otherwise
/// sqrt(2 * a * (d - 0.3)) (Java: same formula, with a 0.05 m deadband).
pub fn braking_cap(limit_dist: f64) -> f64 {
    if limit_dist <= 0.05 {
        0.0
    } else {
        (2.0 * CONFLICT_BRAKE_A * (limit_dist - 0.3).max(0.0)).sqrt()
    }
}

/// Departure guard (Java: `departureBlocker`): a dwelling train holds
/// its departure while an opposing train is inside the section to the
/// next station, or while another train dwells at the target station
/// when that station is a terminus (the train there can only leave by
/// reversing into this section). A train dwelling at the target
/// station is not itself counted as "inside the section" — that
/// distinction is the fix for the session-16 deadlock the Java edition
/// found in-world.
pub fn departure_blocked(
    my_stop_arc: f64,
    dep_dir: i32,
    target_stop_arc: f64,
    target_is_terminus: bool,
    others: &[TrainSpan],
) -> bool {
    departure_blocker_scan(my_stop_arc, dep_dir, target_stop_arc, target_is_terminus, others, None)
        .is_some()
}

/// The departure guard with the blocking train identified: the index
/// (into `spans`, skipping `self_index`) of the train holding this
/// departure, or `None` when departure is clear. The retreat logic
/// needs the identity (it becomes the yielding train's `yield_from`).
pub fn departure_blocker(
    my_stop_arc: f64,
    dep_dir: i32,
    target_stop_arc: f64,
    target_is_terminus: bool,
    spans: &[TrainSpan],
    self_index: usize,
) -> Option<usize> {
    departure_blocker_scan(
        my_stop_arc,
        dep_dir,
        target_stop_arc,
        target_is_terminus,
        spans,
        Some(self_index),
    )
}

fn departure_blocker_scan(
    my_stop_arc: f64,
    dep_dir: i32,
    target_stop_arc: f64,
    target_is_terminus: bool,
    spans: &[TrainSpan],
    skip: Option<usize>,
) -> Option<usize> {
    let (sec_lo, sec_hi) = if my_stop_arc <= target_stop_arc {
        (my_stop_arc, target_stop_arc)
    } else {
        (target_stop_arc, my_stop_arc)
    };
    for (i, s) in spans.iter().enumerate() {
        if Some(i) == skip {
            continue;
        }
        let dwells_at_target =
            s.dwelling_stop.is_some() && s.lo <= target_stop_arc && target_stop_arc <= s.hi;
        if dwells_at_target {
            if target_is_terminus {
                return Some(i);
            }
            continue;
        }
        // Opposing train inside the open section between the stations.
        if s.dir != dep_dir && s.overlaps(sec_lo, sec_hi) {
            return Some(i);
        }
    }
    None
}

/// Whether a train yielding at a refuge station may leave it (Java:
/// `yieldRelease`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum YieldRelease {
    /// Keep waiting at the refuge station.
    Wait,
    /// Resume running in the original direction of travel.
    Resume,
    /// Vacate the station by continuing in the retreat direction (the
    /// conflicting train is queued outside, waiting to get in).
    Vacate,
}

/// The facts about the train that caused a conflict, as the
/// yield-release decision needs them: its current span, its
/// autopilot's direction of travel, whether it is itself yielding,
/// and its speed.
#[derive(Debug, Clone, Copy)]
pub struct YieldCauser {
    pub span: TrainSpan,
    /// The causer autopilot's direction of travel (+1 / -1). For an
    /// autopilot train this equals its span's `dir`; it is carried
    /// separately because the Java decision reads the autopilot state.
    pub autopilot_dir: i32,
    /// The causer is itself yielding at a refuge station.
    pub yielding: bool,
    /// The causer's current speed (m/s).
    pub speed: f64,
    /// False when the causer is not an autopilot train (player-driven
    /// or foreign): the yield then ends at once, as in the Java
    /// manager.
    pub is_autopilot: bool,
}

/// Decide whether a yielding train may leave its refuge station
/// (Java: `yieldRelease`). `refuge_arc` is the arc of the station the
/// train is yielding at, `orig_dir` the direction it originally
/// travelled, `my_id` / `causer_id` the two trains' head uuids (the
/// both-yielding tie-break compares them; the Java edition compares
/// `UUID` values, this port compares the uuid strings — the ordering
/// can differ in detail, but any fixed order keeps the "exactly one
/// departs first" property). `causer` is `None` when the train that
/// caused the conflict is gone.
pub fn yield_release(
    refuge_arc: f64,
    orig_dir: i32,
    my_id: &str,
    causer_id: &str,
    causer: Option<YieldCauser>,
) -> YieldRelease {
    let Some(causer) = causer else {
        return YieldRelease::Resume; // causer gone
    };
    if !causer.is_autopilot {
        return YieldRelease::Resume;
    }
    if causer.yielding {
        // Both trains are yielding: the lower uuid departs first.
        return if my_id < causer_id { YieldRelease::Resume } else { YieldRelease::Wait };
    }
    // The causer now travels in my original direction (it turned at a
    // terminus, or was never opposing): I can resume behind it.
    if causer.autopilot_dir == orig_dir {
        return YieldRelease::Resume;
    }
    // The causer passed my station in its own travel direction.
    if causer.span.dir > 0 && causer.span.lo > refuge_arc + 0.5 {
        return YieldRelease::Resume;
    }
    if causer.span.dir < 0 && causer.span.hi < refuge_arc - 0.5 {
        return YieldRelease::Resume;
    }
    // The causer is stopped on the far side of my station, queued
    // behind me and waiting to enter: vacate in the retreat direction
    // so it can pull in.
    if causer.speed < 0.05 {
        let on_orig_side = if orig_dir > 0 {
            causer.span.lo > refuge_arc - 0.5
        } else {
            causer.span.hi < refuge_arc + 0.5
        };
        if on_orig_side {
            return YieldRelease::Vacate;
        }
    }
    YieldRelease::Wait
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::signal::uniform_blocks;

    fn blocks() -> Vec<Block> {
        uniform_blocks("blk", 252.98, 60.0) // 5 blocks, as on the loop line
    }

    fn span(lo: f64, hi: f64, dir: i32) -> TrainSpan {
        TrainSpan { lo, hi, dir, dwelling_stop: None }
    }

    #[test]
    fn consist_span_extends_from_the_front_backwards() {
        // Single 20 m car facing +arc: front 10 ahead of the centre.
        let s = TrainSpan::of_consist(100.0, 1, 20.0, 20.0);
        assert_eq!((s.lo, s.hi), (90.0, 110.0));
        // Two-car consist (41.6 m) facing -arc: the front is the low
        // end (head centre 100, front at 90) and the consist trails
        // behind the direction of travel, up to 90 + 41.6.
        let s = TrainSpan::of_consist(100.0, -1, 20.0, 41.6);
        assert!((s.lo - 90.0).abs() < 1e-9, "lo {}", s.lo);
        assert!((s.hi - 131.6).abs() < 1e-9, "hi {}", s.hi);
    }

    #[test]
    fn occupancy_excludes_the_asking_train() {
        let b = blocks();
        let spans = [span(10.0, 30.0, 1), span(126.49, 146.49, 1)];
        let occ = span_occupancy(&b, &spans, None);
        assert_eq!(occ, vec![true, false, true, false, false]);
        // Excluding the second train clears block 2.
        let occ = span_occupancy(&b, &spans, Some(1));
        assert_eq!(occ, vec![true, false, false, false, false]);
    }

    #[test]
    fn follower_stops_min_gap_behind_a_dwelling_leader() {
        let b = blocks();
        // Leader dwelling at Harbor (arc 126.49, single 20 m car).
        let leader = TrainSpan::of_consist(126.49, 1, 20.0, 20.0);
        // Follower centre at 60, front at 70: leader's block (2) is RED
        // for it and the gap rule binds even earlier.
        let follower = TrainSpan::of_consist(60.0, 1, 20.0, 20.0);
        let spans = [follower, leader];
        let lim = movement_limit(&b, &spans, 0, 60.0, 1, 10.0);
        // Gap rule: leader.lo - MIN_GAP - head_half - arc
        // = 116.49 - 3 - 10 - 60 = 43.49 (the red-block boundary would
        // allow 120 - 10 - 60 = 50, so the gap rule is the binding one).
        assert!((lim.limit_dist - 43.49).abs() < 1e-9, "limit {}", lim.limit_dist);
        // At the stop point the remaining distance is exactly MIN_GAP
        // of clear space ahead of the follower's front.
        let stop_centre = 60.0 + lim.limit_dist;
        assert!((leader.lo - (stop_centre + 10.0) - MIN_GAP_M).abs() < 1e-9);
    }

    #[test]
    fn red_block_boundary_limits_even_without_a_train_ahead_rule() {
        let b = blocks();
        // A train standing in block 3 (not reachable by the gap rule
        // from block 0 in one step check because it is far ahead): the
        // follower in block 1 sees YELLOW for block 2? No — block 2 is
        // free, block 3 occupied: aspect for block 2 is Yellow.
        let far = span(190.0, 210.0, 1);
        let me = TrainSpan::of_consist(90.0, 1, 20.0, 20.0);
        let spans = [me, far];
        let lim = movement_limit(&b, &spans, 0, 90.0, 1, 10.0);
        assert!(lim.yellow, "block beyond the next is occupied -> yellow");
        // The gap rule still applies to the far train.
        assert!((lim.limit_dist - (190.0 - 3.0 - 10.0 - 90.0)).abs() < 1e-9);
        // Move the far train into the next block (block 2): RED there
        // limits the follower to the block boundary.
        let near = span(130.0, 150.0, 1);
        let spans = [me, near];
        let lim = movement_limit(&b, &spans, 0, 90.0, 1, 10.0);
        assert!(!lim.yellow);
        // Boundary rule: 120 - 10 - 90 = 20; gap rule: 130-3-10-90 = 27.
        assert!((lim.limit_dist - 20.0).abs() < 1e-9, "limit {}", lim.limit_dist);
    }

    #[test]
    fn braking_curve_cap() {
        assert_eq!(braking_cap(0.0), 0.0);
        assert_eq!(braking_cap(0.05), 0.0);
        // sqrt(2 * 1.2 * (10 - 0.3)) = sqrt(23.28) ≈ 4.825
        assert!((braking_cap(10.0) - 4.825).abs() < 0.01);
        // Far away the cap exceeds any cruise speed.
        assert!(braking_cap(1000.0) > 12.0);
    }

    #[test]
    fn departure_guard_cases() {
        // Section Central (0) -> Harbor (126.49), departing +arc.
        // Opposing train inside the section: blocked.
        let opposing = [span(60.0, 80.0, -1)];
        assert!(departure_blocked(0.0, 1, 126.49, false, &opposing));
        // Same-direction train inside the section: not the guard's
        // concern (gap keeping handles it once moving).
        let same_dir = [span(60.0, 80.0, 1)];
        assert!(!departure_blocked(0.0, 1, 126.49, false, &same_dir));
        // Train dwelling AT the target (non-terminus): not counted as
        // opposing in the section (session-16 deadlock fix).
        let mut at_target = span(116.49, 136.49, -1);
        at_target.dwelling_stop = Some(1);
        assert!(!departure_blocked(0.0, 1, 126.49, false, &[at_target]));
        // ...but if the target is a terminus, a train dwelling there
        // blocks departure (it can only leave through this section).
        assert!(departure_blocked(0.0, 1, 126.49, true, &[at_target]));
        // Empty section: free to depart.
        assert!(!departure_blocked(0.0, 1, 126.49, false, &[]));
    }

    #[test]
    fn empty_inputs_are_unlimited() {
        let lim = movement_limit(&[], &[], 0, 0.0, 1, 10.0);
        assert_eq!(lim, MovementLimit::NONE);
    }

    #[test]
    fn movement_limit_identifies_the_blocker() {
        let b = blocks();
        // The gap rule binds (leader dwelling ahead): blocker = leader.
        let leader = TrainSpan::of_consist(126.49, 1, 20.0, 20.0);
        let follower = TrainSpan::of_consist(60.0, 1, 20.0, 20.0);
        let spans = [follower, leader];
        let lim = movement_limit(&b, &spans, 0, 60.0, 1, 10.0);
        assert_eq!(lim.blocker, Some(1));
        // The red-block boundary binds (train in the next block but
        // far enough that its boundary is nearer than the gap stop):
        // blocker is still that train (it occupies the red block).
        let me = TrainSpan::of_consist(90.0, 1, 20.0, 20.0);
        let near = span(130.0, 150.0, 1);
        let spans = [me, near];
        let lim = movement_limit(&b, &spans, 0, 90.0, 1, 10.0);
        assert_eq!(lim.blocker, Some(1));
        // Nobody ahead: no limit, no blocker.
        let spans = [me];
        let lim = movement_limit(&b, &spans, 0, 90.0, 1, 10.0);
        assert_eq!(lim, MovementLimit::NONE);
    }

    #[test]
    fn departure_blocker_identifies_the_blocking_train() {
        // Opposing train inside the Central -> Harbor section.
        let me = span(0.0, 20.0, 1);
        let opposing = span(60.0, 80.0, -1);
        let spans = [me, opposing];
        assert_eq!(departure_blocker(0.0, 1, 126.49, false, &spans, 0), Some(1));
        // Same-direction train inside the section: no blocker.
        let same_dir = span(60.0, 80.0, 1);
        let spans = [me, same_dir];
        assert_eq!(departure_blocker(0.0, 1, 126.49, false, &spans, 0), None);
        // Train dwelling at a terminus target blocks (index form of
        // the departure_guard_cases terminus rule).
        let mut at_target = span(116.49, 136.49, -1);
        at_target.dwelling_stop = Some(1);
        let spans = [me, at_target];
        assert_eq!(departure_blocker(0.0, 1, 126.49, true, &spans, 0), Some(1));
        assert_eq!(departure_blocker(0.0, 1, 126.49, false, &spans, 0), None);
    }

    fn causer(lo: f64, hi: f64, dir: i32) -> YieldCauser {
        YieldCauser {
            span: span(lo, hi, dir),
            autopilot_dir: dir,
            yielding: false,
            speed: 5.0,
            is_autopilot: true,
        }
    }

    #[test]
    fn yield_release_cases() {
        // Refuge at Harbor (126.49); I originally travelled +arc.
        // Causer gone -> resume.
        assert_eq!(yield_release(126.49, 1, "a", "b", None), YieldRelease::Resume);
        // Causer not an autopilot train -> resume.
        let mut c = causer(60.0, 80.0, -1);
        c.is_autopilot = false;
        assert_eq!(yield_release(126.49, 1, "a", "b", Some(c)), YieldRelease::Resume);
        // Causer turned and now travels in my original direction.
        let c = causer(180.0, 200.0, 1);
        assert_eq!(yield_release(126.49, 1, "a", "b", Some(c)), YieldRelease::Resume);
        // Causer still opposing, short of my station -> wait.
        let c = causer(140.0, 160.0, -1);
        assert_eq!(yield_release(126.49, 1, "a", "b", Some(c)), YieldRelease::Wait);
        // Causer passed my station in its own (-arc) direction: its
        // whole span is below the refuge arc.
        let c = causer(90.0, 110.0, -1);
        assert_eq!(yield_release(126.49, 1, "a", "b", Some(c)), YieldRelease::Resume);
        // Causer stopped on the far side, queued to enter my station:
        // vacate in the retreat direction.
        let mut c = causer(140.0, 160.0, -1);
        c.speed = 0.0;
        assert_eq!(yield_release(126.49, 1, "a", "b", Some(c)), YieldRelease::Vacate);
        // Both yielding: the lower uuid departs first.
        let mut c = causer(140.0, 160.0, -1);
        c.yielding = true;
        assert_eq!(yield_release(126.49, 1, "a", "b", Some(c)), YieldRelease::Resume);
        assert_eq!(yield_release(126.49, 1, "b", "a", Some(c)), YieldRelease::Wait);
    }
}
