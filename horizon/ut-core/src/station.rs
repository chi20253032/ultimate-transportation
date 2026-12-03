//! Station structure plans and the platform-door rule (session 22
//! port of the Java edition's session-14 `StationBuilder` and its
//! platform doors).
//!
//! ut-core has no block world, so a station is expressed as a *plan*:
//! the deterministic list of block placements the Java builder would
//! write, in platform-neutral terms (kind + position + air-only flag).
//! A platform binding applies a plan to its world (and removes
//! exactly the plan's blocks to clear the station, as the Java
//! edition's `/ut infra clear` does); nothing here touches a world,
//! and — like everything in this project — no entities are involved
//! (the Java sign's text lives in the sign block itself; the plan
//! carries the text lines for the binding to write).
//!
//! Geometry mirrors the Java builder: the track polyline is extended
//! 16 m past both ends, platform columns are classified by their
//! (arc, lateral) coordinates relative to the extended line, the
//! platform band is 1.65..=5.45 m on the platform side
//! (side vector (dz, -dx) of the travel direction), the edge band
//! (< 2.45 m) is the warning surface, roof/pillars/benches/sign
//! follow the same offsets, and platform doors sit at ±2.5 / ±7.5 m
//! from the stop at lateral 1.58 m.

use crate::math::Vec3;
use crate::network::RouteLine;
use std::collections::BTreeMap;

/// Platform half-length (m) along the track.
pub const HALF_LENGTH_M: f64 = 13.0;
/// The polyline is extended this far past both ends (HALF_LENGTH + 3).
pub const EXT_M: f64 = HALF_LENGTH_M + 3.0;
/// Platform band, lateral distance from the track centre.
pub const LAT_MIN: f64 = 1.65;
pub const LAT_MAX: f64 = 5.45;
/// Lateral distance below which the surface is the warning edge.
pub const EDGE_BAND: f64 = 2.45;
/// Roof band and span.
pub const ROOF_LAT_MIN: f64 = 1.85;
pub const ROOF_LAT_MAX: f64 = 5.35;
pub const ROOF_HALF_SPAN_M: f64 = 12.0;
/// Pillars stand at lateral >= this, at arc offsets -11 / 0 / +11 m.
pub const PILLAR_LAT: f64 = 4.7;
/// Platform-door arc offsets from the stop (m).
pub const DOOR_OFFSETS: [f64; 4] = [-7.5, -2.5, 2.5, 7.5];
/// Platform-door lateral distance from the track centre (m).
pub const DOOR_LATERAL: f64 = 1.58;
/// A dwelling train opens the doors when its centre is within this
/// distance of the stop arc (m) ...
pub const DOOR_OPEN_RANGE_M: f64 = 3.5;
/// ... and slower than this (m/s).
pub const DOOR_STOPPED_MPS: f64 = 0.05;

/// What one planned block is (the Java builder's block choice in
/// parentheses).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlanBlockKind {
    /// Platform surface away from the edge (stone bricks).
    SurfaceMain,
    /// Platform surface in the edge band (yellow concrete).
    SurfaceEdge,
    /// Below-platform skirt (stone bricks).
    Skirt,
    /// Roof slab (stone brick slab).
    RoofSlab,
    /// Roof pillar segment (stone bricks).
    Pillar,
    /// Bench (oak stairs facing the track).
    Bench,
    /// Station name sign (oak sign; text in the plan's `sign_lines`).
    Sign,
}

/// One planned block placement.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PlanBlock {
    pub x: i32,
    pub y: i32,
    pub z: i32,
    pub kind: PlanBlockKind,
    /// Write only if the cell is currently air (the Java builder's
    /// airOnly: surface blocks always overwrite; skirt, roof, pillars,
    /// benches and the sign only fill air, so they never destroy
    /// existing construction).
    pub air_only: bool,
}

/// One platform-door panel position.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DoorSpot {
    /// Panel base position, at platform-top height.
    pub position: Vec3,
    /// Track-direction yaw at the spot (Minecraft convention, from
    /// `RouteLine::yaw_at` — the Java panels orient from the same
    /// direction).
    pub yaw_deg: f64,
}

/// The full plan for one station.
#[derive(Debug, Clone, PartialEq)]
pub struct StationPlan {
    /// All block placements, sorted by (x, y, z); deterministic for a
    /// given (line, stop, base_y) — building twice is idempotent, as
    /// in the Java edition.
    pub blocks: Vec<PlanBlock>,
    /// Y of the platform walking surface (top face of the surface row).
    pub platform_top_y: i32,
    /// Where the name sign goes (also present in `blocks`).
    pub sign_position: (i32, i32, i32),
    /// Sign text: [station name without the " Station" suffix,
    /// "Station"] (the Java builder's two lines).
    pub sign_lines: [String; 2],
    /// Oak-sign rotation, 0..16 (the facing yaw quantised to 1/16
    /// turns, as the Java builder computes it).
    pub sign_rotation: i32,
    /// The four platform-door panel positions for this stop.
    pub door_spots: Vec<DoorSpot>,
}

