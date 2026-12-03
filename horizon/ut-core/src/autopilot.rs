//! Route autopilot: a train drives itself along a [`RouteLine`], stopping
//! at every station and reversing at the termini.
//!
//! Independent Rust implementation of the state machine the Java edition
//! runs in `dev.ut.infra.InfraManager` (session 9): the autopilot owns an
//! arc position, a direction, a target stop and a dwell timer, and each step
//! derives the vehicle's position/yaw/speed/door state from them. The
//! platform adapter writes those values onto the vehicle state — exactly
//! like the Java manager does — so no entity or rider mechanism is involved.

use crate::math::Vec3;
use crate::network::RouteLine;
use crate::traffic::{braking_cap, MovementLimit, TrainSpan, YieldRelease, YELLOW_CAP_MPS};

/// Dwell time at a station, in seconds (Java: 120 ticks at 20 Hz).
pub const DWELL_S: f64 = 6.0;
/// Autopilot cruise speed cap in m/s (Java: 12.0).
pub const CRUISE_MPS: f64 = 12.0;
/// Autopilot acceleration toward the desired speed, m/s^2 (Java: the speed
/// changes by at most `1.5 * dt` per tick).
pub const ACCEL_MPS2: f64 = 1.5;
/// Distance (m) from a stop at which an engaging vehicle counts as
/// "already at the stop" and starts with a dwell (Java: 1.5).
const AT_STOP_EPS_M: f64 = 1.5;
/// Remaining distance (m) at which the vehicle counts as arrived
/// (Java: 0.25).
const ARRIVE_EPS_M: f64 = 0.25;

/// Service-clock conversion for delay display: the Java edition's
/// boards run on a service clock 72x faster than real time, and delay
/// minutes are `floor(delay_real_s * 72 / 60)` (session 18).
pub const SERVICE_S_PER_REAL_S: f64 = 72.0;

/// Seconds a train must stay stopped by an opposing conflict before
/// it retreats to a station behind it and yields (Java:
/// `CONFLICT_RETREAT_TICKS` = 200 ticks at 20 Hz).
pub const CONFLICT_RETREAT_S: f64 = 10.0;

#[derive(Debug, Clone, PartialEq)]
pub struct Autopilot {
    arc: f64,
    dir: i32,
    target_stop: usize,
    dwelling: bool,
    dwell_remaining_s: f64,
    speed: f64,
    /// Real seconds actually lost to conflicts on the current run
    /// (departure-guard holds and conflict stops), as the Java edition
    /// measures in `Auto.delayS` (session 18). Reset on arrival at a
    /// terminus: the next run starts on time.
    delay_s: f64,
    /// True while the departure guard is holding this train at a
    /// station past its dwell.
    depart_held: bool,
    /// Session 16 (retreat/yield): true while running back to a refuge
    /// station to let the conflicting train pass.
    retreating: bool,
    /// True while dwelling at the refuge station, waiting for the
    /// conflicting train (`yield_from`) to pass or turn.
    yielding: bool,
    /// Direction of travel before the retreat began; the train
    /// resumes in this direction when the yield is released.
    orig_dir: i32,
    /// Seconds this train has been stopped by the current opposing
    /// conflict (Java: `conflictTicks` at 20 Hz); reaching
    /// [`CONFLICT_RETREAT_S`] triggers a retreat.
    conflict_s: f64,
    /// Head uuid of the train that caused the conflict being yielded
    /// to, as reported by the manager (span order in a snapshot is
    /// not stable across ticks, so the identity is carried by uuid).
    yield_from: Option<String>,
}

/// Per-tick conflict context for [`Autopilot::step_conflict`]: the
/// tick-start snapshot of the line's trains and the manager's
/// decisions that the single-train state machine cannot make alone.
/// All indices refer to `spans` / `span_ids` / `span_autopilot`.
pub struct ConflictStep<'a> {
    /// Movement limit from the snapshot ([`crate::traffic::movement_limit`]);
    /// its `blocker` field identifies the causing span.
    pub limit: Option<MovementLimit>,
    /// Index of the span holding this train's departure
    /// ([`crate::traffic::departure_blocker`]), when the departure
    /// guard blocks. May be `usize::MAX` when the manager only knows
    /// the departure is blocked (the legacy `step_limited` path); the
    /// blocker identity is then unknown and the yield ends as soon as
    /// the causer is reported gone.
    pub departure_blocker: Option<usize>,
    /// The manager's yield-release verdict for this tick
    /// ([`crate::traffic::yield_release`]); only read while yielding.
    pub yield_release: YieldRelease,
    /// Tick-start spans of every train on the line.
    pub spans: &'a [TrainSpan],
    /// Head uuid per span (parallel to `spans`).
    pub span_ids: &'a [String],
    /// Per span (parallel): whether that train is an autopilot train.
    /// A conflict caused by a player-driven or foreign train never
    /// triggers a retreat — the train just waits (Java:
    /// `tryStartRetreat`).
    pub span_autopilot: &'a [bool],
    /// This train's own index in `spans`.
    pub self_index: usize,
}

