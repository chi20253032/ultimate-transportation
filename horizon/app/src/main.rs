//! ULTIMATE TRANSPORTATION — standalone simulator (Rust/Horizon
//! edition made directly usable).
//!
//! Runs the whole ut-core transport system through the Horizon
//! adapter's mod entry point, against a data-defined flat world —
//! no Minecraft, no Horizon client. Two modes:
//!
//! * interactive (default): a live ANSI terminal dashboard with
//!   stdin commands;
//! * `--demo`: a scripted, fixed-tick verification run that prints
//!   a transcript and exits 0 on success. `--frames <dir>` also
//!   writes top-down map frames (PPM) during the demo.

mod demo;
mod host;
mod scenario;
mod sim;
mod ui;

use scenario::Scenario;
use sim::Sim;
use std::io::BufRead;
use std::path::PathBuf;
use std::sync::mpsc;
use std::time::{Duration, Instant};
use ui::MapGrid;
use ut_core::math::Vec3;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let mut demo_mode = false;
    let mut frames_dir: Option<PathBuf> = None;
    let mut scenario_path: Option<PathBuf> = None;
    let mut i = 0;
    while i < args.len() {
        match args[i].as_str() {
            "--demo" => demo_mode = true,
            "--frames" => {
                i += 1;
                frames_dir = args.get(i).map(PathBuf::from);
            }
            "--scenario" => {
                i += 1;
                scenario_path = args.get(i).map(PathBuf::from);
            }
            "--help" | "-h" => {
                println!(
                    "usage: ut-app [--demo] [--frames <dir>] [--scenario <path>]\n\
                     interactive commands: taxi / board / alight / spawn <def> [x z] /\n\
                     drive <id> <x> <z> / list / defs / remove <id> / sns post <text> /\n\
                     sns list / speed <n> / pause / resume / help / quit"
                );
                return;
            }
            other => {
                eprintln!("unknown argument: {other} (try --help)");
                std::process::exit(2);
            }
        }
        i += 1;
    }

    let path = match scenario::find_scenario(scenario_path.as_deref()) {
        Ok(p) => p,
        Err(e) => {
            eprintln!("{e}");
            std::process::exit(2);
        }
    };
    let (sc, defs) = match Scenario::load(&path) {
        Ok(v) => v,
        Err(e) => {
            eprintln!("{e}");
            std::process::exit(2);
        }
    };
    let sim = match Sim::new(sc, &defs) {
        Ok(s) => s,
        Err(e) => {
            eprintln!("シナリオ初期化に失敗: {e}");
            std::process::exit(2);
        }
    };

    if demo_mode {
        std::process::exit(demo::run_demo(sim, frames_dir));
    }
    interactive(sim);
}

fn interactive(mut sim: Sim) {
    let grid = MapGrid::new(&sim.sc, 100, 32);
    let (tx, rx) = mpsc::channel::<String>();
    std::thread::spawn(move || {
        let stdin = std::io::stdin();
        for line in stdin.lock().lines() {
            match line {
                Ok(l) => {
                    if tx.send(l).is_err() {
                        break;
                    }
                }
                Err(_) => break,
            }
        }
    });

    let mut speed_mult = 1.0f64;
    let mut paused = false;
    let mut accumulator = 0.0f64;
    let mut last = Instant::now();
    let mut last_render = Instant::now() - Duration::from_secs(1);
    println!("\x1b[H\x1b[2J{}", ui::dashboard(&sim, &grid, speed_mult, paused));
    loop {
        // Drain commands.
        let mut quit = false;
        loop {
            match rx.try_recv() {
                Ok(line) => {
                    if handle_command(&mut sim, &line, &mut speed_mult, &mut paused) {
                        quit = true;
                        break;
                    }
                }
                Err(mpsc::TryRecvError::Empty) => break,
                Err(mpsc::TryRecvError::Disconnected) => {
                    quit = true;
                    break;
                }
            }
        }
        if quit {
            println!("終了します。");
            break;
        }
        // Advance simulation in fixed steps.
        let now = Instant::now();
        let elapsed = now.duration_since(last).as_secs_f64();
        last = now;
        if !paused {
            accumulator += elapsed * speed_mult;
            let mut steps = 0;
            while accumulator >= sim::DT && steps < 200 {
                sim.step();
                accumulator -= sim::DT;
                steps += 1;
            }
            if steps == 200 {
                accumulator = 0.0; // avoid a spiral after a stall
            }
        }
        if last_render.elapsed() >= Duration::from_millis(500) {
            println!("\x1b[H\x1b[2J{}", ui::dashboard(&sim, &grid, speed_mult, paused));
            last_render = Instant::now();
        }
        std::thread::sleep(Duration::from_millis(10));
    }
}

