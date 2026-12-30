//! Vehicle definitions and runtime state.
//!
//! A vehicle is pure data. It is NOT a game entity: nothing here spawns,
//! references or wraps any platform entity type.

use crate::math::{Aabb, Vec3};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Category {
    Rail,
    Road,
    Air,
    Water,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SeatDef {
    pub name: String,
    pub offset: [f64; 3],
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct VehicleDefinition {
    pub id: String,
    #[serde(default)]
    pub display_name: String,
    pub category: Category,
    pub max_speed: f64,
    pub acceleration: f64,
    pub brake_deceleration: f64,
    pub length: f64,
    pub width: f64,
    pub height: f64,
    #[serde(default)]
    pub couplable: bool,
    #[serde(default)]
    pub is_train_head: bool,
    #[serde(default)]
    pub power_type: String,
    #[serde(default)]
    pub seats: Vec<SeatDef>,
    #[serde(default)]
    pub model_parts: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct VehicleState {
    pub uuid: String,
    pub definition_id: String,
    pub position: Vec3,
    pub yaw: f64,
    pub pitch: f64,
    pub speed: f64,
    /// -1.0 (full reverse/brake input) .. 1.0 (full acceleration input)
    pub throttle: f64,
    /// 0.0 .. 1.0 service brake
    pub brake: f64,
    pub doors_open: bool,
    pub lights_on: bool,
    /// Lock state for road vehicles (vehicle-key feature, ported from
    /// the Java edition's road-autopilot/EV session): while locked,
    /// only a driver holding this vehicle's key may drive it. Road
    /// vehicles spawn locked and the spawner receives the key. Older
    /// saves have no entry and load as unlocked.
    #[serde(default)]
    pub locked: bool,
    pub consist_id: Option<String>,
    pub consist_index: u32,
    pub route_id: Option<String>,
    /// 0.0 .. 1.0 remaining energy/fuel (the battery charge for road
    /// EVs: see `step`).
    pub energy: f64,
    /// player id -> seat index
    pub riders: Vec<(String, usize)>,
    /// The name of the paint a player chose (2.0.0), or none for the vehicle's own.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub paint: Option<String>,
    /// The words on the destination signs, up to [`SIGN_MAX`] letters.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sign: Option<String>,
}

/// Paints a player can choose, by the Java edition's names; which color each is, the renderer knows.
pub const PAINTS: [&str; 13] =
    ["赤", "オレンジ", "黄", "黄緑", "緑", "水色", "青", "紫", "ピンク", "茶", "黒", "白", "金"];
/// The most letters a destination sign shows.
pub const SIGN_MAX: usize = 24;

impl VehicleState {
    pub fn new(uuid: impl Into<String>, definition_id: impl Into<String>, position: Vec3, yaw: f64) -> Self {
        Self {
            uuid: uuid.into(),
            definition_id: definition_id.into(),
            position,
            yaw,
            pitch: 0.0,
            speed: 0.0,
            throttle: 0.0,
            brake: 0.0,
            doors_open: false,
            lights_on: false,
            locked: false,
            consist_id: None,
            consist_index: 0,
            route_id: None,
            energy: 1.0,
            riders: Vec::new(),
            paint: None,
            sign: None,
        }
    }

    /// Paints the vehicle; an unknown name is refused, `None` brings its own color back.
    pub fn set_paint(&mut self, paint: Option<&str>) -> bool {
        if paint.is_some_and(|p| !PAINTS.contains(&p)) {
            return false;
        }
        self.paint = paint.map(str::to_owned);
        true
    }

    /// Writes the destination signs: no control or color codes, cut to what fits; nothing left clears them.
    pub fn set_sign(&mut self, words: &str) {
        let clean: String = words.chars().filter(|c| !c.is_control() && *c != '§').collect();
        let cut: String = clean.trim().chars().take(SIGN_MAX).collect();
        self.sign = (!cut.is_empty()).then_some(cut);
    }

    /// Advance the physics one step. Movement is along the facing direction
    /// derived from yaw; rail vehicles are additionally constrained by the
    /// consist trail follower (see `consist` module) which overrides position.
    pub fn step(&mut self, def: &VehicleDefinition, dt: f64) {
        // Drag is calibrated per vehicle so that the full-throttle
        // terminal velocity is 1.25x the definition's max speed:
        //   drag = acceleration * |v| * v / (1.25 * max_speed)^2
        // (signed quadratic). A terminal velocity of exactly max_speed
        // is an asymptote that is never reached in finite time — the
        // maglev measured 109.3 m/s against its 138.9 m/s design speed
        // in the Java edition — so the 1.25 factor makes the clamp at
        // max_speed reachable. Mirrors VehicleState.step (Java).
        // The previous fixed coefficient (0.02) capped every vehicle far
        // below its max speed — e.g. the plane plateaued at
        // sqrt(2.5/0.02) = 11.2 m/s, below its 21 m/s takeoff speed, which
        // made takeoff impossible (found in session-6 in-world testing of
        // the Java port; this Rust core shares the same step()).
        let drag = if def.max_speed > 0.0 {
            def.acceleration * self.speed.abs() * self.speed
                / (1.25 * def.max_speed).powi(2)
        } else {
            0.0
        };
        // Road EVs (powerType "battery") run on the energy field as
        // their battery charge: a flat battery produces no drive at
        // all, and driving drains the charge at a rate that makes
        // range and charging observable (full throttle empties a full
        // battery in ~200 s). Other categories keep the historical
        // behaviour (rail "electric" is catenary-powered in practice:
        // the token drain below never reaches zero in normal
        // operation, and the charge never gates the throttle).
        // Ported from the Java edition's `VehicleState.step`.
        let battery_road = def.category == Category::Road && def.power_type == "battery";
        let drive = if battery_road && self.energy <= 0.0 { 0.0 } else { self.throttle };
        let mut accel = 0.0;
        if drive > 0.0 {
            accel += def.acceleration * drive;
        } else if drive < 0.0 {
            accel += def.brake_deceleration * drive; // negative input = braking/reverse force
        }
        if self.brake > 0.0 {
            let decel = def.brake_deceleration * self.brake;
            if self.speed > 0.0 {
                accel -= decel;
            } else if self.speed < 0.0 {
                accel += decel;
            }
        }
        accel -= drag;
        self.speed += accel * dt;
        // Brake must not reverse the vehicle by itself.
        if self.brake > 0.0 && drive == 0.0 {
            if accel < 0.0 && self.speed < 0.0 {
                self.speed = 0.0;
            }
            if accel > 0.0 && self.speed > 0.0 {
                self.speed = 0.0;
            }
        }
        self.speed = self.speed.clamp(-def.max_speed * 0.3, def.max_speed);
        if self.speed.abs() < 0.001 && drive == 0.0 {
            self.speed = 0.0;
        }
        // Energy drain while powered.
        if drive > 0.0 && self.energy > 0.0 {
            let rate = if battery_road { 0.005 } else { 0.0005 };
            self.energy = (self.energy - dt * rate * drive).max(0.0);
        }
        let dir = Vec3::new(0.0, 0.0, 1.0).rotate_y(self.yaw);
        self.position = self.position + dir * (self.speed * dt);
    }

    /// May a driver drive this vehicle? A locked vehicle only accepts
    /// driving input from a player holding its key (the Java edition
    /// enforces the same rule in its input receiver and board/drive
    /// commands; the key itself is a platform-side item bound to the
    /// vehicle's uuid).
    pub fn drive_permitted(&self, driver_has_key: bool) -> bool {
        !self.locked || driver_has_key
    }

    /// Lock the vehicle. Like the Java edition's `/ut lock`, locking
    /// requires holding the vehicle's key. Returns whether the state
    /// changed to locked.
    pub fn lock(&mut self, has_key: bool) -> bool {
        if !has_key || self.locked {
            return false;
        }
        self.locked = true;
        true
    }

    /// Unlock the vehicle; requires holding the vehicle's key (Java:
    /// `/ut unlock`). Returns whether the state changed to unlocked.
    pub fn unlock(&mut self, has_key: bool) -> bool {
        if !has_key || !self.locked {
            return false;
        }
        self.locked = false;
        true
    }

    pub fn aabb(&self, def: &VehicleDefinition) -> Aabb {
        Aabb::for_vehicle(self.position, self.yaw, def.length, def.width, def.height)
    }

    /// World position of a seat, for the platform adapter's rider-follow logic.
    pub fn seat_world_position(&self, def: &VehicleDefinition, seat_index: usize) -> Option<Vec3> {
        let seat = def.seats.get(seat_index)?;
        let local = Vec3::new(seat.offset[0], seat.offset[1], seat.offset[2]);
        Some(local.rotate_y(self.yaw) + self.position)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn car_def() -> VehicleDefinition {
        VehicleDefinition {
            id: "ut:test_car".into(),
            display_name: "Test Car".into(),
            category: Category::Road,
            max_speed: 27.8,
            acceleration: 3.0,
            brake_deceleration: 6.0,
            length: 4.4,
            width: 1.8,
            height: 1.5,
            couplable: false,
            is_train_head: false,
            power_type: "battery".into(),
            seats: vec![SeatDef { name: "driver".into(), offset: [0.4, 0.5, 0.3] }],
            model_parts: vec!["body".into()],
        }
    }

    #[test]
    fn accelerates_and_moves() {
        let def = car_def();
        let mut v = VehicleState::new("u1", "ut:test_car", Vec3::new(0.0, 64.0, 0.0), 0.0);
        v.throttle = 1.0;
        for _ in 0..20 {
            v.step(&def, 0.05);
        }
        assert!(v.speed > 2.0, "speed should build up, got {}", v.speed);
        assert!(v.position.z > 0.5, "vehicle should move forward, z={}", v.position.z);
    }

    #[test]
    fn road_ev_battery_drains_and_a_flat_battery_will_not_drive() {
        let def = car_def(); // road + battery
        let mut v = VehicleState::new("ev1", "ut:test_car", Vec3::default(), 0.0);
        v.throttle = 1.0;
        // 100 s at full throttle drains half the battery (0.005/s).
        for _ in 0..2000 {
            v.step(&def, 0.05);
        }
        assert!((v.energy - 0.5).abs() < 0.02, "energy after 100 s: {}", v.energy);
        assert!(v.speed > 20.0, "still driving on half a battery");
        // Run it flat (float residue aside), then confirm a flat EV
        // produces no drive.
        for _ in 0..2400 {
            v.step(&def, 0.05);
        }
        assert!(v.energy < 0.001, "battery essentially empty: {}", v.energy);
        v.energy = 0.0;
        v.speed = 0.0;
        v.brake = 0.0;
        let parked_at = v.position;
        for _ in 0..100 {
            v.step(&def, 0.05);
        }
        assert_eq!(v.speed, 0.0, "a flat battery produces no drive at all");
        assert_eq!(v.position, parked_at, "and no movement");
        // A non-road vehicle is never gated by its charge (rail keeps
        // the token drain): same flat energy, still drives.
        let mut rail = car_def();
        rail.category = Category::Rail;
        rail.power_type = "electric".into();
        let mut t = VehicleState::new("ev2", "ut:test_car", Vec3::default(), 0.0);
        t.energy = 0.0;
        t.throttle = 1.0;
        for _ in 0..20 {
            t.step(&rail, 0.05);
        }
        assert!(t.speed > 0.0, "rail is not battery-gated");
    }

    #[test]
    fn locked_vehicle_needs_its_key_to_drive_lock_or_unlock() {
        let mut v = VehicleState::new("k1", "ut:test_car", Vec3::default(), 0.0);
        assert!(v.drive_permitted(false), "unlocked: anyone may drive");
        // Locking requires the key.
        assert!(!v.lock(false));
        assert!(!v.locked);
        assert!(v.lock(true));
        assert!(v.locked);
        assert!(!v.drive_permitted(false), "locked without key: no driving");
        assert!(v.drive_permitted(true), "locked with key: driving allowed");
        // Unlocking also requires the key.
        assert!(!v.unlock(false));
        assert!(v.locked);
        assert!(v.unlock(true));
        assert!(!v.locked);
    }

    #[test]
    fn brake_stops_without_reversing() {
        let def = car_def();
        let mut v = VehicleState::new("u2", "ut:test_car", Vec3::default(), 0.0);
        v.speed = 10.0;
        v.brake = 1.0;
        for _ in 0..200 {
            v.step(&def, 0.05);
        }
        assert!(v.speed >= 0.0 && v.speed < 0.01, "should stop, got {}", v.speed);
    }

    #[test]
    fn speed_clamped_to_max() {
        let def = car_def();
        let mut v = VehicleState::new("u3", "ut:test_car", Vec3::default(), 0.0);
        v.throttle = 1.0;
        for _ in 0..2000 {
            v.step(&def, 0.05);
        }
        assert!(v.speed <= def.max_speed + 1e-6);
    }

    #[test]
    fn full_throttle_can_exceed_takeoff_speed() {
        // Regression test for the session-6 finding: with the old fixed
        // drag coefficient (0.02) a plane (accel 2.5, max 70) plateaued at
        // ~11.2 m/s and could never reach its takeoff speed (0.30 * max).
        let def = VehicleDefinition {
            id: "ut:test_plane".into(),
            display_name: "Test Plane".into(),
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
            seats: vec![SeatDef { name: "driver".into(), offset: [0.3, 0.8, 1.2] }],
            model_parts: vec!["body".into()],
        };
        let mut v = VehicleState::new("u4", "ut:test_plane", Vec3::default(), 0.0);
        v.throttle = 1.0;
        for _ in 0..600 {
            v.step(&def, 0.05); // 30 s of ground roll
        }
        let takeoff_speed = def.max_speed * 0.30;
        assert!(
            v.speed > takeoff_speed,
            "full throttle must exceed takeoff speed {takeoff_speed}, got {}",
            v.speed
        );
    }

    #[test]
    fn maglev_reaches_design_max_speed() {
        // Regression test for the 2026-12-15 improvement item: with drag
        // calibrated to a terminal velocity of exactly max_speed, the
        // maglev's 138.9 m/s (500 km/h) was an asymptote — in-game it
        // measured 109.3 m/s and could never arrive. With the 1.25x
        // terminal-velocity calibration and 2.0 m/s^2 acceleration it
        // must reach the clamp in finite time and distance
        // (measured: ~95 s, ~7.7 km at dt = 1/20).
        let def = VehicleDefinition {
            id: "ut:maglev_shinkansen".into(),
            display_name: "Maglev Shinkansen (Front Car)".into(),
            category: Category::Rail,
            max_speed: 138.9,
            acceleration: 2.0,
            brake_deceleration: 1.4,
            length: 28.0,
            width: 2.9,
            height: 3.7,
            couplable: false,
            is_train_head: true,
            power_type: "electric".into(),
            seats: vec![SeatDef { name: "driver".into(), offset: [0.0, 0.7, 5.2] }],
            model_parts: vec!["body".into()],
        };
        let mut v = VehicleState::new("m1", "ut:maglev_shinkansen", Vec3::default(), 0.0);
        v.throttle = 1.0;
        let mut ticks = 0;
        while v.speed < def.max_speed && ticks < 20 * 300 {
            v.step(&def, 0.05);
            ticks += 1;
        }
        assert_eq!(v.speed, def.max_speed, "maglev must reach 138.9 m/s");
        assert!(ticks <= 20 * 120, "reached in {} ticks (limit 120 s)", ticks);
        let dist = v.position.length();
        assert!(dist < 10_000.0, "reached within {dist} m (limit 10 km)");
    }
}
