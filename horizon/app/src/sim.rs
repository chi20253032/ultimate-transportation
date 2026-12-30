//! The standalone simulation: owns the adapter's mod object (the
//! same entry point a Horizon client would drive), the app host
//! world, and the app-level glue the adapter deliberately leaves to
//! the platform — taxi session management, patrol loops, the ferry
//! and plane controllers, SNS and the player avatar.

use crate::host::AppHost;
use crate::scenario::{v3, Scenario};
use std::collections::HashMap;
use ut_core::autopilot::SERVICE_S_PER_REAL_S;
use ut_core::flight::{FlightModel, FlightState};
use ut_core::math::Vec3;
use ut_core::signal::{self, Aspect, Block};
use ut_core::sns::SnsStore;
use ut_core::taxi::{TaxiAction, TaxiPhase, TaxiService};
use ut_core::vehicle::{Category, VehicleState};
use ut_horizon_adapter::UltimateTransportationMod;

pub const DT: f64 = 0.05; // 20 Hz fixed step, as in the game

struct TaxiRt {
    svc: TaxiService,
    leg_target: Option<Vec3>,
    was_active: bool,
    /// Re-drive attempts for the current leg (the road follower can
    /// end a leg still carrying speed, or deadlock against another
    /// vehicle; the app re-issues the drive once the vehicle has
    /// settled, like the Java edition's replans).
    retries: u32,
    redrive_to: Option<Vec3>,
    /// Watchdog: last position at which the active drive made
    /// progress, and when.
    watch_pos: Vec3,
    watch_s: f64,
    /// Jam detection: where the current leg started, and how many
    /// consecutive legs/drive attempts went nowhere from here.
    leg_start: Vec3,
    jam_count: u32,
}

struct Patrol {
    points: Vec<Vec3>,
    idx: usize,
    was_active: bool,
    /// Detouring to a charging parking spot (road EVs drain their
    /// battery while driving; the adapter charges them back while
    /// they stand on a parking cell near a charger).
    charging: bool,
    watch_pos: Vec3,
    watch_s: f64,
    last_try_s: f64,
    /// Jam detection (same scheme as the taxis).
    leg_start: Vec3,
    jam_count: u32,
}

struct Ferry {
    route: Vec<Vec3>,
    idx: usize,
    dwell_s: f64,
}

#[derive(Clone, Copy, PartialEq)]
enum PlanePhase {
    Roll,
    Climb,
    Circuit,
    Final,
    Landed,
}

struct Plane {
    flight: FlightState,
    model: FlightModel,
    phase: PlanePhase,
    elevator: f64,
    wp_idx: usize,
    wait_s: f64,
    spawn: Vec3,
}

const PLANE_CIRCUIT: [(f64, f64); 3] = [(200.0, -40.0), (0.0, -40.0), (0.0, 60.0)];

pub struct Sim {
    pub sc: Scenario,
    pub ut: UltimateTransportationMod,
    pub host: AppHost,
    pub sns: SnsStore,
    pub time_s: f64,
    pub ticks: u64,
    pub events: Vec<(f64, String)>,
    pub player: String,
    taxis: HashMap<String, TaxiRt>,
    patrols: HashMap<String, Patrol>,
    ferries: HashMap<String, Ferry>,
    planes: HashMap<String, Plane>,
    rail_vehicles: Vec<String>,
    train_was_dwelling: HashMap<String, bool>,
    pub train_arc_min: f64,
    pub train_arc_max: f64,
    pub train_dwell_stops: Vec<usize>,
    spawn_counter: u32,
}

