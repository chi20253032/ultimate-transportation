//! Route network geometry: a polyline route measured in arc-length metres.
//!
//! Independent Rust implementation of the same concepts the Java edition
//! implements in `dev.ut.infra.RouteNetwork` (session 9): signalling,
//! timetables and autopilot all work in arc metres along the line, and world
//! positions are derived from arc positions (and vice versa, by projection).
//! Pure data and math — no game objects, no entities.

use crate::math::Vec3;
use serde::{Deserialize, Serialize};

/// A scheduled stop on a line. `arc_m` is its position along the route;
/// `travel_offset_s` is the scheduled running time from the route origin.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LineStop {
    pub id: String,
    pub name: String,
    pub arc_m: f64,
    pub travel_offset_s: f64,
}

/// A single route as a polyline with precomputed cumulative arc lengths.
#[derive(Debug, Clone, PartialEq)]
pub struct RouteLine {
    points: Vec<Vec3>,
    cumulative: Vec<f64>,
    length: f64,
    stops: Vec<LineStop>,
    ring: bool,
}

impl RouteLine {
    /// Build a line from polyline `points`. Each stop is
    /// `(id, name, point_index)`; its arc position is the cumulative length
    /// at that point and its travel offset is the proportional share of
    /// `end_to_end_s` (the scheduled origin-to-terminus running time),
    /// mirroring the Java edition's stop construction.
    pub fn new(
        points: Vec<Vec3>,
        stops: Vec<(String, String, usize)>,
        end_to_end_s: f64,
    ) -> Self {
        assert!(points.len() >= 2, "a route line needs at least two points");
        let mut cumulative = vec![0.0; points.len()];
        let mut acc = 0.0;
        for i in 1..points.len() {
            acc += points[i].distance(&points[i - 1]);
            cumulative[i] = acc;
        }
        let length = acc;
        let stops = stops
            .into_iter()
            .map(|(id, name, idx)| {
                let arc_m = cumulative[idx];
                LineStop {
                    id,
                    name,
                    arc_m,
                    travel_offset_s: if length > 0.0 {
                        end_to_end_s * arc_m / length
                    } else {
                        0.0
                    },
                }
            })
            .collect();
        Self { points, cumulative, length, stops, ring: false }
    }

    /// The same line closed to a ring: its last point is the first one again,
    /// and arc lengths count round and round.
    pub fn into_ring(mut self) -> Self {
        self.ring = true;
        self
    }

    pub fn is_ring(&self) -> bool {
        self.ring
    }

    /// The place an arc length means: round a ring as often as need be, else
    /// no further than the ends.
    pub fn place(&self, s: f64) -> f64 {
        if self.ring { s.rem_euclid(self.length) } else { s.clamp(0.0, self.length) }
    }

    /// How far `to` is from `from`; on a ring the shorter way, negative backwards.
    pub fn apart(&self, from: f64, to: f64) -> f64 {
        let d = to - from;
        if self.ring { d - (d / self.length).round() * self.length } else { d }
    }

    /// How far it is forward from one place to another; on a ring never negative.
    pub fn ahead(&self, from: f64, to: f64) -> f64 {
        if self.ring { (to - from).rem_euclid(self.length) } else { to - from }
    }

    /// The built-in loop line, with the same geometry as the Java edition's
    /// `RouteNetwork` (and the Bedrock port): five points, three stations,
    /// 300 s scheduled end-to-end. Total length ≈ 252.98 m.
    pub fn loop_line() -> Self {
        Self::new(
            vec![
                Vec3::new(0.0, 64.0, 0.0),
                Vec3::new(60.0, 64.0, 20.0),
                Vec3::new(120.0, 64.0, 40.0),
                Vec3::new(180.0, 64.0, 20.0),
                Vec3::new(240.0, 64.0, 0.0),
            ],
            vec![
                ("ut:central".into(), "Central Station".into(), 0),
                ("ut:harbor".into(), "Harbor Station".into(), 2),
                ("ut:airport".into(), "Airport Station".into(), 4),
            ],
            300.0,
        )
    }

    /// The built-in airport express line, with the same geometry as the
    /// Java edition's second route (session 13) and
    /// `common/routes-example.json`: Central <-> Airport nonstop on the
    /// north side (z <= 0), sharing only the endpoints with the loop line.
    /// 240 s scheduled end-to-end. Total length ≈ 243.17 m.
    pub fn airport_express() -> Self {
        Self::new(
            vec![
                Vec3::new(0.0, 64.0, 0.0),
                Vec3::new(80.0, 64.0, -16.0),
                Vec3::new(160.0, 64.0, -16.0),
                Vec3::new(240.0, 64.0, 0.0),
            ],
            vec![
                ("ut:central".into(), "Central Station".into(), 0),
                ("ut:airport".into(), "Airport Station".into(), 3),
            ],
            240.0,
        )
    }

