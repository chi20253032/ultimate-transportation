//! Road autopilot, EV charging and the road network grid: the pure
//! logic behind the Java edition's road-autopilot / EV session
//! (`dev.ut.road.RoadDriveManager`, the road/parking/charger blocks in
//! `dev.ut.block.UtBlocks`, and the battery rules in
//! `dev.ut.vehicle.VehicleState`).
//!
//! The platform layer owns the world: it scans blocks to build the
//! [`RoadGrid`] (road and parking blocks are stateless markers,
//! recognised by block type — no block entities, and no game entities
//! of any kind), and it applies the follower's outputs to the vehicle
//! state each tick, exactly like a driver's input. The session-15
//! terrain following (`crate::road`) then applies unchanged, and a
//! vehicle the terrain physics stops for several seconds gives up
//! instead of pushing forever.

use crate::math::Vec3;
use std::collections::{BinaryHeap, HashMap, HashSet};

/// Cruise speed (m/s) while following road-network waypoints (Java:
/// `RoadDriveManager` uses 9.0 on road, 6.5 off road).
pub const CRUISE_ON_ROAD_MPS: f64 = 9.0;
/// Cruise speed (m/s) on the off-road legs (before reaching the road
/// network, or after leaving it for an off-road destination).
pub const CRUISE_OFF_ROAD_MPS: f64 = 6.5;
/// Lateral offset (m) of road waypoints to the LEFT of the direction
/// of travel: left-hand traffic (Java: 1.05 m).
pub const LEFT_OFFSET_M: f64 = 1.05;
/// Battery charge gained per second on a charging parking spot
/// (Java: `CHARGE_RATE`, full in ~25 s).
pub const CHARGE_RATE: f64 = 0.04;
/// Horizontal distance (blocks) from the parking block to the charger
/// that still counts (Java: `CHARGER_RANGE`, with one block of
/// vertical tolerance).
pub const CHARGER_RANGE: i32 = 2;

// ---------------------------------------------------------------------
// Road network grid + A*
// ---------------------------------------------------------------------

/// The road network as a set of drivable cells: block column (x, z)
/// -> surface y (the top of the road/parking block there). Built by
/// the platform layer scanning the world for road and parking blocks
/// (Java: `RoadDriveManager.scanRoads`, which scans yRef+6 down to
/// yRef-10 and takes the first road/parking block in the column).
#[derive(Debug, Clone, Default)]
pub struct RoadGrid {
    pub cells: HashMap<(i32, i32), i32>,
}

impl RoadGrid {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn insert(&mut self, x: i32, z: i32, surface_y: i32) {
        self.cells.insert((x, z), surface_y);
    }

    pub fn contains(&self, x: i32, z: i32) -> bool {
        self.cells.contains_key(&(x, z))
    }

    /// Nearest road cell to a world position, within `max_dist`
    /// metres of the cell centres (Java: `nearestCell`, 64 m).
    pub fn nearest_cell(&self, x: f64, z: f64, max_dist: f64) -> Option<(i32, i32)> {
        let mut best: Option<(i32, i32)> = None;
        let mut best_sq = max_dist * max_dist;
        for &(cx, cz) in self.cells.keys() {
            let dx = cx as f64 + 0.5 - x;
            let dz = cz as f64 + 0.5 - z;
            let sq = dx * dx + dz * dz;
            if sq < best_sq {
                best_sq = sq;
                best = Some((cx, cz));
            }
        }
        best
    }

    /// A* over the grid: 4-neighbourhood, unit step cost, Manhattan
    /// heuristic, 200,000 iteration cap (Java: `RoadDriveManager.astar`).
    /// Returns the cell path from `start` to `goal` (both inclusive),
    /// or `None` when the road network does not connect them.
    pub fn astar(&self, start: (i32, i32), goal: (i32, i32)) -> Option<Vec<(i32, i32)>> {
        self.astar_ex(start, goal, &Exclusions::default())
    }

