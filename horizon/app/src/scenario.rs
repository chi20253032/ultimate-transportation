//! Demo scenario definition (JSON data file, nothing hard-coded in
//! the binary): one rail line with stations/signals/boards, a road
//! network with a parking + charging lot, water for the ferry and a
//! runway strip for the plane.

use serde::Deserialize;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use ut_core::math::Vec3;
use ut_core::network::RouteLine;

#[derive(Debug, Clone, Deserialize)]
pub struct Scenario {
    pub name: String,
    /// Vehicle definitions file, resolved relative to the scenario
    /// file first (see `load`).
    pub definitions: String,
    pub ground_y: f64,
    pub rail_line: RailLineDef,
    pub roads: RoadsDef,
    pub parking_spots: Vec<[f64; 3]>,
    pub water: Option<WaterDef>,
    pub player_name: String,
    pub player_start: [f64; 3],
    /// Where an interactive taxi ride takes the player by default.
    pub taxi_destination: [f64; 3],
    pub initial_vehicles: Vec<VehicleSpawn>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RailLineDef {
    pub id: String,
    pub points: Vec<[f64; 3]>,
    pub stops: Vec<StopDef>,
    pub end_to_end_s: f64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct StopDef {
    pub id: String,
    pub name: String,
    /// Index into the line's `points`.
    pub point: usize,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RoadsDef {
    pub segments: Vec<SegmentDef>,
    /// [min_x, min_z, max_x, max_z] block-cell rectangles.
    pub parking_rect: [i32; 4],
    pub charger_rect: [i32; 4],
}

#[derive(Debug, Clone, Deserialize)]
pub struct SegmentDef {
    pub from: [i32; 2],
    pub to: [i32; 2],
}

#[derive(Debug, Clone, Deserialize)]
pub struct WaterDef {
    /// Water fills every cell with z >= z_from.
    pub z_from: f64,
    pub surface_y: f64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct VehicleSpawn {
    pub id: String,
    pub def: String,
    pub at: [f64; 3],
    /// Rail vehicle: engage the route autopilot on the scenario line.
    #[serde(default)]
    pub autopilot: bool,
    /// Attach as a consist follower of the named head vehicle.
    #[serde(default)]
    pub consist_of: Option<String>,
    /// Road vehicle: loop through these [x, z] waypoints forever.
    #[serde(default)]
    pub patrol: Option<Vec<[f64; 2]>>,
    /// This vehicle is a taxi (ut-core `TaxiService` state machine).
    #[serde(default)]
    pub taxi: bool,
    /// Water vehicle: shuttle between these [x, z] docks forever.
    #[serde(default)]
    pub ferry_route: Option<Vec<[f64; 2]>>,
    /// Air vehicle: fly the built-in circuit (takeoff, circuit,
    /// landing) from its spawn heading (+x).
    #[serde(default)]
    pub plane: bool,
}

impl Scenario {
    pub fn load(path: &Path) -> Result<(Scenario, String), String> {
        let text = std::fs::read_to_string(path)
            .map_err(|e| format!("cannot read scenario {}: {e}", path.display()))?;
        let sc: Scenario = serde_json::from_str(&text)
            .map_err(|e| format!("cannot parse scenario {}: {e}", path.display()))?;
        // Definitions: relative to the scenario file, then as given.
        let dir = path.parent().unwrap_or_else(|| Path::new("."));
        let def_path = dir.join(&sc.definitions);
        let def_text = std::fs::read_to_string(&def_path)
            .or_else(|_| std::fs::read_to_string(&sc.definitions))
            .map_err(|e| format!("cannot read definitions {}: {e}", def_path.display()))?;
        Ok((sc, def_text))
    }

    pub fn route_line(&self) -> RouteLine {
        let points = self.rail_line.points.iter().map(|p| v3(p)).collect();
        let stops = self
            .rail_line
            .stops
            .iter()
            .map(|s| (s.id.clone(), s.name.clone(), s.point))
            .collect();
        RouteLine::new(points, stops, self.rail_line.end_to_end_s)
    }

    /// Rasterize the road segments into block cells (x, z). Each
    /// segment is a centre line; cells are dilated by one cell in
    /// every direction so roads are three cells wide — with the
    /// follower's left-hand-traffic offset, opposing vehicles get
    /// separate lanes instead of meeting nose-to-nose on a
    /// single-cell road.
    pub fn road_cells(&self) -> HashSet<(i32, i32)> {
        let mut cells = HashSet::new();
        for seg in &self.roads.segments {
            let (x0, z0) = (seg.from[0], seg.from[1]);
            let (x1, z1) = (seg.to[0], seg.to[1]);
            let steps = (x1 - x0).abs().max((z1 - z0).abs()).max(1);
            for i in 0..=steps {
                let x = x0 + (x1 - x0) * i / steps;
                let z = z0 + (z1 - z0) * i / steps;
                for dx in -1..=1 {
                    for dz in -1..=1 {
                        cells.insert((x + dx, z + dz));
                    }
                }
            }
        }
        cells
    }

    pub fn rect_cells(rect: [i32; 4]) -> HashSet<(i32, i32)> {
        let mut cells = HashSet::new();
        for x in rect[0]..=rect[2] {
            for z in rect[1]..=rect[3] {
                cells.insert((x, z));
            }
        }
        cells
    }

    pub fn parking_cells(&self) -> HashSet<(i32, i32)> {
        Self::rect_cells(self.roads.parking_rect)
    }

    pub fn charger_cells(&self) -> HashSet<(i32, i32)> {
        Self::rect_cells(self.roads.charger_rect)
    }

    pub fn parking_spots(&self) -> Vec<Vec3> {
        self.parking_spots.iter().map(|p| v3(p)).collect()
    }

    /// World bounds (x0, z0, x1, z1) covering the line, the roads and
    /// the water, with a margin — the top-down map's extent.
    pub fn bounds(&self) -> (f64, f64, f64, f64) {
        let (mut x0, mut z0, mut x1, mut z1) = (f64::MAX, f64::MAX, f64::MIN, f64::MIN);
        let mut grow = |x: f64, z: f64| {
            x0 = x0.min(x);
            z0 = z0.min(z);
            x1 = x1.max(x);
            z1 = z1.max(z);
        };
        for p in &self.rail_line.points {
            grow(p[0], p[2]);
        }
        for seg in &self.roads.segments {
            grow(seg.from[0] as f64, seg.from[1] as f64);
            grow(seg.to[0] as f64, seg.to[1] as f64);
        }
        for s in &self.parking_spots {
            grow(s[0], s[2]);
        }
        if let Some(w) = &self.water {
            grow(0.0, w.z_from);
            grow(200.0, w.z_from + 20.0);
        }
        (x0 - 6.0, z0 - 8.0, x1 + 6.0, z1 + 8.0)
    }
}

pub fn v3(p: &[f64; 3]) -> Vec3 {
    Vec3::new(p[0], p[1], p[2])
}

/// Find the default scenario file: explicit path wins, then a few
/// well-known locations relative to the CWD and the executable.
pub fn find_scenario(explicit: Option<&Path>) -> Result<PathBuf, String> {
    if let Some(p) = explicit {
        return Ok(p.to_path_buf());
    }
    let mut candidates: Vec<PathBuf> = vec![
        PathBuf::from("app/data/scenario.json"),
        PathBuf::from("data/scenario.json"),
        PathBuf::from("horizon/app/data/scenario.json"),
    ];
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            candidates.push(dir.join("data/scenario.json"));
            candidates.push(dir.join("../data/scenario.json"));
        }
    }
    for c in &candidates {
        if c.exists() {
            return Ok(c.clone());
        }
    }
    Err(format!(
        "scenario file not found (looked for: {})",
        candidates.iter().map(|c| c.display().to_string()).collect::<Vec<_>>().join(", ")
    ))
}
