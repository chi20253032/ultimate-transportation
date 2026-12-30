//! Car-navigation guidance math (Java edition, session 4, Team N:
//! `NaviService`'s rewritten guidance core), as pure functions over
//! a route polyline. The platform supplies the route and the
//! vehicle's position/speed; everything the driver is told — next
//! turn, following instruction, remaining distance, ETA — is
//! computed here, along the route (never straight-line).
//!
//! Bearings are compass-style over the (x, z) plane:
//! `atan2(dx, dz)` in degrees, matching how the polyline is driven.

use crate::math::Vec3;

/// A turn is a route vertex whose bearing change reaches this many
/// degrees (Java: 30°).
pub const TURN_THRESHOLD_DEG: f64 = 30.0;
/// The vertex being turned on right now is skipped: a turn counts
/// only when it is at least this far ahead (Java: 4 m).
pub const TURN_MIN_AHEAD_M: f64 = 4.0;
/// The following instruction looks for the next turn at least this
/// far past the next one, so double-turns read as one manoeuvre
/// (Java: 15 m).
pub const FOLLOWING_MIN_GAP_M: f64 = 15.0;
/// A drive that ends within this distance of its target counts as
/// arrived (Java: 20 m).
pub const ARRIVAL_RADIUS_M: f64 = 20.0;
/// Reroute detection (Java): the remaining distance growing by more
/// than this between snapshots means the route visibly changed.
pub const REROUTE_GROWTH_M: f64 = 25.0;
/// Reroute detection (Java): the route's middle point jumping by
/// more than this between snapshots also means a replan happened.
pub const REROUTE_MIDPOINT_JUMP_M: f64 = 60.0;

/// Turn direction at a vertex, from the bearing change.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Turn {
    /// Bearing change within the threshold: keep going.
    Straight,
    Left,
    Right,
}

/// One guidance snapshot over a route.
#[derive(Debug, Clone, PartialEq)]
pub struct Guidance {
    /// Remaining distance along the route from the vehicle's
    /// projection point (m).
    pub remaining_m: f64,
    /// Distance along the route to the next turn (m), if any.
    pub next_turn_m: Option<f64>,
    /// Direction of the next turn.
    pub next_turn: Option<Turn>,
    /// Distance along the route to the turn after that (m); `None`
    /// with `then_is_arrival` set means "after the next turn, you
    /// arrive".
    pub then_turn_m: Option<f64>,
    pub then_turn: Option<Turn>,
    pub then_is_arrival: bool,
}

fn bearing_deg(a: Vec3, b: Vec3) -> f64 {
    (b.x - a.x).atan2(b.z - a.z).to_degrees()
}

fn wrap_deg(deg: f64) -> f64 {
    let mut r = deg % 360.0;
    if r > 180.0 {
        r -= 360.0;
    }
    if r < -180.0 {
        r += 360.0;
    }
    r
}

fn horiz(a: Vec3, b: Vec3) -> f64 {
    (a.x - b.x).hypot(a.z - b.z)
}

/// Cumulative along-route distances: `cum[i]` is the distance from
/// `route[0]` to `route[i]` along the polyline (horizontal).
pub fn cumulative_distances(route: &[Vec3]) -> Vec<f64> {
    let mut cum = Vec::with_capacity(route.len());
    let mut acc = 0.0;
    for i in 0..route.len() {
        if i > 0 {
            acc += horiz(route[i - 1], route[i]);
        }
        cum.push(acc);
    }
    cum
}

/// Along-route distance of the point on the polyline closest to
/// `pos` (projected onto the nearest segment — the anchor the Java
/// service's remaining-distance table uses).
fn projected_along(route: &[Vec3], cum: &[f64], pos: Vec3) -> f64 {
    let mut best_along = 0.0;
    let mut best_d = f64::INFINITY;
    for i in 0..route.len() - 1 {
        let (a, b) = (route[i], route[i + 1]);
        let (abx, abz) = (b.x - a.x, b.z - a.z);
        let len2 = abx * abx + abz * abz;
        let t = if len2 > 1e-12 {
            (((pos.x - a.x) * abx + (pos.z - a.z) * abz) / len2).clamp(0.0, 1.0)
        } else {
            0.0
        };
        let (px, pz) = (a.x + abx * t, a.z + abz * t);
        let d = (pos.x - px).hypot(pos.z - pz);
        if d < best_d {
            best_d = d;
            best_along = cum[i] + t * (cum[i + 1] - cum[i]);
        }
    }
    best_along
}