    /// A* honouring replan [`Exclusions`] (Java session 4: replans ban
    /// the spot the vehicle wedged on, so the next plan cannot return
    /// the identical route). Banned cells are not enterable; the start
    /// cell itself is always allowed (the vehicle is standing on it).
    ///
    /// Session-4 determinism fix (Java mistake class 9): the open list
    /// is ordered by (f, then h, then insertion index) — the same
    /// input always yields the same route, and ties expand goal-ward.
    /// The previous f-only heap let heap artefacts pick between
    /// equal-cost routes.
    pub fn astar_ex(
        &self,
        start: (i32, i32),
        goal: (i32, i32),
        exclusions: &Exclusions,
    ) -> Option<Vec<(i32, i32)>> {
        if start == goal {
            return Some(vec![start]);
        }
        if exclusions.is_banned(goal) {
            return None;
        }
        let mut came: HashMap<(i32, i32), (i32, i32)> = HashMap::new();
        let mut g: HashMap<(i32, i32), f64> = HashMap::new();
        g.insert(start, 0.0);
        // Min-heap by (f, h, insertion index) via Reverse on the total
        // order of f64 bit patterns (all values here are >= 0).
        type OpenItem = (u64, u64, u64, (i32, i32));
        let mut open: BinaryHeap<std::cmp::Reverse<OpenItem>> = BinaryHeap::new();
        let h0 = (start.0 - goal.0).abs() as f64 + (start.1 - goal.1).abs() as f64;
        let mut seq: u64 = 0;
        open.push(std::cmp::Reverse((h0.to_bits(), h0.to_bits(), seq, start)));
        seq += 1;
        let mut closed: HashSet<(i32, i32)> = HashSet::new();
        let mut iter = 0usize;
        while let Some(std::cmp::Reverse((_f, _h, _s, cur))) = open.pop() {
            iter += 1;
            if iter > 200_000 {
                return None;
            }
            if cur == goal {
                let mut path = vec![cur];
                let mut c = cur;
                while let Some(prev) = came.get(&c) {
                    c = *prev;
                    path.push(c);
                }
                path.reverse();
                return Some(path);
            }
            if !closed.insert(cur) {
                continue;
            }
            let gc = g.get(&cur).copied().unwrap_or(f64::MAX);
            for (dx, dz) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
                let nk = (cur.0 + dx, cur.1 + dz);
                if !self.cells.contains_key(&nk) || exclusions.is_banned(nk) {
                    continue;
                }
                let ng = gc + 1.0;
                if ng < g.get(&nk).copied().unwrap_or(f64::MAX) {
                    g.insert(nk, ng);
                    came.insert(nk, cur);
                    let h = (nk.0 - goal.0).abs() as f64 + (nk.1 - goal.1).abs() as f64;
                    open.push(std::cmp::Reverse(((ng + h).to_bits(), h.to_bits(), seq, nk)));
                    seq += 1;
                }
            }
        }
        None
    }
}

/// Cells and areas a replan must avoid (Java session 4,
/// `RoadDriveManager.Exclusions`, made public there so the remote
/// drive could share it): individual banned cells plus circular
/// keep-out discs in world (x, z). A cell counts as banned when it is
/// in the set or its centre lies inside any disc.
#[derive(Debug, Clone, Default)]
pub struct Exclusions {
    pub cells: HashSet<(i32, i32)>,
    /// (centre x, centre z, radius) in world coordinates.
    pub discs: Vec<(f64, f64, f64)>,
}

impl Exclusions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn is_empty(&self) -> bool {
        self.cells.is_empty() && self.discs.is_empty()
    }

    pub fn is_banned(&self, cell: (i32, i32)) -> bool {
        if self.cells.contains(&cell) {
            return true;
        }
        let (cx, cz) = (cell.0 as f64 + 0.5, cell.1 as f64 + 0.5);
        self.discs.iter().any(|&(dx, dz, r)| (cx - dx).hypot(cz - dz) <= r)
    }

    pub fn ban_disc(&mut self, x: f64, z: f64, radius: f64) {
        self.discs.push((x, z, radius));
    }

    /// Ban the 7x7 block of cells centred on `center` (Java: the
    /// replan ban batch around the wedged spot).
    pub fn ban_cell_batch(&mut self, center: (i32, i32)) {
        for dx in -3..=3 {
            for dz in -3..=3 {
                self.cells.insert((center.0 + dx, center.1 + dz));
            }
        }
    }

    pub fn clear(&mut self) {
        self.cells.clear();
        self.discs.clear();
    }
}

/// Sanity-check a route before the steering adopts it (Java session
/// 4, `RoadDriveManager.sanitizeRoute`): drop non-finite points and
/// consecutive near-duplicates (< 0.25 m horizontally — a zero-length
/// segment makes the lookahead aim at the vehicle's own position for
/// a tick), and guarantee the route ends exactly at `target`.
pub fn sanitize_route(waypoints: Vec<Vec3>, target: Vec3) -> Vec<Vec3> {
    let mut out = sanitize_points(waypoints);
    match out.last() {
        Some(last) if horizontal_distance(*last, target) < 0.25 => {
            out.pop();
        }
        _ => {}
    }
    out.push(target);
    out
}

/// The dedupe/finite half of [`sanitize_route`], for point lists that
/// do not end at a drive target.
pub fn sanitize_points(waypoints: Vec<Vec3>) -> Vec<Vec3> {
    let mut out: Vec<Vec3> = Vec::with_capacity(waypoints.len());
    for wp in waypoints {
        if !wp.x.is_finite() || !wp.y.is_finite() || !wp.z.is_finite() {
            continue;
        }
        if let Some(last) = out.last() {
            if horizontal_distance(*last, wp) < 0.25 {
                continue;
            }
        }
        out.push(wp);
    }
    out
}

/// Horizontal (x/z) distance — the only distance the road steering
/// may use. Java session 4, mistake class 1: the remaining-distance
/// sum was 3D while intermediate waypoints carry y = 0, which
/// injected tens of phantom metres and disabled braking.
pub fn horizontal_distance(a: Vec3, b: Vec3) -> f64 {
    (a.x - b.x).hypot(a.z - b.z)
}