impl Autopilot {
    /// Engage the autopilot for a vehicle currently at arc position `arc`.
    /// Mirrors the Java toggle: at a stop -> start dwelling there; en route
    /// -> head for the next stop ahead; past the last reachable stop ->
    /// reverse and head back to the penultimate stop.
    pub fn engage(line: &RouteLine, arc: f64) -> Self {
        let stops = line.stops();
        let mut ap = Self {
            arc,
            dir: 1,
            target_stop: 0,
            dwelling: false,
            dwell_remaining_s: 0.0,
            speed: 0.0,
            delay_s: 0.0,
            depart_held: false,
            retreating: false,
            yielding: false,
            orig_dir: 1,
            conflict_s: 0.0,
            yield_from: None,
        };
        if stops.len() < 2 {
            // Degenerate line: nowhere to go; dwell at the only stop.
            ap.dwelling = true;
            ap.dwell_remaining_s = DWELL_S;
            return ap;
        }
        for (i, stop) in stops.iter().enumerate() {
            if (stop.arc_m - arc).abs() < AT_STOP_EPS_M {
                ap.target_stop = i;
                ap.dwelling = true;
                ap.dwell_remaining_s = DWELL_S;
                return ap;
            }
        }
        if let Some(i) = stops.iter().position(|s| s.arc_m > arc + 1.0) {
            ap.target_stop = i;
        } else {
            ap.dir = -1;
            ap.target_stop = stops.len() - 2;
        }
        ap
    }

    pub fn arc(&self) -> f64 {
        self.arc
    }
    pub fn speed(&self) -> f64 {
        self.speed
    }
    /// +1 towards larger arc, -1 towards smaller arc.
    pub fn direction(&self) -> i32 {
        self.dir
    }
    pub fn target_stop(&self) -> usize {
        self.target_stop
    }
    pub fn is_dwelling(&self) -> bool {
        self.dwelling
    }
    /// Doors are open exactly while dwelling (as in the Java manager).
    pub fn doors_open(&self) -> bool {
        self.dwelling
    }
    /// Real seconds lost to conflicts on the current run (session 18).
    pub fn delay_s(&self) -> f64 {
        self.delay_s
    }
    /// Delay in service-clock minutes, the unit the departure boards
    /// display as "遅延 +N min": `floor(delay_s * 72 / 60)`.
    pub fn delay_service_min(&self) -> u32 {
        (self.delay_s * SERVICE_S_PER_REAL_S / 60.0).floor().max(0.0) as u32
    }
    /// True while the departure guard holds this train at a station.
    pub fn is_depart_held(&self) -> bool {
        self.depart_held
    }
    /// True while running back to a refuge station to yield.
    pub fn is_retreating(&self) -> bool {
        self.retreating
    }
    /// True while dwelling at a refuge station, yielding to the train
    /// that caused the conflict.
    pub fn is_yielding(&self) -> bool {
        self.yielding
    }
    /// Direction of travel before the current retreat began.
    pub fn orig_dir(&self) -> i32 {
        self.orig_dir
    }
    /// Head uuid of the train being yielded to, if any.
    pub fn yield_from(&self) -> Option<&str> {
        self.yield_from.as_deref()
    }

    /// Where a dwelling train would depart to: the direction it will
    /// leave in (reversed at a terminus) and the stop index it will
    /// head for. The departure guard is evaluated against this section.
    pub fn departure_target(&self, line: &RouteLine) -> (i32, usize) {
        let n = line.stops().len();
        let mut dir = self.dir;
        let mut next = self.target_stop as i32 + dir;
        if next < 0 || next >= n as i32 {
            dir = -dir;
            next = self.target_stop as i32 + dir;
        }
        (dir, next as usize)
    }

    /// World position the vehicle should occupy this step.
    pub fn position(&self, line: &RouteLine) -> Vec3 {
        line.position_at(self.arc)
    }

    /// Clone for the prediction simulations: the Java edition's
    /// simulators carry only (arc, dir, target stop, dwelling, dwell
    /// left, speed), so conflict state (retreat/yield/holds) is
    /// cleared and the clone runs the plain state machine.
    fn sim_clone(&self) -> Self {
        let mut sim = self.clone();
        sim.retreating = false;
        sim.yielding = false;
        sim.yield_from = None;
        sim.depart_held = false;
        sim.conflict_s = 0.0;
        sim
    }

    /// Yaw the vehicle should face, in ut-core's internal convention
    /// (forward = `(sin yaw, 0, cos yaw)`, as used by `VehicleState::step`
    /// and `seat_world_position`): the route direction, flipped when
    /// running in the -arc direction.
    ///
    /// Note the convention difference: `RouteLine::yaw_at` returns the
    /// Minecraft/Java yaw for the same heading, which is the exact
    /// negation of the core yaw. Adapters handing a yaw to a
    /// Minecraft-family platform negate at the boundary (see the adapter
    /// crate's binding notes).
    pub fn yaw(&self, line: &RouteLine) -> f64 {
        let d = line.direction_at(self.arc);
        let (dx, dz) = if self.dir < 0 { (-d.x, -d.z) } else { (d.x, d.z) };
        dx.atan2(dz).to_degrees()
    }

    /// Advance one fixed step of `dt` seconds. `vehicle_max_speed` is the
    /// driven vehicle's definition top speed; the effective cruise speed is
    /// the lower of that and [`CRUISE_MPS`].
    pub fn step(&mut self, line: &RouteLine, dt: f64, vehicle_max_speed: f64) {
        self.step_limited(line, dt, vehicle_max_speed, None, false);
    }

