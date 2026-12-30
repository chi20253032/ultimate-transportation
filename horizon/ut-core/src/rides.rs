//! Who sat where when they left the game, and where their car was driving by
//! itself (the Java edition's `RideMemory`): back again, they sit in the same
//! seat and the journey goes on, unless the vehicle has gone away without them.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::math::Vec3;
use crate::vehicle::VehicleState;

/// Further away (m) than this the vehicle has gone without its rider.
pub const NEAR: f64 = 48.0;

/// Where a car was driving by itself.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Goal {
    pub label: String,
    pub target: Vec3,
    pub parking: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct Ride {
    vehicle: String,
    seat: usize,
    goal: Option<Goal>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct RideMemory {
    rides: BTreeMap<String, Ride>,
}

impl RideMemory {
    /// Called when a player leaves: they get out, and their seat is remembered.
    /// `goal` is where the vehicle drives by itself, which only counts for the driver.
    pub fn leave(&mut self, player: &str, vehicle: Option<&mut VehicleState>, goal: Option<Goal>) {
        self.rides.remove(player);
        let Some(v) = vehicle else { return };
        let Some(at) = v.riders.iter().position(|(p, _)| p == player) else { return };
        let (_, seat) = v.riders.remove(at);
        if seat == 0 {
            v.throttle = 0.0;
            v.brake = 1.0;
        }
        let ride = Ride { vehicle: v.uuid.clone(), seat, goal: goal.filter(|_| seat == 0) };
        self.rides.insert(player.to_owned(), ride);
    }

    /// The vehicle a player who is back should be looked up for.
    pub fn vehicle_of(&self, player: &str) -> Option<&str> {
        self.rides.get(player).map(|r| r.vehicle.as_str())
    }

    /// Seats a player who is back, when the vehicle is near and the seat free. Returns whether they sit, and
    /// where the drive goes on to.
    pub fn join(&mut self, player: &str, at: Vec3, vehicle: Option<&mut VehicleState>) -> (bool, Option<Goal>) {
        let Some(ride) = self.rides.remove(player) else { return (false, None) };
        let Some(v) = vehicle.filter(|v| v.uuid == ride.vehicle) else { return (false, None) };
        if v.position.distance(&at) > NEAR || v.riders.iter().any(|(_, s)| *s == ride.seat) {
            return (false, None);
        }
        v.riders.push((player.to_owned(), ride.seat));
        (true, ride.goal)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn car() -> VehicleState {
        let mut v = VehicleState::new("v1", "ut:city_car", Vec3::new(10.0, 64.0, 0.0), 0.0);
        v.riders = vec![("ann".into(), 0), ("ben".into(), 1)];
        v.throttle = 1.0;
        v
    }

    fn zoo() -> Option<Goal> {
        Some(Goal { label: "動物園".into(), target: Vec3::new(300.0, 64.0, 5.0), parking: true })
    }

    #[test]
    fn back_in_the_same_seat_and_the_drive_goes_on() {
        let (mut memory, mut v) = (RideMemory::default(), car());
        memory.leave("ann", Some(&mut v), zoo());
        memory.leave("ben", Some(&mut v), zoo());
        assert!(v.riders.is_empty() && v.throttle == 0.0 && v.brake == 1.0);
        // It is kept over a restart.
        let json = serde_json::to_string(&memory).unwrap();
        let mut memory: RideMemory = serde_json::from_str(&json).unwrap();
        assert_eq!(memory.vehicle_of("ben"), Some("v1"));
        assert_eq!(memory.join("ben", v.position, Some(&mut v)), (true, None));
        assert_eq!(memory.join("ann", v.position, Some(&mut v)), (true, zoo()));
        assert_eq!(v.riders, vec![("ben".to_owned(), 1), ("ann".to_owned(), 0)]);
        assert_eq!(memory.join("ann", v.position, Some(&mut v)), (false, None));
    }

    #[test]
    fn not_when_it_has_gone_or_the_seat_is_taken() {
        let (mut memory, mut v) = (RideMemory::default(), car());
        memory.leave("ann", Some(&mut v), None);
        assert_eq!(memory.join("ann", Vec3::new(90.0, 64.0, 0.0), Some(&mut v)), (false, None));
        let mut v = car();
        memory.leave("ann", Some(&mut v), None);
        v.riders.push(("cat".into(), 0));
        assert_eq!(memory.join("ann", v.position, Some(&mut v)), (false, None));
    }
}
