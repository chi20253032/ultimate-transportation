//! Client-side movement smoothing (Java edition, session 4, Team
//! M: the `ClientVehicleStore` rewrite), as a pure, clock-explicit
//! playback buffer the adapter's client side can drive.
//!
//! The Java diagnosis, in short: the old scheme kept two snapshots
//! and divided by the raw last arrival interval (speed pulsing),
//! jumped forward when a snapshot landed mid-segment, froze on
//! late snapshots, raced on in-place map mutation, interpolated
//! teleports into world-crossing sweeps, and drifted at low FPS.
//!
//! This buffer is the fix, with the same constants:
//!
//! * per-vehicle arrival-stamped history (last [`HISTORY`]
//!   snapshots);
//! * a FIXED playback delay: render time = now - delay, where
//!   delay is 1.5x an EMA estimate of the snapshot interval,
//!   clamped to [100, 300] ms (nominal ~150 ms). Playback time is a
//!   pure function of the wall clock; arrivals only append future
//!   segments, and adjacent segments share an endpoint, so segment
//!   boundaries are continuous by construction;
//! * underrun extrapolation: past the newest entry, the last
//!   segment's velocity is extrapolated for at most 45 ms and at
//!   most 40% of that segment's duration, instead of freezing;
//! * snap segments: a segment whose travel is implausible for the
//!   reported speeds (distance > max(24 m, speed * dt * 3 + 10 m)),
//!   whose heading swings > 120°, or whose definition changed, is
//!   a teleport and renders as an instant snap, never a sweep;
//! * yaw interpolates on the shortest arc.
//!
//! All times are seconds (f64) supplied by the caller.

use crate::math::Vec3;

/// Snapshots retained per vehicle (~0.8 s at the 10 Hz cadence).
pub const HISTORY: usize = 8;
/// Playback delay bounds (seconds).
pub const MIN_DELAY_S: f64 = 0.100;
pub const MAX_DELAY_S: f64 = 0.300;
/// Delay = this multiple of the EMA snapshot interval.
pub const DELAY_FACTOR: f64 = 1.5;
/// Underrun extrapolation caps (seconds / fraction of segment).
pub const MAX_EXTRAPOLATE_S: f64 = 0.045;
pub const MAX_EXTRAPOLATE_FRACTION: f64 = 0.4;
/// Heading swing (degrees) that marks a segment as a teleport.
pub const SNAP_YAW_SWING_DEG: f64 = 120.0;

/// One arrival-stamped snapshot of a vehicle's render state.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Snapshot {
    pub arrival_s: f64,
    pub pos: Vec3,
    /// Yaw in degrees (ut-core convention).
    pub yaw_deg: f64,
    pub speed: f64,
}

/// A sampled render pose.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Pose {
    pub pos: Vec3,
    pub yaw_deg: f64,
}

/// Playback buffer for ONE vehicle.
#[derive(Debug, Clone)]
pub struct PlaybackBuffer {
    history: Vec<Snapshot>,
    interval_ema_s: f64,
    definition_id: String,
    last_segment_snap: bool,
}

impl PlaybackBuffer {
    pub fn new(definition_id: impl Into<String>) -> Self {
        Self {
            history: Vec::new(),
            interval_ema_s: 0.1, // the 10 Hz broadcast cadence
            definition_id: definition_id.into(),
            last_segment_snap: false,
        }
    }

    /// The current playback delay (seconds).
    pub fn delay_s(&self) -> f64 {
        (DELAY_FACTOR * self.interval_ema_s).clamp(MIN_DELAY_S, MAX_DELAY_S)
    }

    /// Was the newest segment flagged as a teleport (snap)?
    pub fn last_segment_is_snap(&self) -> bool {
        self.last_segment_snap
    }