    /// Advance one step under multi-train separation (session 16) and
    /// delay measurement (session 18), mirroring the Java manager's
    /// per-tick autopilot:
    ///
    /// * `limit` — the [`MovementLimit`] computed from this tick's span
    ///   snapshot: the braking-curve cap and hard clamp of the nearer of
    ///   the red-block boundary and the train ahead, plus the YELLOW
    ///   speed cap. `None` = no other trains (plain [`Autopilot::step`]).
    /// * `departure_blocked` — the departure guard's verdict while
    ///   dwelling: the train holds at the station (doors open) instead
    ///   of departing, and the held time accrues as delay.
    ///
    /// Delay also accrues while the train stands at a conflict limit
    /// short of its target stop. Arriving at a terminus resets the
    /// delay to zero.
    ///
    /// This is the legacy entry point without span identities: a
    /// departure hold still counts towards a retreat (the train then
    /// yields to an unknown causer, which the manager reports as gone
    /// and releases at once). Managers that know the snapshot should
    /// call [`Autopilot::step_conflict`] instead.
    pub fn step_limited(
        &mut self,
        line: &RouteLine,
        dt: f64,
        vehicle_max_speed: f64,
        limit: Option<MovementLimit>,
        departure_blocked: bool,
    ) {
        let ctx = ConflictStep {
            limit,
            departure_blocker: if departure_blocked { Some(usize::MAX) } else { None },
            yield_release: YieldRelease::Resume,
            spans: &[],
            span_ids: &[],
            span_autopilot: &[],
            self_index: 0,
        };
        self.step_conflict(line, dt, vehicle_max_speed, &ctx);
    }

    /// Advance one step with the full conflict context (session 16,
    /// including the retreat/yield manoeuvre): everything
    /// [`Autopilot::step_limited`] does, plus —
    ///
    /// * a departure held by the guard for [`CONFLICT_RETREAT_S`]
    ///   seconds makes the train retreat from its station to the
    ///   adjacent station behind and yield there (`stationRetreat`);
    /// * a train stopped by an opposing autopilot train for the same
    ///   span reverses to the nearest station behind it and yields
    ///   there (`tryStartRetreat`); queueing behind a same-direction
    ///   leader never triggers a retreat, except when that leader
    ///   dwells at this train's target terminus (it can only leave by
    ///   reversing into this train);
    /// * a yielding train leaves its refuge station when the
    ///   manager's yield-release verdict says so (`resumeFromYield`),
    ///   resuming its original direction, or vacating in the retreat
    ///   direction when the causer queues outside to get in.
    ///
    /// Time spent yielding, held by the guard, retreating, or stopped
    /// by a conflict accrues as delay (session 18).
    pub fn step_conflict(
        &mut self,
        line: &RouteLine,
        dt: f64,
        vehicle_max_speed: f64,
        ctx: &ConflictStep,
    ) {
        let limit = ctx.limit;
        let stops = line.stops();
        if stops.len() < 2 {
            self.speed = 0.0;
            return;
        }
        if self.dwelling {
            self.speed = 0.0;
            // Time spent yielding, or held at the station past the
            // dwell by the departure guard, is delay (session 18).
            if self.yielding || self.depart_held {
                self.delay_s += dt;
            }
            if self.yielding {
                match ctx.yield_release {
                    // Keep waiting; re-checked soon (Java: 20 ticks).
                    YieldRelease::Wait => self.dwell_remaining_s = 1.0,
                    rel => self.resume_from_yield(line, rel),
                }
                return;
            }
            self.dwell_remaining_s -= dt;
            if self.dwell_remaining_s <= 0.0 {
                if let Some(blocker_idx) = ctx.departure_blocker {
                    // Held at the station. If the hold persists, the
                    // train itself retreats to the next station back
                    // and yields there, so two trains holding each
                    // other at opposite ends of a section cannot
                    // deadlock (Java: stationRetreat; found in
                    // session-16 in-world testing).
                    self.depart_held = true;
                    self.conflict_s += 0.5;
                    if self.conflict_s >= CONFLICT_RETREAT_S {
                        self.station_retreat(line, ctx, blocker_idx);
                    } else {
                        // Hold, and re-check soon (Java: 10 ticks).
                        self.dwell_remaining_s = 0.5;
                    }
                    return;
                }
                self.depart_held = false;
                let (dir, next) = self.departure_target(line);
                self.dir = dir;
                self.target_stop = next;
                self.dwelling = false;
                self.conflict_s = 0.0;
            }
            return;
        }
        // Session 18: retreating (running away from the target station
        // to yield) also counts as delay.
        if self.retreating {
            self.delay_s += dt;
        }
        let target_arc = stops[self.target_stop].arc_m;
        let remaining = (target_arc - self.arc) * self.dir as f64;
        let cruise = CRUISE_MPS.min(vehicle_max_speed);
        let mut desired = if remaining <= 0.5 {
            0.0
        } else {
            cruise.min((remaining * 0.4).max(1.0))
        };
        // Session 16: block-signal and train-ahead limits. The braking
        // curve caps the desired speed; the hard clamp below stops the
        // centre exactly at the limit point.
        let limit_dist = limit.map(|l| l.limit_dist).unwrap_or(f64::INFINITY);
        if limit_dist.is_finite() {
            desired = desired.min(braking_cap(limit_dist));
        }
        if limit.map(|l| l.yellow).unwrap_or(false) {
            desired = desired.min(YELLOW_CAP_MPS);
        }
        let max_delta = ACCEL_MPS2 * dt;
        self.speed = if self.speed < desired {
            (self.speed + max_delta).min(desired)
        } else {
            (self.speed - max_delta).max(desired)
        };
        let prev_arc = self.arc;
        self.arc += self.dir as f64 * self.speed * dt;
        if limit_dist.is_finite() {
            let limit_center = prev_arc + self.dir as f64 * limit_dist;
            if (self.arc - limit_center) * self.dir as f64 > 0.0 {
                self.arc = limit_center;
                self.speed = 0.0;
            }
        }
        if remaining <= ARRIVE_EPS_M || (target_arc - self.arc) * (self.dir as f64) < 0.0 {
            self.arc = target_arc;
            self.speed = 0.0;
            self.dwelling = true;
            self.dwell_remaining_s = DWELL_S;
            if self.target_stop == 0 || self.target_stop == stops.len() - 1 {
                // Session 18: arriving at a terminus ends the run; the
                // next run starts with no delay.
                self.delay_s = 0.0;
                self.depart_held = false;
            }
            if self.retreating {
                // Reached the refuge station: yield there until the
                // conflicting train has passed or turned.
                self.retreating = false;
                self.yielding = true;
            }
            self.conflict_s = 0.0;
            return;
        }
        // Session 18: standing at a red aspect / behind another train,
        // short of the target stop, is real delay. Session 16: the
        // same standstill counts towards a retreat.
        if limit_dist <= 0.35 && remaining > 1.0 && self.speed < 0.05 {
            self.delay_s += dt;
            self.conflict_s += dt;
            if self.conflict_s >= CONFLICT_RETREAT_S && !self.retreating {
                self.try_start_retreat(line, ctx);
            }
        } else if limit_dist > 0.35 {
            self.conflict_s = 0.0;
        }
    }