/// The line's polyline extended by [`EXT_M`] past both ends, with arc
/// coordinates in the original line's frame (so the extension has
/// negative arcs / arcs beyond the line length).
struct ExtLine {
    pts: Vec<Vec3>,
    arcs: Vec<f64>,
}

impl ExtLine {
    fn new(line: &RouteLine) -> Self {
        let pts = line.points();
        let mut ext: Vec<Vec3> = Vec::with_capacity(pts.len() + 2);
        let mut arcs: Vec<f64> = Vec::with_capacity(pts.len() + 2);
        if pts.len() >= 2 {
            let d0 = line.direction_at(0.0);
            ext.push(Vec3::new(pts[0].x - d0.x * EXT_M, pts[0].y, pts[0].z - d0.z * EXT_M));
            arcs.push(-EXT_M);
            let mut acc = 0.0;
            for (i, p) in pts.iter().enumerate() {
                if i > 0 {
                    let dx = p.x - pts[i - 1].x;
                    let dz = p.z - pts[i - 1].z;
                    acc += (dx * dx + dz * dz).sqrt();
                }
                ext.push(*p);
                arcs.push(acc);
            }
            let dn = line.direction_at(line.length());
            let last = pts[pts.len() - 1];
            ext.push(Vec3::new(last.x + dn.x * EXT_M, last.y, last.z + dn.z * EXT_M));
            arcs.push(acc + EXT_M);
        }
        Self { pts: ext, arcs }
    }

    /// Position at arc `s` on the extended line (clamped to the
    /// extended range).
    fn pos_at(&self, s: f64) -> Vec3 {
        if self.pts.is_empty() {
            return Vec3::default();
        }
        let s = s.clamp(self.arcs[0], self.arcs[self.arcs.len() - 1]);
        for i in 0..self.pts.len() - 1 {
            if s <= self.arcs[i + 1] || i == self.pts.len() - 2 {
                let span = self.arcs[i + 1] - self.arcs[i];
                let t = if span <= 0.0 { 0.0 } else { (s - self.arcs[i]) / span };
                return self.pts[i].lerp(&self.pts[i + 1], t.clamp(0.0, 1.0));
            }
        }
        self.pts[self.pts.len() - 1]
    }

    /// The platform side vector (dz, -dx) of the direction at arc `s`.
    fn side_at(&self, s: f64) -> (f64, f64) {
        if self.pts.len() < 2 {
            return (0.0, 0.0);
        }
        let s = s.clamp(self.arcs[0], self.arcs[self.arcs.len() - 1]);
        for i in 0..self.pts.len() - 1 {
            if s <= self.arcs[i + 1] || i == self.pts.len() - 2 {
                let dx = self.pts[i + 1].x - self.pts[i].x;
                let dz = self.pts[i + 1].z - self.pts[i].z;
                let len = (dx * dx + dz * dz).sqrt();
                if len <= 0.0 {
                    return (0.0, 0.0);
                }
                return (dz / len, -dx / len);
            }
        }
        (0.0, 0.0)
    }

    /// Project a column centre onto the extended line: (arc, signed
    /// lateral distance along the side vector).
    fn project(&self, x: f64, z: f64) -> (f64, f64) {
        let mut best_arc = 0.0;
        let mut best_lat = 0.0;
        let mut best_d2 = f64::MAX;
        for i in 0..self.pts.len() - 1 {
            let a = self.pts[i];
            let b = self.pts[i + 1];
            let abx = b.x - a.x;
            let abz = b.z - a.z;
            let len_sq = abx * abx + abz * abz;
            let t = if len_sq <= 0.0 {
                0.0
            } else {
                (((x - a.x) * abx + (z - a.z) * abz) / len_sq).clamp(0.0, 1.0)
            };
            let px = a.x + abx * t;
            let pz = a.z + abz * t;
            let dx = x - px;
            let dz = z - pz;
            let d2 = dx * dx + dz * dz;
            if d2 < best_d2 {
                best_d2 = d2;
                best_arc = self.arcs[i] + len_sq.sqrt() * t;
                let len = len_sq.sqrt();
                let (sx, sz) = if len > 0.0 { (abz / len, -abx / len) } else { (0.0, 0.0) };
                best_lat = dx * sx + dz * sz;
            }
        }
        (best_arc, best_lat)
    }
}