    /// Timetable headway (service seconds) of the built-in loop line.
    pub const LOOP_HEADWAY_S: f64 = 1200.0;
    /// Scheduled end-to-end running time (service seconds) of the loop line.
    pub const LOOP_END_TO_END_S: f64 = 300.0;
    /// Timetable headway (service seconds) of the airport express line.
    pub const EXPRESS_HEADWAY_S: f64 = 900.0;
    /// Scheduled end-to-end running time (service seconds) of the express.
    pub const EXPRESS_END_TO_END_S: f64 = 240.0;

    pub fn length(&self) -> f64 {
        self.length
    }

    pub fn stops(&self) -> &[LineStop] {
        &self.stops
    }

    pub fn points(&self) -> &[Vec3] {
        &self.points
    }

    fn segment_at(&self, s: f64) -> usize {
        for i in 0..self.cumulative.len() - 1 {
            if s <= self.cumulative[i + 1] {
                return i;
            }
        }
        self.cumulative.len() - 2
    }

    /// Position at arc length `s` (see [`Self::place`]).
    pub fn position_at(&self, s: f64) -> Vec3 {
        let s = self.place(s);
        let seg = self.segment_at(s);
        let seg_len = self.cumulative[seg + 1] - self.cumulative[seg];
        let t = if seg_len <= 0.0 { 0.0 } else { (s - self.cumulative[seg]) / seg_len };
        self.points[seg].lerp(&self.points[seg + 1], t)
    }

    /// Unit direction of travel (xz) at arc length `s`, for +arc travel.
    pub fn direction_at(&self, s: f64) -> Vec3 {
        let seg = self.segment_at(self.place(s));
        let d = self.points[seg + 1] - self.points[seg];
        let len = (d.x * d.x + d.z * d.z).sqrt();
        if len <= 0.0 {
            Vec3::new(0.0, 0.0, 1.0)
        } else {
            Vec3::new(d.x / len, 0.0, d.z / len)
        }
    }

    /// Yaw (degrees) facing the +arc direction of travel at arc length `s`,
    /// in the Minecraft/Java convention (`atan2(-dx, dz)`) — the value a
    /// Minecraft-family platform expects. ut-core's internal yaw
    /// convention (see `VehicleState::step`) is its exact negation;
    /// `autopilot::Autopilot::yaw` already returns the internal one.
    pub fn yaw_at(&self, s: f64) -> f64 {
        let d = self.direction_at(s);
        (-d.x).atan2(d.z).to_degrees()
    }

    /// Arc length of the point on the route nearest to `local`
    /// (projection onto each segment, as in the Java edition).
    pub fn arc_of(&self, local: Vec3) -> f64 {
        let mut best = 0.0;
        let mut best_dist_sq = f64::MAX;
        for i in 0..self.points.len() - 1 {
            let a = self.points[i];
            let b = self.points[i + 1];
            let abx = b.x - a.x;
            let abz = b.z - a.z;
            let len_sq = abx * abx + abz * abz;
            let t = if len_sq <= 0.0 {
                0.0
            } else {
                (((local.x - a.x) * abx + (local.z - a.z) * abz) / len_sq).clamp(0.0, 1.0)
            };
            let px = a.x + abx * t;
            let pz = a.z + abz * t;
            let dx = local.x - px;
            let dz = local.z - pz;
            // The height counts too: a track may cross over itself.
            let dy = local.y - (a.y + (b.y - a.y) * t);
            let dist_sq = dx * dx + dy * dy + dz * dz;
            if dist_sq < best_dist_sq {
                best_dist_sq = dist_sq;
                best = self.cumulative[i] + (self.cumulative[i + 1] - self.cumulative[i]) * t;
            }
        }
        best
    }