/// Convert an A* cell path into drive waypoints: keep direction-change
/// points (and a point at least every 8 cells), then offset every
/// point to the left of the direction of travel by [`LEFT_OFFSET_M`]
/// (left-hand traffic: the vehicle keeps to the left side of the
/// road). Waypoints are world (x, z) pairs at cell centres plus the
/// offset (Java: `pathToWaypoints`; left of forward (fx, fz) in world
/// axes is (fz, -fx)).
pub fn path_to_waypoints(path: &[(i32, i32)]) -> Vec<(f64, f64)> {
    if path.is_empty() {
        return Vec::new();
    }
    let pts: Vec<(f64, f64)> =
        path.iter().map(|&(x, z)| (x as f64 + 0.5, z as f64 + 0.5)).collect();
    let mut simplified: Vec<(f64, f64)> = vec![pts[0]];
    let (mut last_dx, mut last_dz) = (0i32, 0i32);
    let mut run_len = 0usize;
    // NB: f64::signum returns 1.0 for +0.0 in Rust (unlike Java's
    // Math.signum), so the step direction is computed explicitly.
    let step_dir = |d: f64| if d > 0.0 { 1 } else if d < 0.0 { -1 } else { 0 };
    for i in 1..pts.len() {
        let dx = step_dir(pts[i].0 - pts[i - 1].0);
        let dz = step_dir(pts[i].1 - pts[i - 1].1);
        run_len += 1;
        if (dx != last_dx || dz != last_dz) && i > 1 {
            simplified.push(pts[i - 1]);
            run_len = 0;
        } else if run_len >= 8 {
            simplified.push(pts[i]);
            run_len = 0;
        }
        last_dx = dx;
        last_dz = dz;
    }
    simplified.push(pts[pts.len() - 1]);
    let mut out = Vec::with_capacity(simplified.len());
    for i in 0..simplified.len() {
        let p = simplified[i];
        let prev = simplified[i.saturating_sub(1)];
        let next = simplified[(i + 1).min(simplified.len() - 1)];
        let (fx, fz) = (next.0 - prev.0, next.1 - prev.1);
        let len = (fx * fx + fz * fz).sqrt();
        let (ox, oz) = if len > 0.01 {
            ((fz / len) * LEFT_OFFSET_M, (-fx / len) * LEFT_OFFSET_M)
        } else {
            (0.0, 0.0)
        };
        out.push((p.0 + ox, p.1 + oz));
    }
    out
}

// ---------------------------------------------------------------------
// Waypoint follower
// ---------------------------------------------------------------------

/// Terminal event of a road drive.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DriveEvent {
    /// Reached the destination (centred on the parking block for a
    /// parking target).
    Arrived,
    /// Blocked for over 4 s (wall / water / another vehicle, via the
    /// terrain physics): the drive gives up.
    Stuck,
}

/// One tick of follower output. `None` fields leave the vehicle state
/// unchanged (the Java manager writes nothing on the tick it advances
/// to the next waypoint).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DriveStep {
    pub yaw_deg: Option<f64>,
    pub throttle: Option<f64>,
    pub brake: Option<f64>,
    pub event: Option<DriveEvent>,
}

/// The road autopilot of one vehicle: an ordered waypoint list (the
/// leading `road_point_count` of them lie on the road network; the
/// final waypoint is always the destination itself, reached over open
/// terrain when the network does not reach it). Independent Rust
/// implementation of the Java edition's `RoadDriveManager` control
/// loop, in ut-core's yaw convention (the Java manager's Minecraft
/// yaw is its exact negation).
#[derive(Debug, Clone)]
pub struct RoadAutopilot {
    waypoints: Vec<Vec3>,
    road_point_count: usize,
    target: Vec3,
    parking_target: bool,
    wp_index: usize,
    stuck_s: f64,
    done: Option<DriveEvent>,
}

impl RoadAutopilot {
    /// Start a drive. `road_waypoints` are the (already left-offset)
    /// road-network waypoints; `target` is the destination, appended
    /// as the final waypoint. The road points pass through
    /// [`sanitize_points`] first (Java session 4, mistake class 10:
    /// no route reaches the steering unsanitised).
    pub fn new(road_waypoints: Vec<Vec3>, target: Vec3, parking_target: bool) -> Self {
        let road_waypoints = sanitize_points(road_waypoints);
        let road_point_count = road_waypoints.len();
        let mut waypoints = road_waypoints;
        waypoints.push(target);
        Self {
            waypoints,
            road_point_count,
            target,
            parking_target,
            wp_index: 0,
            stuck_s: 0.0,
            done: None,
        }
    }

    pub fn target(&self) -> Vec3 {
        self.target
    }
    pub fn is_parking_target(&self) -> bool {
        self.parking_target
    }
    pub fn waypoint_index(&self) -> usize {
        self.wp_index
    }
    pub fn is_done(&self) -> bool {
        self.done.is_some()
    }