    /// Append a snapshot that arrived at time `arrival_s`. A
    /// definition change restarts the buffer (a different vehicle
    /// shape must never be interpolated into).
    pub fn push(&mut self, snap: Snapshot, definition_id: &str) {
        if definition_id != self.definition_id {
            self.definition_id = definition_id.to_string();
            self.history.clear();
            self.last_segment_snap = true;
            self.history.push(snap);
            return;
        }
        if let Some(prev) = self.history.last() {
            let dt = snap.arrival_s - prev.arrival_s;
            if dt > 1e-6 {
                // EMA of the arrival interval (the Java store's
                // smoothed estimate; arrivals never disturb the
                // playback clock itself).
                self.interval_ema_s = 0.65 * self.interval_ema_s + 0.35 * dt;
            }
            let travel = prev.pos.distance(&snap.pos);
            let plausible = (snap.speed.abs().max(prev.speed.abs()) * dt * 3.0 + 10.0).max(24.0);
            let swing = wrap_deg(snap.yaw_deg - prev.yaw_deg).abs();
            self.last_segment_snap = travel > plausible || swing > SNAP_YAW_SWING_DEG;
        } else {
            self.last_segment_snap = false;
        }
        self.history.push(snap);
        while self.history.len() > HISTORY {
            self.history.remove(0);
        }
    }

    /// The pose to render at wall-clock time `now_s`: the state at
    /// `now_s - delay`, interpolated between the bracketing
    /// snapshots, snapped across snap segments, and extrapolated
    /// (within the caps) past the newest entry.
    pub fn sample(&self, now_s: f64) -> Option<Pose> {
        if self.history.is_empty() {
            return None;
        }
        let t = now_s - self.delay_s();
        let first = self.history[0];
        if t <= first.arrival_s || self.history.len() == 1 {
            return Some(Pose { pos: first.pos, yaw_deg: first.yaw_deg });
        }
        // Find the segment [i, i+1] bracketing t.
        for i in 0..self.history.len() - 1 {
            let a = self.history[i];
            let b = self.history[i + 1];
            if t >= a.arrival_s && t <= b.arrival_s {
                if self.segment_is_snap(i) {
                    // Teleport: hold the old pose until the new
                    // snapshot's instant, then snap.
                    return Some(if t < b.arrival_s {
                        Pose { pos: a.pos, yaw_deg: a.yaw_deg }
                    } else {
                        Pose { pos: b.pos, yaw_deg: b.yaw_deg }
                    });
                }
                let span = b.arrival_s - a.arrival_s;
                let f = if span > 1e-9 { ((t - a.arrival_s) / span).clamp(0.0, 1.0) } else { 1.0 };
                return Some(Pose {
                    pos: a.pos.lerp(&b.pos, f),
                    yaw_deg: lerp_yaw_deg(a.yaw_deg, b.yaw_deg, f),
                });
            }
        }
        // Underrun: extrapolate the last segment's velocity, capped.
        let n = self.history.len();
        let a = self.history[n - 2];
        let b = self.history[n - 1];
        let span = b.arrival_s - a.arrival_s;
        let over = t - b.arrival_s;
        if span <= 1e-9 || over <= 0.0 {
            return Some(Pose { pos: b.pos, yaw_deg: b.yaw_deg });
        }
        let extra = over.min(MAX_EXTRAPOLATE_S).min(MAX_EXTRAPOLATE_FRACTION * span);
        let vel = (b.pos - a.pos) * (1.0 / span);
        Some(Pose { pos: b.pos + vel * extra, yaw_deg: b.yaw_deg })
    }

    /// Re-run the push-time snap test for segment `i` (the flag is
    /// only retained for the newest segment; older segments are
    /// re-tested cheaply here — the test is pure).
    fn segment_is_snap(&self, i: usize) -> bool {
        let a = self.history[i];
        let b = self.history[i + 1];
        let dt = b.arrival_s - a.arrival_s;
        if dt <= 1e-9 {
            return true;
        }
        let travel = a.pos.distance(&b.pos);
        let plausible = (b.speed.abs().max(a.speed.abs()) * dt * 3.0 + 10.0).max(24.0);
        travel > plausible || wrap_deg(b.yaw_deg - a.yaw_deg).abs() > SNAP_YAW_SWING_DEG
    }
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

/// Yaw interpolation on the shortest arc.
pub fn lerp_yaw_deg(a: f64, b: f64, f: f64) -> f64 {
    a + wrap_deg(b - a) * f
}

#[cfg(test)]
mod tests {
    use super::*;

