//! Horizon adapter skeleton (`ut-horizon-adapter`).
//!
//! Horizon (github.com/horizon-rust/horizon, and the mod-API fork
//! github.com/arismoko/horizon) exposes a typed mod API — crate
//! `horizon-mod-api`, library name `mod_api` — built around:
//!   * one hook per game moment,
//!   * handles for players / levels / blocks (NOT free-form entity access
//!     for our purposes: this project never spawns or wraps entities),
//!   * a side-split `Host` trait object, so calling a client-only function
//!     from the server side fails to compile,
//!   * mods distributed either as native mods or sandboxed `mod.wasm`,
//!     described by a `horizon-mod.toml` manifest.
//!
//! The mod API is still under active design ("one clean break" was declared
//! in Nov 2026), so this adapter isolates every Horizon-specific shape
//! behind the `HorizonHost` trait below, which mirrors the documented
//! Host/hook structure. When the API stabilises, only this crate changes;
//! `ut-core` / `ut-render` stay untouched.
//!
//! STATUS: skeleton. Compiles and unit-tests standalone, but has NOT been
//! run inside a real Horizon build (no Horizon binary exists in the dev
//! VM). Marked unverified in reports/TESTS.md.
//!
//! ## Binding notes (re-checked against the public docs, 2026-11-19)
//!
//! Source: https://arismoko.github.io/horizon/ (top page, llms.txt,
//! "Hooks and the Host", "The manifest and the package"; crawled
//! 2026-11-18). What the real binding must look like, and how this
//! skeleton maps onto it:
//!
//! * **Entry point.** A code mod implements `mod_api::Hooks` at the crate
//!   root, annotated `#[mod_api::horizon_mod]` (the attribute generates
//!   the factory). Hook methods take `&self` and require `Send + Sync`;
//!   mods keep mutable state with interior mutability. This skeleton's
//!   `&mut self` methods therefore become `&self` methods over a
//!   `Mutex<UltimateTransportationMod>` (or equivalent) in the binding —
//!   the method set and call order below do not change.
//! * **Hosts.** There is no single `Host`: hooks receive access-specific
//!   hosts, and *writes take a `ServerHost`*. Level access is tiered
//!   (`LevelHost` read-only, `LevelRandomHost`, `LevelTicksHost`,
//!   `LevelWriteHost` with `set_block` etc.). Our `HorizonHost` splits
//!   the same way via `Side`: `teleport_player` is a server-side write
//!   (ServerHost tier), `draw_part`/`camera_position` are client-side.
//! * **Tick hook.** Hook names follow NeoForge 26.3 naming. Documented
//!   tick hooks include `player_tick_pre` / `player_tick_post`; the exact
//!   level/server tick hook name for `on_server_tick` must be confirmed
//!   against the API reference (rustdoc) at binding time.
//! * **Rendering.** Frame drawing stays inside `mod_api` through
//!   `DrawContext` / `WorldDrawContext`; the `world_drawn` hook runs
//!   before the hand and HUD, on the render thread. Raw GPU access —
//!   including the instancing this mod ultimately wants — is native-only
//!   and lives outside `mod_api` in `mod_render::render`
//!   (`horizon-mod-render`), replaced via native HEAD mixins. So
//!   `draw_part` maps to `WorldDrawContext` draws for the first binding;
//!   instanced rendering is a later, native-route step.
//! * **Yaw convention.** ut-core's internal yaw (used by its physics and
//!   seat math) is the exact negation of Minecraft's yaw; `RouteLine::
//!   yaw_at` returns the Minecraft value. The binding negates core yaws
//!   when handing them to the platform (and vice versa for platform yaws
//!   read into the core).
//! * **Saving.** Inside a hook, persist via `level.request_save(host)` so
//!   the save runs at the next start-of-tick boundary (a synchronous
//!   save-all during a pass can fail). What gets written is ut-core's
//!   snapshot JSON (`TransportWorld::save_snapshot_json`).
//! * **Follow-up update (2026-11-19, matching the Java edition's final
//!   state).** The adapter now holds several named lines (loop line +
//!   airport express), runs multi-train separation per line (span
//!   snapshot -> `ut_core::traffic` movement limits + departure guard
//!   -> `Autopilot::step_conflict`, including session 16's
//!   retreat/yield), and builds departure-board lines with live
//!   predictions, approach indication and delay suffixes via
//!   `departure_board_lines`.
//! * **Session 22 update (2026-11-19).** The host trait gained a block
//!   read (`block_kind`, the `LevelHost` read tier in the real
//!   binding), and the adapter now wires the road systems end to end:
//!   terrain following + simple collision for road vehicles (the
//!   session-15 rules, sampling the host's blocks), EV charging on a
//!   parking block next to a charger block, and the road autopilot
//!   (road-grid A* with left-hand-traffic waypoints, off-road final
//!   leg) from `ut_core::roadnav`. Station structures exist in the
//!   core as placement plans (`ut_core::station`); placing them needs
//!   a `LevelWriteHost` write tier, which stays binding-time work.
//! * **Manifest.** The documented schema is top-level `id` / `name` /
//!   `version` / `api = "0.2"`, plus `[native]` (with `game`, and the
//!   *exact* `horizon` and `mixins` commits) or `[wasm]` — and **unknown
//!   fields are refused**. `horizon-mod.toml` was rewritten to that shape
//!   in session 11; the commit pins are packaging-time values.

use std::collections::HashMap;
use ut_core::autopilot::Autopilot;
use ut_core::math::Vec3;
use ut_core::network::RouteLine;
use ut_core::roadnav::{self, RoadAutopilot, RoadGrid};
use ut_core::signal::{self, uniform_blocks, LiveRow, VehicleObservation};
use ut_core::traffic::{self, TrainSpan};
use ut_core::vehicle::{Category, VehicleState};
use ut_core::TransportWorld;
use ut_render::{build_parts, lod_for_distance, PartBox};

/// Line id of the built-in loop line (as in `common/routes-example.json`).
pub const LOOP_LINE_ID: &str = "ut:loop_line";
/// Line id of the built-in airport express line.
pub const EXPRESS_LINE_ID: &str = "ut:airport_express";
/// Signal block length (m) used for separation, as in the Java manager.
const BLOCK_LENGTH_M: f64 = 60.0;
/// A vehicle belongs to a line when it is within this lateral distance
/// (m) of it (the Java manager's attribution rule).
const LINE_ATTRIBUTION_M: f64 = 12.0;

/// Side of the game a hook runs on (mirrors mod_api's side-split Host).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Side {
    Client,
    Server,
}

/// Coarse block classification the road systems need from the host:
/// ground sampling (session 15), the road-grid scan and charging
/// (the Java edition's road-autopilot/EV session). The three marker
/// blocks (road / parking / charger) are stateless blocks in the Java
/// edition — no block entities anywhere, like everything else here.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BlockKind {
    Air,
    /// Any block with a full top surface a vehicle can rest on.
    Solid,
    Water,
    Road,
    Parking,
    Charger,
}