/// Build the station plan for one stop of a line. `base_y` is the
/// anchor height (the Java builder's infra anchor y): the surface row
/// is written at `floor(base_y)` and the platform top is one above.
/// Returns `None` for an unknown stop index.
pub fn station_plan(line: &RouteLine, stop_index: usize, base_y: f64) -> Option<StationPlan> {
    let stop = line.stops().get(stop_index)?;
    let s_st = stop.arc_m;
    let surf_y = base_y.floor() as i32;
    let ext = ExtLine::new(line);
    let centre = ext.pos_at(s_st);

    // Column classification over the bounding box of the band. A map
    // keyed by position (later writes win, as in the Java builder)
    // keeps the output sorted and deterministic.
    let mut cells: BTreeMap<(i32, i32, i32), PlanBlock> = BTreeMap::new();
    let put = |cells: &mut BTreeMap<(i32, i32, i32), PlanBlock>, x: i32, y: i32, z: i32, kind: PlanBlockKind, air_only: bool| {
        cells.insert((x, y, z), PlanBlock { x, y, z, kind, air_only });
    };
    let reach = EXT_M + LAT_MAX + 2.0;
    let min_bx = (centre.x - reach).floor() as i32;
    let max_bx = (centre.x + reach).floor() as i32;
    let min_bz = (centre.z - reach).floor() as i32;
    let max_bz = (centre.z + reach).floor() as i32;
    for bx in min_bx..=max_bx {
        for bz in min_bz..=max_bz {
            let (cx, cz) = (bx as f64 + 0.5, bz as f64 + 0.5);
            let (arc, lat) = ext.project(cx, cz);
            if (arc - s_st).abs() > EXT_M || !(LAT_MIN..=LAT_MAX).contains(&lat) {
                continue;
            }
            let kind = if lat < EDGE_BAND {
                PlanBlockKind::SurfaceEdge
            } else {
                PlanBlockKind::SurfaceMain
            };
            put(&mut cells, bx, surf_y, bz, kind, false);
            put(&mut cells, bx, surf_y - 1, bz, PlanBlockKind::Skirt, true);
            put(&mut cells, bx, surf_y - 2, bz, PlanBlockKind::Skirt, true);
            if (ROOF_LAT_MIN..=ROOF_LAT_MAX).contains(&lat) && (arc - s_st).abs() <= ROOF_HALF_SPAN_M {
                put(&mut cells, bx, surf_y + 4, bz, PlanBlockKind::RoofSlab, true);
            }
            if lat >= PILLAR_LAT
                && [-11.0, 0.0, 11.0].iter().any(|o| (arc - s_st - o).abs() <= 0.85)
            {
                for dy in 1..=3 {
                    put(&mut cells, bx, surf_y + dy, bz, PlanBlockKind::Pillar, true);
                }
            }
        }
    }

    // Benches: two oak-stair seats (two half-blocks each) at ±6 m,
    // lateral 4.3, on the platform surface (air only).
    for off in [-6.0, 6.0] {
        for along in [-0.55, 0.55] {
            let s = s_st + off + along;
            let c = ext.pos_at(s);
            let (sx, sz) = ext.side_at(s);
            put(
                &mut cells,
                (c.x + sx * 4.3).floor() as i32,
                surf_y + 1,
                (c.z + sz * 4.3).floor() as i32,
                PlanBlockKind::Bench,
                true,
            );
        }
    }

    // Station name sign at +8 m, lateral 3.1 (air only), its front
    // facing the track; rotation quantised to 1/16 turns.
    let s_sign = s_st + 8.0;
    let c = ext.pos_at(s_sign);
    let (sx, sz) = ext.side_at(s_sign);
    let sign_position = (
        (c.x + sx * 3.1).floor() as i32,
        surf_y + 1,
        (c.z + sz * 3.1).floor() as i32,
    );
    put(&mut cells, sign_position.0, sign_position.1, sign_position.2, PlanBlockKind::Sign, true);
    let (fx, fz) = (-sx, -sz); // front faces the track (Java: f = -side)
    let yaw_deg = (-fx).atan2(fz).to_degrees();
    let sign_rotation = ((yaw_deg / 22.5).round() as i32) & 15;

    let base_name = stop.name.strip_suffix(" Station").unwrap_or(&stop.name);
    Some(StationPlan {
        blocks: cells.into_values().collect(),
        platform_top_y: surf_y + 1,
        sign_position,
        sign_lines: [base_name.to_string(), "Station".to_string()],
        sign_rotation,
        door_spots: door_spots(line, stop_index, base_y),
    })
}

/// The platform-top height for an anchor height.
pub fn platform_top_y(base_y: f64) -> i32 {
    base_y.floor() as i32 + 1
}