/// Compute the guidance for a vehicle at `pos` following `route`
/// (the REMAINING polyline, vehicle-near end first — as the Java
/// service hands it to the guidance core). Turn classification
/// keeps the Java sign convention: a positive bearing change
/// (compass bearing increasing) is a right turn.
pub fn guidance(route: &[Vec3], pos: Vec3) -> Guidance {
    let mut out = Guidance {
        remaining_m: 0.0,
        next_turn_m: None,
        next_turn: Option::None,
        then_turn_m: None,
        then_turn: None,
        then_is_arrival: false,
    };
    if route.len() < 2 {
        if let Some(last) = route.last() {
            out.remaining_m = horiz(pos, *last);
        }
        out.then_is_arrival = true;
        return out;
    }
    let cum = cumulative_distances(route);
    let start_along = projected_along(route, &cum, pos);
    let total = *cum.last().unwrap();
    out.remaining_m = (total - start_along).max(0.0);

    // Vertices ahead of the projection: a turn is the first vertex
    // with a >= threshold bearing change, at least
    // TURN_MIN_AHEAD_M along.
    let mut turns: Vec<(f64, Turn)> = Vec::new();
    for i in 1..route.len() - 1 {
        let along = cum[i] - start_along;
        if along < TURN_MIN_AHEAD_M {
            continue;
        }
        let b_in = bearing_deg(route[i - 1], route[i]);
        let b_out = bearing_deg(route[i], route[i + 1]);
        let diff = wrap_deg(b_out - b_in);
        if diff.abs() >= TURN_THRESHOLD_DEG {
            turns.push((along, if diff > 0.0 { Turn::Right } else { Turn::Left }));
            if turns.len() == 2 {
                break;
            }
        }
    }
    if let Some(&(m, t)) = turns.first() {
        out.next_turn_m = Some(m);
        out.next_turn = Some(t);
        match turns.get(1) {
            Some(&(m2, t2)) if m2 - m >= FOLLOWING_MIN_GAP_M => {
                out.then_turn_m = Some(m2);
                out.then_turn = Some(t2);
            }
            _ => {
                // No distinct following turn: after this one, the
                // destination is what remains.
                out.then_is_arrival = true;
            }
        }
    } else {
        out.then_is_arrival = true;
    }
    out
}

/// ETA estimator (Java session 4): an EMA of the driver's actual
/// speed (0.65 old / 0.35 new per sample; the Java service samples
/// at 2 Hz), blended toward the cruise estimate (60% of the
/// vehicle's top speed) only while the EMA is under 1.5 m/s (just
/// departed / stuck), so the ETA no longer jumps with every
/// instantaneous speed wobble.
#[derive(Debug, Clone)]
pub struct EtaEstimator {
    ema_speed: f64,
    top_speed: f64,
}

impl EtaEstimator {
    pub fn new(top_speed: f64) -> Self {
        Self { ema_speed: 0.0, top_speed }
    }

    /// Feed one speed sample (|speed|, m/s).
    pub fn sample(&mut self, speed_mps: f64) {
        let s = speed_mps.abs();
        self.ema_speed = if self.ema_speed == 0.0 {
            s
        } else {
            0.65 * self.ema_speed + 0.35 * s
        };
    }

    /// The speed the ETA divides by: the measured EMA, or the
    /// cruise estimate while the EMA is still near zero.
    pub fn effective_speed(&self) -> f64 {
        if self.ema_speed < 1.5 {
            (0.6 * self.top_speed).max(self.ema_speed)
        } else {
            self.ema_speed
        }
    }

    /// ETA in seconds for `remaining_m` metres of route.
    pub fn eta_s(&self, remaining_m: f64) -> f64 {
        let v = self.effective_speed();
        if v <= 0.0 {
            return f64::INFINITY;
        }
        remaining_m / v
    }
}

