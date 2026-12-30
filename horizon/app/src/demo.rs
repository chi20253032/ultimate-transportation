//! Scripted verification run (`--demo`): fixed-tick execution with
//! scripted events (SNS posts, a taxi dispatch, boarding), a printed
//! transcript, per-requirement assertions and a final summary.
//! Exit code 0 means every assertion passed.

use crate::sim::{horizontal, Sim, DT};
use crate::ui::MapGrid;
use std::path::PathBuf;
use ut_core::taxi::TaxiPhase;

const TOTAL_TICKS: u64 = 2600; // 130 s of simulation

pub fn run_demo(mut sim: Sim, frames_dir: Option<PathBuf>) -> i32 {
    let grid = MapGrid::new(&sim.sc, 100, 32);
    if let Some(dir) = &frames_dir {
        let _ = std::fs::create_dir_all(dir);
    }
    println!("=== UT standalone demo: {} ===", sim.sc.name);
    println!("ticks: {} (dt {} s)", TOTAL_TICKS, DT);

    let mut printed_events = 0usize;
    let mut taxi_phases: Vec<TaxiPhase> = Vec::new();
    let mut board_dwelling_seen = false;
    let mut signal_red_seen = false;
    let mut patrol_reached: Vec<bool> = vec![false; 4];
    let mut ferry_x_min = f64::MAX;
    let mut ferry_x_max = f64::MIN;
    let mut board_at: Option<u64> = None;
    let mut taxi_done = false;

    let patrol_points: Vec<(f64, f64)> =
        vec![(180.0, 40.0), (180.0, 80.0), (20.0, 80.0), (20.0, 40.0)];

    for tick in 0..TOTAL_TICKS {
        // Scripted events.
        match tick {
            100 => {
                let _ = sim.sns.post("alice", "Alice", "始発の様子を見ています", 0);
                sim.log("SNS: alice が投稿しました".to_string());
            }
            200 => {
                let _ = sim.sns.post("bob", "Bob", "タクシーを呼んでみます", 0);
                sim.log("SNS: bob が投稿しました".to_string());
                match sim.dispatch_taxi() {
                    Ok(m) => sim.log(format!("配車: {m}")),
                    Err(e) => sim.log(format!("配車失敗: {e}")),
                }
            }
            _ => {}
        }
        // Board 1 s after the taxi starts waiting for the player.
        if board_at.is_none() {
            if let Some(uuid) = sim.taxi_waiting_for_player() {
                let _ = uuid;
                board_at = Some(tick + 20);
            }
        }
        if board_at == Some(tick) {
            if let Some(uuid) = sim.taxi_waiting_for_player() {
                match sim.board_taxi(&uuid) {
                    Ok(m) => sim.log(m),
                    Err(e) => sim.log(format!("乗車失敗: {e}")),
                }
            }
        }

        sim.step();

        // Observations.
        if let Some(phase) = sim.taxi_phase("taxi1") {
            if taxi_phases.last() != Some(&phase) {
                taxi_phases.push(phase);
            }
            if phase == TaxiPhase::Idle && taxi_phases.len() > 1 {
                taxi_done = true;
            }
        }
        if let Some(ap) = sim.ut.autopilot_of("train1") {
            if ap.is_dwelling() {
                let lines = sim.board_lines(ap.target_stop());
                if lines.last().map(|l| l.as_str()) == Some("停車中") {
                    board_dwelling_seen = true;
                }
            }
        }
        let (_, aspects) = sim.signal_aspects();
        if aspects.iter().any(|a| *a == ut_core::signal::Aspect::Red) {
            signal_red_seen = true;
        }
        if let Some(car) = sim.ut.world.vehicles.get("car1") {
            for (i, p) in patrol_points.iter().enumerate() {
                if horizontal(car.position, ut_core::math::Vec3::new(p.0, 64.0, p.1)) < 4.0 {
                    patrol_reached[i] = true;
                }
            }
        }
        if let Some(ferry) = sim.ut.world.vehicles.get("ferry1") {
            ferry_x_min = ferry_x_min.min(ferry.position.x);
            ferry_x_max = ferry_x_max.max(ferry.position.x);
        }
        // Transcript: new events, plus a heartbeat every 10 s.
        while printed_events < sim.events.len() {
            let (t, msg) = &sim.events[printed_events];
            println!("[{:7.1}s] {}", t, msg);
            printed_events += 1;
        }
        if tick % 200 == 199 {
            let train = sim.ut.autopilot_of("train1");
            let (arc, spd) = train.map(|a| (a.arc(), a.speed())).unwrap_or((0.0, 0.0));
            let mut fleet: Vec<String> = sim
                .ut
                .world
                .vehicles
                .values()
                .map(|v| {
                    format!(
                        "{}=({:.0},{:.0},v{:.1})",
                        v.uuid, v.position.x, v.position.z, v.speed
                    )
                })
                .collect();
            fleet.sort();
            println!(
                "  .. t={:.0}s train arc={:.0} v={:.1} | taxi={:?} | {} | sns={}",
                sim.time_s,
                arc,
                spd,
                sim.taxi_phase("taxi1"),
                fleet.join(" "),
                sim.sns.len()
            );
        }
        if let Some(dir) = &frames_dir {
            if tick % 20 == 0 {
                let path = dir.join(format!("frame_{:04}.ppm", tick / 20));
                let _ = grid.write_ppm(&sim, &path);
            }
        }
    }

    // Final map for the transcript.
    println!("--- final map ---");
    for row in grid.render(&sim) {
        println!("{row}");
    }

    // Assertions.
    let mut failures = 0;
    let mut check = |name: &str, ok: bool, detail: String| {
        println!("[{}] {} — {}", if ok { "PASS" } else { "FAIL" }, name, detail);
        if !ok {
            failures += 1;
        }
    };
    let stops_visited = sim.train_dwell_stops.len();
    let arc_range = sim.train_arc_max - sim.train_arc_min;
    check(
        "電車が2駅以上に停車し路線を走行",
        stops_visited >= 2 && arc_range >= 150.0,
        format!("停車駅数={} 走行arc範囲={:.0}m", stops_visited, arc_range),
    );
    check(
        "発車標が停車中の列車に連動",
        board_dwelling_seen,
        "停車中に当該駅の発車標が「停車中」になった".to_string(),
    );
    check(
        "信号が列車位置に連動（赤現示を確認）",
        signal_red_seen,
        "占有ブロックで赤現示が出た".to_string(),
    );
    let order = [
        TaxiPhase::ToPickup,
        TaxiPhase::Waiting,
        TaxiPhase::ToDestination,
        TaxiPhase::Returning,
        TaxiPhase::Idle,
    ];
    let mut idx = 0;
    for p in &taxi_phases {
        if idx < order.len() && *p == order[idx] {
            idx += 1;
        }
    }
    check(
        "タクシーが迎車→乗車→行き先→帰投→待機を完了",
        taxi_done && idx == order.len(),
        format!("フェーズ遷移={:?}", taxi_phases),
    );
    let taxi_pos = sim.ut.world.vehicles.get("taxi1").map(|v| v.position);
    let near_spot = taxi_pos
        .map(|p| {
            sim.sc
                .parking_spots()
                .iter()
                .any(|s| horizontal(p, *s) <= 3.5)
        })
        .unwrap_or(false);
    check(
        "タクシーが駐車スポットに帰投",
        near_spot,
        format!("最終位置={:?}", taxi_pos.map(|p| (p.x, p.z))),
    );
    let reached = patrol_reached.iter().filter(|r| **r).count();
    check(
        "道路車両が巡回ポイントを走行",
        reached >= 2,
        format!("到達ポイント={}/4", reached),
    );
    let feed = sim.sns.latest_feed();
    check(
        "SNS投稿が保持されている",
        sim.sns.len() == 2 && feed.first().map(|p| p.author_id.as_str()) == Some("bob"),
        format!("投稿数={}", sim.sns.len()),
    );
    check(
        "フェリーが航行",
        ferry_x_max - ferry_x_min >= 100.0,
        format!("x範囲={:.0}m", ferry_x_max - ferry_x_min),
    );

    println!(
        "=== demo summary: {} passed, {} failed (sim {:.0}s, {} vehicles) ===",
        8 - failures,
        failures,
        sim.time_s,
        sim.ut.world.vehicles.len()
    );
    if failures == 0 {
        0
    } else {
        1
    }
}
