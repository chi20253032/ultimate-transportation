//! Trains on a line that closes to a ring (2.1.0, the Java edition's ring
//! lines). They all run the same way, so none ever meets another; each keeps
//! its distance to the one ahead and waits in its station until the way is
//! free.

use crate::network::RouteLine;

/// Time (s) a train stands at a station.
pub const DWELL_S: f64 = 6.0;
/// Room (m) a train keeps to the one ahead.
pub const MIN_GAP: f64 = 3.0;
/// A train only leaves its station when this much track (m) is free.
pub const FREE_TO_LEAVE: f64 = 12.0;
const ACCEL: f64 = 1.5;
const BRAKE: f64 = 1.2;

#[derive(Debug, Clone, PartialEq)]
pub struct RingTrain {
    /// Where its front is, on the ring's arc.
    pub front: f64,
    /// How long it is (m), all cars together.
    pub length: f64,
    pub top_speed: f64,
    pub speed: f64,
    /// The stop it stands at or runs to.
    pub stop: usize,
    /// Time left at the stop, or 0 on the way.
    pub dwell_s: f64,
}

#[derive(Debug, Clone)]
pub struct RingService {
    line: RouteLine,
    trains: Vec<RingTrain>,
}

impl RingService {
    /// `None` when the line is no ring.
    pub fn new(line: RouteLine) -> Option<Self> {
        line.is_ring().then_some(Self { line, trains: Vec::new() })
    }

    pub fn trains(&self) -> &[RingTrain] {
        &self.trains
    }

    /// Free track (m) ahead of a place, up to the rear of the nearest train; the whole ring when it is alone.
    fn free_ahead(&self, front: f64, except: Option<usize>) -> f64 {
        self.trains
            .iter()
            .enumerate()
            .filter(|(i, _)| Some(*i) != except)
            .map(|(_, t)| self.line.ahead(front, t.front - t.length))
            .fold(self.line.length(), f64::min)
    }

    /// Puts a train at the first station that is free. False when none is, or the ring is too short for it.
    pub fn add(&mut self, length: f64, top_speed: f64) -> bool {
        if length + 2.0 * MIN_GAP > self.line.length() {
            return false;
        }
        for stop in 0..self.line.stops().len() {
            let front = self.line.stops()[stop].arc_m;
            let rear = front - length - MIN_GAP;
            let taken = self.trains.iter().any(|t| {
                self.line.ahead(rear, t.front - t.length) < length + 2.0 * MIN_GAP
                    || self.line.ahead(t.front - t.length, rear) < t.length
            });
            if !taken {
                self.trains.push(RingTrain { front, length, top_speed, speed: 0.0, stop, dwell_s: DWELL_S });
                return true;
            }
        }
        false
    }

    pub fn step(&mut self, dt: f64) {
        for i in 0..self.trains.len() {
            let free = self.free_ahead(self.trains[i].front, Some(i));
            let stops = self.line.stops().len();
            let mut t = self.trains[i].clone();
            if t.dwell_s > 0.0 {
                t.dwell_s -= dt;
                if t.dwell_s <= 0.0 {
                    if free < FREE_TO_LEAVE {
                        t.dwell_s = 0.5;
                    } else {
                        t.dwell_s = 0.0;
                        t.stop = (t.stop + 1) % stops;
                    }
                }
            } else {
                let to_stop = self.line.ahead(t.front, self.line.stops()[t.stop].arc_m);
                let left = to_stop.min((free - MIN_GAP).max(0.0));
                let want = t.top_speed.min((2.0 * 0.9 * BRAKE * left).sqrt());
                t.speed = if t.speed < want { want.min(t.speed + ACCEL * dt) } else { want };
                let way = (t.speed * dt).min(left);
                if to_stop - way < 0.05 {
                    t.front = self.line.stops()[t.stop].arc_m;
                    t.speed = 0.0;
                    t.dwell_s = DWELL_S;
                } else {
                    t.front = self.line.place(t.front + way);
                }
            }
            self.trains[i] = t;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::math::Vec3;
    use crate::track::{ring, Node};

    fn oval() -> RouteLine {
        let at = [(0.0, 0.0, true), (90.0, 0.0, false), (130.0, 50.0, true), (90.0, 100.0, false), (0.0, 100.0, true), (-40.0, 50.0, false)];
        let nodes: Vec<Node> = at
            .iter()
            .map(|&(x, z, s)| Node { at: Vec3::new(x, 64.0, z), station: s.then(|| format!("{x} {z}")) })
            .collect();
        ring("own:1", &nodes, 25.0).unwrap()
    }

    #[test]
    fn trains_run_round_and_keep_apart() {
        let mut service = RingService::new(oval()).unwrap();
        assert!(service.add(62.0, 25.0) && service.add(20.0, 14.0));
        let mut calls = vec![Vec::new(), Vec::new()];
        let mut closest = f64::INFINITY;
        for _ in 0..(400.0 / 0.05) as usize {
            let before: Vec<bool> = service.trains().iter().map(|t| t.dwell_s > 0.0).collect();
            service.step(0.05);
            for (i, t) in service.trains().iter().enumerate() {
                if t.dwell_s > 0.0 && !before[i] {
                    calls[i].push(t.stop);
                }
                closest = closest.min(service.free_ahead(t.front, Some(i)));
            }
        }
        assert!(calls.iter().all(|c| c.len() > 9), "{calls:?}");
        assert!(calls.iter().all(|c| c.windows(2).all(|w| w[1] == (w[0] + 1) % 3)), "{calls:?}");
        assert!(closest >= MIN_GAP - 0.01 && closest < oval().length(), "{closest}");
    }

    #[test]
    fn only_what_fits_and_only_on_a_ring() {
        assert!(RingService::new(RouteLine::loop_line()).is_none());
        let mut service = RingService::new(oval()).unwrap();
        assert!(!service.add(1000.0, 25.0));
        assert!(service.add(100.0, 25.0) && service.add(100.0, 25.0));
        assert!(!service.add(200.0, 25.0));
    }
}