impl Sim {
    pub fn new(sc: Scenario, definitions_json: &str) -> Result<Sim, String> {
        let mut ut = UltimateTransportationMod::new();
        let n = ut
            .world
            .load_definitions_json(definitions_json)
            .map_err(|e| format!("definitions: {e}"))?;
        if n == 0 {
            return Err("definitions file contained no vehicles".into());
        }
        let line = sc.route_line();
        ut.add_line(&sc.rail_line.id, line);
        let host = AppHost::new(&sc);
        let player = sc.player_name.clone();
        let mut sim = Sim {
            sc,
            ut,
            host,
            sns: SnsStore::new(),
            time_s: 0.0,
            ticks: 0,
            events: Vec::new(),
            player,
            taxis: HashMap::new(),
            patrols: HashMap::new(),
            ferries: HashMap::new(),
            planes: HashMap::new(),
            rail_vehicles: Vec::new(),
            train_was_dwelling: HashMap::new(),
            train_arc_min: f64::MAX,
            train_arc_max: f64::MIN,
            train_dwell_stops: Vec::new(),
            spawn_counter: 0,
        };
        sim.host
            .players
            .insert(sim.player.clone(), v3(&sim.sc.player_start));
        // Initial vehicles from the scenario.
        let spawns = sim.sc.initial_vehicles.clone();
        let mut consists: Vec<(String, String)> = Vec::new();
        for s in &spawns {
            let yaw = if s.plane { 90.0 } else { 0.0 };
            sim.spawn_vehicle(&s.id, &s.def, v3(&s.at), yaw);
            if let Some(head) = &s.consist_of {
                consists.push((head.clone(), s.id.clone()));
            }
            if s.autopilot {
                sim.ut.toggle_autopilot_on(&s.id, &sim.sc.rail_line.id.clone());
                sim.rail_vehicles.push(s.id.clone());
            }
            if let Some(points) = &s.patrol {
                sim.add_driver(&s.id);
                let pts: Vec<Vec3> = points
                    .iter()
                    .map(|p| Vec3::new(p[0], sim.sc.ground_y, p[1]))
                    .collect();
                sim.patrols.insert(
                    s.id.clone(),
                    Patrol {
                        points: pts,
                        idx: 0,
                        was_active: false,
                        charging: false,
                        watch_pos: v3(&s.at),
                        watch_s: 0.0,
                        last_try_s: -10.0,
                        leg_start: v3(&s.at),
                        jam_count: 0,
                    },
                );
            }
            if s.taxi {
                sim.add_driver(&s.id);
                let home = v3(&s.at);
                sim.taxis.insert(
                    s.id.clone(),
                    TaxiRt {
                        svc: TaxiService::new(home),
                        leg_target: None,
                        was_active: false,
                        retries: 0,
                        redrive_to: None,
                        watch_pos: home,
                        watch_s: 0.0,
                        leg_start: home,
                        jam_count: 0,
                    },
                );
            }
            if let Some(route) = &s.ferry_route {
                let water_y = sim.sc.water.as_ref().map(|w| w.surface_y).unwrap_or(62.0);
                let pts: Vec<Vec3> =
                    route.iter().map(|p| Vec3::new(p[0], water_y, p[1])).collect();
                // Start by heading for the dock farthest from spawn.
                let spawn = v3(&s.at);
                let idx = pts
                    .iter()
                    .enumerate()
                    .max_by(|(_, a), (_, b)| {
                        a.distance(&spawn)
                            .partial_cmp(&b.distance(&spawn))
                            .unwrap_or(std::cmp::Ordering::Equal)
                    })
                    .map(|(i, _)| i)
                    .unwrap_or(0);
                sim.ferries.insert(s.id.clone(), Ferry { route: pts, idx, dwell_s: 0.0 });
            }
            if s.plane {
                let def = sim.ut.world.definitions.get(&s.def).cloned();
                if let Some(def) = def {
                    sim.planes.insert(
                        s.id.clone(),
                        Plane {
                            flight: FlightState::default(),
                            model: FlightModel::from_definition(&def),
                            phase: PlanePhase::Roll,
                            elevator: 0.0,
                            wp_idx: 0,
                            wait_s: 0.0,
                            spawn: v3(&s.at),
                        },
                    );
                }
            }
        }
        for (head, car) in consists {
            sim.ut.world.form_consist(
                &format!("consist-{head}"),
                vec![head.clone(), car.clone()],
            );
        }
        sim.log("シナリオを読み込みました".to_string());
        Ok(sim)
    }

    pub fn log(&mut self, msg: String) {
        self.events.push((self.time_s, msg));
    }

    pub fn player_pos(&self) -> Vec3 {
        self.host
            .players
            .get(&self.player)
            .copied()
            .unwrap_or_else(|| v3(&self.sc.player_start))
    }

    pub fn service_now_s(&self) -> f64 {
        self.time_s * SERVICE_S_PER_REAL_S
    }

    fn spawn_vehicle(&mut self, id: &str, def_id: &str, pos: Vec3, yaw: f64) -> String {
        let state = VehicleState::new(id, def_id, pos, yaw);
        self.ut.world.spawn(state)
    }

    /// Autonomous road vehicles need a driver in seat 0: the
    /// adapter's road drives (like the Java edition's) stop when the
    /// driver leaves. The driver is a data-only rider id.
    fn add_driver(&mut self, uuid: &str) {
        if let Some(v) = self.ut.world.vehicles.get_mut(uuid) {
            if !v.riders.iter().any(|(_, s)| *s == 0) {
                v.riders.push((format!("driver:{uuid}"), 0));
            }
        }
    }

    fn remove_driver(&mut self, uuid: &str) {
        if let Some(v) = self.ut.world.vehicles.get_mut(uuid) {
            v.riders.retain(|(p, _)| p != &format!("driver:{uuid}"));
        }
    }

