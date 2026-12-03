//! Aviation extension: vertical flight model for `Category::Air` vehicles.
//!
//! The base `VehicleState::step` integrates horizontal motion only. This
//! module adds the vertical channel: ground roll, lift-off, climb/sink and a
//! simplified stall. It is deliberately arcade-grade (deterministic, no
//! external dependencies) so every platform can mirror the same numbers.

use crate::vehicle::{VehicleDefinition, VehicleState};

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct FlightState {
    pub airborne: bool,
    pub vertical_speed: f64,
}

impl Default for FlightState {
    fn default() -> Self {
        Self { airborne: false, vertical_speed: 0.0 }
    }
}

/// Flight parameters derived from a vehicle definition.
#[derive(Debug, Clone, Copy)]
pub struct FlightModel {
    /// Speed below which lift collapses while airborne (m/s).
    pub stall_speed: f64,
    /// Minimum ground-roll speed at which lift-off is allowed (m/s).
    pub takeoff_speed: f64,
    /// Maximum climb rate at full elevator input (m/s).
    pub max_climb: f64,
    /// Sink rate in a stall (m/s, negative).
    pub stall_sink: f64,
}

impl FlightModel {
    pub fn from_definition(def: &VehicleDefinition) -> Self {
        Self {
            stall_speed: def.max_speed * 0.25,
            takeoff_speed: def.max_speed * 0.30,
            max_climb: 12.0,
            stall_sink: -6.0,
        }
    }

    /// Advance the vertical channel by `dt` seconds.
    ///
    /// * `elevator`: -1.0 (push down) .. 1.0 (pull up)
    /// * `ground_y`: terrain/runway height under the vehicle
    ///
    /// Horizontal motion stays in `VehicleState::step`; this only writes
    /// `position.y`, `pitch` (for rendering) and the `FlightState`.
    pub fn step(&self, v: &mut VehicleState, f: &mut FlightState, elevator: f64, ground_y: f64, dt: f64) {
        let elevator = elevator.clamp(-1.0, 1.0);
        if !f.airborne {
            f.vertical_speed = 0.0;
            v.position.y = ground_y;
            if v.speed >= self.takeoff_speed && elevator > 0.3 {
                f.airborne = true;
            }
        }
        if f.airborne {
            let target = if v.speed < self.stall_speed {
                self.stall_sink
            } else {
                elevator * self.max_climb
            };
            // Smooth approach to the target climb/sink rate.
            let rate = 2.0 * dt;
            f.vertical_speed += (target - f.vertical_speed) * rate.min(1.0);
            v.position.y += f.vertical_speed * dt;
            v.pitch = elevator * 15.0;
            if v.position.y <= ground_y {
                v.position.y = ground_y;
                f.airborne = false;
                f.vertical_speed = 0.0;
                v.pitch = 0.0;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::math::Vec3;
    use crate::vehicle::Category;

    fn plane_def() -> VehicleDefinition {
        VehicleDefinition {
            id: "ut:small_plane".into(),
            display_name: "Small Plane".into(),
            category: Category::Air,
            max_speed: 70.0,
            acceleration: 2.5,
            brake_deceleration: 3.0,
            length: 8.0,
            width: 11.0,
            height: 2.7,
            couplable: false,
            is_train_head: false,
            power_type: "diesel".into(),
            seats: vec![],
            model_parts: vec!["body".into(), "wings".into()],
        }
    }

    #[test]
    fn no_liftoff_below_takeoff_speed() {
        let def = plane_def();
        let m = FlightModel::from_definition(&def);
        let mut v = VehicleState::new("p1", "ut:small_plane", Vec3::new(0.0, 64.0, 0.0), 0.0);
        let mut f = FlightState::default();
        v.speed = m.takeoff_speed - 1.0;
        for _ in 0..100 {
            m.step(&mut v, &mut f, 1.0, 64.0, 0.05);
        }
        assert!(!f.airborne);
        assert_eq!(v.position.y, 64.0);
    }

    #[test]
    fn liftoff_and_climb_then_stall_sink_and_land() {
        let def = plane_def();
        let m = FlightModel::from_definition(&def);
        let mut v = VehicleState::new("p2", "ut:small_plane", Vec3::new(0.0, 64.0, 0.0), 0.0);
        let mut f = FlightState::default();
        v.speed = 40.0;
        for _ in 0..200 {
            m.step(&mut v, &mut f, 1.0, 64.0, 0.05);
        }
        assert!(f.airborne, "should be airborne");
        assert!(v.position.y > 74.0, "should have climbed, y={}", v.position.y);
        // Cut speed below stall: the plane must sink and eventually land.
        v.speed = 5.0;
        for _ in 0..2000 {
            m.step(&mut v, &mut f, 1.0, 64.0, 0.05);
            if !f.airborne {
                break;
            }
        }
        assert!(!f.airborne, "stalled plane should descend and land");
        assert_eq!(v.position.y, 64.0);
    }
}
