//! Train consist coupling: the "trail follower" model.
//!
//! The head car records a trail of past positions (with yaw). Each following
//! car is placed on that trail at an arc-length distance equal to
//! (car length + coupling gap) * consist index behind the head. This makes
//! coupled cars follow curves and switches naturally, with no per-car path
//! logic and — critically — no game entities involved.

use crate::math::Vec3;
use std::collections::VecDeque;

#[derive(Debug, Clone)]
pub struct Trail {
    points: VecDeque<(Vec3, f64)>, // (position, yaw)
    max_points: usize,
}

impl Default for Trail {
    fn default() -> Self {
        Self::new()
    }
}

impl Trail {
    pub fn new() -> Self {
        Self { points: VecDeque::new(), max_points: 4096 }
    }

    /// Record the head position; consecutive points closer than 0.25 m are merged.
    pub fn push(&mut self, pos: Vec3, yaw: f64) {
        if let Some((last, _)) = self.points.back() {
            if last.distance(&pos) < 0.25 {
                return;
            }
        }
        self.points.push_back((pos, yaw));
        while self.points.len() > self.max_points {
            self.points.pop_front();
        }
    }

    /// Position/yaw at `distance` metres behind the newest trail point.
    /// Returns None if the trail is shorter than the requested distance.
    pub fn sample_behind(&self, distance: f64) -> Option<(Vec3, f64)> {
        if self.points.len() < 2 || distance <= 0.0 {
            return self.points.back().copied();
        }
        let mut remaining = distance;
        let mut iter = self.points.iter().rev().peekable();
        let mut current = *iter.next()?;
        while let Some(next) = iter.peek() {
            let seg = current.0.distance(&next.0);
            if remaining <= seg {
                let t = if seg < 1e-9 { 0.0 } else { remaining / seg };
                let pos = current.0.lerp(&next.0, t);
                return Some((pos, next.1));
            }
            remaining -= seg;
            current = *iter.next()?;
        }
        None
    }

    pub fn len(&self) -> usize {
        self.points.len()
    }
    pub fn is_empty(&self) -> bool {
        self.points.is_empty()
    }
}

/// A train consist: head index 0, followers in order.
#[derive(Debug, Clone)]
pub struct Consist {
    pub id: String,
    /// vehicle uuids, head first
    pub car_uuids: Vec<String>,
    pub trail: Trail,
}

impl Consist {
    pub fn new(id: impl Into<String>, car_uuids: Vec<String>) -> Self {
        Self { id: id.into(), car_uuids, trail: Trail::new() }
    }

    /// Arc distance of car `index`'s centre behind the head car's centre,
    /// given each car's length and the coupling gap.
    pub fn offset_for(index: usize, car_length: f64, gap: f64) -> f64 {
        index as f64 * (car_length + gap)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn trail_samples_behind() {
        let mut trail = Trail::new();
        // Head drives 40 m along +Z in 1 m steps.
        for i in 0..=40 {
            trail.push(Vec3::new(0.0, 64.0, i as f64), 0.0);
        }
        let (pos, _yaw) = trail.sample_behind(20.0).expect("trail long enough");
        assert!((pos.z - 20.0).abs() < 1.5, "expected z≈20, got {}", pos.z);
    }

    #[test]
    fn trail_too_short_returns_none_for_large_distance() {
        let mut trail = Trail::new();
        for i in 0..=4 {
            trail.push(Vec3::new(0.0, 64.0, i as f64), 0.0);
        }
        assert!(trail.sample_behind(500.0).is_none());
    }

    #[test]
    fn consist_offsets() {
        assert!((Consist::offset_for(2, 20.0, 0.8) - 41.6).abs() < 1e-9);
        assert!((Consist::offset_for(0, 20.0, 0.8)).abs() < 1e-9);
    }
}