    /// Retreat from a station whose departure stays blocked: run back
    /// to the adjacent station in the opposite direction and yield
    /// there (the arrival branch turns a retreating train into a
    /// yielding one). Java: `stationRetreat`.
    fn station_retreat(&mut self, line: &RouteLine, ctx: &ConflictStep, blocker_idx: usize) {
        let (dep_dir, _) = self.departure_target(line);
        let retreat_target = self.target_stop as i32 - dep_dir;
        if retreat_target < 0 || retreat_target >= line.stops().len() as i32 {
            // At a terminus there is nowhere to retreat to; the train
            // blocking us is the one that has to move (its own conflict
            // rules make it retreat from our station). Java halves the
            // conflict count and keeps waiting.
            self.conflict_s = CONFLICT_RETREAT_S / 2.0;
            self.dwell_remaining_s = 0.5;
            return;
        }
        self.orig_dir = dep_dir;
        self.yield_from = ctx.span_ids.get(blocker_idx).cloned();
        self.dir = -dep_dir;
        self.target_stop = retreat_target as usize;
        self.retreating = true;
        self.dwelling = false;
        self.conflict_s = 0.0;
        // Java's stationRetreat does not clear departHeld; it is
        // cleared by the next successful departure (or terminus
        // arrival). Kept identical here.
    }

    /// Start a retreat from an en-route conflict stop: after
    /// [`CONFLICT_RETREAT_S`] stopped by an opposing autopilot train,
    /// reverse to the nearest station behind and yield there. Queuing
    /// behind a same-direction leader is normal operation and never
    /// triggers a retreat — except when that leader dwells at this
    /// train's target terminus, where it can only leave by reversing
    /// into this train. Java: `tryStartRetreat`.
    fn try_start_retreat(&mut self, line: &RouteLine, ctx: &ConflictStep) {
        let reset_and_wait = |ap: &mut Self| ap.conflict_s = CONFLICT_RETREAT_S / 2.0;
        let Some(b_idx) = ctx.limit.and_then(|l| l.blocker) else {
            // Blocked by something unidentified: just wait.
            reset_and_wait(self);
            return;
        };
        let Some(b) = ctx.spans.get(b_idx) else {
            reset_and_wait(self);
            return;
        };
        if !ctx.span_autopilot.get(b_idx).copied().unwrap_or(false) {
            // Blocked by a player-driven or foreign train: just wait.
            reset_and_wait(self);
            return;
        }
        if b.dir == self.dir {
            let ahead = if self.dir > 0 {
                b.lo >= self.arc - 1.0
            } else {
                b.hi <= self.arc + 1.0
            };
            let terminus_blocker = b.dwelling_stop == Some(self.target_stop)
                && (self.target_stop == 0 || self.target_stop == line.stops().len() - 1);
            if ahead && !terminus_blocker {
                reset_and_wait(self);
                return;
            }
        }
        // Nearest station behind (in the direction of travel), more
        // than 2 m away.
        let mut retreat: Option<usize> = None;
        let mut best = f64::INFINITY;
        for (i, stop) in line.stops().iter().enumerate() {
            let d = (self.arc - stop.arc_m) * self.dir as f64;
            if d > 2.0 && d < best {
                best = d;
                retreat = Some(i);
            }
        }
        let Some(retreat) = retreat else {
            // Already at the end of the line; nowhere to retreat to.
            reset_and_wait(self);
            return;
        };
        self.orig_dir = self.dir;
        self.yield_from = ctx.span_ids.get(b_idx).cloned();
        self.dir = -self.dir;
        self.target_stop = retreat;
        self.retreating = true;
        self.conflict_s = 0.0;
    }