    /// Horizontal distance from `local` to the nearest route point.
    pub fn lateral_distance(&self, local: Vec3) -> f64 {
        let on = self.position_at(self.arc_of(local));
        ((local.x - on.x).powi(2) + (local.z - on.z).powi(2)).sqrt()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loop_line_geometry_matches_other_platforms() {
        // Same numbers the Bedrock logic harness verified against the Java
        // RouteNetwork: total 252.98 m, Harbor at 126.49 m, offsets 0/150/300.
        let line = RouteLine::loop_line();
        assert!((line.length() - 252.98).abs() < 0.01, "length {}", line.length());
        assert_eq!(line.stops().len(), 3);
        assert_eq!(line.stops()[0].name, "Central Station");
        assert!((line.stops()[0].arc_m - 0.0).abs() < 1e-9);
        assert!((line.stops()[1].arc_m - 126.49).abs() < 0.01);
        assert!((line.stops()[2].arc_m - line.length()).abs() < 1e-9);
        assert!((line.stops()[1].travel_offset_s - 150.0).abs() < 0.01);
        assert!((line.stops()[2].travel_offset_s - 300.0).abs() < 1e-9);
    }

    #[test]
    fn airport_express_geometry_matches_common_data() {
        // Same numbers as common/routes-example.json and the Java edition's
        // RouteNetwork (session 13): ~243.2 m, Central 0 / Airport at the
        // far end, scheduled offsets 0/240 s, headway 900 s.
        let line = RouteLine::airport_express();
        assert!((line.length() - 243.2).abs() < 0.05, "length {}", line.length());
        assert_eq!(line.stops().len(), 2);
        assert_eq!(line.stops()[0].name, "Central Station");
        assert_eq!(line.stops()[1].name, "Airport Station");
        assert!((line.stops()[0].arc_m - 0.0).abs() < 1e-9);
        assert!((line.stops()[1].arc_m - line.length()).abs() < 1e-9);
        assert!((line.stops()[1].travel_offset_s - 240.0).abs() < 1e-9);
        assert_eq!(RouteLine::EXPRESS_HEADWAY_S, 900.0);
        // The express runs on the north side (z <= 0) between the shared
        // endpoints, so it never crosses the loop line (z >= 0).
        for s in [10.0, 60.0, 121.0, 200.0, 240.0] {
            assert!(line.position_at(s).z <= 0.0, "express z at {s}");
        }
        let mid = line.position_at(121.58);
        assert!((mid.z - -16.0).abs() < 0.5, "express midpoint z {}", mid.z);
        // Shared endpoints coincide with the loop line's termini.
        let loop_line = RouteLine::loop_line();
        assert_eq!(line.position_at(0.0), loop_line.position_at(0.0));
        assert_eq!(
            line.position_at(line.length()),
            loop_line.position_at(loop_line.length())
        );
    }

    #[test]
    fn position_at_endpoints_and_midpoint() {
        let line = RouteLine::loop_line();
        let start = line.position_at(0.0);
        assert!((start.x - 0.0).abs() < 1e-9 && (start.z - 0.0).abs() < 1e-9);
        let end = line.position_at(line.length());
        assert!((end.x - 240.0).abs() < 1e-9 && (end.z - 0.0).abs() < 1e-9);
        // Harbor is point index 2.
        let harbor = line.position_at(line.stops()[1].arc_m);
        assert!((harbor.x - 120.0).abs() < 1e-6 && (harbor.z - 40.0).abs() < 1e-6);
        // Clamping.
        assert_eq!(line.position_at(-5.0), start);
        assert_eq!(line.position_at(1.0e9), end);
    }

    #[test]
    fn arc_projection_round_trips() {
        let line = RouteLine::loop_line();
        for s in [0.0, 10.0, 63.25, 126.49, 200.0, 252.98] {
            let p = line.position_at(s);
            let back = line.arc_of(p);
            assert!((back - s).abs() < 0.05, "s={s} round-tripped to {back}");
            assert!(line.lateral_distance(p) < 1e-6);
        }
        // A point 5 m to the side of the first segment projects onto it.
        let dir = line.direction_at(30.0);
        let side = Vec3::new(dir.z, 0.0, -dir.x); // perpendicular (xz)
        let off = line.position_at(30.0) + side * 5.0;
        assert!((line.lateral_distance(off) - 5.0).abs() < 1e-6);
        assert!((line.arc_of(off) - 30.0).abs() < 0.05);
    }

    #[test]
    fn direction_and_yaw_follow_the_polyline() {
        let line = RouteLine::loop_line();
        // First segment heads +x/+z: (60, 20) normalised.
        let d = line.direction_at(0.0);
        assert!((d.x - 0.94868).abs() < 1e-4, "dx {}", d.x);
        assert!((d.z - 0.31623).abs() < 1e-4, "dz {}", d.z);
        // Java convention: yaw = atan2(-dx, dz).
        let expected = (-d.x).atan2(d.z).to_degrees();
        assert!((line.yaw_at(0.0) - expected).abs() < 1e-9);
        // Last segment heads +x/-z.
        let d_end = line.direction_at(line.length());
        assert!(d_end.x > 0.0 && d_end.z < 0.0);
    }
}