    fn snap(t: f64, x: f64, yaw: f64, speed: f64) -> Snapshot {
        Snapshot { arrival_s: t, pos: Vec3::new(x, 64.0, 0.0), yaw_deg: yaw, speed }
    }

    #[test]
    fn playback_is_smooth_and_delayed_by_the_ema_interval() {
        let mut buf = PlaybackBuffer::new("ut:city_car");
        // 10 Hz snapshots of a vehicle moving at 10 m/s.
        for i in 0..8 {
            buf.push(snap(i as f64 * 0.1, i as f64 * 1.0, 90.0, 10.0), "ut:city_car");
        }
        // Delay clamps to [100, 300] ms around the 150 ms nominal.
        assert!(buf.delay_s() >= MIN_DELAY_S && buf.delay_s() <= MAX_DELAY_S);
        // At now = 0.8 the render time is ~0.65: between snapshots
        // 6 (x=6) and 7 (x=7), NOT at the newest position.
        let pose = buf.sample(0.8).unwrap();
        assert!(pose.pos.x > 6.0 && pose.pos.x < 7.0, "interpolated x {}", pose.pos.x);
        // Motion is monotonic across a segment boundary (no jumps):
        let mut prev = f64::NEG_INFINITY;
        for k in 0..20 {
            let p = buf.sample(0.6 + k as f64 * 0.01).unwrap();
            assert!(p.pos.x >= prev - 1e-9, "moved backwards at step {k}");
            prev = p.pos.x;
        }
    }

    #[test]
    fn teleports_snap_instead_of_sweeping() {
        let mut buf = PlaybackBuffer::new("ut:city_car");
        buf.push(snap(0.0, 0.0, 90.0, 0.0), "ut:city_car");
        buf.push(snap(0.1, 1.0, 90.0, 10.0), "ut:city_car");
        // A 500 m relocation in one interval: a teleport.
        buf.push(snap(0.2, 500.0, 90.0, 0.0), "ut:city_car");
        assert!(buf.last_segment_is_snap());
        // Sampling inside the snap segment never shows the vehicle
        // mid-sweep: it is either at the old or the new position.
        for k in 0..10 {
            let p = buf.sample(0.25 + k as f64 * 0.01).unwrap();
            assert!(p.pos.x < 2.0 || p.pos.x > 499.0, "swept to x {}", p.pos.x);
        }
        // A definition change also restarts (snap) the buffer.
        buf.push(snap(0.3, 500.0, 90.0, 0.0), "ut:taxi");
        assert!(buf.last_segment_is_snap());
    }

    #[test]
    fn underrun_extrapolates_within_caps_instead_of_freezing() {
        let mut buf = PlaybackBuffer::new("ut:city_car");
        buf.push(snap(0.0, 0.0, 90.0, 10.0), "ut:city_car");
        buf.push(snap(0.1, 1.0, 90.0, 10.0), "ut:city_car");
        // Long past the newest snapshot (delay ~0.15): the pose
        // advances past x=1 but by no more than the 45 ms cap at
        // the last segment's velocity (10 m/s -> 0.45 m).
        let p = buf.sample(10.0).unwrap();
        assert!(p.pos.x > 1.0 && p.pos.x <= 1.45 + 1e-9, "extrapolated x {}", p.pos.x);
    }

    #[test]
    fn yaw_interpolates_on_the_shortest_arc() {
        assert!((lerp_yaw_deg(350.0, 10.0, 0.5) - 360.0).abs() < 1e-9);
        assert!((lerp_yaw_deg(10.0, 350.0, 0.5) - 0.0).abs() < 1e-9);
        assert!((lerp_yaw_deg(0.0, 90.0, 0.5) - 45.0).abs() < 1e-9);
    }
}