    /// Leave the yield dwell and resume running (Java:
    /// `resumeFromYield`). `Vacate` continues in the retreat
    /// direction; anything else resumes the original direction.
    fn resume_from_yield(&mut self, line: &RouteLine, rel: YieldRelease) {
        self.yielding = false;
        self.yield_from = None;
        self.conflict_s = 0.0;
        let mut dir = if rel == YieldRelease::Vacate { self.dir } else { self.orig_dir };
        let mut next = self.target_stop as i32 + dir;
        if next < 0 || next >= line.stops().len() as i32 {
            dir = -dir;
            next = self.target_stop as i32 + dir;
        }
        self.dir = dir;
        self.target_stop = next as usize;
        self.dwelling = false;
    }

    /// Predicted time (real seconds) until this train next dwells at
    /// stop `stop_index`, by forward-simulating a clone of the plain
    /// state machine (no separation limits) — the Rust counterpart of
    /// the Java edition's `simulateArrival` (session 18). Like the
    /// Java simulations, the clone ignores conflict state (separation
    /// limits, departure holds, retreat/yield): a yielding train is
    /// simulated as a plain dwelling train departing after its dwell.
    /// The ETA is a physical prediction from the current state;
    /// accumulated delay is NOT added (the lateness is already
    /// reflected in the train's position). Returns `Some(0.0)` when
    /// already dwelling there, and `None` if the stop is not reached
    /// within the simulation horizon.
    pub fn predict_eta_s(&self, line: &RouteLine, vehicle_max_speed: f64, stop_index: usize) -> Option<f64> {
        if stop_index >= line.stops().len() {
            return None;
        }
        if self.dwelling && self.target_stop == stop_index {
            return Some(0.0);
        }
        const DT: f64 = 0.1;
        const HORIZON_S: f64 = 3600.0;
        let mut sim = self.sim_clone();
        let mut t = 0.0;
        while t < HORIZON_S {
            sim.step(line, DT, vehicle_max_speed);
            t += DT;
            if sim.dwelling && sim.target_stop == stop_index {
                return Some(t);
            }
        }
        None
    }