    pub fn parking_candidates(&self, from: Vec3) -> Vec<Vec3> {
        let mut spots = self.sc.parking_spots();
        spots.sort_by(|a, b| {
            a.distance(&from)
                .partial_cmp(&b.distance(&from))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        spots
    }

    fn start_drive(&mut self, uuid: &str, target: Vec3, parking: bool) -> bool {
        self.ut.start_road_drive(&self.host, uuid, target, parking)
    }

    /// Last-resort recovery for a vehicle wedged against others:
    /// ut-core's collision rule is positional (overlapped vehicles
    /// revert every move), so a nose-to-nose jam can never resolve
    /// by driving. Relocate the vehicle to the nearest free road
    /// cell — the same role as the Java edition's unstuck / burial
    /// recovery.
    fn recover_unstick(&mut self, uuid: &str) {
        let Some(pos) = self.ut.world.vehicles.get(uuid).map(|v| v.position) else {
            return;
        };
        let others: Vec<Vec3> = self
            .ut
            .world
            .vehicles
            .values()
            .filter(|v| v.uuid != uuid)
            .filter(|v| {
                self.ut
                    .world
                    .definitions
                    .get(&v.definition_id)
                    .map(|d| d.category == Category::Road)
                    .unwrap_or(false)
            })
            .map(|v| v.position)
            .collect();
        let mut cells: Vec<(i32, i32)> = self.sc.road_cells().into_iter().collect();
        cells.sort_by(|a, b| {
            let da = (a.0 as f64 - pos.x).hypot(a.1 as f64 - pos.z);
            let db = (b.0 as f64 - pos.x).hypot(b.1 as f64 - pos.z);
            da.partial_cmp(&db).unwrap_or(std::cmp::Ordering::Equal)
        });
        for (cx, cz) in cells {
            let c = Vec3::new(cx as f64 + 0.5, self.sc.ground_y, cz as f64 + 0.5);
            let d = horizontal(pos, c);
            if !(6.0..=40.0).contains(&d) {
                continue;
            }
            if others.iter().any(|o| horizontal(c, *o) < 8.0) {
                continue;
            }
            if let Some(v) = self.ut.world.vehicles.get_mut(uuid) {
                v.position = c;
                v.speed = 0.0;
                v.throttle = 0.0;
                v.brake = 0.0;
            }
            self.log(format!("{uuid}: 膠着を検知し、最寄りの空き路面へ復帰させました"));
            return;
        }
    }

    // -----------------------------------------------------------------
    // Main step
    // -----------------------------------------------------------------

    pub fn step(&mut self) {
        let dt = DT;
        self.pre_inputs(dt);
        self.ut.on_server_tick(&mut self.host, dt);
        self.post_steps(dt);
        self.manage_taxis(dt);
        self.manage_patrols();
        self.parking_brake();
        self.observe_trains();
        self.time_s += dt;
        self.ticks += 1;
    }

    /// Steering inputs for the ferry and the plane, written onto the
    /// vehicle states before the physics tick (the adapter integrates
    /// horizontal motion in `TransportWorld::tick`).
    fn pre_inputs(&mut self, dt: f64) {
        // Ferries: head for the current dock, dwell, shuttle back.
        let ferry_ids: Vec<String> = self.ferries.keys().cloned().collect();
        for uuid in ferry_ids {
            let (target, dwelling) = {
                let f = &self.ferries[&uuid];
                (f.route[f.idx], f.dwell_s > 0.0)
            };
            let Some(v) = self.ut.world.vehicles.get_mut(&uuid) else {
                continue;
            };
            if dwelling {
                v.throttle = 0.0;
                v.brake = 1.0;
            } else {
                // Gentle ship handling: ships brake slowly, so the
                // approach is throttled well out and the docking
                // check accepts a slow pass through the dock zone.
                let dist = steer_toward(v, target, dt, 30.0);
                if dist < 10.0 {
                    v.throttle = 0.0;
                    v.brake = 1.0;
                    if v.speed.abs() < 0.8 {
                        let f = self.ferries.get_mut(&uuid).unwrap();
                        f.dwell_s = 5.0;
                        f.idx = (f.idx + 1) % f.route.len();
                    }
                } else {
                    v.brake = 0.0;
                    v.throttle = if dist < 25.0 {
                        0.12
                    } else if dist < 50.0 {
                        0.25
                    } else {
                        0.4
                    };
                }
            }
            if dwelling {
                if let Some(f) = self.ferries.get_mut(&uuid) {
                    f.dwell_s -= dt;
                }
            }
        }
        // Plane: phase controller sets yaw/throttle/brake/elevator.
        let plane_ids: Vec<String> = self.planes.keys().cloned().collect();
        for uuid in plane_ids {
            let ground_y = self.sc.ground_y;
            let Some(v) = self.ut.world.vehicles.get_mut(&uuid) else {
                continue;
            };
            let p = self.planes.get_mut(&uuid).unwrap();
            match p.phase {
                PlanePhase::Roll => {
                    v.throttle = 1.0;
                    v.brake = 0.0;
                    p.elevator = 0.0;
                    v.yaw = turn_toward(v.yaw, 90.0, 15.0 * dt);
                    if v.speed >= p.model.takeoff_speed {
                        p.phase = PlanePhase::Climb;
                    }
                }
                PlanePhase::Climb => {
                    v.throttle = 1.0;
                    v.brake = 0.0;
                    p.elevator = 1.0;
                    if v.position.y >= ground_y + 24.0 {
                        p.phase = PlanePhase::Circuit;
                        p.wp_idx = 0;
                    }
                }
                PlanePhase::Circuit => {
                    let wp = PLANE_CIRCUIT[p.wp_idx];
                    let target = Vec3::new(wp.0, ground_y, wp.1);
                    let dist = steer_toward(v, target, dt, 28.0);
                    v.throttle = ((30.0 - v.speed) * 0.08).clamp(0.0, 1.0);
                    v.brake = 0.0;
                    p.elevator = ((ground_y + 26.0 - v.position.y) * 0.08).clamp(-0.6, 0.6);
                    if dist < 30.0 {
                        p.wp_idx += 1;
                        if p.wp_idx >= PLANE_CIRCUIT.len() {
                            p.phase = PlanePhase::Final;
                        }
                    }
                }
                PlanePhase::Final => {
                    let target = Vec3::new(40.0, ground_y, 95.0);
                    let dist = steer_toward(v, target, dt, 28.0);
                    let alt_target = ground_y + (dist / 160.0).clamp(0.0, 1.0) * 26.0;
                    p.elevator = ((alt_target - v.position.y) * 0.08).clamp(-0.5, 0.5);
                    v.throttle = if v.position.y > ground_y + 6.0 {
                        ((28.0 - v.speed) * 0.08).clamp(0.0, 1.0)
                    } else {
                        0.0
                    };
                    v.brake = if v.position.y <= ground_y + 6.0 && v.speed > 20.0 {
                        0.4
                    } else {
                        0.0
                    };
                    if !p.flight.airborne && v.position.y <= ground_y + 0.01 {
                        p.phase = PlanePhase::Landed;
                        p.wait_s = 0.0;
                    }
                }
                PlanePhase::Landed => {
                    v.throttle = 0.0;
                    v.brake = if v.speed.abs() > 0.3 { 1.0 } else { 0.0 };
                    p.elevator = 0.0;
                    p.wait_s += dt;
                    if p.wait_s >= 4.0 && v.speed.abs() <= 0.3 {
                        // Turnaround: back to the departure point for
                        // the next circuit (app-level repositioning).
                        v.position = p.spawn;
                        v.yaw = 90.0;
                        v.speed = 0.0;
                        p.phase = PlanePhase::Roll;
                        p.wp_idx = 0;
                    }
                }
            }
        }
    }

    /// Vertical channels (flight model, marine buoyancy) run after
    /// the horizontal integration, exactly as the core modules are
    /// designed to be driven.
    fn post_steps(&mut self, dt: f64) {
        let time = self.time_s;
        let ferry_ids: Vec<String> = self.ferries.keys().cloned().collect();
        for uuid in ferry_ids {
            let water_y = self.sc.water.as_ref().map(|w| w.surface_y).unwrap_or(62.0);
            let Some(v) = self.ut.world.vehicles.get_mut(&uuid) else {
                continue;
            };
            let def = self.ut.world.definitions.get(&v.definition_id).cloned();
            if let Some(def) = def {
                ut_core::marine::step(v, water_y, 0.5, def.height, def.max_speed, time);
            }
        }
        let plane_ids: Vec<String> = self.planes.keys().cloned().collect();
        for uuid in plane_ids {
            let ground_y = self.sc.ground_y;
            let Some(v) = self.ut.world.vehicles.get_mut(&uuid) else {
                continue;
            };
            let p = self.planes.get_mut(&uuid).unwrap();
            let elevator = p.elevator;
            p.model.step(v, &mut p.flight, elevator, ground_y, dt);
        }
    }

    // -----------------------------------------------------------------
    // Taxi session management (app glue around ut-core's TaxiService,
    // mirroring the Java edition's TaxiService wiring)
    // -----------------------------------------------------------------

    /// Parking brake: a road vehicle with no active drive is held
    /// stopped. The road follower can end a leg still carrying
    /// speed (its arrival check is positional); without this the
    /// vehicle would coast on drag alone for a long way.
    fn parking_brake(&mut self) {
        let uuids: Vec<String> = self.ut.world.vehicles.keys().cloned().collect();
        for uuid in uuids {
            if self.ut.road_drive_active(&uuid) {
                continue;
            }
            let is_road = self
                .ut
                .world
                .vehicles
                .get(&uuid)
                .and_then(|v| self.ut.world.definitions.get(&v.definition_id))
                .map(|d| d.category == Category::Road)
                .unwrap_or(false);
            if !is_road {
                continue;
            }
            if let Some(v) = self.ut.world.vehicles.get_mut(&uuid) {
                if v.speed.abs() > 0.05 {
                    v.throttle = 0.0;
                    v.brake = 1.0;
                } else if v.brake > 0.0 {
                    v.brake = 0.0;
                    v.throttle = 0.0;
                }
            }
        }
    }

    fn taxi_apply_action(&mut self, uuid: &str, action: TaxiAction) {
        match action {
            TaxiAction::DriveTo(target) => {
                let parking = matches!(
                    self.taxis.get(uuid).map(|t| t.svc.phase()),
                    Some(TaxiPhase::Returning)
                );
                self.ut.cancel_road_drive(uuid);
                if self.start_drive(uuid, target, parking) {
                    let pos = self.ut.world.vehicles.get(uuid).map(|v| v.position);
                    if let Some(rt) = self.taxis.get_mut(uuid) {
                        rt.leg_target = Some(target);
                        rt.retries = 0;
                        rt.redrive_to = None;
                        if let Some(pos) = pos {
                            rt.watch_pos = pos;
                            rt.watch_s = self.time_s;
                            rt.leg_start = pos;
                        }
                    }
                }
            }
            TaxiAction::Release => {
                self.ut.cancel_road_drive(uuid);
                if let Some(rt) = self.taxis.get_mut(uuid) {
                    rt.leg_target = None;
                }
            }
            TaxiAction::None => {}
        }
    }

    fn manage_taxis(&mut self, dt: f64) {
        let ids: Vec<String> = self.taxis.keys().cloned().collect();
        for uuid in ids {
            // Waiting timeout lives in TaxiService::tick.
            let pos = self.ut.world.vehicles.get(&uuid).map(|v| v.position);
            let Some(pos) = pos else { continue };
            let candidates = self.parking_candidates(pos);
            let action = match self.taxis.get_mut(&uuid) {
                Some(rt) => rt.svc.tick(dt, &candidates),
                None => TaxiAction::None,
            };
            if action != TaxiAction::None {
                if let Some(rt) = self.taxis.get(&uuid) {
                    if rt.svc.phase() == TaxiPhase::Returning {
                        self.log(format!("{uuid}: 待ち時間切れのため帰投します"));
                    }
                }
                self.taxi_apply_action(&uuid, action);
            }
            // Re-drive a leg whose drive ended away from its target
            // (overshoot, or a deadlock broken by the watchdog), once
            // the vehicle has settled.
            let speed = self
                .ut
                .world
                .vehicles
                .get(&uuid)
                .map(|v| v.speed)
                .unwrap_or(0.0);
            let redrive = self.taxis.get(&uuid).and_then(|t| t.redrive_to);
            if let Some(target) = redrive {
                if !self.ut.road_drive_active(&uuid) && speed.abs() < 0.05 {
                    let parking = self.taxi_phase(&uuid) == Some(TaxiPhase::Returning);
                    if self.start_drive(&uuid, target, parking) {
                        if let Some(rt) = self.taxis.get_mut(&uuid) {
                            rt.redrive_to = None;
                            rt.watch_pos = pos;
                            rt.watch_s = self.time_s;
                            rt.leg_start = pos;
                        }
                    }
                }
            }
            // Watchdog: an active drive making no progress is
            // deadlocked (e.g. head-on at a junction). Cancel it; the
            // re-drive above retries once the vehicle settles.
            if self.ut.road_drive_active(&uuid) {
                let (wp, ws) = self
                    .taxis
                    .get(&uuid)
                    .map(|t| (t.watch_pos, t.watch_s))
                    .unwrap_or((pos, self.time_s));
                if pos.distance(&wp) > 1.0 {
                    if let Some(rt) = self.taxis.get_mut(&uuid) {
                        rt.watch_pos = pos;
                        rt.watch_s = self.time_s;
                    }
                } else if self.time_s - ws > 8.0 {
                    self.ut.cancel_road_drive(&uuid);
                    let jam = {
                        let rt = self.taxis.get_mut(&uuid).unwrap();
                        rt.redrive_to = rt.leg_target;
                        rt.watch_s = self.time_s;
                        rt.jam_count += 1;
                        rt.jam_count >= 2
                    };
                    if jam {
                        self.recover_unstick(&uuid);
                        if let Some(rt) = self.taxis.get_mut(&uuid) {
                            rt.jam_count = 0;
                        }
                    }
                    self.log(format!("{uuid}: 進路が塞がれているため経路を組み直します"));
                }
            }
            // Leg completion: the adapter drive was active, now isn't.
            let active = self.ut.road_drive_active(&uuid);
            let was = self.taxis.get(&uuid).map(|t| t.was_active).unwrap_or(false);
            if was && !active {
                let phase = self.taxis.get(&uuid).map(|t| t.svc.phase());
                let target = self.taxis.get(&uuid).and_then(|t| t.leg_target);
                let arrived = target
                    .map(|t| horizontal(pos, t) <= 3.5)
                    .unwrap_or(true);
                match phase {
                    Some(p) => {
                        let mut proceed = arrived;
                        if !arrived {
                            let retries =
                                self.taxis.get(&uuid).map(|t| t.retries).unwrap_or(0);
                            if retries < 4 {
                                let jam = {
                                    let rt = self.taxis.get_mut(&uuid).unwrap();
                                    rt.retries += 1;
                                    rt.redrive_to = target;
                                    if horizontal(pos, rt.leg_start) < 3.0 {
                                        rt.jam_count += 1;
                                    } else {
                                        rt.jam_count = 0;
                                    }
                                    rt.jam_count >= 2
                                };
                                if jam {
                                    self.recover_unstick(&uuid);
                                    if let Some(rt) = self.taxis.get_mut(&uuid) {
                                        rt.jam_count = 0;
                                    }
                                }
                                self.log(format!("{uuid}: 目標付近に寄せ直します"));
                                proceed = false;
                            } else if p == TaxiPhase::Returning {
                                let a = self
                                    .taxis
                                    .get_mut(&uuid)
                                    .unwrap()
                                    .svc
                                    .on_return_failed();
                                self.log(format!("{uuid}: 帰投に失敗、その場で待機します"));
                                self.taxi_apply_action(&uuid, a);
                                proceed = false;
                            } else {
                                self.log(format!(
                                    "{uuid}: 経路を完走できませんでしたが到着として扱います"
                                ));
                                proceed = true;
                            }
                        }
                        if proceed {
                            let candidates = self.parking_candidates(pos);
                            let a = self
                                .taxis
                                .get_mut(&uuid)
                                .unwrap()
                                .svc
                                .on_arrived(&candidates);
                            match p {
                                TaxiPhase::ToPickup => {
                                    self.log(format!("{uuid}: 迎車に到着しました（乗車待ち）"));
                                }
                                TaxiPhase::ToDestination => {
                                    // The passenger gets out here.
                                    if self.remove_player_rider(&uuid) {
                                        self.log("乗客が降車しました".to_string());
                                    }
                                    self.log(format!("{uuid}: 行き先に到着、帰投します"));
                                }
                                TaxiPhase::Returning => {
                                    self.log(format!("{uuid}: 駐車スポットに帰投しました"));
                                }
                                _ => {}
                            }
                            self.taxi_apply_action(&uuid, a);
                        }
                    }
                    None => {}
                }
            }
            if let Some(rt) = self.taxis.get_mut(&uuid) {
                rt.was_active = self.ut.road_drive_active(&uuid);
            }
        }
    }

    /// Dispatch the nearest available taxi to the player. Returns a
    /// human-readable result.
    pub fn dispatch_taxi(&mut self) -> Result<String, String> {
        let player = self.player.clone();
        let ppos = self.player_pos();
        let mut best: Option<(String, f64)> = None;
        for (uuid, rt) in &self.taxis {
            if matches!(rt.svc.phase(), TaxiPhase::Idle | TaxiPhase::Returning) {
                if let Some(v) = self.ut.world.vehicles.get(uuid) {
                    let d = v.position.distance(&ppos);
                    if best.as_ref().map(|(_, bd)| d < *bd).unwrap_or(true) {
                        best = Some((uuid.clone(), d));
                    }
                }
            }
        }
        let Some((uuid, _)) = best else {
            return Err("空きタクシーがありません".to_string());
        };
        let action = self
            .taxis
            .get_mut(&uuid)
            .unwrap()
            .svc
            .dispatch(&player, ppos);
        if action == TaxiAction::None {
            return Err(format!("{uuid} は配車できませんでした"));
        }
        self.log(format!("{uuid}: {} の迎車に出発しました", player));
        self.taxi_apply_action(&uuid, action);
        Ok(format!("{uuid} を配車しました"))
    }

    pub fn taxi_phase(&self, uuid: &str) -> Option<TaxiPhase> {
        self.taxis.get(uuid).map(|t| t.svc.phase())
    }

    pub fn taxi_waiting_for_player(&self) -> Option<String> {
        self.taxis
            .iter()
            .find(|(_, rt)| {
                rt.svc.phase() == TaxiPhase::Waiting
                    && rt.svc.requester() == Some(self.player.as_str())
            })
            .map(|(uuid, _)| uuid.clone())
    }

    /// Board the waiting taxi and depart to the scenario destination.
    pub fn board_taxi(&mut self, uuid: &str) -> Result<String, String> {
        let dest = v3(&self.sc.taxi_destination);
        // Passenger seat: seat 0 is the (data-only) driver.
        self.add_rider(uuid, 1)?;
        let action = self
            .taxis
            .get_mut(uuid)
            .ok_or("タクシーではありません")?
            .svc
            .on_boarded(dest);
        if action == TaxiAction::None {
            self.remove_player_rider(uuid);
            return Err("そのタクシーには今乗れません".to_string());
        }
        self.log(format!("{uuid}: 乗車しました。行き先へ出発します"));
        self.taxi_apply_action(uuid, action);
        Ok(format!("{uuid} に乗車しました"))
    }

    // -----------------------------------------------------------------
    // Patrols
    // -----------------------------------------------------------------

    /// Start a patrol drive, remembering where the leg began (jam
    /// detection compares the leg's end position with its start).
    fn patrol_drive(&mut self, uuid: &str, target: Vec3, parking: bool) {
        if let Some(pos) = self.ut.world.vehicles.get(uuid).map(|v| v.position) {
            if let Some(p) = self.patrols.get_mut(uuid) {
                p.leg_start = pos;
            }
        }
        self.start_drive(uuid, target, parking);
    }

    fn manage_patrols(&mut self) {
        let ids: Vec<String> = self.patrols.keys().cloned().collect();
        for uuid in ids {
            // Watchdog: cancel a drive that has made no progress for
            // 8 s (deadlocked against another vehicle); the logic
            // below restarts it towards the same target.
            let pos0 = self.ut.world.vehicles.get(&uuid).map(|v| v.position);
            if let Some(pos0) = pos0 {
                if self.ut.road_drive_active(&uuid) {
                    let (wp, ws) = self
                        .patrols
                        .get(&uuid)
                        .map(|p| (p.watch_pos, p.watch_s))
                        .unwrap_or((pos0, self.time_s));
                    if pos0.distance(&wp) > 1.0 {
                        if let Some(p) = self.patrols.get_mut(&uuid) {
                            p.watch_pos = pos0;
                            p.watch_s = self.time_s;
                        }
                    } else if self.time_s - ws > 8.0 {
                        self.ut.cancel_road_drive(&uuid);
                        let jam = {
                            let p = self.patrols.get_mut(&uuid).unwrap();
                            p.was_active = false;
                            p.watch_s = self.time_s;
                            p.jam_count += 1;
                            p.jam_count >= 2
                        };
                        if jam {
                            self.recover_unstick(&uuid);
                            if let Some(p) = self.patrols.get_mut(&uuid) {
                                p.jam_count = 0;
                            }
                        }
                        self.log(format!("{uuid}: 進路が塞がれているため経路を組み直します"));
                    }
                } else if let Some(p) = self.patrols.get_mut(&uuid) {
                    p.watch_pos = pos0;
                    p.watch_s = self.time_s;
                }
            }
            let active = self.ut.road_drive_active(&uuid);
            let (was, charging) = self
                .patrols
                .get(&uuid)
                .map(|p| (p.was_active, p.charging))
                .unwrap_or((false, false));
            let finished = was && !active;
            let energy = self
                .ut
                .world
                .vehicles
                .get(&uuid)
                .map(|v| v.energy)
                .unwrap_or(1.0);
            if charging {
                if energy >= 0.95 {
                    self.patrols.get_mut(&uuid).unwrap().charging = false;
                    let target = self.patrols.get(&uuid).map(|p| p.points[p.idx]);
                    if let Some(target) = target {
                        self.log(format!("{uuid}: 充電が完了し、巡回に戻ります"));
                        self.patrol_drive(&uuid, target, false);
                    }
                } else if !active {
                    // Verify the vehicle is actually standing at a
                    // spot; a drive that ended elsewhere (overshoot)
                    // is re-issued, paced.
                    let pos = self.ut.world.vehicles.get(&uuid).map(|v| v.position);
                    if let Some(pos) = pos {
                        let nearest = self.parking_candidates(pos).first().copied();
                        let at_spot =
                            nearest.map(|s| horizontal(pos, s) <= 3.5).unwrap_or(false);
                        let last_try =
                            self.patrols.get(&uuid).map(|p| p.last_try_s).unwrap_or(0.0);
                        if !at_spot && self.time_s - last_try > 3.0 {
                            if let Some(p) = self.patrols.get_mut(&uuid) {
                                p.last_try_s = self.time_s;
                            }
                            if let Some(spot) = nearest {
                                self.patrol_drive(&uuid, spot, true);
                            }
                        }
                    }
                }
                // Otherwise: standing on the lot, charging.
            } else {
                if finished {
                    // A leg that ended where it started was a jam,
                    // not an arrival: retry the same point, and
                    // escalate to recovery after two jams.
                    let pos = self.ut.world.vehicles.get(&uuid).map(|v| v.position);
                    let mut advance = true;
                    if let Some(pos) = pos {
                        let jam = {
                            let p = self.patrols.get_mut(&uuid).unwrap();
                            if horizontal(pos, p.leg_start) < 3.0 {
                                p.jam_count += 1;
                            } else {
                                p.jam_count = 0;
                            }
                            if p.jam_count >= 2 {
                                advance = false;
                                true
                            } else {
                                false
                            }
                        };
                        if jam {
                            self.recover_unstick(&uuid);
                            if let Some(p) = self.patrols.get_mut(&uuid) {
                                p.jam_count = 0;
                            }
                        }
                    }
                    if advance {
                        let p = self.patrols.get_mut(&uuid).unwrap();
                        p.idx = (p.idx + 1) % p.points.len();
                    }
                }
                if !active {
                    if energy < 0.2 {
                        self.patrols.get_mut(&uuid).unwrap().charging = true;
                        let pos = self.ut.world.vehicles.get(&uuid).map(|v| v.position);
                        if let Some(pos) = pos {
                            let spot = self.parking_candidates(pos).first().copied();
                            if let Some(spot) = spot {
                                self.log(format!("{uuid}: バッテリー残量低下、充電に向かいます"));
                                self.patrol_drive(&uuid, spot, true);
                            }
                        }
                    } else {
                        let target = self.patrols.get(&uuid).map(|p| p.points[p.idx]);
                        if let Some(target) = target {
                            self.patrol_drive(&uuid, target, false);
                        }
                    }
                }
            }
            if let Some(p) = self.patrols.get_mut(&uuid) {
                p.was_active = self.ut.road_drive_active(&uuid);
            }
        }
    }

    // -----------------------------------------------------------------
    // Trains: dwell events + arc coverage (for boards and the demo)
    // -----------------------------------------------------------------

    fn observe_trains(&mut self) {
        let line = self.ut.line(&self.sc.rail_line.id).cloned();
        for uuid in self.rail_vehicles.clone() {
            let Some(ap) = self.ut.autopilot_of(&uuid) else {
                continue;
            };
            let arc = ap.arc();
            if arc < self.train_arc_min {
                self.train_arc_min = arc;
            }
            if arc > self.train_arc_max {
                self.train_arc_max = arc;
            }
            let dwelling = ap.is_dwelling();
            let was = self.train_was_dwelling.insert(uuid.clone(), dwelling).unwrap_or(false);
            if dwelling && !was {
                let stop = ap.target_stop();
                if !self.train_dwell_stops.contains(&stop) {
                    self.train_dwell_stops.push(stop);
                }
                if let Some(line) = &line {
                    if let Some(s) = line.stops().get(stop) {
                        self.log(format!("{uuid}: {} に到着しました", s.name));
                    }
                }
            }
        }
    }

    // -----------------------------------------------------------------
    // Signals and boards (display helpers over ut-core)
    // -----------------------------------------------------------------

    pub fn blocks(&self) -> Vec<Block> {
        let line = self.ut.line(&self.sc.rail_line.id);
        match line {
            Some(line) => signal::uniform_blocks("sig", line.length(), 60.0),
            None => Vec::new(),
        }
    }

    pub fn signal_aspects(&self) -> (Vec<bool>, Vec<Aspect>) {
        let blocks = self.blocks();
        let arcs: Vec<f64> = self
            .rail_vehicles
            .iter()
            .filter_map(|u| self.ut.autopilot_of(u))
            .map(|ap| ap.arc())
            .collect();
        let occ = signal::occupancy(&blocks, &arcs);
        let aspects = (0..blocks.len()).map(|i| signal::aspect_for(i, &occ)).collect();
        (occ, aspects)
    }

    pub fn board_lines(&self, stop_index: usize) -> Vec<String> {
        self.ut.departure_board_lines(
            &self.sc.rail_line.id,
            stop_index,
            self.service_now_s(),
        )
    }

    // -----------------------------------------------------------------
    // Player riding
    // -----------------------------------------------------------------

    pub fn riding_vehicle(&self) -> Option<String> {
        self.ut
            .world
            .vehicles
            .values()
            .find(|v| v.riders.iter().any(|(p, _)| p == &self.player))
            .map(|v| v.uuid.clone())
    }

    fn add_rider(&mut self, uuid: &str, seat: usize) -> Result<(), String> {
        let def = self
            .ut
            .world
            .vehicles
            .get(uuid)
            .and_then(|v| self.ut.world.definitions.get(&v.definition_id).cloned())
            .ok_or("車両が見つかりません")?;
        if seat >= def.seats.len() {
            return Err("空いている座席がありません".to_string());
        }
        let player = self.player.clone();
        let v = self.ut.world.vehicles.get_mut(uuid).unwrap();
        if v.riders.iter().any(|(p, _)| p == &player) {
            return Err("すでに乗車しています".to_string());
        }
        if v.riders.iter().any(|(_, s)| *s == seat) {
            return Err("その座席は使われています".to_string());
        }
        v.riders.push((player, seat));
        Ok(())
    }

    fn remove_player_rider(&mut self, uuid: &str) -> bool {
        let player = self.player.clone();
        if let Some(v) = self.ut.world.vehicles.get_mut(uuid) {
            let before = v.riders.len();
            v.riders.retain(|(p, _)| p != &player);
            return v.riders.len() != before;
        }
        false
    }

    /// Board the nearest vehicle (or the waiting taxi, which departs
    /// at once). Used by the interactive `board` command.
    pub fn board_nearest(&mut self) -> Result<String, String> {
        if self.riding_vehicle().is_some() {
            return Err("すでに乗車しています（alight で降りられます）".to_string());
        }
        if let Some(uuid) = self.taxi_waiting_for_player() {
            return self.board_taxi(&uuid);
        }
        let ppos = self.player_pos();
        let mut best: Option<(String, f64)> = None;
        for v in self.ut.world.vehicles.values() {
            let d = v.position.distance(&ppos);
            if d <= 8.0 && best.as_ref().map(|(_, bd)| d < *bd).unwrap_or(true) {
                best = Some((v.uuid.clone(), d));
            }
        }
        let Some((uuid, _)) = best else {
            return Err("近くに乗れる車両がありません".to_string());
        };
        // Seat 0 may hold a data-only driver on autonomous vehicles.
        let seat = {
            let v = self.ut.world.vehicles.get(&uuid).unwrap();
            if v.riders.iter().any(|(_, s)| *s == 0) {
                1
            } else {
                0
            }
        };
        self.add_rider(&uuid, seat)?;
        Ok(format!("{uuid} に乗車しました"))
    }

    pub fn alight(&mut self) -> Result<String, String> {
        let Some(uuid) = self.riding_vehicle() else {
            return Err("乗車していません".to_string());
        };
        self.remove_player_rider(&uuid);
        // Stepping out of a moving taxi ends the ride: it returns.
        if self.taxi_phase(&uuid) == Some(TaxiPhase::ToDestination) {
            let pos = self.ut.world.vehicles.get(&uuid).map(|v| v.position).unwrap();
            let candidates = self.parking_candidates(pos);
            let a = self.taxis.get_mut(&uuid).unwrap().svc.on_disembarked(&candidates);
            self.log(format!("{uuid}: 途中降車のため帰投します"));
            self.taxi_apply_action(&uuid, a);
        }
        Ok(format!("{uuid} から降車しました"))
    }

    // -----------------------------------------------------------------
    // Interactive spawn / drive / remove
    // -----------------------------------------------------------------

    pub fn spawn_cmd(&mut self, def_id: &str, at: Option<Vec3>) -> Result<String, String> {
        let def = self
            .ut
            .world
            .definitions
            .get(def_id)
            .cloned()
            .ok_or_else(|| format!("定義がありません: {def_id}"))?;
        self.spawn_counter += 1;
        let short = def_id.rsplit(':').next().unwrap_or(def_id);
        let uuid = format!("{short}-{}", self.spawn_counter);
        let pos = at.unwrap_or_else(|| self.player_pos());
        match def.category {
            Category::Rail => {
                let line = self.ut.line(&self.sc.rail_line.id).cloned().unwrap();
                let arc = line.arc_of(pos);
                let snapped = line.position_at(arc);
                self.spawn_vehicle(&uuid, def_id, snapped, 0.0);
                let lid = self.sc.rail_line.id.clone();
                self.ut.toggle_autopilot_on(&uuid, &lid);
                self.rail_vehicles.push(uuid.clone());
                self.log(format!("{uuid} ({def_id}) を線路上にスポーンし自動運転を開始"));
            }
            Category::Road => {
                self.spawn_vehicle(&uuid, def_id, pos, 0.0);
                self.add_driver(&uuid);
                self.log(format!("{uuid} ({def_id}) をスポーン"));
            }
            _ => {
                self.spawn_vehicle(&uuid, def_id, pos, 0.0);
                self.log(format!("{uuid} ({def_id}) をスポーン"));
            }
        }
        Ok(uuid)
    }

    pub fn drive_cmd(&mut self, uuid: &str, target: Vec3) -> Result<String, String> {
        if !self.ut.world.vehicles.contains_key(uuid) {
            return Err("車両が見つかりません".to_string());
        }
        self.add_driver(uuid);
        if self.start_drive(uuid, target, false) {
            Ok(format!("{uuid} の自動運転を開始しました"))
        } else {
            Err("その車両は道路車両ではありません".to_string())
        }
    }

    pub fn remove_cmd(&mut self, uuid: &str) -> Result<String, String> {
        if self.ut.world.remove(uuid).is_none() {
            return Err("車両が見つかりません".to_string());
        }
        self.taxis.remove(uuid);
        self.patrols.remove(uuid);
        self.ferries.remove(uuid);
        self.planes.remove(uuid);
        self.rail_vehicles.retain(|u| u != uuid);
        self.remove_driver(uuid);
        self.log(format!("{uuid} を削除しました"));
        Ok(format!("{uuid} を削除しました"))
    }

    pub fn vehicle_state_label(&self, uuid: &str) -> String {
        if let Some(ap) = self.ut.autopilot_of(uuid) {
            if ap.is_dwelling() {
                return "停車中".to_string();
            }
            if ap.is_depart_held() {
                return "発車待ち".to_string();
            }
            return "自動運転".to_string();
        }
        if let Some(rt) = self.taxis.get(uuid) {
            return match rt.svc.phase() {
                TaxiPhase::Idle => "待機中".to_string(),
                TaxiPhase::ToPickup => "迎車中".to_string(),
                TaxiPhase::Waiting => "乗車待ち".to_string(),
                TaxiPhase::ToDestination => "実車".to_string(),
                TaxiPhase::Returning => "帰投中".to_string(),
            };
        }
        if self.ut.road_drive_active(uuid) {
            return "自動運転（道路）".to_string();
        }
        if self.planes.contains_key(uuid) {
            return "飛行".to_string();
        }
        if self.ferries.contains_key(uuid) {
            return "航行".to_string();
        }
        "停止".to_string()
    }
}

/// Horizontal (xz) distance.
pub fn horizontal(a: Vec3, b: Vec3) -> f64 {
    ((a.x - b.x).powi(2) + (a.z - b.z).powi(2)).sqrt()
}

/// Yaw (ut-core convention, degrees) of the heading from one point to
/// another.
pub fn heading_yaw(from: Vec3, to: Vec3) -> f64 {
    (to.x - from.x).atan2(to.z - from.z).to_degrees()
}

/// Turn `yaw` towards `target` by at most `max_step` degrees,
/// handling the ±180 wrap.
pub fn turn_toward(yaw: f64, target: f64, max_step: f64) -> f64 {
    let mut diff = (target - yaw) % 360.0;
    if diff > 180.0 {
        diff -= 360.0;
    }
    if diff < -180.0 {
        diff += 360.0;
    }
    let step = diff.clamp(-max_step, max_step);
    let mut out = (yaw + step) % 360.0;
    if out < 0.0 {
        out += 360.0;
    }
    out
}

/// Steer a vehicle towards `target`: sets its yaw (rate-limited) and
/// returns the horizontal distance remaining.
pub fn steer_toward(v: &mut VehicleState, target: Vec3, dt: f64, turn_rate_deg_s: f64) -> f64 {
    let dist = horizontal(v.position, target);
    if dist > 0.01 {
        let desired = heading_yaw(v.position, target);
        v.yaw = turn_toward(v.yaw, desired, turn_rate_deg_s * dt);
    }
    dist
}