impl BlockKind {
    /// Can a road vehicle's ground sample rest on this block?
    pub fn is_surface(self) -> bool {
        matches!(self, BlockKind::Solid | BlockKind::Road | BlockKind::Parking | BlockKind::Charger)
    }
}

/// The subset of Horizon host capabilities this mod needs. Implemented by
/// the real mod_api Host in production; by a mock in tests.
pub trait HorizonHost {
    fn side(&self) -> Side;
    /// Teleport a player to a position (used by the rider-follow system —
    /// the player is never attached to any vehicle entity, because there
    /// are no vehicle entities).
    fn teleport_player(&mut self, player_id: &str, pos: Vec3, yaw: f64);
    /// Submit one instanced box draw for this frame (client only).
    fn draw_part(&mut self, part: &PartBox, world_pos: Vec3, yaw: f64);
    fn camera_position(&self) -> Vec3;
    /// Read one block (the `LevelHost` read tier in the real binding).
    fn block_kind(&self, x: i32, y: i32, z: i32) -> BlockKind;
}

/// One ground-sample column: the first surface or water found scanning
/// down from `ref_y + 2` to `ref_y - 16` (the Java edition's scan
/// range in `VehicleManager.sampleGround`).
enum GroundHit {
    Surface(f64),
    Water(f64),
    None,
}

fn sample_column<H: HorizonHost>(host: &H, x: f64, z: f64, ref_y: f64) -> GroundHit {
    let bx = x.floor() as i32;
    let bz = z.floor() as i32;
    let top = (ref_y + 2.0).floor() as i32;
    let bottom = (ref_y - 16.0).floor() as i32;
    let mut by = top;
    while by >= bottom {
        match host.block_kind(bx, by, bz) {
            BlockKind::Water => return GroundHit::Water(by as f64 + 1.0),
            kind if kind.is_surface() => return GroundHit::Surface(by as f64 + 1.0),
            _ => {}
        }
        by -= 1;
    }
    GroundHit::None
}

/// Surface height at a column, if any (water is not ground a vehicle
/// can rest on).
fn ground_height<H: HorizonHost>(host: &H, x: f64, z: f64, ref_y: f64) -> Option<f64> {
    match sample_column(host, x, z, ref_y) {
        GroundHit::Surface(y) => Some(y),
        _ => None,
    }
}

/// The Java edition's path-blocked walk: 0.75 m steps from the centre
/// to half the vehicle length + 0.6 m ahead; water blocks, and a rise
/// of more than `MAX_STEP_UP_M` (1.15 m) between neighbouring ground
/// samples blocks.
fn road_path_blocked<H: HorizonHost>(host: &H, pos: Vec3, fwd: Vec3, length: f64) -> bool {
    let reach = length / 2.0 + 0.6;
    let mut prev_y: Option<f64> = None;
    let mut d = 0.75;
    while d <= reach {
        match sample_column(host, pos.x + fwd.x * d, pos.z + fwd.z * d, pos.y) {
            GroundHit::Water(_) => return true,
            GroundHit::Surface(y) => {
                if let Some(p) = prev_y {
                    if y - p > ut_core::road::MAX_STEP_UP_M {
                        return true;
                    }
                }
                prev_y = Some(y);
            }
            GroundHit::None => {}
        }
        d += 0.75;
    }
    false
}

/// The mod entry object: owns the transport world and advances it on ticks.
pub struct UltimateTransportationMod {
    pub world: TransportWorld,
    /// The infrastructure lines used by signals/autopilot, by line id.
    /// Their points are world coordinates (the Java edition maps a local
    /// line through an anchor instead; the core math is identical).
    pub lines: HashMap<String, RouteLine>,
    /// vehicle uuid -> (line id, autopilot)
    autopilots: HashMap<String, (String, Autopilot)>,
    /// vehicle uuid -> engaged road autopilot (session 22 wiring of
    /// `ut_core::roadnav`).
    road_drives: HashMap<String, RoadAutopilot>,
    wheel_angle: f64,
}

impl Default for UltimateTransportationMod {
    fn default() -> Self {
        Self::new()
    }
}

impl UltimateTransportationMod {
    pub fn new() -> Self {
        Self {
            world: TransportWorld::new(),
            lines: HashMap::new(),
            autopilots: HashMap::new(),
            road_drives: HashMap::new(),
            wheel_angle: 0.0,
        }
    }

    /// Install the loop line (the original single-line entry point).
    pub fn set_line(&mut self, line: RouteLine) {
        self.add_line(LOOP_LINE_ID, line);
    }

    /// Install an additional named line (session 13: the airport
    /// express runs alongside the loop line).
    pub fn add_line(&mut self, line_id: &str, line: RouteLine) {
        self.lines.insert(line_id.to_string(), line);
    }

    pub fn line(&self, line_id: &str) -> Option<&RouteLine> {
        self.lines.get(line_id)
    }

