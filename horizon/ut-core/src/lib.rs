//! ULTIMATE TRANSPORTATION — simulation core (`ut-core`).
//!
//! Platform-independent vehicle simulation shared by the Horizon native mod
//! (and mirrored in design by the Java and Bedrock implementations).
//!
//! HARD RULE: no game entities are used anywhere in this project. A vehicle
//! is pure data (`VehicleState`); rendering, collision and rider handling are
//! derived from that data by platform adapters.

pub mod autopilot;
pub mod consist;
pub mod flight;
pub mod marine;
pub mod math;
pub mod navi;
pub mod network;
pub mod rescue;
pub mod road;
pub mod rides;
pub mod ring;
pub mod roadnav;
pub mod roadside;
pub mod route;
pub mod smoothing;
pub mod sns;
pub mod station;
pub mod signal;
pub mod storage;
pub mod taxi;
pub mod track;
pub mod traffic;
pub mod vehicle;

use consist::Consist;
use std::collections::HashMap;
use vehicle::{VehicleDefinition, VehicleState};

/// The whole transportation world state: definitions, live vehicles, consists.
#[derive(Debug, Default)]
pub struct TransportWorld {
    pub definitions: HashMap<String, VehicleDefinition>,
    pub vehicles: HashMap<String, VehicleState>,
    pub consists: HashMap<String, Consist>,
    pub routes: route::RouteGraph,
}

impl TransportWorld {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn load_definitions_json(&mut self, json: &str) -> Result<usize, serde_json::Error> {
        #[derive(serde::Deserialize)]
        struct DefFile {
            vehicles: Vec<VehicleDefinition>,
        }
        let file: DefFile = serde_json::from_str(json)?;
        let n = file.vehicles.len();
        for v in file.vehicles {
            self.definitions.insert(v.id.clone(), v);
        }
        Ok(n)
    }

    pub fn spawn(&mut self, state: VehicleState) -> String {
        let uuid = state.uuid.clone();
        self.vehicles.insert(uuid.clone(), state);
        uuid
    }

    pub fn remove(&mut self, uuid: &str) -> Option<VehicleState> {
        self.vehicles.remove(uuid)
    }

    /// Form a consist from ordered vehicle uuids (head first).
    pub fn form_consist(&mut self, consist_id: &str, car_uuids: Vec<String>) {
        for (i, uuid) in car_uuids.iter().enumerate() {
            if let Some(v) = self.vehicles.get_mut(uuid) {
                v.consist_id = Some(consist_id.to_string());
                v.consist_index = i as u32;
            }
        }
        self.consists.insert(consist_id.to_string(), Consist::new(consist_id, car_uuids));
    }

    /// Fixed-step simulation. Heads and free vehicles integrate their own
    /// physics; consist followers are placed on the head's trail.
    pub fn tick(&mut self, dt: f64) {
        // 1) Integrate heads / free vehicles.
        let defs = &self.definitions;
        for v in self.vehicles.values_mut() {
            let is_follower = v.consist_id.is_some() && v.consist_index > 0;
            if !is_follower {
                if let Some(def) = defs.get(&v.definition_id) {
                    let def = def.clone();
                    v.step(&def, dt);
                }
            }
        }
        // 2) Record head trails and place followers.
        let consist_ids: Vec<String> = self.consists.keys().cloned().collect();
        for cid in consist_ids {
            let (head_uuid, car_uuids) = {
                let c = &self.consists[&cid];
                (c.car_uuids.first().cloned(), c.car_uuids.clone())
            };
            let Some(head_uuid) = head_uuid else { continue };
            let head_state = self.vehicles.get(&head_uuid).cloned();
            let Some(head_state) = head_state else { continue };
            let consist = self.consists.get_mut(&cid).expect("consist exists");
            consist.trail.push(head_state.position, head_state.yaw);
            let trail = consist.trail.clone();
            for (i, uuid) in car_uuids.iter().enumerate().skip(1) {
                let (def_len, speed) = match self.vehicles.get(uuid) {
                    Some(v) => (
                        self.definitions.get(&v.definition_id).map(|d| d.length).unwrap_or(20.0),
                        head_state.speed,
                    ),
                    None => continue,
                };
                let offset = Consist::offset_for(i, def_len, 0.8);
                if let Some((pos, yaw)) = trail.sample_behind(offset) {
                    if let Some(v) = self.vehicles.get_mut(uuid) {
                        v.position = pos;
                        v.yaw = yaw;
                        v.speed = speed;
                    }
                }
            }
        }
    }