    /// Advance one tick of `dt` seconds against the vehicle's current
    /// position / yaw (ut-core convention, degrees) / speed, and
    /// produce the inputs to write onto the vehicle state.
    pub fn step(&mut self, pos: Vec3, yaw_deg: f64, speed: f64, dt: f64) -> DriveStep {
        if let Some(event) = self.done {
            return DriveStep { yaw_deg: None, throttle: Some(0.0), brake: Some(1.0), event: Some(event) };
        }
        let wp = self.waypoints[self.wp_index];
        let last = self.wp_index == self.waypoints.len() - 1;
        let dx = wp.x - pos.x;
        let dz = wp.z - pos.z;
        let dist = (dx * dx + dz * dz).sqrt();
        let arrive_radius = if last {
            if self.parking_target {
                0.7
            } else {
                1.5
            }
        } else {
            2.6
        };
        if dist < arrive_radius {
            if last {
                self.done = Some(DriveEvent::Arrived);
                return DriveStep {
                    yaw_deg: None,
                    throttle: Some(0.0),
                    brake: Some(1.0),
                    event: Some(DriveEvent::Arrived),
                };
            }
            self.wp_index += 1;
            return DriveStep { yaw_deg: None, throttle: None, brake: None, event: None };
        }

        // Desired heading in ut-core's yaw convention: the forward
        // vector is (sin yaw, cos yaw) in (x, z), so the yaw facing
        // (dx, dz) is atan2(dx, dz). (The Java manager computes the
        // Minecraft yaw atan2(-dx, dz) — the exact negation.)
        let desired_yaw = dx.atan2(dz).to_degrees();
        let err = wrap_degrees(desired_yaw - yaw_deg);
        let turn_rate = (160.0 - speed.abs() * 9.0).clamp(45.0, 160.0);
        let turn = err.clamp(-turn_rate * dt, turn_rate * dt);
        let new_yaw = yaw_deg + turn;

        let (throttle, brake);
        if err.abs() > 55.0 {
            throttle = 0.0;
            brake = if speed > 0.3 { 0.8 } else { 0.0 };
        } else {
            let cruise =
                if self.wp_index < self.road_point_count { CRUISE_ON_ROAD_MPS } else { CRUISE_OFF_ROAD_MPS };
            let mut target_speed = cruise;
            // Session 4 (Java mistake class 2): the sharpest corners
            // must carry a speed limit. The Java curve estimator
            // degenerates when its far lookahead samples coincide on
            // the corner point; that case is a crawl (3.5 m/s) here
            // too, and ordinary bends are capped by circumradius.
            if let Some(cap) = curve_speed_limit(pos, wp, self.waypoints.get(self.wp_index + 1).copied(), last) {
                target_speed = target_speed.min(cap);
            }
            if last {
                if dist < 10.0 {
                    target_speed = target_speed.min(3.0);
                }
                if dist < 3.5 {
                    target_speed = target_speed.min(1.3);
                }
            }
            if err.abs() > 25.0 {
                target_speed = target_speed.min(3.5);
            }
            if speed < target_speed {
                throttle = 0.75;
                brake = 0.0;
            } else if speed > target_speed + 1.0 {
                throttle = 0.0;
                brake = 0.5;
            } else {
                throttle = 0.0;
                brake = 0.0;
            }
        }

        // Stuck detection: throttle applied but no movement (the road
        // physics stopped the vehicle against a wall / water / car).
        if throttle > 0.0 && speed.abs() < 0.05 {
            self.stuck_s += dt;
            if self.stuck_s > 4.0 {
                self.done = Some(DriveEvent::Stuck);
                return DriveStep {
                    yaw_deg: Some(new_yaw),
                    throttle: Some(0.0),
                    brake: Some(1.0),
                    event: Some(DriveEvent::Stuck),
                };
            }
        } else {
            self.stuck_s = 0.0;
        }
        DriveStep { yaw_deg: Some(new_yaw), throttle: Some(throttle), brake: Some(brake), event: None }
    }
}

/// Crawl speed (m/s) for hairpins and gate turns (Java session 4:
/// the coincident-samples corner cap).
pub const CRAWL_MPS: f64 = 3.5;
/// Lateral-acceleration budget (m/s^2) behind the circumradius cap
/// below. (Adaptation: the Java edition's estimator works on
/// lookahead samples of its steering; ut-core steers waypoint to
/// waypoint, so the same circumradius is taken over
/// vehicle -> waypoint -> next waypoint.)
const CURVE_LAT_ACCEL_MPS2: f64 = 2.2;