    /// Predicted time (real seconds) until this train next *departs*
    /// stop `stop_index` travelling in direction `dir_sign` (+1 towards
    /// larger arc, -1 towards smaller), by forward-simulating a clone
    /// of the plain state machine — the Rust counterpart of the Java
    /// edition's `simulateDeparture` (dt 0.1 s, 1200 s horizon). Powers
    /// the departure boards' `(live)` rows; the accumulated delay is
    /// reported separately (see [`Autopilot::delay_service_min`]) and
    /// is NOT added to this ETA.
    pub fn predict_departure_s(
        &self,
        line: &RouteLine,
        vehicle_max_speed: f64,
        stop_index: usize,
        dir_sign: i32,
    ) -> Option<f64> {
        if stop_index >= line.stops().len() {
            return None;
        }
        const DT: f64 = 0.1;
        const HORIZON_S: f64 = 1200.0;
        let mut sim = self.sim_clone();
        let mut t = 0.0;
        while t < HORIZON_S {
            let was_dwelling = sim.dwelling;
            let at_stop = sim.target_stop;
            sim.step(line, DT, vehicle_max_speed);
            t += DT;
            if was_dwelling && !sim.dwelling && at_stop == stop_index && sim.dir == dir_sign {
                return Some(t);
            }
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DT: f64 = 0.05;
    const MAX_SPEED: f64 = 33.3;

    fn run(ap: &mut Autopilot, line: &RouteLine, seconds: f64) {
        let steps = (seconds / DT) as usize;
        for _ in 0..steps {
            ap.step(line, DT, MAX_SPEED);
        }
    }

    #[test]
    fn engage_at_a_stop_starts_dwelling_with_doors_open() {
        let line = RouteLine::loop_line();
        let ap = Autopilot::engage(&line, 0.0);
        assert!(ap.is_dwelling());
        assert!(ap.doors_open());
        assert_eq!(ap.target_stop(), 0);
        assert_eq!(ap.speed(), 0.0);
        // Engaging exactly at Harbor also dwells there.
        let ap2 = Autopilot::engage(&line, line.stops()[1].arc_m);
        assert!(ap2.is_dwelling());
        assert_eq!(ap2.target_stop(), 1);
    }

    #[test]
    fn engage_en_route_targets_the_next_stop_ahead() {
        let line = RouteLine::loop_line();
        let ap = Autopilot::engage(&line, 100.0);
        assert!(!ap.is_dwelling());
        assert_eq!(ap.direction(), 1);
        assert_eq!(ap.target_stop(), 1); // Harbor at 126.49
        // Beyond the terminus (and not within the 1.5 m "at a stop" band of
        // it): reverse towards the penultimate stop. Same thresholds as the
        // Java manager.
        let ap = Autopilot::engage(&line, 254.5);
        assert_eq!(ap.direction(), -1);
        assert_eq!(ap.target_stop(), 1);
    }

    #[test]
    fn full_run_dwells_at_each_station_and_reverses_at_the_terminus() {
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 0.0);
        // Still dwelling just before the dwell elapses; doors open, no motion.
        run(&mut ap, &line, DWELL_S - 0.1);
        assert!(ap.is_dwelling());
        assert_eq!(ap.arc(), 0.0);
        // After departure it accelerates along the line.
        run(&mut ap, &line, 2.0);
        assert!(!ap.is_dwelling());
        assert!(!ap.doors_open());
        assert!(ap.arc() > 1.0, "should be under way, arc {}", ap.arc());
        assert!(ap.speed() > 0.0);
        // It must reach Harbor and dwell there.
        let mut reached_harbor = false;
        for _ in 0..(60.0 / DT) as usize {
            ap.step(&line, DT, MAX_SPEED);
            if ap.is_dwelling() && (ap.arc() - line.stops()[1].arc_m).abs() < 1e-9 {
                reached_harbor = true;
                break;
            }
        }
        assert!(reached_harbor, "autopilot never dwelled at Harbor");
        assert!(ap.doors_open());
        // Continue: it must reach the Airport terminus, dwell, and come back
        // with direction reversed.
        let mut reversed = false;
        for _ in 0..(240.0 / DT) as usize {
            ap.step(&line, DT, MAX_SPEED);
            if ap.direction() < 0 && ap.arc() < line.stops()[2].arc_m - 1.0 {
                reversed = true;
                break;
            }
        }
        assert!(reversed, "autopilot never reversed at the terminus");
        // Position stays glued to the line throughout.
        assert!(line.lateral_distance(ap.position(&line)) < 1e-6);
    }

    #[test]
    fn yaw_forward_matches_direction_of_travel() {
        use crate::math::Vec3;
        let line = RouteLine::loop_line();
        // +arc travel on the first segment.
        let ap = Autopilot::engage(&line, 10.0);
        let fwd = Vec3::new(0.0, 0.0, 1.0).rotate_y(ap.yaw(&line));
        let dir = line.direction_at(10.0);
        assert!(fwd.x * dir.x + fwd.z * dir.z > 0.999, "fwd {fwd:?} vs dir {dir:?}");
        // -arc travel (engaged beyond the terminus) faces the other way.
        let ap = Autopilot::engage(&line, 254.5);
        let fwd = Vec3::new(0.0, 0.0, 1.0).rotate_y(ap.yaw(&line));
        let dir = line.direction_at(252.98);
        assert!(fwd.x * dir.x + fwd.z * dir.z < -0.999, "fwd {fwd:?} vs dir {dir:?}");
        // And it is the negation of the platform (Minecraft) yaw.
        let ap = Autopilot::engage(&line, 10.0);
        assert!((ap.yaw(&line) + line.yaw_at(10.0)).abs() < 1e-9);
    }

    #[test]
    fn conflict_stop_accrues_delay_and_terminus_arrival_resets_it() {
        use crate::traffic::MovementLimit;
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 0.0);
        // Depart Central, then hold the train at a conflict limit
        // (limit_dist 0 = a train standing right ahead) for 10 s.
        run(&mut ap, &line, DWELL_S + 1.0);
        assert!(!ap.is_dwelling());
        let arc_before = ap.arc();
        let stop = MovementLimit { limit_dist: 0.0, yellow: false, blocker: None };
        for _ in 0..(10.0 / DT) as usize {
            ap.step_limited(&line, DT, MAX_SPEED, Some(stop), false);
        }
        assert_eq!(ap.speed(), 0.0);
        assert_eq!(ap.arc(), arc_before, "hard clamp: no creeping forward");
        // The hard clamp stops the train on the first limited step, so
        // the full 10 s counts as delay.
        assert!(ap.delay_s() > 9.9, "delay should accrue, got {}", ap.delay_s());
        // Service minutes: floor(10 * 72 / 60) = 12.
        assert_eq!(ap.delay_service_min(), 12);
        // Release the limit: the train runs to the Airport terminus and
        // the delay resets for the next run.
        let mut reset = false;
        for _ in 0..(600.0 / DT) as usize {
            ap.step_limited(&line, DT, MAX_SPEED, None, false);
            if ap.is_dwelling() && ap.target_stop() == 2 {
                assert_eq!(ap.delay_s(), 0.0);
                reset = true;
                break;
            }
        }
        assert!(reset, "train never reached the terminus");
    }

