//! Level crossings and traffic lights (2.0.0), the same rules as the Java
//! edition's `LightPhases` and `Roadside`. Data only.

use crate::math::Vec3;

/// Lights at most this far (m) apart belong to one junction.
pub const JUNCTION_M: f64 = 26.0;
/// Lengths in ticks. After yellow, everybody waits a moment.
pub const GREEN_T: i64 = 240;
pub const YELLOW_T: i64 = 50;
pub const ALL_RED_T: i64 = 30;
pub const HALF: i64 = GREEN_T + YELLOW_T + ALL_RED_T;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Aspect {
    Green,
    Yellow,
    Red,
}

/// A light: where it stands, and the direction (degrees) its lamps face.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Light {
    pub at: Vec3,
    pub yaw: f64,
}

/// What every light shows at a time: lights along the same street of a junction are green together.
pub fn aspects(lights: &[Light], time: i64) -> Vec<Aspect> {
    let first = junctions(lights);
    lights
        .iter()
        .zip(first)
        .map(|(l, f)| {
            let turn = (l.yaw - lights[f].yaw).rem_euclid(180.0);
            let across = turn.min(180.0 - turn) > 45.0;
            match (time + if across { HALF } else { 0 }).rem_euclid(2 * HALF) {
                t if t < GREEN_T => Aspect::Green,
                t if t < GREEN_T + YELLOW_T => Aspect::Yellow,
                _ => Aspect::Red,
            }
        })
        .collect()
}

/// For every light the number of the first light of its junction.
fn junctions(lights: &[Light]) -> Vec<usize> {
    let mut first = vec![usize::MAX; lights.len()];
    for i in 0..lights.len() {
        if first[i] != usize::MAX {
            continue;
        }
        first[i] = i;
        let mut open = vec![i];
        while let Some(a) = open.pop() {
            for k in 0..lights.len() {
                let (p, q) = (lights[a].at, lights[k].at);
                if first[k] == usize::MAX && (p.y - q.y).abs() < 8.0 && (p.x - q.x).hypot(p.z - q.z) <= JUNCTION_M {
                    first[k] = i;
                    open.push(k);
                }
            }
        }
    }
    first
}

/// A train on its line, seen from a crossing: the arc it covers, which way it runs and how fast.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct TrainOnLine {
    pub lo: f64,
    pub hi: f64,
    /// 1 or -1.
    pub dir: i32,
    pub speed: f64,
    /// About to leave its stop.
    pub leaving: bool,
}

impl TrainOnLine {
    /// Whether the crossing at `arc` has to be closed for this train.
    pub fn closes(&self, arc: f64) -> bool {
        if arc > self.lo - 3.0 && arc < self.hi + 3.0 {
            return true;
        }
        let ahead = if self.dir > 0 { arc - self.hi } else { self.lo - arc };
        ahead > 0.0
            && if self.leaving { ahead < 45.0 } else { self.speed > 0.3 && ahead < (self.speed * 8.0).max(28.0) }
    }
}

/// How fast a car may still go when it has to stand after `free` metres.
pub fn speed_to_stop_in(free: f64, brake_deceleration: f64) -> f64 {
    let brake = (brake_deceleration * 0.5).max(1.5);
    if free < 0.4 { 0.0 } else { (2.0 * brake * 0.8 * (free - 0.3)).sqrt() }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn light(x: f64, z: f64, yaw: f64) -> Light {
        Light { at: Vec3::new(x, 64.0, z), yaw }
    }

    #[test]
    fn the_two_streets_of_a_junction_are_never_open_together() {
        let lights = [light(0.0, 0.0, 0.0), light(12.0, 12.0, 180.0), light(12.0, 0.0, 90.0), light(0.0, 12.0, 270.0), light(500.0, 0.0, 90.0)];
        let (mut north, mut east) = (0, 0);
        for t in 0..2 * HALF {
            let a = aspects(&lights, t);
            assert_eq!(a[0], a[1]);
            assert_eq!(a[2], a[3]);
            assert!(a[0] == Aspect::Red || a[2] == Aspect::Red, "at {t}");
            // One far away keeps its own time.
            assert_eq!(a[4], a[0]);
            north += (a[0] == Aspect::Green) as i64;
            east += (a[2] == Aspect::Green) as i64;
        }
        assert_eq!((north, east), (GREEN_T, GREEN_T));
    }

    #[test]
    fn a_crossing_closes_before_the_train_and_opens_behind_it() {
        let run = |lo: f64, speed: f64| TrainOnLine { lo, hi: lo + 40.0, dir: 1, speed, leaving: false };
        assert!(!run(0.0, 20.0).closes(300.0));
        assert!(run(120.0, 20.0).closes(300.0), "140 m ahead at 20 m/s");
        assert!(run(280.0, 20.0).closes(300.0));
        assert!(!run(304.0, 20.0).closes(300.0), "gone past");
        assert!(!run(200.0, 0.0).closes(300.0), "it stands at a stop");
        assert!(TrainOnLine { leaving: true, ..run(225.0, 0.0) }.closes(300.0));
        let back = TrainOnLine { dir: -1, ..run(320.0, 10.0) };
        assert!(back.closes(300.0) && !back.closes(370.0));
    }

    #[test]
    fn a_car_that_keeps_to_the_speed_stands_before_the_line() {
        let (mut x, mut v, dt) = (0.0, 13.9, 0.05);
        for _ in 0..2000 {
            v = f64::min(v + 3.0 * dt, speed_to_stop_in(60.0 - x, 6.0));
            x += v * dt;
        }
        assert!(v == 0.0 && x < 60.0 && x > 59.0, "stands at {x}");
    }
}