/// Speed limit (m/s) implied by the bend at `wp`, from the
/// circumradius of (vehicle position, wp, next waypoint). Returns
/// `None` for a straight line or when `wp` is the final waypoint
/// (the arrival slowdown governs there). When the two far points
/// coincide (distance < 0.25 m) away from the route end, the Java
/// estimator degenerates and reports "no bend" — exactly the
/// hairpins that need slowing — so that case returns the crawl cap.
pub fn curve_speed_limit(pos: Vec3, wp: Vec3, next: Option<Vec3>, wp_is_last: bool) -> Option<f64> {
    if wp_is_last {
        return None;
    }
    let next = next?;
    let b = horizontal_distance(pos, next);
    if b < 0.25 {
        return Some(CRAWL_MPS);
    }
    let a = horizontal_distance(wp, next);
    let c = horizontal_distance(pos, wp);
    let cross = ((wp.x - pos.x) * (next.z - pos.z) - (wp.z - pos.z) * (next.x - pos.x)).abs();
    if cross < 1e-9 {
        return None; // collinear: no bend
    }
    // Circumradius R = a*b*c / (4*area), area = cross / 2.
    let r = a * b * c / (2.0 * cross);
    Some((CURVE_LAT_ACCEL_MPS2 * r).sqrt().max(1.5))
}

/// The replan escalation ladder for a wedged drive (Java session 4,
/// mistake classes 5 and 7 — the remote/taxi side previously had NO
/// escalation and replanned the identical route forever):
///
/// 1. on each blockage, ban the spot ahead (a 2.0 m disc plus the
///    7x7 cell batch) and replan through [`RoadGrid::astar_ex`];
/// 2. one retry with the newest ban lifted (the batch can cover a
///    gate's road cell just as easily as the disc can);
/// 3. a reverse-out retreat, up to [`MAX_RETREATS_PER_INCIDENT`]
///    per incident;
/// 4. only then is the drive unreachable.
///
/// An incident ends after more than [`INCIDENT_RESET_M`] of real
/// progress: the counters AND the exclusions clear together (stale
/// bans from an old incident must not poison later legs of the same
/// drive — Java class 7). There is deliberately no replan COUNT cap:
/// as in the Java edition since session 3, a drive ends only when
/// this ladder is exhausted or the user stops it.
pub const MAX_RETREATS_PER_INCIDENT: u32 = 6;
/// Progress (m) that closes an incident and clears its exclusions.
pub const INCIDENT_RESET_M: f64 = 15.0;
/// Radius (m) of the keep-out disc banned ahead of a wedged vehicle.
pub const BAN_DISC_RADIUS_M: f64 = 2.0;

#[derive(Debug, Clone, Default)]
pub struct ReplanEscalation {
    pub exclusions: Exclusions,
    retreats_used: u32,
    incident_anchor: Option<Vec3>,
    last_ban_disc: Option<(f64, f64, f64)>,
    last_ban_cells: Vec<(i32, i32)>,
}

impl ReplanEscalation {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn retreats_used(&self) -> u32 {
        self.retreats_used
    }

    /// Record real progress: travelling more than
    /// [`INCIDENT_RESET_M`] from the incident anchor closes the
    /// incident (counters and exclusions clear). Call every tick.
    pub fn note_progress(&mut self, pos: Vec3) {
        match self.incident_anchor {
            None => self.incident_anchor = Some(pos),
            Some(anchor) => {
                if horizontal_distance(anchor, pos) > INCIDENT_RESET_M {
                    self.exclusions.clear();
                    self.retreats_used = 0;
                    self.last_ban_disc = None;
                    self.last_ban_cells.clear();
                    self.incident_anchor = Some(pos);
                }
            }
        }
    }

    /// Step 1 of the ladder: ban the spot ahead of the wedged
    /// vehicle (disc + 7x7 cell batch around the cell ahead).
    pub fn ban_ahead(&mut self, ahead: Vec3) {
        if self.incident_anchor.is_none() {
            self.incident_anchor = Some(ahead);
        }
        let disc = (ahead.x, ahead.z, BAN_DISC_RADIUS_M);
        self.exclusions.ban_disc(disc.0, disc.1, disc.2);
        self.last_ban_disc = Some(disc);
        let center = (ahead.x.floor() as i32, ahead.z.floor() as i32);
        let before: std::collections::HashSet<(i32, i32)> = self.exclusions.cells.clone();
        self.exclusions.ban_cell_batch(center);
        self.last_ban_cells =
            self.exclusions.cells.iter().filter(|c| !before.contains(c)).copied().collect();
    }

    /// Step 2 of the ladder: lift the newest ban (disc and cell
    /// batch) for one retry. Returns false when there is nothing
    /// left to lift.
    pub fn drop_newest_ban(&mut self) -> bool {
        let mut lifted = false;
        if let Some(disc) = self.last_ban_disc.take() {
            if let Some(i) = self.exclusions.discs.iter().rposition(|d| *d == disc) {
                self.exclusions.discs.remove(i);
                lifted = true;
            }
        }
        if !self.last_ban_cells.is_empty() {
            for cell in self.last_ban_cells.drain(..) {
                self.exclusions.cells.remove(&cell);
            }
            lifted = true;
        }
        lifted
    }

    /// Step 3 of the ladder: spend one reverse-out retreat from this
    /// incident's budget. False when the budget is exhausted and the
    /// drive must be declared unreachable.
    pub fn try_retreat(&mut self) -> bool {
        if self.retreats_used < MAX_RETREATS_PER_INCIDENT {
            self.retreats_used += 1;
            true
        } else {
            false
        }
    }
}

