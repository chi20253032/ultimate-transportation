//! Terminal rendering: a top-down ASCII map of the scenario world
//! (also emitted as PPM frames for visual verification), plus the
//! dashboard text (signals, departure boards, vehicle list, event
//! log) shown under the map in interactive mode.

use crate::scenario::Scenario;
use crate::sim::Sim;
use ut_core::signal::Aspect;

pub struct MapGrid {
    pub cols: usize,
    pub rows: usize,
    x0: f64,
    z0: f64,
    cell_w: f64,
    cell_h: f64,
    base: Vec<char>,
}

impl MapGrid {
    pub fn new(sc: &Scenario, cols: usize, rows: usize) -> MapGrid {
        let (x0, z0, x1, z1) = sc.bounds();
        let cell_w = (x1 - x0) / cols as f64;
        let cell_h = (z1 - z0) / rows as f64;
        let mut base = vec![' '; cols * rows];
        let mut grid = MapGrid { cols, rows, x0, z0, cell_w, cell_h, base: Vec::new() };
        // Water band.
        if let Some(w) = &sc.water {
            for r in 0..rows {
                for c in 0..cols {
                    let (_, z) = grid.cell_center(c, r);
                    if z >= w.z_from {
                        base[r * cols + c] = '~';
                    }
                }
            }
        }
        // Roads, parking, chargers.
        for (x, z) in sc.road_cells() {
            grid.set(&mut base, x as f64, z as f64, '#');
        }
        for (x, z) in sc.parking_cells() {
            grid.set(&mut base, x as f64, z as f64, 'P');
        }
        for (x, z) in sc.charger_cells() {
            grid.set(&mut base, x as f64, z as f64, 'C');
        }
        // Rail line: walk the arc and stamp the polyline.
        let line = sc.route_line();
        let mut s = 0.0;
        while s <= line.length() {
            let p = line.position_at(s);
            grid.set(&mut base, p.x, p.z, '=');
            s += 1.0;
        }
        for stop in line.stops() {
            let p = line.position_at(stop.arc_m);
            grid.set(&mut base, p.x, p.z, 'S');
        }
        grid.base = base;
        grid
    }

    fn cell_center(&self, c: usize, r: usize) -> (f64, f64) {
        (
            self.x0 + (c as f64 + 0.5) * self.cell_w,
            self.z0 + (r as f64 + 0.5) * self.cell_h,
        )
    }

    fn cell_of(&self, x: f64, z: f64) -> Option<(usize, usize)> {
        let c = ((x - self.x0) / self.cell_w).floor() as i32;
        let r = ((z - self.z0) / self.cell_h).floor() as i32;
        if c < 0 || r < 0 || c >= self.cols as i32 || r >= self.rows as i32 {
            None
        } else {
            Some((c as usize, r as usize))
        }
    }

    fn set(&self, cells: &mut [char], x: f64, z: f64, ch: char) {
        if let Some((c, r)) = self.cell_of(x, z) {
            cells[r * self.cols + c] = ch;
        }
    }

    /// Render the current world state to text rows.
    pub fn render(&self, sim: &Sim) -> Vec<String> {
        let mut cells = self.base.clone();
        // Vehicles (sorted for a stable stamp order).
        let mut vehicles: Vec<_> = sim.ut.world.vehicles.values().collect();
        vehicles.sort_by(|a, b| a.uuid.cmp(&b.uuid));
        for v in vehicles {
            let def = sim.ut.world.definitions.get(&v.definition_id);
            let ch = vehicle_char(&v.definition_id, def.map(|d| d.category), v.consist_index > 0);
            self.set(&mut cells, v.position.x, v.position.z, ch);
        }
        // The player avatar stamps last (on top).
        let p = sim.player_pos();
        self.set(&mut cells, p.x, p.z, '@');
        (0..self.rows)
            .map(|r| cells[r * self.cols..(r + 1) * self.cols].iter().collect())
            .collect()
    }

    /// Write one frame as a binary PPM (P6), each cell scaled up.
    pub fn write_ppm(&self, sim: &Sim, path: &std::path::Path) -> std::io::Result<()> {
        let rows = self.render(sim);
        let (sx, sy) = (6usize, 12usize);
        let (w, h) = (self.cols * sx, self.rows * sy);
        let mut out = format!("P6\n{w} {h}\n255\n").into_bytes();
        for row in &rows {
            for _ in 0..sy {
                for ch in row.chars() {
                    let (r, g, b) = palette(ch);
                    for _ in 0..sx {
                        out.extend_from_slice(&[r, g, b]);
                    }
                }
            }
        }
        std::fs::write(path, out)
    }
}