    /// Serialize all vehicle states for saving (platform adapters persist this).
    pub fn save_json(&self) -> Result<String, serde_json::Error> {
        let states: Vec<&VehicleState> = self.vehicles.values().collect();
        serde_json::to_string(&states)
    }

    pub fn load_json(&mut self, json: &str) -> Result<usize, serde_json::Error> {
        let states: Vec<VehicleState> = serde_json::from_str(json)?;
        let n = states.len();
        for s in states {
            self.vehicles.insert(s.uuid.clone(), s);
        }
        Ok(n)
    }

    /// Serialize a full world snapshot: vehicles, consist membership and
    /// routes, in a versioned envelope. Definitions are NOT included —
    /// adapters reload them from the shared definition data, as the other
    /// platforms do.
    pub fn save_snapshot_json(&self) -> Result<String, serde_json::Error> {
        let snapshot = WorldSnapshot::from_world(self);
        serde_json::to_string(&snapshot)
    }

    /// Restore a snapshot written by [`TransportWorld::save_snapshot_json`].
    /// Consist trails start empty (they are runtime state, rebuilt as the
    /// head moves — the same behaviour as the Java edition's save/load).
    /// Returns the number of vehicles restored.
    pub fn load_snapshot_json(&mut self, json: &str) -> Result<usize, serde_json::Error> {
        let snapshot: WorldSnapshot = serde_json::from_str(json)?;
        if snapshot.version != WorldSnapshot::VERSION {
            return Err(<serde_json::Error as serde::de::Error>::custom(format!(
                "unsupported snapshot version {} (expected {})",
                snapshot.version,
                WorldSnapshot::VERSION
            )));
        }
        let n = snapshot.vehicles.len();
        for s in snapshot.vehicles {
            self.vehicles.insert(s.uuid.clone(), s);
        }
        for (id, car_uuids) in snapshot.consists {
            self.consists.insert(id.clone(), Consist::new(id, car_uuids));
        }
        for r in snapshot.routes {
            self.routes.add(r);
        }
        Ok(n)
    }
}

/// Versioned save format for the whole transport world. See
/// [`TransportWorld::save_snapshot_json`].
#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
pub struct WorldSnapshot {
    pub version: u32,
    pub vehicles: Vec<VehicleState>,
    /// (consist id, car uuids head-first)
    pub consists: Vec<(String, Vec<String>)>,
    pub routes: Vec<route::Route>,
}

impl WorldSnapshot {
    pub const VERSION: u32 = 1;