    #[test]
    fn departure_guard_holds_the_train_and_counts_delay() {
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 0.0);
        // Hold the departure for 5 s past the dwell.
        for _ in 0..((DWELL_S + 5.0) / DT) as usize {
            ap.step_limited(&line, DT, MAX_SPEED, None, true);
        }
        assert!(ap.is_dwelling(), "guard must hold the departure");
        assert!(ap.is_depart_held());
        assert_eq!(ap.arc(), 0.0);
        assert!(ap.delay_s() > 3.0, "held time is delay, got {}", ap.delay_s());
        // Release: the train departs and the held flag clears.
        for _ in 0..(2.0 / DT) as usize {
            ap.step_limited(&line, DT, MAX_SPEED, None, false);
        }
        assert!(!ap.is_dwelling());
        assert!(!ap.is_depart_held());
        assert!(ap.arc() > 0.0);
    }

    #[test]
    fn yellow_cap_limits_speed() {
        use crate::traffic::MovementLimit;
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 0.0);
        let yellow = MovementLimit { limit_dist: f64::INFINITY, yellow: true, blocker: None };
        for _ in 0..((DWELL_S + 30.0) / DT) as usize {
            ap.step_limited(&line, DT, MAX_SPEED, Some(yellow), false);
            assert!(ap.speed() <= YELLOW_CAP_MPS + 1e-9, "speed {}", ap.speed());
        }
    }

    #[test]
    fn eta_prediction_matches_the_state_machine() {
        let line = RouteLine::loop_line();
        let ap = Autopilot::engage(&line, 0.0);
        // Already dwelling at Central.
        assert_eq!(ap.predict_eta_s(&line, MAX_SPEED, 0), Some(0.0));
        // Harbor ETA from Central: dwell 6 s + ~126 m of running with
        // the station-approach slowdown — well under a minute.
        let eta = ap.predict_eta_s(&line, MAX_SPEED, 1).unwrap();
        assert!(eta > 10.0 && eta < 60.0, "Harbor ETA {eta}");
        // The prediction agrees with actually running the machine.
        let mut real = Autopilot::engage(&line, 0.0);
        let mut t = 0.0;
        loop {
            real.step(&line, DT, MAX_SPEED);
            t += DT;
            if real.is_dwelling() && real.target_stop() == 1 {
                break;
            }
            assert!(t < 120.0, "real run never reached Harbor");
        }
        assert!((t - eta).abs() < 1.0, "predicted {eta}, actual {t}");
        // Out-of-range stop index is safe.
        assert_eq!(ap.predict_eta_s(&line, MAX_SPEED, 9), None);
    }

    #[test]
    fn departure_prediction_finds_the_next_departure_per_direction() {
        let line = RouteLine::loop_line();
        let ap = Autopilot::engage(&line, 0.0);
        // Dwelling at Central: the +arc departure comes after the dwell.
        let dep = ap.predict_departure_s(&line, MAX_SPEED, 0, 1).unwrap();
        assert!((dep - DWELL_S).abs() < 0.2, "departure at {dep}");
        // The -arc departure from Harbor needs most of an out-and-back
        // cycle first, but is found within the horizon.
        let back = ap.predict_departure_s(&line, MAX_SPEED, 1, -1).unwrap();
        assert!(back > 60.0 && back < 1200.0, "return departure at {back}");
        // A terminus has no departure in the outward direction (the
        // train reverses there) — same semantics as the Java boards,
        // which show only the inward row at a terminus.
        assert_eq!(ap.predict_departure_s(&line, MAX_SPEED, 0, -1), None);
        // Out-of-range stop index is safe.
        assert_eq!(ap.predict_departure_s(&line, MAX_SPEED, 9, 1), None);
    }

    use crate::traffic::{MovementLimit, TrainSpan, YieldRelease};

    /// Two spans: mine (index 0) and a causer (index 1), both
    /// autopilot trains, for the retreat/yield tests.
    fn two_train_ctx<'a>(
        spans: &'a [TrainSpan],
        ids: &'a [String],
        autos: &'a [bool],
        limit: Option<MovementLimit>,
        departure_blocker: Option<usize>,
        yield_release: YieldRelease,
    ) -> ConflictStep<'a> {
        ConflictStep {
            limit,
            departure_blocker,
            yield_release,
            spans,
            span_ids: ids,
            span_autopilot: autos,
            self_index: 0,
        }
    }

    #[test]
    fn departure_hold_retreats_to_the_station_behind_and_yields() {
        let line = RouteLine::loop_line();
        let harbor = line.stops()[1].arc_m;
        let mut ap = Autopilot::engage(&line, harbor);
        assert!(ap.is_dwelling());
        // The causer dwells at the Airport terminus, holding my
        // departure (terminus rule) from the first dwell expiry on.
        let spans = [
            TrainSpan::of_consist(harbor, 1, 20.0, 20.0),
            TrainSpan::of_consist(line.stops()[2].arc_m, -1, 20.0, 20.0),
        ];
        let ids = ["me".to_string(), "causer".to_string()];
        let autos = [true, true];
        let ctx = two_train_ctx(&spans, &ids, &autos, None, Some(1), YieldRelease::Wait);
        // Dwell (6 s) + 10 s of holds: still at Harbor, held, delay
        // accruing — then the retreat triggers.
        let mut retreated = false;
        for _ in 0..((DWELL_S + 12.0) / DT) as usize {
            ap.step_conflict(&line, DT, MAX_SPEED, &ctx);
            if ap.is_retreating() {
                retreated = true;
                break;
            }
        }
        assert!(retreated, "held departure must trigger a station retreat");
        assert!(ap.is_depart_held());
        assert!(ap.delay_s() > 5.0, "held time is delay, got {}", ap.delay_s());
        assert_eq!(ap.direction(), -1, "retreat runs back towards Central");
        assert_eq!(ap.target_stop(), 0);
        assert_eq!(ap.orig_dir(), 1);
        assert_eq!(ap.yield_from(), Some("causer"));
        // Run back to Central with no limits: arrival turns the
        // retreat into a yield.
        let open = two_train_ctx(&spans, &ids, &autos, None, None, YieldRelease::Wait);
        let mut yielding = false;
        for _ in 0..(60.0 / DT) as usize {
            ap.step_conflict(&line, DT, MAX_SPEED, &open);
            if ap.is_yielding() {
                yielding = true;
                break;
            }
        }
        assert!(yielding, "arriving at the refuge station starts the yield");
        assert!(ap.is_dwelling());
        assert_eq!(ap.arc(), 0.0);
        // The verdict Wait keeps the train at the refuge.
        for _ in 0..(5.0 / DT) as usize {
            ap.step_conflict(&line, DT, MAX_SPEED, &open);
        }
        assert!(ap.is_yielding());
        assert_eq!(ap.arc(), 0.0);
        // Resume: the train departs in its original direction.
        let release = two_train_ctx(&spans, &ids, &autos, None, None, YieldRelease::Resume);
        ap.step_conflict(&line, DT, MAX_SPEED, &release);
        assert!(!ap.is_yielding());
        assert!(!ap.is_dwelling());
        assert_eq!(ap.direction(), 1);
        assert_eq!(ap.target_stop(), 1);
        assert_eq!(ap.yield_from(), None);
    }

    #[test]
    fn en_route_conflict_stop_retreats_to_the_nearest_station_behind() {
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 60.0);
        assert!(!ap.is_dwelling());
        assert_eq!(ap.target_stop(), 1);
        // An opposing autopilot train stands ahead (span 70..90,
        // facing -arc): the movement limit pins me at 60.
        let spans = [
            TrainSpan::of_consist(60.0, 1, 20.0, 20.0),
            TrainSpan::of_consist(80.0, -1, 20.0, 20.0),
        ];
        let ids = ["me".to_string(), "causer".to_string()];
        let autos = [true, true];
        let stop = MovementLimit { limit_dist: 0.0, yellow: false, blocker: Some(1) };
        let ctx = two_train_ctx(&spans, &ids, &autos, Some(stop), None, YieldRelease::Wait);
        let mut retreated = false;
        for _ in 0..(15.0 / DT) as usize {
            ap.step_conflict(&line, DT, MAX_SPEED, &ctx);
            assert_eq!(ap.arc(), 60.0, "hard clamp: the train cannot creep");
            if ap.is_retreating() {
                retreated = true;
                break;
            }
        }
        assert!(retreated, "10 s of opposing conflict must trigger a retreat");
        assert_eq!(ap.direction(), -1);
        assert_eq!(ap.target_stop(), 0, "nearest station behind is Central");
        assert_eq!(ap.yield_from(), Some("causer"));
        // Run back and yield at Central.
        let open = two_train_ctx(&spans, &ids, &autos, None, None, YieldRelease::Wait);
        let mut yielding = false;
        for _ in 0..(60.0 / DT) as usize {
            ap.step_conflict(&line, DT, MAX_SPEED, &open);
            if ap.is_yielding() {
                yielding = true;
                break;
            }
        }
        assert!(yielding);
        assert_eq!(ap.arc(), 0.0);
    }

    #[test]
    fn queueing_behind_a_same_direction_leader_never_retreats() {
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 60.0);
        // A same-direction leader ahead: normal queueing, however
        // long it lasts, is not a conflict to retreat from.
        let spans = [
            TrainSpan::of_consist(60.0, 1, 20.0, 20.0),
            TrainSpan::of_consist(90.0, 1, 20.0, 20.0),
        ];
        let ids = ["me".to_string(), "leader".to_string()];
        let autos = [true, true];
        let stop = MovementLimit { limit_dist: 0.0, yellow: false, blocker: Some(1) };
        let ctx = two_train_ctx(&spans, &ids, &autos, Some(stop), None, YieldRelease::Wait);
        for _ in 0..(30.0 / DT) as usize {
            ap.step_conflict(&line, DT, MAX_SPEED, &ctx);
        }
        assert!(!ap.is_retreating());
        assert!(!ap.is_yielding());
        assert_eq!(ap.arc(), 60.0);
        assert_eq!(ap.direction(), 1);
    }

    #[test]
    fn cruise_speed_is_capped_by_vehicle_and_autopilot_limits() {
        let line = RouteLine::loop_line();
        let mut ap = Autopilot::engage(&line, 0.0);
        run(&mut ap, &line, DWELL_S + 20.0);
        assert!(ap.speed() <= CRUISE_MPS + 1e-9, "speed {}", ap.speed());
        // A slower vehicle caps lower.
        let mut slow = Autopilot::engage(&line, 0.0);
        for _ in 0..((DWELL_S + 20.0) / DT) as usize {
            slow.step(&line, DT, 5.0);
        }
        assert!(slow.speed() <= 5.0 + 1e-9, "slow speed {}", slow.speed());
    }
}