/// Returns true when the app should quit.
fn handle_command(sim: &mut Sim, line: &str, speed_mult: &mut f64, paused: &mut bool) -> bool {
    let line = line.trim();
    if line.is_empty() {
        return false;
    }
    let mut parts = line.splitn(3, ' ');
    let cmd = parts.next().unwrap_or("");
    let rest1 = parts.next().unwrap_or("").trim();
    let rest2 = parts.next().unwrap_or("").trim();
    let report = |sim: &mut Sim, r: Result<String, String>| match r {
        Ok(m) => sim.log(m),
        Err(e) => sim.log(format!("エラー: {e}")),
    };
    match cmd {
        "quit" | "exit" => return true,
        "taxi" => { let r = sim.dispatch_taxi(); report(sim, r); }
        "board" => { let r = sim.board_nearest(); report(sim, r); }
        "alight" => { let r = sim.alight(); report(sim, r); }
        "list" => {
            let names: Vec<String> = sim.ut.world.vehicles.keys().cloned().collect();
            sim.log(format!("車両 {} 台: {}", names.len(), names.join(", ")));
        }
        "defs" => {
            let mut names: Vec<&String> = sim.ut.world.definitions.keys().collect();
            names.sort();
            sim.log(format!(
                "定義: {}",
                names.iter().map(|s| s.as_str()).collect::<Vec<_>>().join(", ")
            ));
        }
        "spawn" => {
            let def = rest1;
            let nums: Vec<f64> = rest2
                .split_whitespace()
                .filter_map(|t| t.parse().ok())
                .collect();
            let at = if nums.len() >= 2 {
                Some(Vec3::new(nums[0], sim.sc.ground_y, nums[1]))
            } else {
                None
            };
            if def.is_empty() {
                sim.log("使い方: spawn <def> [x z]".to_string());
            } else {
                { let r = sim.spawn_cmd(def, at); report(sim, r); }
            }
        }
        "drive" => {
            let nums: Vec<f64> = rest2
                .split_whitespace()
                .filter_map(|t| t.parse().ok())
                .collect();
            if rest1.is_empty() || nums.len() < 2 {
                sim.log("使い方: drive <id> <x> <z>".to_string());
            } else {
                let target = Vec3::new(nums[0], sim.sc.ground_y, nums[1]);
                let r = sim.drive_cmd(rest1, target);
                report(sim, r);
            }
        }
        "remove" => {
            if rest1.is_empty() {
                sim.log("使い方: remove <id>".to_string());
            } else {
                { let r = sim.remove_cmd(rest1); report(sim, r); }
            }
        }
        "sns" => {
            if rest1 == "post" {
                let text = rest2;
                let now = sim.time_s as i64;
                let player = sim.player.clone();
                match sim.sns.post(&player, &player, text, now) {
                    Ok(id) => sim.log(format!("SNSに投稿しました (#{id})")),
                    Err(e) => sim.log(format!("投稿エラー: {e:?}")),
                }
            } else if rest1 == "list" {
                let lines: Vec<String> = sim
                    .sns
                    .latest_feed()
                    .iter()
                    .take(6)
                    .map(|p| {
                        format!(
                            "SNS #{} {}: {} (♥{})",
                            p.id,
                            p.author_name,
                            p.text,
                            p.like_count()
                        )
                    })
                    .collect();
                if lines.is_empty() {
                    sim.log("SNS: 投稿はまだありません".to_string());
                } else {
                    for l in lines {
                        sim.log(l);
                    }
                }
            } else {
                sim.log("使い方: sns post <text> / sns list".to_string());
            }
        }
        "speed" => match rest1.parse::<f64>() {
            Ok(n) if n > 0.0 && n <= 16.0 => {
                *speed_mult = n;
                sim.log(format!("速度を x{n} にしました"));
            }
            _ => sim.log("使い方: speed <0.25..16>".to_string()),
        },
        "pause" => {
            *paused = true;
            sim.log("一時停止しました".to_string());
        }
        "resume" => {
            *paused = false;
            sim.log("再開しました".to_string());
        }
        "help" => {
            sim.log("taxi: タクシーを呼ぶ / board: 近くの車両かタクシーに乗る / alight: 降りる".to_string());
            sim.log("spawn <def> [x z] / drive <id> <x> <z> / remove <id> / list / defs".to_string());
            sim.log("sns post <text> / sns list / speed <n> / pause / resume / quit".to_string());
        }
        other => sim.log(format!("不明なコマンド: {other}（help で一覧）")),
    }
    false
}
