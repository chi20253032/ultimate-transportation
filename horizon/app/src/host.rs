//! The standalone "world" the Horizon adapter runs against: a flat
//! ground plane at the scenario's ground height, with the road /
//! parking / charger cells from the scenario and an optional water
//! band. This is the app-side implementation of the adapter's
//! `HorizonHost` — in a real Horizon client the same trait is backed
//! by the game's block world; here the blocks come from data.

use crate::scenario::Scenario;
use std::collections::{HashMap, HashSet};
use ut_core::math::Vec3;
use ut_horizon_adapter::{BlockKind, HorizonHost, Side};
use ut_render::PartBox;

pub struct AppHost {
    ground_y: i32,
    roads: HashSet<(i32, i32)>,
    parking: HashSet<(i32, i32)>,
    chargers: HashSet<(i32, i32)>,
    water_z_from: Option<i32>,
    water_surface_y: i32,
    /// Player avatar positions, written by the adapter's
    /// rider-follow teleports (the player is data, never an entity).
    pub players: HashMap<String, Vec3>,
}

impl AppHost {
    pub fn new(sc: &Scenario) -> Self {
        Self {
            ground_y: sc.ground_y as i32,
            roads: sc.road_cells(),
            parking: sc.parking_cells(),
            chargers: sc.charger_cells(),
            water_z_from: sc.water.as_ref().map(|w| w.z_from as i32),
            water_surface_y: sc.water.as_ref().map(|w| w.surface_y as i32).unwrap_or(0),
            players: HashMap::new(),
        }
    }

    fn is_water(&self, z: i32) -> bool {
        self.water_z_from.map(|from| z >= from).unwrap_or(false)
    }
}

impl HorizonHost for AppHost {
    fn side(&self) -> Side {
        Side::Server
    }

    fn teleport_player(&mut self, player_id: &str, pos: Vec3, _yaw: f64) {
        self.players.insert(player_id.to_string(), pos);
    }

    fn draw_part(&mut self, _part: &PartBox, _world_pos: Vec3, _yaw: f64) {
        // Server side: nothing to draw (the terminal UI renders the
        // world from vehicle data itself).
    }

    fn camera_position(&self) -> Vec3 {
        Vec3::new(0.0, 0.0, 0.0)
    }

    fn block_kind(&self, x: i32, y: i32, z: i32) -> BlockKind {
        if self.is_water(z) {
            // Water band: surface block is water, solid below, air
            // above. The ground plane does not extend here.
            if y == self.water_surface_y {
                return BlockKind::Water;
            }
            if y < self.water_surface_y {
                return BlockKind::Solid;
            }
            return BlockKind::Air;
        }
        // Ground surface block sits one below the walking height
        // (vehicles rest at ground_y, surfaces report ground_y).
        if y == self.ground_y - 1 {
            let cell = (x, z);
            if self.parking.contains(&cell) {
                return BlockKind::Parking;
            }
            if self.chargers.contains(&cell) {
                return BlockKind::Charger;
            }
            if self.roads.contains(&cell) {
                return BlockKind::Road;
            }
            return BlockKind::Solid;
        }
        if y < self.ground_y - 1 {
            return BlockKind::Solid;
        }
        BlockKind::Air
    }
}
