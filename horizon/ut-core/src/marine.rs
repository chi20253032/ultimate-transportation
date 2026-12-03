//! Water extension: buoyancy and wave motion for `Category::Water` vehicles.
//!
//! Pure functions plus a step that writes the vertical channel of
//! `VehicleState` (position.y = floating height, pitch = bow trim).
//! Deterministic and dependency-free so other platforms can mirror it.

use crate::vehicle::VehicleState;

/// Fraction of the hull height submerged at rest, by load factor 0..1.
/// A loaded vessel sits deeper: draft grows from 35% to 75% of height.
pub fn draft_fraction(load: f64) -> f64 {
    0.35 + 0.40 * load.clamp(0.0, 1.0)
}

/// Wave bobbing offset (metres). Amplitude shrinks as speed rises
/// (a moving hull planes out and rides steadier).
pub fn bob_offset(time_s: f64, speed_ratio: f64) -> f64 {
    let amp = 0.15 * (1.0 - 0.5 * speed_ratio.clamp(0.0, 1.0));
    amp * (time_s * 0.9).sin()
}

/// Advance the floating state by one step.
///
/// * `water_y`: water surface height
/// * `load`: 0.0 (empty) .. 1.0 (fully loaded)
/// * `hull_height`: vehicle definition height (used for the draft fraction)
/// * `max_speed`: definition max speed (for the speed ratio)
/// * `time_s`: world clock in seconds (drives the wave phase)
///
/// The state's y is the vehicle origin at its keel reference used across
/// this project, so floating height = water surface - draft + bob.
pub fn step(v: &mut VehicleState, water_y: f64, load: f64, hull_height: f64, max_speed: f64, time_s: f64) {
    let ratio = if max_speed > 0.0 { (v.speed.abs() / max_speed).clamp(0.0, 1.0) } else { 0.0 };
    let draft = draft_fraction(load) * hull_height;
    v.position.y = water_y - draft + bob_offset(time_s, ratio);
    // Slight bow-up trim under power, in degrees, for rendering.
    v.pitch = ratio * 2.0;
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::math::Vec3;

    #[test]
    fn draft_increases_with_load() {
        assert!(draft_fraction(0.0) < draft_fraction(0.5));
        assert!(draft_fraction(0.5) < draft_fraction(1.0));
        assert!((draft_fraction(0.0) - 0.35).abs() < 1e-9);
        assert!((draft_fraction(1.0) - 0.75).abs() < 1e-9);
    }

    #[test]
    fn bob_is_bounded_and_shrinks_with_speed() {
        for i in 0..100 {
            let t = i as f64 * 0.37;
            assert!(bob_offset(t, 0.0).abs() <= 0.15 + 1e-9);
            assert!(bob_offset(t, 1.0).abs() <= 0.075 + 1e-9);
        }
    }

    #[test]
    fn step_places_hull_at_draft_depth() {
        let mut v = VehicleState::new("f1", "ut:ferry", Vec3::new(0.0, 0.0, 0.0), 0.0);
        // water 62, hull height 6, empty load: draft = 0.35*6 = 2.1
        // pick a time where sin == 0 (t=0) so bob is 0
        step(&mut v, 62.0, 0.0, 6.0, 12.0, 0.0);
        assert!((v.position.y - (62.0 - 2.1)).abs() < 1e-9, "y={}", v.position.y);
        // fully loaded: draft = 0.75*6 = 4.5 -> sits 2.4 m deeper
        step(&mut v, 62.0, 1.0, 6.0, 12.0, 0.0);
        assert!((v.position.y - (62.0 - 4.5)).abs() < 1e-9, "y={}", v.position.y);
    }
}