    /// Toggle the route autopilot for a vehicle. Returns true if the
    /// autopilot is now engaged. Mirrors the Java edition's
    /// `/ut infra auto`: engaging starts from the vehicle's current arc
    /// position on the line. With several lines installed, the vehicle
    /// is attributed to the nearest line within 12 m (the Java
    /// manager's rule); with a single line it simply uses that line.
    pub fn toggle_autopilot(&mut self, vehicle_uuid: &str) -> bool {
        if self.autopilots.contains_key(vehicle_uuid) {
            return self.disengage(vehicle_uuid);
        }
        let Some(v) = self.world.vehicles.get(vehicle_uuid) else {
            return false;
        };
        let line_id = if self.lines.len() == 1 {
            self.lines.keys().next().cloned()
        } else {
            self.lines
                .iter()
                .map(|(id, line)| (id.clone(), line.lateral_distance(v.position)))
                .filter(|(_, d)| *d <= LINE_ATTRIBUTION_M)
                .min_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(std::cmp::Ordering::Equal))
                .map(|(id, _)| id)
        };
        let Some(line_id) = line_id else { return false };
        self.engage(vehicle_uuid, &line_id)
    }

    /// Toggle the autopilot for a vehicle on a specific line.
    pub fn toggle_autopilot_on(&mut self, vehicle_uuid: &str, line_id: &str) -> bool {
        if self.autopilots.contains_key(vehicle_uuid) {
            return self.disengage(vehicle_uuid);
        }
        if !self.lines.contains_key(line_id) {
            return false;
        }
        self.engage(vehicle_uuid, line_id)
    }

    fn engage(&mut self, vehicle_uuid: &str, line_id: &str) -> bool {
        let (Some(line), Some(v)) = (self.lines.get(line_id), self.world.vehicles.get(vehicle_uuid)) else {
            return false;
        };
        let arc = line.arc_of(v.position);
        let ap = Autopilot::engage(line, arc);
        self.autopilots.insert(vehicle_uuid.to_string(), (line_id.to_string(), ap));
        true
    }

    fn disengage(&mut self, vehicle_uuid: &str) -> bool {
        if self.autopilots.remove(vehicle_uuid).is_some() {
            if let Some(v) = self.world.vehicles.get_mut(vehicle_uuid) {
                v.throttle = 0.0;
                v.brake = 0.0;
            }
        }
        false
    }

    pub fn autopilot_active(&self, vehicle_uuid: &str) -> bool {
        self.autopilots.contains_key(vehicle_uuid)
    }

    /// The autopilot of a vehicle, if engaged (delay/ETA inspection).
    pub fn autopilot_of(&self, vehicle_uuid: &str) -> Option<&Autopilot> {
        self.autopilots.get(vehicle_uuid).map(|(_, ap)| ap)
    }

    /// The line a vehicle's autopilot runs on, if engaged.
    pub fn autopilot_line(&self, vehicle_uuid: &str) -> Option<&str> {
        self.autopilots.get(vehicle_uuid).map(|(lid, _)| lid.as_str())
    }

    /// Total arc length a consist occupies: the sum of its cars'
    /// definition lengths plus the coupling gaps (0.8 m, as in
    /// `Consist::offset_for`); a lone vehicle occupies its own length.
    fn consist_total_length(&self, v: &VehicleState) -> f64 {
        let own = self
            .world
            .definitions
            .get(&v.definition_id)
            .map(|d| d.length)
            .unwrap_or(20.0);
        let Some(cid) = &v.consist_id else { return own };
        let Some(consist) = self.world.consists.get(cid) else { return own };
        let mut total = 0.0;
        for uuid in &consist.car_uuids {
            if let Some(car) = self.world.vehicles.get(uuid) {
                total += self
                    .world
                    .definitions
                    .get(&car.definition_id)
                    .map(|d| d.length)
                    .unwrap_or(20.0);
            }
        }
        if consist.car_uuids.len() > 1 {
            total += 0.8 * (consist.car_uuids.len() - 1) as f64;
        }
        total.max(own)
    }

    /// Advance every engaged autopilot and write the results onto the
    /// vehicle states (position/yaw/speed/doors), as the Java edition's
    /// InfraManager does after its vehicle tick. Autopilots are stepped
    /// per line under multi-train separation (session 16): a tick-start
    /// span snapshot of the line's trains feeds each train's movement
    /// limit, departure guard and — for a train that retreated to a
    /// refuge station — yield release (`Autopilot::step_conflict`), and
    /// the step accrues conflict delay (session 18).
    fn step_autopilots(&mut self, dt: f64) {
        // Group engaged vehicles by line.
        let mut by_line: HashMap<String, Vec<String>> = HashMap::new();
        for (uuid, (line_id, _)) in &self.autopilots {
            by_line.entry(line_id.clone()).or_default().push(uuid.clone());
        }
        let mut dead: Vec<String> = Vec::new();
        for (line_id, uuids) in by_line {
            let Some(line) = self.lines.get(&line_id).cloned() else {
                continue;
            };
            // Tick-start snapshot: spans + per-train facts. The
            // autopilot facts (direction / yielding / speed per uuid)
            // are snapshotted too, so every train's conflict decisions
            // this tick — including yield releases, which read the
            // *causer's* autopilot — use the same tick-start state.
            let mut spans: Vec<TrainSpan> = Vec::new();
            let mut facts: Vec<(String, f64, f64)> = Vec::new(); // (uuid, def max speed, head half)
            let mut auto_facts: HashMap<String, (i32, bool, f64)> = HashMap::new();
            for uuid in &uuids {
                let (Some((_, ap)), Some(v)) = (self.autopilots.get(uuid), self.world.vehicles.get(uuid))
                else {
                    dead.push(uuid.clone());
                    continue;
                };
                let Some(def) = self.world.definitions.get(&v.definition_id) else {
                    dead.push(uuid.clone());
                    continue;
                };
                let total = self.consist_total_length(v);
                let mut span = TrainSpan::of_consist(ap.arc(), ap.direction(), def.length, total);
                if ap.is_dwelling() {
                    span.dwelling_stop = Some(ap.target_stop());
                }
                spans.push(span);
                facts.push((uuid.clone(), def.max_speed, def.length / 2.0));
                auto_facts.insert(uuid.clone(), (ap.direction(), ap.is_yielding(), ap.speed()));
            }
            let span_ids: Vec<String> = facts.iter().map(|(u, _, _)| u.clone()).collect();
            // Every span on a line here is an autopilot train (the
            // adapter only snapshots engaged autopilots).
            let span_autopilot: Vec<bool> = vec![true; spans.len()];
            let blocks = uniform_blocks("blk", line.length(), BLOCK_LENGTH_M);
            let stops = line.stops();
            for (i, (uuid, def_max, head_half)) in facts.iter().enumerate() {
                let Some((_, ap)) = self.autopilots.get_mut(uuid) else {
                    continue;
                };
                let limit = traffic::movement_limit(&blocks, &spans, i, ap.arc(), ap.direction(), *head_half);
                let departure_blocker = if ap.is_dwelling() && stops.len() >= 2 {
                    let (dep_dir, next) = ap.departure_target(&line);
                    traffic::departure_blocker(
                        stops[ap.target_stop()].arc_m,
                        dep_dir,
                        stops[next].arc_m,
                        next == 0 || next == stops.len() - 1,
                        &spans,
                        i,
                    )
                } else {
                    None
                };
                let yield_release = if ap.is_yielding() && stops.len() >= 2 {
                    let causer_id = ap.yield_from().unwrap_or("").to_string();
                    let causer = ap.yield_from().and_then(|cid| {
                        let j = span_ids.iter().position(|u| u == cid)?;
                        let (dir, yielding, speed) = auto_facts.get(cid).copied()?;
                        Some(traffic::YieldCauser {
                            span: spans[j],
                            autopilot_dir: dir,
                            yielding,
                            speed,
                            is_autopilot: true,
                        })
                    });
                    traffic::yield_release(
                        stops[ap.target_stop()].arc_m,
                        ap.orig_dir(),
                        uuid,
                        &causer_id,
                        causer,
                    )
                } else {
                    traffic::YieldRelease::Wait
                };
                let ctx = ut_core::autopilot::ConflictStep {
                    limit: Some(limit),
                    departure_blocker,
                    yield_release,
                    spans: &spans,
                    span_ids: &span_ids,
                    span_autopilot: &span_autopilot,
                    self_index: i,
                };
                ap.step_conflict(&line, dt, *def_max, &ctx);
                let (pos, yaw, speed, doors) =
                    (ap.position(&line), ap.yaw(&line), ap.speed(), ap.doors_open());
                if let Some(v) = self.world.vehicles.get_mut(uuid) {
                    v.throttle = 0.0;
                    v.brake = 0.0;
                    v.position = pos;
                    v.yaw = yaw;
                    v.speed = speed;
                    v.doors_open = doors;
                }
            }
        }
        for uuid in dead {
            self.autopilots.remove(&uuid);
        }
    }

    /// The departure-board text lines for one stop of one line, built
    /// exactly as the Java edition's boards are: live rows predicted
    /// from the line's autopilot trains (with delay suffixes) when any
    /// train serves a departure, timetable rows otherwise, and the
    /// live status line with the approach indication (sessions 12/18).
    pub fn departure_board_lines(&self, line_id: &str, stop_index: usize, now_s: f64) -> Vec<String> {
        let Some(line) = self.lines.get(line_id) else {
            return Vec::new();
        };
        let stops = line.stops();
        if stop_index >= stops.len() {
            return Vec::new();
        }
        // Observations: this line's autopilot trains by their arc
        // state, plus any other vehicle within attribution distance.
        let mut observations: Vec<VehicleObservation> = Vec::new();
        for v in self.world.vehicles.values() {
            if let Some((lid, ap)) = self.autopilots.get(&v.uuid) {
                if lid == line_id {
                    observations.push(VehicleObservation {
                        arc_m: ap.arc(),
                        speed: ap.speed(),
                        doors_open: ap.doors_open(),
                        move_sign: ap.direction() as f64,
                    });
                    continue;
                }
            }
            if line.lateral_distance(v.position) <= LINE_ATTRIBUTION_M {
                let arc = line.arc_of(v.position);
                let dir = line.direction_at(arc);
                let fwd = Vec3::new(0.0, 0.0, 1.0).rotate_y(v.yaw);
                observations.push(VehicleObservation {
                    arc_m: arc,
                    speed: v.speed,
                    doors_open: v.doors_open,
                    move_sign: if fwd.x * dir.x + fwd.z * dir.z >= 0.0 { 1.0 } else { -1.0 },
                });
            }
        }
        // Approach ETA: the earliest predicted arrival at this stop.
        let mut eta: Option<f64> = None;
        for (uuid, (lid, ap)) in &self.autopilots {
            if lid != line_id {
                continue;
            }
            let Some(def_max) = self
                .world
                .vehicles
                .get(uuid)
                .and_then(|v| self.world.definitions.get(&v.definition_id))
                .map(|d| d.max_speed)
            else {
                continue;
            };
            if let Some(e) = ap.predict_eta_s(line, def_max, stop_index) {
                eta = Some(eta.map_or(e, |cur: f64| cur.min(e)));
            }
        }
        // Live rows: the earliest predicted departure per direction.
        let last = stops.len() - 1;
        let mut live_rows: Vec<LiveRow> = Vec::new();
        for dir_sign in [1, -1] {
            if (dir_sign > 0 && stop_index >= last) || (dir_sign < 0 && stop_index == 0) {
                continue;
            }
            let mut best: Option<(f64, u32)> = None;
            for (uuid, (lid, ap)) in &self.autopilots {
                if lid != line_id {
                    continue;
                }
                let Some(def_max) = self
                    .world
                    .vehicles
                    .get(uuid)
                    .and_then(|v| self.world.definitions.get(&v.definition_id))
                    .map(|d| d.max_speed)
                else {
                    continue;
                };
                if let Some(e) = ap.predict_departure_s(line, def_max, stop_index, dir_sign) {
                    let cand = (e, ap.delay_service_min());
                    if best.map_or(true, |(cur, _)| e < cur) {
                        best = Some(cand);
                    }
                }
            }
            if let Some((e, delay_min)) = best {
                live_rows.push(LiveRow {
                    destination: if dir_sign > 0 { stops[last].name.clone() } else { stops[0].name.clone() },
                    minutes_until: signal::service_minutes(e),
                    delay_min,
                });
            }
        }
        let (headway, end_to_end) = match line_id {
            EXPRESS_LINE_ID => (RouteLine::EXPRESS_HEADWAY_S, RouteLine::EXPRESS_END_TO_END_S),
            _ => (RouteLine::LOOP_HEADWAY_S, RouteLine::LOOP_END_TO_END_S),
        };
        signal::station_board_live(
            stops,
            stop_index,
            headway,
            end_to_end,
            now_s,
            &observations,
            eta,
            &live_rows,
        )
    }

    // -----------------------------------------------------------------
    // Road systems (session 22 wiring): terrain following + collision,
    // EV charging, and the road autopilot. The rules live in ut-core
    // (`road`, `roadnav`, `vehicle`); this adapter supplies the host's
    // block reads and applies the results, mirroring the Java edition's
    // VehicleManager / RoadDriveManager split.
    // -----------------------------------------------------------------

    /// Start a road autopilot drive for a road vehicle: scan the road
    /// grid in the corridor between the vehicle and the target (the
    /// Java edition scans the same box), route over it with A*
    /// (left-hand-traffic waypoints), and fall back to a straight
    /// off-road leg when either end is off the grid. `parking` selects
    /// the tighter parking arrival radius. Returns false when the
    /// vehicle is unknown or not a road vehicle.
    pub fn start_road_drive<H: HorizonHost>(
        &mut self,
        host: &H,
        vehicle_uuid: &str,
        target: Vec3,
        parking: bool,
    ) -> bool {
        let Some(v) = self.world.vehicles.get(vehicle_uuid) else {
            return false;
        };
        let Some(def) = self.world.definitions.get(&v.definition_id) else {
            return false;
        };
        if def.category != Category::Road {
            return false;
        }
        let start = v.position;
        // Corridor box (Java: margin 8, clamped to 384 per axis).
        let margin = 8.0;
        let (mut min_x, mut max_x) = (start.x.min(target.x) - margin, start.x.max(target.x) + margin);
        let (mut min_z, mut max_z) = (start.z.min(target.z) - margin, start.z.max(target.z) + margin);
        if max_x - min_x > 384.0 {
            let c = (min_x + max_x) / 2.0;
            min_x = c - 192.0;
            max_x = c + 192.0;
        }
        if max_z - min_z > 384.0 {
            let c = (min_z + max_z) / 2.0;
            min_z = c - 192.0;
            max_z = c + 192.0;
        }
        let y_ref = start.y.min(target.y).floor() as i32;
        let mut grid = RoadGrid::new();
        for bx in min_x.floor() as i32..=max_x.floor() as i32 {
            for bz in min_z.floor() as i32..=max_z.floor() as i32 {
                // Highest road/parking cell in the scan band wins.
                for by in (y_ref - 10..=y_ref + 6).rev() {
                    let kind = host.block_kind(bx, by, bz);
                    if kind == BlockKind::Road || kind == BlockKind::Parking {
                        grid.insert(bx, bz, by + 1);
                        break;
                    }
                }
            }
        }
        // Java's rule: each end joins the grid at its nearest road
        // cell within 64 m; if either end is off-grid (or no route
        // exists) the drive is a straight off-road leg to the target.
        let waypoints: Vec<Vec3> = match (
            grid.nearest_cell(start.x, start.z, 64.0),
            grid.nearest_cell(target.x, target.z, 64.0),
        ) {
            (Some(s), Some(t)) => match grid.astar(s, t) {
                Some(path) => roadnav::path_to_waypoints(&path)
                    .into_iter()
                    .map(|(x, z)| Vec3::new(x, target.y, z))
                    .collect(),
                None => Vec::new(),
            },
            _ => Vec::new(),
        };
        self.road_drives
            .insert(vehicle_uuid.to_string(), RoadAutopilot::new(waypoints, target, parking));
        true
    }

    /// Is a road autopilot drive engaged for this vehicle?
    pub fn road_drive_active(&self, vehicle_uuid: &str) -> bool {
        self.road_drives.contains_key(vehicle_uuid)
    }

    /// Cancel a road drive (the vehicle brakes to a stop via its own
    /// inputs being zeroed, as in the Java edition).
    pub fn cancel_road_drive(&mut self, vehicle_uuid: &str) {
        if self.road_drives.remove(vehicle_uuid).is_some() {
            if let Some(v) = self.world.vehicles.get_mut(vehicle_uuid) {
                v.throttle = 0.0;
                v.brake = 0.0;
            }
        }
    }

    /// Step every engaged road drive, writing yaw/throttle/brake onto
    /// the vehicles before the physics tick (the Java edition's
    /// RoadDriveManager runs at the same point). A drive cancels when
    /// the driver leaves seat 0 or an EV's battery runs flat, and ends
    /// on arrival or when stuck (see `ut_core::roadnav`).
    fn step_road_drives(&mut self, dt: f64) {
        if self.road_drives.is_empty() {
            return;
        }
        // Tick-start facts per drive (driver presence, flat battery).
        let mut facts: HashMap<String, (bool, bool)> = HashMap::new();
        for uuid in self.road_drives.keys() {
            let entry = self.world.vehicles.get(uuid).map(|v| {
                let has_driver = v.riders.iter().any(|(_, seat)| *seat == 0);
                let flat = self
                    .world
                    .definitions
                    .get(&v.definition_id)
                    .map(|d| d.category == Category::Road && d.power_type == "battery" && v.energy <= 0.0)
                    .unwrap_or(false);
                (has_driver, flat)
            });
            facts.insert(uuid.clone(), entry.unwrap_or((false, false)));
        }
        let mut finished: Vec<String> = Vec::new();
        for (uuid, drive) in self.road_drives.iter_mut() {
            let (has_driver, flat) = facts.get(uuid).copied().unwrap_or((false, false));
            let Some(v) = self.world.vehicles.get_mut(uuid) else {
                finished.push(uuid.clone());
                continue;
            };
            if !has_driver || flat {
                v.throttle = 0.0;
                v.brake = 0.0;
                finished.push(uuid.clone());
                continue;
            }
            // ut-core yaw is degrees throughout (as is roadnav's).
            let out = drive.step(v.position, v.yaw, v.speed, dt);
            if let Some(yaw_deg) = out.yaw_deg {
                v.yaw = yaw_deg;
            }
            if let Some(t) = out.throttle {
                v.throttle = t;
            }
            if let Some(b) = out.brake {
                v.brake = b;
            }
            if out.event.is_some() {
                v.throttle = 0.0;
                v.brake = 0.0;
                finished.push(uuid.clone());
            }
        }
        for uuid in finished {
            self.road_drives.remove(&uuid);
        }
    }

    /// Session-15 terrain following + simple collision for every road
    /// vehicle, sampling the host's blocks. `prev` holds the road
    /// vehicles' positions at tick start (before the physics tick).
    fn apply_road_physics<H: HorizonHost>(&mut self, host: &H, prev: &HashMap<String, Vec3>, dt: f64) {
        let uuids: Vec<String> = self
            .world
            .vehicles
            .values()
            .filter(|v| {
                self.world
                    .definitions
                    .get(&v.definition_id)
                    .map(|d| d.category == Category::Road)
                    .unwrap_or(false)
            })
            .map(|v| v.uuid.clone())
            .collect();
        for uuid in uuids {
            let Some(v) = self.world.vehicles.get(&uuid) else { continue };
            let Some(def) = self.world.definitions.get(&v.definition_id) else { continue };
            let (length, width) = (def.length, def.width);
            let pos = v.position;
            let fwd = Vec3::new(0.0, 0.0, 1.0).rotate_y(v.yaw);
            let sample_dist = (length / 2.0 - 0.4).max(1.0);
            let front = Vec3::new(pos.x + fwd.x * sample_dist, pos.y, pos.z + fwd.z * sample_dist);
            let rear = Vec3::new(pos.x - fwd.x * sample_dist, pos.y, pos.z - fwd.z * sample_dist);
            let prev_pos = prev.get(&uuid).copied().unwrap_or(pos);
            // Wall / water ahead: undo this tick's horizontal move.
            if road_path_blocked(host, pos, fwd, length) {
                if let Some(v) = self.world.vehicles.get_mut(&uuid) {
                    v.position.x = prev_pos.x;
                    v.position.z = prev_pos.z;
                    v.speed = 0.0;
                }
                continue;
            }
            // Vehicle-versus-vehicle: revert and match the other's
            // speed along my heading (a stopped or oncoming vehicle
            // stops me, as in the Java edition).
            let mut matched_speed: Option<f64> = None;
            for other in self.world.vehicles.values() {
                if other.uuid == uuid {
                    continue;
                }
                let Some(od) = self.world.definitions.get(&other.definition_id) else { continue };
                if od.category != Category::Road {
                    continue;
                }
                let mine = ut_core::road::Footprint {
                    center: pos,
                    yaw_deg: v.yaw,
                    length,
                    width,
                };
                let theirs = ut_core::road::Footprint {
                    center: other.position,
                    yaw_deg: other.yaw,
                    length: od.length,
                    width: od.width,
                };
                if ut_core::road::footprints_overlap(&mine, &theirs) {
                    let ofwd = Vec3::new(0.0, 0.0, 1.0).rotate_y(other.yaw);
                    let along = other.speed * (fwd.x * ofwd.x + fwd.z * ofwd.z);
                    matched_speed = Some(if along <= 0.0 { 0.0 } else { along.min(v.speed) });
                    break;
                }
            }
            if let Some(speed) = matched_speed {
                if let Some(v) = self.world.vehicles.get_mut(&uuid) {
                    v.position.x = prev_pos.x;
                    v.position.z = prev_pos.z;
                    v.speed = speed;
                }
                continue;
            }
            // Height follow: front/rear mean with crest protection,
            // pitch from the slope; no ground anywhere means falling.
            let samples = ut_core::road::GroundSamples {
                front: ground_height(host, front.x, front.z, pos.y),
                center: ground_height(host, pos.x, pos.z, pos.y),
                rear: ground_height(host, rear.x, rear.z, pos.y),
            };
            let target = ut_core::road::target_height(&samples);
            if let Some(v) = self.world.vehicles.get_mut(&uuid) {
                match target {
                    Some(y) => {
                        v.position.y = ut_core::road::follow_y(v.position.y, y, dt);
                        if samples.front.is_some() && samples.rear.is_some() {
                            // ut-core pitch is degrees (nose up
                            // positive), smoothed at dt*8 as in Java.
                            let target_pitch =
                                ut_core::road::pitch_deg(&samples, 2.0 * sample_dist);
                            let t = (dt * 8.0).min(1.0);
                            v.pitch += (target_pitch - v.pitch) * t;
                        }
                    }
                    None => {
                        v.position.y -= ut_core::road::MAX_FALL_MPS * dt;
                    }
                }
            }
        }
    }

    /// EV charging (the Java edition's `VehicleManager.tryCharge`):
    /// a stopped road EV whose centre block below is a parking block,
    /// with a charger block within 2 blocks horizontally (±1
    /// vertically), charges at 0.04/s. Either condition alone does
    /// nothing.
    fn apply_charging<H: HorizonHost>(&mut self, host: &H, dt: f64) {
        let uuids: Vec<String> = self.world.vehicles.keys().cloned().collect();
        for uuid in uuids {
            let Some(v) = self.world.vehicles.get(&uuid) else { continue };
            let Some(def) = self.world.definitions.get(&v.definition_id) else { continue };
            if def.category != Category::Road || def.power_type != "battery" || v.speed != 0.0 {
                continue;
            }
            let bx = v.position.x.floor() as i32;
            let bz = v.position.z.floor() as i32;
            let by = (v.position.y - 0.5).floor() as i32;
            if host.block_kind(bx, by, bz) != BlockKind::Parking {
                continue;
            }
            let mut charger_near = false;
            'scan: for dx in -roadnav::CHARGER_RANGE..=roadnav::CHARGER_RANGE {
                for dz in -roadnav::CHARGER_RANGE..=roadnav::CHARGER_RANGE {
                    for dy in -1..=1 {
                        if host.block_kind(bx + dx, by + dy, bz + dz) == BlockKind::Charger {
                            charger_near = true;
                            break 'scan;
                        }
                    }
                }
            }
            if let Some(v) = self.world.vehicles.get_mut(&uuid) {
                v.energy = roadnav::charge_step(v.energy, true, charger_near, dt);
            }
        }
    }

    /// Server tick hook (20 Hz in Horizon, matching vanilla logic rate).
    pub fn on_server_tick<H: HorizonHost>(&mut self, host: &mut H, dt: f64) {
        debug_assert_eq!(host.side(), Side::Server);
        // Road vehicles' tick-start positions (the terrain physics
        // reverts to these on a block, as in the Java edition).
        let prev_road: HashMap<String, Vec3> = self
            .world
            .vehicles
            .values()
            .filter(|v| {
                self.world
                    .definitions
                    .get(&v.definition_id)
                    .map(|d| d.category == Category::Road)
                    .unwrap_or(false)
            })
            .map(|v| (v.uuid.clone(), v.position))
            .collect();
        // Road drives write their inputs first, then physics runs.
        self.step_road_drives(dt);
        self.world.tick(dt);
        // Autopilot runs after the vehicle tick and overwrites the driven
        // vehicles' motion (same ordering as the Java edition); the rider
        // follow below then seats riders at the post-autopilot positions.
        self.step_autopilots(dt);
        // Road terrain following / collision / charging use the host's
        // blocks after the motion is final for this tick.
        self.apply_road_physics(host, &prev_road, dt);
        self.apply_charging(host, dt);
        // Rider follow: keep every rider at their seat position.
        let mut moves: Vec<(String, Vec3, f64)> = Vec::new();
        for v in self.world.vehicles.values() {
            if let Some(def) = self.world.definitions.get(&v.definition_id) {
                for (player, seat) in &v.riders {
                    if let Some(pos) = v.seat_world_position(def, *seat) {
                        moves.push((player.clone(), pos, v.yaw));
                    }
                }
            }
        }
        for (player, pos, yaw) in moves {
            host.teleport_player(&player, pos, yaw);
        }
    }

    /// Client render hook: emit draw calls for all vehicles, LOD-selected.
    pub fn on_client_render<H: HorizonHost>(&mut self, host: &mut H) {
        debug_assert_eq!(host.side(), Side::Client);
        let cam = host.camera_position();
        let vehicles: Vec<VehicleState> = self.world.vehicles.values().cloned().collect();
        for v in vehicles {
            let Some(def) = self.world.definitions.get(&v.definition_id) else { continue };
            let dist = cam.distance(&v.position);
            let lod = lod_for_distance(dist);
            self.wheel_angle = (v.speed * 20.0) % 360.0;
            for part in build_parts(def, &v, lod, self.wheel_angle) {
                host.draw_part(&part, v.position, v.yaw);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ut_core::vehicle::VehicleState;

    struct MockHost {
        teleports: Vec<(String, Vec3)>,
        draws: usize,
        /// Explicit block overrides; anything else is solid up to
        /// y = 63 and air above (a flat world, surface at y = 64).
        blocks: HashMap<(i32, i32, i32), BlockKind>,
        /// From this x on, the ground gains one block (surface 65).
        step_at_x: i32,
    }

    impl Default for MockHost {
        fn default() -> Self {
            Self {
                teleports: Vec::new(),
                draws: 0,
                blocks: HashMap::new(),
                step_at_x: i32::MAX,
            }
        }
    }

    impl HorizonHost for MockHost {
        fn side(&self) -> Side {
            Side::Server
        }
        fn teleport_player(&mut self, player_id: &str, pos: Vec3, _yaw: f64) {
            self.teleports.push((player_id.into(), pos));
        }
        fn draw_part(&mut self, _part: &PartBox, _pos: Vec3, _yaw: f64) {
            self.draws += 1;
        }
        fn camera_position(&self) -> Vec3 {
            Vec3::default()
        }
        fn block_kind(&self, x: i32, y: i32, z: i32) -> BlockKind {
            if let Some(k) = self.blocks.get(&(x, y, z)) {
                return *k;
            }
            if y <= 63 || (y == 64 && x >= self.step_at_x) {
                BlockKind::Solid
            } else {
                BlockKind::Air
            }
        }
    }

    #[test]
    fn autopilot_dwells_then_drives_the_train_along_the_line() {
        use ut_core::network::RouteLine;
        let mut m = UltimateTransportationMod::new();
        m.world
            .load_definitions_json(
                r#"{"vehicles":[{"id":"ut:train","category":"rail","maxSpeed":33.3,
                "acceleration":0.9,"brakeDeceleration":1.1,"length":20.0,"width":2.9,
                "height":3.6,"couplable":true,"isTrainHead":true,"powerType":"electric",
                "seats":[{"name":"driver","offset":[0,0.6,8.6]}],
                "modelParts":["body"]}]}"#,
            )
            .unwrap();
        let line = RouteLine::loop_line();
        let mut v = VehicleState::new("t1", "ut:train", line.position_at(0.0), line.yaw_at(0.0));
        v.riders.push(("player-1".into(), 0));
        m.world.spawn(v);
        m.set_line(line.clone());
        assert!(m.toggle_autopilot("t1"));
        assert!(m.autopilot_active("t1"));

        let mut host = MockHost::default();
        // First tick: dwelling at Central with doors open, no motion.
        m.on_server_tick(&mut host, 0.05);
        let v = &m.world.vehicles["t1"];
        assert!(v.doors_open);
        assert_eq!(v.position, line.position_at(0.0));

        // 10 s total: the 6 s dwell elapses and the train departs.
        for _ in 0..199 {
            m.on_server_tick(&mut host, 0.05);
        }
        let v = &m.world.vehicles["t1"];
        let arc = line.arc_of(v.position);
        assert!(arc > 5.0, "train should be under way along the line, arc={arc}");
        assert!(!v.doors_open, "doors close after departure");
        assert!(v.speed > 0.0);
        assert!(line.lateral_distance(v.position) < 1e-6, "train stays on the line");
        // The rider was teleported along with the train.
        assert!(!host.teleports.is_empty());
        let (player, seat_pos) = host.teleports.last().unwrap();
        assert_eq!(player, "player-1");
        assert!(line.lateral_distance(*seat_pos) < 1.0, "seat follows the line");

        // Toggling again disengages.
        assert!(!m.toggle_autopilot("t1"));
        assert!(!m.autopilot_active("t1"));
    }

    const TRAIN_DEFS: &str = r#"{"vehicles":[{"id":"ut:train","category":"rail","maxSpeed":33.3,
        "acceleration":0.9,"brakeDeceleration":1.1,"length":20.0,"width":2.9,
        "height":3.6,"couplable":true,"isTrainHead":true,"powerType":"electric",
        "seats":[{"name":"driver","offset":[0,0.6,8.6]}],
        "modelParts":["body"]}]}"#;

    fn mod_with_lines(lines: &[(&str, RouteLine)]) -> UltimateTransportationMod {
        let mut m = UltimateTransportationMod::new();
        m.world.load_definitions_json(TRAIN_DEFS).unwrap();
        for (id, line) in lines {
            m.add_line(id, line.clone());
        }
        m
    }

    fn spawn_train(m: &mut UltimateTransportationMod, uuid: &str, line: &RouteLine, arc: f64) {
        let v = VehicleState::new(uuid, "ut:train", line.position_at(arc), 0.0);
        m.world.spawn(v);
    }

    #[test]
    fn two_trains_on_one_line_never_collide_and_the_follower_waits() {
        use ut_core::network::RouteLine;
        let line = RouteLine::loop_line();
        let mut m = mod_with_lines(&[(LOOP_LINE_ID, line.clone())]);
        // Leader dwelling at Harbor; follower approaching from arc 60.
        spawn_train(&mut m, "t1", &line, line.stops()[1].arc_m);
        spawn_train(&mut m, "t2", &line, 60.0);
        assert!(m.toggle_autopilot("t1"));
        assert!(m.toggle_autopilot("t2"));

        let mut host = MockHost::default();
        let mut min_gap = f64::INFINITY;
        let mut saw_blocked_stop = false;
        let mut follower_dwells_at_harbor = false;
        let mut max_follower_delay = 0.0f64;
        for _ in 0..800 {
            m.on_server_tick(&mut host, 0.05);
            let a1 = line.arc_of(m.world.vehicles["t1"].position);
            let a2 = line.arc_of(m.world.vehicles["t2"].position);
            // Gap between the leader's rear and the follower's front
            // (both single 20 m cars, centres at a1/a2).
            let gap = (a1 - 10.0) - (a2 + 10.0);
            min_gap = min_gap.min(gap);
            let ap2 = m.autopilot_of("t2").unwrap();
            max_follower_delay = max_follower_delay.max(ap2.delay_s());
            if ap2.speed() < 0.05 && !ap2.is_dwelling() && a2 > 90.0 && a2 < 115.0 {
                saw_blocked_stop = true;
            }
            if ap2.is_dwelling() && ap2.target_stop() == 1 {
                follower_dwells_at_harbor = true;
            }
        }
        assert!(min_gap >= 2.9, "gap must stay at MIN_GAP 3 m, saw {min_gap}");
        assert!(saw_blocked_stop, "follower must wait behind the leader");
        assert!(max_follower_delay > 0.0, "the wait counts as delay");
        assert!(follower_dwells_at_harbor, "follower eventually uses the platform");
    }

    #[test]
    fn opposing_trains_resolve_the_terminus_deadlock_by_retreat_and_yield() {
        use ut_core::network::RouteLine;
        let line = RouteLine::loop_line();
        let mut m = mod_with_lines(&[(LOOP_LINE_ID, line.clone())]);
        // The session-16 in-world deadlock setup: one train dwelling
        // at Harbor, one at the Airport terminus. Each departure guard
        // holds the Harbor train (its target is the occupied
        // terminus); without retreat/yield the pair would hold each
        // other forever.
        spawn_train(&mut m, "t1", &line, line.stops()[1].arc_m);
        spawn_train(&mut m, "t2", &line, line.stops()[2].arc_m);
        assert!(m.toggle_autopilot("t1"));
        assert!(m.toggle_autopilot("t2"));

        let mut host = MockHost::default();
        let mut min_gap = f64::INFINITY;
        let mut saw_yield = false;
        let mut t2_dwelled_harbor = false;
        let mut t1_resumed = false;
        for _ in 0..8000 {
            m.on_server_tick(&mut host, 0.05);
            let a1 = line.arc_of(m.world.vehicles["t1"].position);
            let a2 = line.arc_of(m.world.vehicles["t2"].position);
            // Both are single 20 m cars: centre distance minus length.
            min_gap = min_gap.min((a1 - a2).abs() - 20.0);
            let ap1 = m.autopilot_of("t1").unwrap();
            let ap2 = m.autopilot_of("t2").unwrap();
            if ap1.is_yielding() || ap1.is_retreating() {
                saw_yield = true;
            }
            if ap2.is_dwelling() && ap2.target_stop() == 1 {
                t2_dwelled_harbor = true;
            }
            if saw_yield && !ap1.is_yielding() && a1 > 60.0 {
                t1_resumed = true;
            }
            if saw_yield && t2_dwelled_harbor && t1_resumed {
                break;
            }
        }
        assert!(min_gap >= 2.9, "trains must never close under MIN_GAP, saw {min_gap}");
        assert!(saw_yield, "the held train must retreat and yield");
        assert!(t2_dwelled_harbor, "the terminus train must get into Harbor");
        assert!(t1_resumed, "the yielding train must resume afterwards");
    }

    #[test]
    fn express_line_runs_and_attribution_picks_the_nearest_line() {
        use ut_core::network::RouteLine;
        let loop_line = RouteLine::loop_line();
        let express = RouteLine::airport_express();
        let mut m = mod_with_lines(&[(LOOP_LINE_ID, loop_line.clone()), (EXPRESS_LINE_ID, express.clone())]);
        // A train on the loop at Harbor and one mid-express (z = -16):
        // automatic attribution must pick each one's own line.
        spawn_train(&mut m, "loop-train", &loop_line, loop_line.stops()[1].arc_m);
        spawn_train(&mut m, "express-train", &express, 120.0);
        assert!(m.toggle_autopilot("loop-train"));
        assert!(m.toggle_autopilot("express-train"));
        assert_eq!(m.autopilot_line("loop-train"), Some(LOOP_LINE_ID));
        assert_eq!(m.autopilot_line("express-train"), Some(EXPRESS_LINE_ID));

        // The express train runs to the Airport terminus and dwells.
        let mut host = MockHost::default();
        let mut reached = false;
        for _ in 0..2400 {
            m.on_server_tick(&mut host, 0.05);
            let ap = m.autopilot_of("express-train").unwrap();
            if ap.is_dwelling() && ap.target_stop() == 1 {
                reached = true;
                break;
            }
        }
        assert!(reached, "express train never dwelled at Airport");
        let pos = m.world.vehicles["express-train"].position;
        assert!((express.arc_of(pos) - express.length()).abs() < 0.1);
    }

    #[test]
    fn departure_board_shows_live_row_and_status() {
        use ut_core::network::RouteLine;
        let line = RouteLine::loop_line();
        let mut m = mod_with_lines(&[(LOOP_LINE_ID, line.clone())]);
        spawn_train(&mut m, "t1", &line, 0.0);
        assert!(m.toggle_autopilot("t1"));
        // Dwelling at Central: a (live) row for the Airport departure
        // after the 6 s dwell (floor(6 * 72 / 60) = 7 service minutes)
        // and the dwelling status line.
        let lines = m.departure_board_lines(LOOP_LINE_ID, 0, 0.0);
        assert_eq!(
            lines,
            vec![
                "for Airport Station  7 min (live)".to_string(),
                "停車中".to_string(),
            ]
        );
        // Unknown line / stop are safe.
        assert!(m.departure_board_lines("ut:nope", 0, 0.0).is_empty());
        assert!(m.departure_board_lines(LOOP_LINE_ID, 9, 0.0).is_empty());
    }

    const CAR_DEFS: &str = r#"{"vehicles":[{"id":"ut:car","category":"road","maxSpeed":27.8,
        "acceleration":3.0,"brakeDeceleration":6.0,"length":4.4,"width":1.8,
        "height":1.5,"powerType":"battery",
        "seats":[{"name":"driver","offset":[0.4,0.5,0.3]}],
        "modelParts":["body","wheels"]}]}"#;

    fn mod_with_car() -> UltimateTransportationMod {
        let mut m = UltimateTransportationMod::new();
        m.world.load_definitions_json(CAR_DEFS).unwrap();
        m
    }

    #[test]
    fn road_car_climbs_a_one_block_step_and_pitches() {
        let mut m = mod_with_car();
        let mut v = VehicleState::new("car", "ut:car", Vec3::new(2.0, 64.0, 0.5), 90.0);
        v.speed = 5.0;
        m.world.spawn(v);
        let mut host = MockHost::default();
        host.step_at_x = 10;
        let mut saw_pitch = false;
        for _ in 0..80 {
            m.on_server_tick(&mut host, 0.05);
            if m.world.vehicles["car"].pitch > 1.0 {
                saw_pitch = true;
            }
        }
        let v = &m.world.vehicles["car"];
        assert!(v.position.x > 12.0, "car kept driving: x={}", v.position.x);
        assert!((v.position.y - 65.0).abs() < 0.05, "car rests on the upper surface: y={}", v.position.y);
        assert!(saw_pitch, "the car pitched up while climbing");
    }

    #[test]
    fn road_car_stops_at_a_wall() {
        let mut m = mod_with_car();
        let mut v = VehicleState::new("car", "ut:car", Vec3::new(2.0, 64.0, 0.5), 90.0);
        v.speed = 5.0;
        m.world.spawn(v);
        let mut host = MockHost::default();
        for y in 64..=66 {
            for z in -2..=2 {
                host.blocks.insert((8, y, z), BlockKind::Solid);
            }
        }
        for _ in 0..60 {
            m.on_server_tick(&mut host, 0.05);
        }
        let v = &m.world.vehicles["car"];
        assert!(v.position.x < 7.5, "car must not pass the wall: x={}", v.position.x);
        assert_eq!(v.speed, 0.0);
    }

    #[test]
    fn ev_charges_only_on_parking_next_to_a_charger() {
        let mut m = mod_with_car();
        let mut parked = VehicleState::new("parked", "ut:car", Vec3::new(0.5, 64.0, 0.5), 0.0);
        parked.energy = 0.5;
        m.world.spawn(parked);
        let mut elsewhere = VehicleState::new("elsewhere", "ut:car", Vec3::new(20.5, 64.0, 20.5), 0.0);
        elsewhere.energy = 0.5;
        m.world.spawn(elsewhere);
        let mut host = MockHost::default();
        host.blocks.insert((0, 63, 0), BlockKind::Parking);
        host.blocks.insert((1, 63, 0), BlockKind::Charger);
        for _ in 0..100 {
            m.on_server_tick(&mut host, 0.05);
        }
        let parked = &m.world.vehicles["parked"];
        assert!((parked.energy - 0.7).abs() < 1e-6, "5 s at 0.04/s from 0.5: {}", parked.energy);
        assert_eq!(m.world.vehicles["elsewhere"].energy, 0.5, "no parking block: no charge");
    }

    #[test]
    fn road_autopilot_drives_the_car_to_the_target() {
        let mut m = mod_with_car();
        let mut v = VehicleState::new("car", "ut:car", Vec3::new(0.5, 64.0, 0.5), 90.0);
        v.riders.push(("player-1".into(), 0));
        m.world.spawn(v);
        let mut host = MockHost::default();
        for x in -2..=30 {
            host.blocks.insert((x, 63, 0), BlockKind::Road);
        }
        let target = Vec3::new(20.5, 64.0, 0.5);
        assert!(m.start_road_drive(&host, "car", target, false));
        assert!(m.road_drive_active("car"));
        for _ in 0..1200 {
            m.on_server_tick(&mut host, 0.05);
            if !m.road_drive_active("car") {
                break;
            }
        }
        assert!(!m.road_drive_active("car"), "drive must finish");
        let v = &m.world.vehicles["car"];
        let dist = ((v.position.x - target.x).powi(2) + (v.position.z - target.z).powi(2)).sqrt();
        assert!(dist < 1.6, "car arrived at the target: dist={dist}");
    }

    #[test]
    fn tick_moves_rider_with_vehicle() {
        let mut m = UltimateTransportationMod::new();
        m.world
            .load_definitions_json(
                r#"{"vehicles":[{"id":"ut:car","category":"road","maxSpeed":27.8,
                "acceleration":3.0,"brakeDeceleration":6.0,"length":4.4,"width":1.8,
                "height":1.5,"seats":[{"name":"driver","offset":[0.4,0.5,0.3]}],
                "modelParts":["body","wheels"]}]}"#,
            )
            .unwrap();
        let mut v = VehicleState::new("v1", "ut:car", Vec3::new(0.0, 64.0, 0.0), 0.0);
        v.riders.push(("player-1".into(), 0));
        m.world.spawn(v);
        let mut host = MockHost::default();
        m.on_server_tick(&mut host, 0.05);
        assert_eq!(host.teleports.len(), 1);
        assert_eq!(host.teleports[0].0, "player-1");
    }
}