/// Did the route visibly change between two snapshots? (Java: the
/// observable signature of an autopilot replan — remaining grew by
/// > 25 m, or the route's middle point jumped > 60 m.)
pub fn route_visibly_changed(
    prev_remaining_m: f64,
    new_remaining_m: f64,
    prev_route: &[Vec3],
    new_route: &[Vec3],
) -> bool {
    if new_remaining_m - prev_remaining_m > REROUTE_GROWTH_M {
        return true;
    }
    if let (Some(&a), Some(&b)) = (prev_route.get(prev_route.len() / 2), new_route.get(new_route.len() / 2)) {
        if horiz(a, b) > REROUTE_MIDPOINT_JUMP_M {
            return true;
        }
    }
    false
}

/// Arrival check for a drive that just ended (Java): within
/// [`ARRIVAL_RADIUS_M`] of the target and the end was not a manual
/// navi stop.
pub fn drive_arrived(end_pos: Vec3, target: Vec3, manual_stop: bool) -> bool {
    !manual_stop && horiz(end_pos, target) <= ARRIVAL_RADIUS_M
}

#[cfg(test)]
mod tests {
    use super::*;

    fn p(x: f64, z: f64) -> Vec3 {
        Vec3::new(x, 64.0, z)
    }

    #[test]
    fn guidance_finds_the_turn_and_the_arrival_after_it() {
        // East 50 m, then north 50 m (a left turn in compass terms:
        // bearing goes 90 -> 0, diff -90).
        let route = vec![p(0.0, 0.0), p(50.0, 0.0), p(50.0, 50.0)];
        let g = guidance(&route, p(0.0, 0.0));
        assert!((g.remaining_m - 100.0).abs() < 1e-9);
        assert_eq!(g.next_turn, Some(Turn::Left));
        assert!((g.next_turn_m.unwrap() - 50.0).abs() < 1e-9);
        assert!(g.then_is_arrival, "no second turn: arrival follows");
        // A straight route has no turn at all.
        let straight = vec![p(0.0, 0.0), p(100.0, 0.0)];
        let g = guidance(&straight, p(10.0, 0.0));
        assert_eq!(g.next_turn, None);
        assert!((g.remaining_m - 90.0).abs() < 1e-9);
    }

    #[test]
    fn guidance_reports_the_following_turn_when_it_is_distinct() {
        // East, north, east again: two left/right turns 50 m apart.
        let route = vec![p(0.0, 0.0), p(50.0, 0.0), p(50.0, 50.0), p(100.0, 50.0)];
        let g = guidance(&route, p(0.0, 0.0));
        assert_eq!(g.next_turn, Some(Turn::Left));
        assert_eq!(g.then_turn, Some(Turn::Right));
        assert!((g.then_turn_m.unwrap() - 100.0).abs() < 1e-9);
        assert!(!g.then_is_arrival);
    }

    #[test]
    fn eta_uses_measured_speed_and_falls_back_to_cruise() {
        let mut eta = EtaEstimator::new(25.0);
        // No samples: cruise estimate = 60% of top speed.
        assert!((eta.eta_s(150.0) - 10.0).abs() < 1e-9);
        // Measured 10 m/s sustained: ETA follows the driver, not
        // the estimate.
        for _ in 0..30 {
            eta.sample(10.0);
        }
        assert!((eta.effective_speed() - 10.0).abs() < 0.1);
        assert!((eta.eta_s(100.0) - 10.0).abs() < 0.2);
    }

    #[test]
    fn reroute_and_arrival_rules_match_the_java_thresholds() {
        let r = vec![p(0.0, 0.0), p(50.0, 0.0), p(100.0, 0.0)];
        assert!(!route_visibly_changed(80.0, 90.0, &r, &r));
        assert!(route_visibly_changed(80.0, 120.0, &r, &r), "remaining grew > 25 m");
        let jumped = vec![p(0.0, 0.0), p(50.0, 200.0), p(100.0, 0.0)];
        assert!(route_visibly_changed(80.0, 85.0, &r, &jumped), "midpoint jumped > 60 m");
        assert!(drive_arrived(p(95.0, 0.0), p(100.0, 0.0), false));
        assert!(!drive_arrived(p(95.0, 0.0), p(100.0, 0.0), true), "manual stop is not arrival");
        assert!(!drive_arrived(p(50.0, 0.0), p(100.0, 0.0), false));
    }
}