fn wrap_degrees(deg: f64) -> f64 {
    let mut r = deg % 360.0;
    if r > 180.0 {
        r -= 360.0;
    }
    if r < -180.0 {
        r += 360.0;
    }
    r
}

// ---------------------------------------------------------------------
// EV charging
// ---------------------------------------------------------------------

/// One tick of EV charging for a stopped road EV, returning the new
/// charge (0.0..=1.0). Since the Java edition's session 3, the
/// parking block IS the charging spot (the merged
/// parking-and-charging block charges by itself, verified in-world
/// 20% -> 100% on the parking block alone), so standing on a parking
/// block (`on_parking`: the block directly under its centre, at
/// floor(y - 0.5)) is sufficient. `charger_near` is retained in the
/// signature for source compatibility with the session-15 wiring: a
/// legacy separate charger block within [`CHARGER_RANGE`] no longer
/// gates charging. The block reads themselves are the platform
/// layer's job; this is the rule and the rate.
pub fn charge_step(energy: f64, on_parking: bool, charger_near: bool, dt: f64) -> f64 {
    let _ = charger_near; // legacy gate, removed by the merged block (see above)
    if energy >= 1.0 || !on_parking {
        return energy;
    }
    (energy + CHARGE_RATE * dt).min(1.0)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn grid_row(z: i32, x0: i32, x1: i32) -> RoadGrid {
        let mut g = RoadGrid::new();
        for x in x0..=x1 {
            g.insert(x, z, 64);
        }
        g
    }

    #[test]
    fn astar_follows_the_road_and_fails_across_a_gap() {
        let g = grid_row(0, 0, 10);
        let path = g.astar((0, 0), (10, 0)).unwrap();
        assert_eq!(path.len(), 11);
        assert_eq!(path[0], (0, 0));
        assert_eq!(path[10], (10, 0));
        // A one-cell gap disconnects the network.
        let mut g2 = grid_row(0, 0, 4);
        for x in 6..=10 {
            g2.insert(x, 0, 64);
        }
        assert!(g2.astar((0, 0), (10, 0)).is_none());
        // Start == goal is a one-cell path.
        assert_eq!(g.astar((3, 0), (3, 0)).unwrap(), vec![(3, 0)]);
    }

    #[test]
    fn nearest_cell_respects_the_search_radius() {
        let g = grid_row(0, 0, 10);
        assert_eq!(g.nearest_cell(3.2, 0.4, 64.0), Some((3, 0)));
        assert_eq!(g.nearest_cell(3.2, 40.0, 64.0), Some((3, 0)));
        assert_eq!(g.nearest_cell(3.2, 40.0, 10.0), None);
    }

    #[test]
    fn waypoints_keep_to_the_left_of_travel() {
        // Straight road east along z=0: cell centres at (x+0.5, 0.5).
        // Travelling +x, the left side is -z, so every waypoint is
        // offset to z = 0.5 - 1.05 (left-hand traffic).
        let g = grid_row(0, 0, 20);
        let path = g.astar((0, 0), (20, 0)).unwrap();
        let wps = path_to_waypoints(&path);
        assert!(wps.len() >= 3, "start, an 8-cell point, the end: {wps:?}");
        for (x, z) in &wps {
            assert!((z - (0.5 - LEFT_OFFSET_M)).abs() < 1e-9, "waypoint ({x}, {z}) not on the left side");
        }
        assert!((wps[0].0 - 0.5).abs() < 1e-9);
        assert!((wps[wps.len() - 1].0 - 20.5).abs() < 1e-9);
        // Around a corner the offset follows the direction of travel.
        let mut g2 = grid_row(0, 0, 4);
        for z in 1..=4 {
            g2.insert(4, z, 64);
        }
        let path = g2.astar((0, 0), (4, 4)).unwrap();
        let wps = path_to_waypoints(&path);
        // The corner point (4.5, 0.5) is offset by the averaged
        // direction (east then south): still displaced from the
        // centre line.
        let corner = wps.iter().find(|(x, z)| (x - 4.5).abs() < 1.2 && (z - 0.5).abs() < 1.2);
        assert!(corner.is_some(), "corner waypoint in {wps:?}");
    }

    #[test]
    fn follower_drives_straight_and_arrives() {
        // One road waypoint ahead, then the parking target.
        let mut ap = RoadAutopilot::new(
            vec![Vec3::new(10.5, 64.0, -0.55)],
            Vec3::new(20.5, 64.0, 0.5),
            true,
        );
        // Facing +x in the core convention is yaw = atan2(1, 0) = 90.
        let mut pos = Vec3::new(0.5, 64.0, 0.5);
        let mut yaw = 90.0f64;
        let mut speed = 0.0f64;
        let mut arrived = false;
        for _ in 0..2000 {
            let out = ap.step(pos, yaw, speed, 0.05);
            if let Some(y) = out.yaw_deg {
                yaw = y;
            }
            // Toy vehicle model: throttle 0.75 accelerates at 2 m/s^2,
            // brake 1.0 stops hard; enough to exercise the follower.
            match (out.throttle, out.brake) {
                (Some(t), _) if t > 0.0 => speed = (speed + 2.0 * 0.05).min(9.0),
                (_, Some(b)) if b > 0.0 => speed = (speed - 8.0 * 0.05).max(0.0),
                _ => {}
            }
            let dir = Vec3::new(0.0, 0.0, 1.0).rotate_y(yaw);
            pos = pos + dir * (speed * 0.05);
            if out.event == Some(DriveEvent::Arrived) {
                arrived = true;
                break;
            }
            assert!(out.event.is_none(), "unexpected event {:?}", out.event);
        }
        assert!(arrived, "the drive must reach the parking target");
        let d = (pos.x - 20.5).hypot(pos.z - 0.5);
        assert!(d < 0.7, "parking arrival is centred on the block, d={d}");
    }

    #[test]
    fn follower_gives_up_when_blocked() {
        let mut ap = RoadAutopilot::new(vec![], Vec3::new(30.5, 64.0, 0.5), false);
        let pos = Vec3::new(0.5, 64.0, 0.5);
        // Speed pinned at 0 (a wall, via the terrain physics): after
        // just over 4 s of throttle the drive reports Stuck.
        let mut stuck_at = None;
        for i in 0..200 {
            let out = ap.step(pos, 90.0, 0.0, 0.05);
            if out.event == Some(DriveEvent::Stuck) {
                stuck_at = Some(i);
                break;
            }
            assert_eq!(out.throttle, Some(0.75), "it keeps trying while blocked");
        }
        let i = stuck_at.expect("must give up");
        // Java gives up once the accumulated stuck time passes 4.0 s;
        // float accumulation puts the exact step on the boundary.
        let t = i as f64 * 0.05;
        assert!(t >= 3.9 && t < 4.2, "gave up at {t} s");
    }

    #[test]
    fn follower_turns_around_instead_of_reversing() {
        // Target directly behind: the heading error is ~180 degrees,
        // so the follower brakes/coasts rather than accelerating.
        let mut ap = RoadAutopilot::new(vec![], Vec3::new(-20.5, 64.0, 0.5), false);
        let out = ap.step(Vec3::new(0.5, 64.0, 0.5), 90.0, 2.0, 0.05);
        assert_eq!(out.throttle, Some(0.0));
        assert_eq!(out.brake, Some(0.8), "moving with a big error: brake");
        // The yaw turns towards the target (rate-limited).
        let dyaw = (out.yaw_deg.unwrap() - 90.0).abs();
        assert!(dyaw > 0.0 && dyaw <= 160.0 * 0.05 + 1e-9);
    }

    #[test]
    fn charging_needs_the_parking_spot_and_fills_in_25_seconds() {
        // Not on a parking spot: nothing, charger or not.
        assert_eq!(charge_step(0.5, false, true, 1.0), 0.5);
        assert_eq!(charge_step(0.5, false, false, 1.0), 0.5);
        // Session 3 merged block: the parking spot alone charges
        // (the Java edition verified 20% -> 100% on it).
        assert!((charge_step(0.5, true, false, 1.0) - 0.54).abs() < 1e-9);
        let mut e = 0.0;
        for _ in 0..500 {
            e = charge_step(e, true, false, 0.05);
        }
        assert_eq!(e, 1.0, "25 s at 0.04/s fills the battery");
        assert_eq!(charge_step(1.0, true, false, 1.0), 1.0);
    }

    #[test]
    fn astar_exclusions_reroute_and_banned_goal_fails() {
        // Two parallel rows joined at both ends; banning the middle
        // of the top row must reroute along the bottom row.
        let mut g = grid_row(0, 0, 10);
        for x in 0..=10 {
            g.insert(x, 2, 64);
        }
        for z in 0..=2 {
            g.insert(0, z, 64);
            g.insert(10, z, 64);
        }
        let mut ex = Exclusions::new();
        ex.cells.insert((5, 0));
        let path = g.astar_ex((0, 0), (10, 0), &ex).unwrap();
        assert!(path.iter().any(|&c| c == (5, 2)), "must detour via the lower row: {path:?}");
        // A disc over the goal makes the goal unreachable.
        let mut ex2 = Exclusions::new();
        ex2.ban_disc(10.5, 0.5, 1.0);
        assert!(g.astar_ex((0, 0), (10, 0), &ex2).is_none());
        // Empty exclusions behave exactly like astar.
        assert_eq!(g.astar((0, 0), (10, 0)), g.astar_ex((0, 0), (10, 0), &Exclusions::new()));
    }

    #[test]
    fn astar_is_deterministic_across_runs() {
        // Java class 9: same input, same route — including on a grid
        // with many equal-cost paths (an open field of road cells).
        let mut g = RoadGrid::new();
        for x in 0..12 {
            for z in 0..12 {
                g.insert(x, z, 64);
            }
        }
        let first = g.astar((0, 0), (11, 11)).unwrap();
        for _ in 0..20 {
            assert_eq!(g.astar((0, 0), (11, 11)).unwrap(), first);
        }
        assert_eq!(first.len(), 23, "Manhattan-optimal: 22 steps + start");
    }

    #[test]
    fn sanitize_route_drops_junk_and_ends_at_the_target() {
        let target = Vec3::new(10.0, 64.0, 0.0);
        let messy = vec![
            Vec3::new(0.0, 0.0, 0.0),
            Vec3::new(0.0, 0.0, 0.0),              // duplicate
            Vec3::new(f64::NAN, 0.0, 0.0),         // non-finite
            Vec3::new(5.0, 0.0, 0.0),
            Vec3::new(9.9, 64.0, 0.0),             // near-dup of target
        ];
        let clean = sanitize_route(messy, target);
        assert_eq!(clean.len(), 3);
        assert_eq!(clean[0], Vec3::new(0.0, 0.0, 0.0));
        assert_eq!(*clean.last().unwrap(), target, "ends exactly at the target");
    }

    #[test]
    fn escalation_ladder_bans_drops_and_resets_on_progress() {
        let mut esc = ReplanEscalation::new();
        let start = Vec3::new(0.5, 64.0, 0.5);
        esc.note_progress(start);
        // Ban ahead: the wedged cell and its batch are excluded.
        esc.ban_ahead(Vec3::new(3.5, 64.0, 0.5));
        assert!(esc.exclusions.is_banned((3, 0)));
        assert!(esc.exclusions.is_banned((6, 3)), "7x7 batch reaches (6,3)");
        assert!(!esc.exclusions.is_banned((20, 0)));
        // Drop-newest lifts exactly that ban again.
        assert!(esc.drop_newest_ban());
        assert!(!esc.exclusions.is_banned((3, 0)));
        assert!(!esc.drop_newest_ban(), "nothing left to lift");
        // Retreat budget: 6 per incident, then exhausted.
        for _ in 0..MAX_RETREATS_PER_INCIDENT {
            assert!(esc.try_retreat());
        }
        assert!(!esc.try_retreat());
        // Real progress (> 15 m) closes the incident: budget and
        // exclusions reset together.
        esc.ban_ahead(Vec3::new(3.5, 64.0, 0.5));
        esc.note_progress(Vec3::new(30.5, 64.0, 0.5));
        assert!(esc.exclusions.is_empty());
        assert_eq!(esc.retreats_used(), 0);
        assert!(esc.try_retreat());
    }

    #[test]
    fn curve_cap_crawls_coincident_corners_and_spares_straights() {
        let pos = Vec3::new(0.0, 64.0, 0.0);
        // Straight line: no cap.
        assert_eq!(
            curve_speed_limit(pos, Vec3::new(5.0, 64.0, 0.0), Some(Vec3::new(10.0, 64.0, 0.0)), false),
            None
        );
        // The final waypoint is never capped here (arrival governs).
        assert_eq!(
            curve_speed_limit(pos, Vec3::new(5.0, 64.0, 0.0), Some(Vec3::new(10.0, 64.0, 0.0)), true),
            None
        );
        // Coinciding far points away from the end: crawl (Java's
        // degenerate hairpin case).
        assert_eq!(
            curve_speed_limit(pos, Vec3::new(0.1, 64.0, 0.0), Some(Vec3::new(0.1, 64.0, 0.0)), false),
            Some(CRAWL_MPS)
        );
        // A right-angle bend 5 m out caps well below road cruise.
        let cap = curve_speed_limit(pos, Vec3::new(5.0, 64.0, 0.0), Some(Vec3::new(5.0, 64.0, 5.0)), false)
            .expect("a bend has a cap");
        assert!(cap < CRUISE_ON_ROAD_MPS && cap > 1.0, "bend cap {cap}");
    }

    #[test]
    fn follower_slows_for_a_sharp_corner_instead_of_swinging_wide() {
        // Route: east 6 m, then a right-angle turn north — the bend
        // the old follower took at full cruise (Java class 2).
        let mut ap = RoadAutopilot::new(
            vec![Vec3::new(6.5, 64.0, 0.5), Vec3::new(6.5, 64.0, 5.5)],
            Vec3::new(12.5, 64.0, 5.5),
            false,
        );
        // Approaching the corner at road cruise speed: the curve cap
        // pulls the target speed below the current speed, so the
        // follower brakes instead of holding cruise throttle.
        let out = ap.step(Vec3::new(3.5, 64.0, 0.5), 90.0, 8.0, 0.05);
        assert_eq!(out.throttle, Some(0.0), "must not accelerate into the corner");
        assert!(out.brake.unwrap_or(0.0) > 0.0, "must brake for the corner: {out:?}");
        // At crawl speed on the same approach it may still drive.
        let out = ap.step(Vec3::new(3.5, 64.0, 0.5), 90.0, 1.0, 0.05);
        assert_eq!(out.throttle, Some(0.75), "below the cap it drives on: {out:?}");
    }
}