/// The four platform-door panel positions for a stop (base at
/// platform-top height, lateral [`DOOR_LATERAL`] on the platform
/// side).
pub fn door_spots(line: &RouteLine, stop_index: usize, base_y: f64) -> Vec<DoorSpot> {
    let Some(stop) = line.stops().get(stop_index) else {
        return Vec::new();
    };
    let ext = ExtLine::new(line);
    let top_y = platform_top_y(base_y) as f64;
    DOOR_OFFSETS
        .iter()
        .map(|off| {
            let s = stop.arc_m + off;
            let c = ext.pos_at(s);
            let (sx, sz) = ext.side_at(s);
            DoorSpot {
                position: Vec3::new(c.x + sx * DOOR_LATERAL, top_y, c.z + sz * DOOR_LATERAL),
                yaw_deg: line.yaw_at(s.clamp(0.0, line.length())),
            }
        })
        .collect()
}

/// Are a stop's platform doors open? The Java edition's rule: any
/// train of the line dwelling at the stop with its doors open (doors
/// open, speed < 0.05, centre within 3.5 m of the stop arc) opens the
/// whole station's doors — all panels share one state. `trains` are
/// (arc, speed, doors_open) triples.
pub fn platform_door_open(stop_arc: f64, trains: &[(f64, f64, bool)]) -> bool {
    trains.iter().any(|&(arc, speed, doors_open)| {
        doors_open && speed < DOOR_STOPPED_MPS && (arc - stop_arc).abs() < DOOR_OPEN_RANGE_M
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn harbor_plan_has_all_the_parts_and_is_deterministic() {
        let line = RouteLine::loop_line();
        let stop = &line.stops()[1]; // Harbor
        let base_y = line.position_at(stop.arc_m).y;
        let plan = station_plan(&line, 1, base_y).expect("plan");
        let again = station_plan(&line, 1, base_y).expect("plan");
        assert_eq!(plan, again, "same input, same plan (idempotent build)");
        assert!(plan.blocks.len() > 200, "a real platform's worth of blocks: {}", plan.blocks.len());
        let has = |k: PlanBlockKind| plan.blocks.iter().any(|b| b.kind == k);
        assert!(has(PlanBlockKind::SurfaceEdge), "warning edge band");
        assert!(has(PlanBlockKind::SurfaceMain), "main surface");
        assert!(has(PlanBlockKind::Skirt));
        assert!(has(PlanBlockKind::RoofSlab), "roof over the platform");
        assert!(has(PlanBlockKind::Pillar), "roof pillars");
        assert_eq!(
            plan.blocks.iter().filter(|b| b.kind == PlanBlockKind::Bench).count(),
            4,
            "two benches of two halves"
        );
        assert_eq!(
            plan.blocks.iter().filter(|b| b.kind == PlanBlockKind::Sign).count(),
            1
        );
        // Surface blocks always overwrite; everything else is air-only.
        assert!(plan
            .blocks
            .iter()
            .all(|b| b.air_only == !matches!(b.kind, PlanBlockKind::SurfaceEdge | PlanBlockKind::SurfaceMain)));
        // Geometry: surface at floor(base_y), top one above; the sign
        // carries the two text lines.
        let surf_y = base_y.floor() as i32;
        assert!(plan
            .blocks
            .iter()
            .filter(|b| matches!(b.kind, PlanBlockKind::SurfaceEdge | PlanBlockKind::SurfaceMain))
            .all(|b| b.y == surf_y));
        assert_eq!(plan.platform_top_y, surf_y + 1);
        assert_eq!(plan.sign_lines, ["Harbor".to_string(), "Station".to_string()]);
        assert_eq!(plan.sign_position.1, surf_y + 1);
        assert!((0..16).contains(&plan.sign_rotation));
        // Doors: four spots at platform-top height.
        assert_eq!(plan.door_spots.len(), 4);
        assert!(plan
            .door_spots
            .iter()
            .all(|d| (d.position.y - (surf_y + 1) as f64).abs() < 1e-9));
        // Unknown stop is a clean None.
        assert!(station_plan(&line, 99, base_y).is_none());
    }

    #[test]
    fn platform_door_open_rule_matches_java() {
        let stop = 126.49;
        // A dwelling train with open doors at the stop opens them.
        assert!(platform_door_open(stop, &[(stop + 3.4, 0.0, true)]));
        assert!(platform_door_open(stop, &[(stop - 3.4, 0.049, true)]));
        // Too far, too fast, or doors closed: shut.
        assert!(!platform_door_open(stop, &[(stop + 3.5, 0.0, true)]));
        assert!(!platform_door_open(stop, &[(stop, 0.05, true)]));
        assert!(!platform_door_open(stop, &[(stop, 0.0, false)]));
        assert!(!platform_door_open(stop, &[]));
        // Any one qualifying train opens the shared state.
        assert!(platform_door_open(stop, &[(0.0, 30.0, false), (stop, 0.0, true)]));
    }
}