    fn from_world(world: &TransportWorld) -> Self {
        // Sorted output keeps snapshots diff-stable.
        let mut vehicles: Vec<VehicleState> = world.vehicles.values().cloned().collect();
        vehicles.sort_by(|a, b| a.uuid.cmp(&b.uuid));
        let mut consists: Vec<(String, Vec<String>)> = world
            .consists
            .iter()
            .map(|(id, c)| (id.clone(), c.car_uuids.clone()))
            .collect();
        consists.sort_by(|a, b| a.0.cmp(&b.0));
        Self {
            version: Self::VERSION,
            vehicles,
            consists,
            routes: world.routes.routes(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use math::Vec3;

    const DEFS: &str = r#"{"vehicles":[
      {"id":"ut:train_front","displayName":"Front","category":"rail","maxSpeed":33.3,
       "acceleration":0.9,"brakeDeceleration":1.1,"length":20.0,"width":2.9,"height":3.6,
       "couplable":true,"isTrainHead":true,"powerType":"electric",
       "seats":[{"name":"driver","offset":[0,0.6,8.6]}],"modelParts":["body"]},
      {"id":"ut:train_car","displayName":"Car","category":"rail","maxSpeed":33.3,
       "acceleration":0.9,"brakeDeceleration":1.1,"length":20.0,"width":2.9,"height":3.6,
       "couplable":true,"isTrainHead":false,"powerType":"electric",
       "seats":[],"modelParts":["body"]}
    ]}"#;

    #[test]
    fn definitions_load_and_consist_follows() {
        let mut world = TransportWorld::new();
        assert_eq!(world.load_definitions_json(DEFS).unwrap(), 2);
        let head = VehicleState::new("h1", "ut:train_front", Vec3::new(0.0, 64.0, 0.0), 0.0);
        let car = VehicleState::new("c1", "ut:train_car", Vec3::new(0.0, 64.0, -20.8), 0.0);
        world.spawn(head);
        world.spawn(car);
        world.form_consist("consist-1", vec!["h1".into(), "c1".into()]);
        world.vehicles.get_mut("h1").unwrap().throttle = 1.0;
        for _ in 0..600 {
            world.tick(0.05);
        }
        let head_z = world.vehicles["h1"].position.z;
        let car_z = world.vehicles["c1"].position.z;
        assert!(head_z > 50.0, "head should have travelled, z={head_z}");
        let gap = head_z - car_z;
        assert!((gap - 20.8).abs() < 3.0, "follower should trail by ~20.8m, gap={gap}");
    }

    #[test]
    fn save_load_roundtrip() {
        let mut world = TransportWorld::new();
        world.load_definitions_json(DEFS).unwrap();
        world.spawn(VehicleState::new("h1", "ut:train_front", Vec3::new(1.0, 64.0, 2.0), 90.0));
        let json = world.save_json().unwrap();
        let mut world2 = TransportWorld::new();
        assert_eq!(world2.load_json(&json).unwrap(), 1);
        assert_eq!(world2.vehicles["h1"].position.x, 1.0);
    }

    #[test]
    fn snapshot_roundtrip_restores_vehicles_consists_and_routes() {
        use route::{Route, Stop};
        let mut world = TransportWorld::new();
        world.load_definitions_json(DEFS).unwrap();
        let mut head = VehicleState::new("h1", "ut:train_front", Vec3::new(1.0, 64.0, 2.0), 90.0);
        head.doors_open = true;
        head.energy = 0.42;
        world.spawn(head);
        world.spawn(VehicleState::new("c1", "ut:train_car", Vec3::new(1.0, 64.0, -18.8), 90.0));
        world.form_consist("consist-1", vec!["h1".into(), "c1".into()]);
        world.routes.add(Route {
            id: "ut:loop".into(),
            name: "Loop".into(),
            category: "rail".into(),
            stops: vec![Stop { name: "A".into(), position: Vec3::new(0.0, 64.0, 0.0) }],
            path: vec![Vec3::new(0.0, 64.0, 0.0), Vec3::new(100.0, 64.0, 0.0)],
        });

        let json = world.save_snapshot_json().unwrap();
        // The envelope carries the format version.
        assert!(json.contains("\"version\":1"), "snapshot json: {json}");

        let mut world2 = TransportWorld::new();
        assert_eq!(world2.load_snapshot_json(&json).unwrap(), 2);
        // Vehicles, including flags and consist membership stored on them.
        let h1 = &world2.vehicles["h1"];
        assert_eq!(h1.position.x, 1.0);
        assert!(h1.doors_open);
        assert!((h1.energy - 0.42).abs() < 1e-12);
        assert_eq!(h1.consist_id.as_deref(), Some("consist-1"));
        assert_eq!(world2.vehicles["c1"].consist_index, 1);
        // The consist itself, with its car order.
        assert_eq!(world2.consists["consist-1"].car_uuids, vec!["h1", "c1"]);
        // Routes.
        assert_eq!(world2.routes.len(), 1);
        assert_eq!(world2.routes.get("ut:loop").unwrap().stops[0].name, "A");
        // A restored world keeps simulating: the consist still follows.
        world2.load_definitions_json(DEFS).unwrap();
        world2.vehicles.get_mut("h1").unwrap().throttle = 1.0;
        for _ in 0..600 {
            world2.tick(0.05);
        }
        let gap = world2.vehicles["h1"].position.distance(&world2.vehicles["c1"].position);
        assert!(gap > 15.0, "restored consist should trail, gap={gap}");
    }

    #[test]
    fn common_definitions_load_with_all_eleven_vehicles() {
        // Parity with the shared data file all three platforms read:
        // the real common/vehicle-definitions.json must load, including
        // the freight truck (session 17), the tram (session 19), the
        // maglev shinkansen (session 20) and the taxi (Java session 2).
        let path = concat!(env!("CARGO_MANIFEST_DIR"), "/../../common/vehicle-definitions.json");
        let json = std::fs::read_to_string(path).expect("common vehicle definitions exist");
        let mut world = TransportWorld::new();
        assert_eq!(world.load_definitions_json(&json).unwrap(), 15);
        // Java session 2: the taxi — a battery road car with the
        // roof sign, driven by the TaxiService state machine
        // (crate::taxi).
        let taxi = &world.definitions["ut:taxi"];
        assert_eq!(taxi.category, vehicle::Category::Road);
        assert_eq!(taxi.max_speed, 25.0);
        assert_eq!(taxi.acceleration, 2.6);
        assert_eq!(taxi.brake_deceleration, 5.5);
        assert_eq!(taxi.length, 4.4);
        assert_eq!(taxi.width, 1.8);
        assert_eq!(taxi.height, 2.38);
        assert!(!taxi.couplable);
        assert!(!taxi.is_train_head);
        assert_eq!(taxi.power_type, "battery");
        assert_eq!(taxi.seats.len(), 4);
        assert!(taxi.model_parts.iter().any(|p| p == "taxi_sign"));
        let truck = &world.definitions["ut:freight_truck"];
        assert_eq!(truck.category, vehicle::Category::Road);
        assert_eq!(truck.max_speed, 19.4);
        assert_eq!(truck.acceleration, 1.2);
        assert_eq!(truck.brake_deceleration, 3.5);
        assert_eq!(truck.length, 7.6);
        assert_eq!(truck.width, 2.5);
        assert_eq!(truck.height, 3.2);
        assert_eq!(truck.seats.len(), 2);
        assert_eq!(truck.seats[0].name, "driver");
        assert!(truck.model_parts.iter().any(|p| p == "cargo_box"));
        // The truck drives like the other road vehicles: slower than
        // the bus, with the road top speed the Java edition uses.
        assert!(truck.max_speed < world.definitions["ut:city_bus"].max_speed);
        // Session 19: the tram — a low-floor rail head car, slower than
        // the commuter train, not couplable, with a pantograph.
        let tram = &world.definitions["ut:tram"];
        assert_eq!(tram.category, vehicle::Category::Rail);
        assert_eq!(tram.max_speed, 16.7);
        assert_eq!(tram.acceleration, 1.0);
        assert_eq!(tram.brake_deceleration, 1.3);
        assert_eq!(tram.length, 14.0);
        assert_eq!(tram.width, 2.4);
        assert_eq!(tram.height, 3.2);
        assert!(!tram.couplable);
        assert!(tram.is_train_head);
        assert_eq!(tram.seats.len(), 5);
        assert!(tram.model_parts.iter().any(|p| p == "pantograph"));
        assert!(tram.model_parts.iter().any(|p| p == "wheels"));
        // Session 20: the maglev shinkansen — a separate vehicle from
        // the wheeled shinkansen: much faster (138.9 m/s = 500 km/h
        // design top speed, confirmed by the user in session 22), no
        // wheels and no pantograph, riding on a levitation skirt
        // instead.
        let maglev = &world.definitions["ut:maglev_shinkansen"];
        assert_eq!(maglev.category, vehicle::Category::Rail);
        assert_eq!(maglev.max_speed, 138.9);
        assert!(maglev.max_speed > world.definitions["ut:shinkansen_front"].max_speed);
        assert_eq!(maglev.acceleration, 2.0);
        assert_eq!(maglev.brake_deceleration, 1.4);
        assert_eq!(maglev.length, 28.0);
        assert_eq!(maglev.width, 2.9);
        assert_eq!(maglev.height, 3.7);
        assert!(!maglev.couplable);
        assert!(maglev.is_train_head);
        assert_eq!(maglev.seats.len(), 3);
        assert!(maglev.model_parts.iter().any(|p| p == "levitation_skirt"));
        assert!(maglev.model_parts.iter().any(|p| p == "nose"));
        assert!(!maglev.model_parts.iter().any(|p| p == "wheels"));
        assert!(!maglev.model_parts.iter().any(|p| p == "pantograph"));
    }

    #[test]
    fn common_routes_match_the_builtin_lines() {
        // Parity with common/routes-example.json: both rail routes
        // built from the file's geometry must match the built-in
        // RouteLine factories (and therefore the Java RouteNetwork).
        use network::RouteLine;
        let path = concat!(env!("CARGO_MANIFEST_DIR"), "/../../common/routes-example.json");
        let json = std::fs::read_to_string(path).expect("common routes exist");
        let file: serde_json::Value = serde_json::from_str(&json).unwrap();
        let build = |id: &str, end_to_end_s: f64| -> RouteLine {
            let route = file["routes"]
                .as_array()
                .unwrap()
                .iter()
                .find(|r| r["id"] == id)
                .unwrap_or_else(|| panic!("route {id} in common data"));
            let points: Vec<Vec3> = route["path"]
                .as_array()
                .unwrap()
                .iter()
                .map(|p| Vec3::new(p["x"].as_f64().unwrap(), p["y"].as_f64().unwrap(), p["z"].as_f64().unwrap()))
                .collect();
            let stops: Vec<(String, String, usize)> = route["stops"]
                .as_array()
                .unwrap()
                .iter()
                .map(|s| {
                    let pos = Vec3::new(
                        s["position"]["x"].as_f64().unwrap(),
                        s["position"]["y"].as_f64().unwrap(),
                        s["position"]["z"].as_f64().unwrap(),
                    );
                    let idx = points.iter().position(|p| *p == pos).expect("stop lies on the path");
                    (String::new(), s["name"].as_str().unwrap().to_string(), idx)
                })
                .collect();
            RouteLine::new(points, stops, end_to_end_s)
        };
        let loop_from_file = build("ut:loop_line", RouteLine::LOOP_END_TO_END_S);
        let builtin_loop = RouteLine::loop_line();
        assert!((loop_from_file.length() - builtin_loop.length()).abs() < 1e-9);
        assert_eq!(loop_from_file.stops().len(), 3);
        assert_eq!(loop_from_file.stops()[1].name, "Harbor Station");
        let express_from_file = build("ut:airport_express", RouteLine::EXPRESS_END_TO_END_S);
        let builtin_express = RouteLine::airport_express();
        assert!((express_from_file.length() - builtin_express.length()).abs() < 1e-9);
        assert!((express_from_file.length() - 243.2).abs() < 0.05);
        assert_eq!(express_from_file.stops().len(), 2);
    }

    #[test]
    fn snapshot_rejects_unknown_version() {
        let mut world = TransportWorld::new();
        let bad = r#"{"version":99,"vehicles":[],"consists":[],"routes":[]}"#;
        assert!(world.load_snapshot_json(bad).is_err());
    }
}