fn vehicle_char(def_id: &str, category: Option<ut_core::vehicle::Category>, follower: bool) -> char {
    use ut_core::vehicle::Category::*;
    match category {
        Some(Rail) => {
            if follower {
                't'
            } else {
                'T'
            }
        }
        Some(Road) => {
            if def_id.contains("taxi") {
                'X'
            } else if def_id.contains("bus") {
                'B'
            } else if def_id.contains("truck") {
                'k'
            } else {
                'c'
            }
        }
        Some(Air) => 'A',
        Some(Water) => 'F',
        None => '?',
    }
}

fn palette(ch: char) -> (u8, u8, u8) {
    match ch {
        '~' => (40, 90, 180),
        '#' => (90, 90, 90),
        'P' => (70, 130, 200),
        'C' => (240, 200, 40),
        '=' => (150, 150, 150),
        'S' => (255, 140, 0),
        'T' => (230, 60, 60),
        't' => (230, 140, 140),
        'X' => (255, 215, 0),
        'c' => (80, 200, 120),
        'B' => (60, 180, 220),
        'k' => (180, 120, 60),
        'F' => (240, 240, 240),
        'A' => (255, 80, 200),
        '@' => (255, 255, 255),
        _ => (24, 24, 32),
    }
}

/// The full interactive dashboard as one string (the caller prints
/// it with a clear-screen prefix).
pub fn dashboard(sim: &Sim, grid: &MapGrid, speed_mult: f64, paused: bool) -> String {
    let mut out = String::new();
    let sim_t = sim.time_s as u64;
    let svc = sim.service_now_s() as u64;
    out.push_str(&format!(
        "=== ULTIMATE TRANSPORTATION standalone — {} ===  sim {:02}:{:02}:{:02}  service {:02}:{:02}  speed x{} {}\n",
        sim.sc.name,
        sim_t / 3600,
        (sim_t / 60) % 60,
        sim_t % 60,
        (svc / 3600) % 24,
        (svc / 60) % 60,
        trim_f(speed_mult),
        if paused { "[PAUSED]" } else { "" },
    ));
    for row in grid.render(sim) {
        out.push_str(&row);
        out.push('\n');
    }
    // Signals.
    let (occ, aspects) = sim.signal_aspects();
    let mut sig = String::from("信号: ");
    for (i, a) in aspects.iter().enumerate() {
        let c = match a {
            Aspect::Green => 'G',
            Aspect::Yellow => 'Y',
            Aspect::Red => 'R',
        };
        sig.push_str(&format!("[{}{}]", c, if occ[i] { "*" } else { "" }));
    }
    out.push_str(&sig);
    out.push('\n');
    // Departure boards (one compact line per stop).
    let line = sim.ut.line(&sim.sc.rail_line.id).cloned();
    if let Some(line) = line {
        for (i, stop) in line.stops().iter().enumerate() {
            let lines = sim.board_lines(i);
            let status = lines.last().cloned().unwrap_or_default();
            let row = lines.first().cloned().unwrap_or_default();
            out.push_str(&format!("発車標 {}: {} | {}\n", stop.name, row, status));
        }
    }
    // Vehicles.
    out.push_str("車両:\n");
    let mut vehicles: Vec<_> = sim.ut.world.vehicles.values().collect();
    vehicles.sort_by(|a, b| a.uuid.cmp(&b.uuid));
    for v in vehicles {
        out.push_str(&format!(
            "  {:12} {:24} ({:6.1},{:6.1}) {:5.1} m/s  {}  E{}%\n",
            v.uuid,
            v.definition_id,
            v.position.x,
            v.position.z,
            v.speed,
            sim.vehicle_state_label(&v.uuid),
            (v.energy * 100.0).round() as i32,
        ));
    }
    // Recent events.
    out.push_str("イベント:\n");
    for (t, msg) in sim.events.iter().rev().take(6).rev() {
        out.push_str(&format!("  [{:7.1}s] {}\n", t, msg));
    }
    out.push_str("コマンド: taxi / board / alight / spawn <def> [x z] / drive <id> <x> <z> / list / remove <id> / sns post <text> / sns list / speed <n> / pause / resume / quit\n");
    out
}

fn trim_f(x: f64) -> String {
    if (x.fract()).abs() < 1e-9 {
        format!("{}", x as i64)
    } else {
        format!("{x}")
    }
}
