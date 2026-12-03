//! Infrastructure logic: railway block signalling and departure boards.
//!
//! Pure data + logic shared in design by all three platforms. A signal block
//! is a stretch of a route measured in arc-length metres from the route
//! start; occupancy is derived from train head positions along the route.
//! No game blocks or entities are involved at this layer — platform adapters
//! render the resulting aspects (signal lamps, departure boards) themselves.

/// Signal aspect shown to a driver entering a block.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Aspect {
    /// Block ahead and the next one are clear.
    Green,
    /// The next block is occupied: prepare to stop.
    Yellow,
    /// This block is occupied: stop.
    Red,
}

/// A signalling block: [start_m, end_m) in route arc length.
#[derive(Debug, Clone, PartialEq)]
pub struct Block {
    pub id: String,
    pub start_m: f64,
    pub end_m: f64,
}

impl Block {
    pub fn contains(&self, pos_m: f64) -> bool {
        pos_m >= self.start_m && pos_m < self.end_m
    }
}

/// Occupancy of each block given train head positions (arc-length metres).
pub fn occupancy(blocks: &[Block], train_positions_m: &[f64]) -> Vec<bool> {
    blocks
        .iter()
        .map(|b| train_positions_m.iter().any(|&p| b.contains(p)))
        .collect()
}

/// Aspect for a train about to enter block `index`.
pub fn aspect_for(index: usize, occupied: &[bool]) -> Aspect {
    if occupied.get(index).copied().unwrap_or(false) {
        return Aspect::Red;
    }
    if occupied.get(index + 1).copied().unwrap_or(false) {
        return Aspect::Yellow;
    }
    Aspect::Green
}

/// Next departure times (seconds on the service clock) at one stop.
///
/// Services leave the origin at `first_s + k * headway_s`; reaching this
/// stop adds `travel_offset_s`. Returns the next `count` times >= `now_s`.
pub fn next_departures(first_s: f64, headway_s: f64, travel_offset_s: f64, now_s: f64, count: usize) -> Vec<f64> {
    if headway_s <= 0.0 || count == 0 {
        return Vec::new();
    }
    let base = first_s + travel_offset_s;
    // Smallest k with base + k*headway >= now
    let k0 = if now_s <= base {
        0.0
    } else {
        ((now_s - base) / headway_s).ceil()
    };
    (0..count)
        .map(|i| base + (k0 + i as f64) * headway_s)
        .collect()
}

/// Split a route of `length_m` into consecutive blocks of `block_length_m`
/// (the last block may be shorter). Block ids are `prefix-0`, `prefix-1`, ...
/// Mirrors the Java edition's `SignalLogic.uniformBlocks`.
pub fn uniform_blocks(prefix: &str, length_m: f64, block_length_m: f64) -> Vec<Block> {
    let mut blocks = Vec::new();
    if length_m <= 0.0 || block_length_m <= 0.0 {
        return blocks;
    }
    let mut i = 0usize;
    let mut start = 0.0;
    while start < length_m {
        blocks.push(Block {
            id: format!("{prefix}-{i}"),
            start_m: start,
            end_m: (start + block_length_m).min(length_m),
        });
        start += block_length_m;
        i += 1;
    }
    blocks
}

/// One rail vehicle as seen by the infrastructure layer: arc position along
/// the route, speed, door state, and direction of travel along the route
/// (+1 towards larger arc, -1 towards smaller). Callers pre-filter to
/// vehicles actually on the route (the Java manager keeps vehicles within
/// 12 m lateral distance), exactly as `InfraManager.liveStatus` does.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct VehicleObservation {
    pub arc_m: f64,
    pub speed: f64,
    pub doors_open: bool,
    pub move_sign: f64,
}

/// Predicted arrival ETA (real seconds) at or below which a station
/// status line switches to the imminent-arrival message (Java:
/// `APPROACH_ETA_S`, session 18).
pub const APPROACH_ETA_S: f64 = 10.0;

/// Live operating status of one stop, derived from actual vehicle state —
/// the status line the Java edition's departure boards show under the
/// timetable rows (session 9).
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum LiveStatus {
    /// A vehicle stands at this stop with doors open.
    Dwelling,
    /// An autopilot vehicle's predicted arrival is imminent
    /// (ETA <= [`APPROACH_ETA_S`]); session 18.
    ArrivingSoon,
    /// A vehicle is approaching this stop, this many metres away.
    Approaching { distance_m: f64 },
    /// Vehicles are on the route but none is near/approaching this stop.
    Running,
    /// No vehicles on the route.
    NoTrains,
}

impl LiveStatus {
    /// Display label, identical wording to the Java edition's boards.
    pub fn label(&self) -> String {
        match self {
            LiveStatus::Dwelling => "停車中".to_string(),
            LiveStatus::ArrivingSoon => "まもなく到着します".to_string(),
            LiveStatus::Approaching { distance_m } => {
                format!("列車接近中 約{}m", distance_m.round() as i64)
            }
            LiveStatus::Running => "運行中".to_string(),
            LiveStatus::NoTrains => "列車なし".to_string(),
        }
    }
}

/// Compute the live status of the stop at `stop_arc_m` from the observed
/// vehicles. Mirrors `InfraManager.liveStatus`: a dwelling vehicle at the
/// stop wins immediately; otherwise the nearest approaching vehicle within
/// 150 m is reported.
pub fn live_status(stop_arc_m: f64, vehicles: &[VehicleObservation]) -> LiveStatus {
    live_status_with_eta(stop_arc_m, vehicles, None)
}

/// [`live_status`] plus the session-18 approach indication: when the
/// earliest predicted arrival ETA at this stop (from an autopilot
/// train's forward simulation, see `Autopilot::predict_eta_s`) is at or
/// below [`APPROACH_ETA_S`], the status is [`LiveStatus::ArrivingSoon`].
/// The ETA check comes after the dwelling check and before the
/// distance-based approach, exactly as in the Java edition.
pub fn live_status_with_eta(
    stop_arc_m: f64,
    vehicles: &[VehicleObservation],
    eta_s: Option<f64>,
) -> LiveStatus {
    let mut nearest_approach = f64::MAX;
    for v in vehicles {
        let dist = (v.arc_m - stop_arc_m).abs();
        if v.doors_open && v.speed < 0.05 && dist < 3.0 {
            return LiveStatus::Dwelling;
        }
        if v.speed > 0.5 && (stop_arc_m - v.arc_m) * v.move_sign > 0.0 && dist < nearest_approach {
            nearest_approach = dist;
        }
    }
    if let Some(eta) = eta_s {
        if eta <= APPROACH_ETA_S {
            return LiveStatus::ArrivingSoon;
        }
    }
    if nearest_approach < 150.0 {
        return LiveStatus::Approaching { distance_m: nearest_approach };
    }
    if vehicles.is_empty() {
        LiveStatus::NoTrains
    } else {
        LiveStatus::Running
    }
}

/// Convert a prediction in real seconds onto the service clock the
/// boards use (72 service seconds per real second, see
/// `autopilot::SERVICE_S_PER_REAL_S`): whole minutes, rounded down.
pub fn service_minutes(real_s: f64) -> u32 {
    (real_s * crate::autopilot::SERVICE_S_PER_REAL_S / 60.0).floor().max(0.0) as u32
}

/// One live-predicted departure row: the next departure from a stop as
/// predicted from an actual autopilot train (the Java edition's
/// `(live)` rows, sessions 12/18). `delay_min` is the serving train's
/// accumulated delay in service minutes; 0 = on time (nothing shown).
#[derive(Debug, Clone, PartialEq)]
pub struct LiveRow {
    pub destination: String,
    /// Minutes until departure on the service clock; 0 = due.
    pub minutes_until: u32,
    pub delay_min: u32,
}

/// Format a live row exactly as the Java edition's boards do:
/// `for <destination>  <minutes> min (live)`, `due (live)` under a
/// minute, with ` 遅延 +N min` appended when the serving train is late.
pub fn format_live_row(row: &LiveRow) -> String {
    let mut s = if row.minutes_until <= 0 {
        format!("for {}  due (live)", row.destination)
    } else {
        format!("for {}  {} min (live)", row.destination, row.minutes_until)
    };
    if row.delay_min > 0 {
        s.push_str(&format!(" 遅延 +{} min", row.delay_min));
    }
    s
}

/// The full text lines of one stop's departure board when live
/// predictions are available: the supplied live rows (one per direction
/// served by an autopilot train) replace the timetable rows, and the
/// status line honours the approach ETA. With no live rows this falls
/// back to the plain timetable board of [`station_board`], with the
/// ETA-aware status line.
pub fn station_board_live(
    stops: &[crate::network::LineStop],
    stop_index: usize,
    headway_s: f64,
    end_to_end_s: f64,
    now_s: f64,
    vehicles: &[VehicleObservation],
    eta_s: Option<f64>,
    live_rows: &[LiveRow],
) -> Vec<String> {
    if stops.is_empty() || stop_index >= stops.len() {
        return Vec::new();
    }
    if live_rows.is_empty() {
        let mut lines = station_board(stops, stop_index, headway_s, end_to_end_s, now_s, vehicles);
        // Swap the timetable status line for the ETA-aware one.
        if let Some(last) = lines.last_mut() {
            *last = live_status_with_eta(stops[stop_index].arc_m, vehicles, eta_s).label();
        }
        return lines;
    }
    let mut lines: Vec<String> = live_rows.iter().map(format_live_row).collect();
    lines.push(live_status_with_eta(stops[stop_index].arc_m, vehicles, eta_s).label());
    lines
}

/// The full text lines of one stop's departure board: the next departure in
/// each direction that exists from this stop, then the live status line.
/// Mirrors `InfraManager.boardLines`, including its row format
/// (`for <destination>  <minutes> min`, or `due` under a minute).
pub fn station_board(
    stops: &[crate::network::LineStop],
    stop_index: usize,
    headway_s: f64,
    end_to_end_s: f64,
    now_s: f64,
    vehicles: &[VehicleObservation],
) -> Vec<String> {
    let mut lines = Vec::new();
    if stops.is_empty() || stop_index >= stops.len() {
        return lines;
    }
    let stop = &stops[stop_index];
    let last = stops.len() - 1;
    let mut row = |offset_s: f64, destination: &str| {
        for r in departure_board(0.0, headway_s, offset_s, destination, now_s, 1) {
            lines.push(if r.minutes_until <= 0 {
                format!("for {}  due", r.destination)
            } else {
                format!("for {}  {} min", r.destination, r.minutes_until)
            });
        }
    };
    if stop_index < last {
        row(stop.travel_offset_s, &stops[last].name.clone());
    }
    if stop_index > 0 {
        let reverse_offset = end_to_end_s - stop.travel_offset_s;
        row(reverse_offset, &stops[0].name.clone());
    }
    lines.push(live_status(stop.arc_m, vehicles).label());
    lines
}

/// One row of a departure board.
#[derive(Debug, Clone, PartialEq)]
pub struct DepartureRow {
    pub time_s: f64,
    pub destination: String,
    /// Minutes until departure, rounded down; 0 = departing now.
    pub minutes_until: u32,
}

/// Build the rows a station departure board should display right now.
pub fn departure_board(
    first_s: f64,
    headway_s: f64,
    travel_offset_s: f64,
    destination: &str,
    now_s: f64,
    count: usize,
) -> Vec<DepartureRow> {
    next_departures(first_s, headway_s, travel_offset_s, now_s, count)
        .into_iter()
        .map(|t| DepartureRow {
            time_s: t,
            destination: destination.to_string(),
            minutes_until: ((t - now_s) / 60.0).floor() as u32,
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn blocks() -> Vec<Block> {
        vec![
            Block { id: "b0".into(), start_m: 0.0, end_m: 500.0 },
            Block { id: "b1".into(), start_m: 500.0, end_m: 1000.0 },
            Block { id: "b2".into(), start_m: 1000.0, end_m: 1500.0 },
        ]
    }

    #[test]
    fn occupancy_and_aspects() {
        let b = blocks();
        // One train inside block 1.
        let occ = occupancy(&b, &[750.0]);
        assert_eq!(occ, vec![false, true, false]);
        assert_eq!(aspect_for(1, &occ), Aspect::Red, "own block occupied");
        assert_eq!(aspect_for(0, &occ), Aspect::Yellow, "next block occupied");
        assert_eq!(aspect_for(2, &occ), Aspect::Green, "nothing ahead");
        // No trains: all green.
        let occ = occupancy(&b, &[]);
        assert_eq!(aspect_for(0, &occ), Aspect::Green);
    }

    #[test]
    fn departure_times_roll_forward() {
        // First departure 0, every 600 s, stop is 300 s from origin.
        let next = next_departures(0.0, 600.0, 300.0, 1000.0, 3);
        assert_eq!(next, vec![1500.0, 2100.0, 2700.0]);
        // Before the first service of the day.
        let next = next_departures(3600.0, 600.0, 300.0, 1000.0, 2);
        assert_eq!(next, vec![3900.0, 4500.0]);
        // Degenerate input is safe.
        assert!(next_departures(0.0, 0.0, 0.0, 0.0, 3).is_empty());
    }

    #[test]
    fn board_rows_have_minutes_until() {
        let rows = departure_board(0.0, 600.0, 300.0, "Central", 1000.0, 2);
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].time_s, 1500.0);
        assert_eq!(rows[0].minutes_until, 8); // 500 s -> 8 min
        assert_eq!(rows[0].destination, "Central");
    }

    #[test]
    fn uniform_blocks_split_with_shorter_tail() {
        // The loop line (252.98 m) in 60 m blocks, as in the Java manager.
        let blocks = uniform_blocks("blk", 252.98, 60.0);
        assert_eq!(blocks.len(), 5);
        assert_eq!(blocks[0].id, "blk-0");
        assert_eq!((blocks[0].start_m, blocks[0].end_m), (0.0, 60.0));
        assert_eq!(blocks[4].start_m, 240.0);
        assert!((blocks[4].end_m - 252.98).abs() < 1e-9);
        // Degenerate input is safe.
        assert!(uniform_blocks("blk", 0.0, 60.0).is_empty());
        assert!(uniform_blocks("blk", 100.0, 0.0).is_empty());
        // Occupancy/aspects work on the generated blocks.
        let occ = occupancy(&blocks, &[126.49]);
        assert_eq!(occ, vec![false, false, true, false, false]);
        assert_eq!(aspect_for(2, &occ), Aspect::Red);
        assert_eq!(aspect_for(1, &occ), Aspect::Yellow);
        assert_eq!(aspect_for(0, &occ), Aspect::Green);
    }

    fn obs(arc_m: f64, speed: f64, doors_open: bool, move_sign: f64) -> VehicleObservation {
        VehicleObservation { arc_m, speed, doors_open, move_sign }
    }

    #[test]
    fn live_status_branches() {
        // Nothing on the route.
        assert_eq!(live_status(126.49, &[]), LiveStatus::NoTrains);
        assert_eq!(live_status(126.49, &[]).label(), "列車なし");
        // Dwelling at the stop (doors open, stopped, within 3 m).
        let v = [obs(127.0, 0.0, true, 1.0)];
        assert_eq!(live_status(126.49, &v), LiveStatus::Dwelling);
        assert_eq!(live_status(126.49, &v).label(), "停車中");
        // Approaching: moving towards the stop, 49 m away (the session-9
        // Java verification saw exactly this case: about 49 m).
        let v = [obs(77.5, 8.0, false, 1.0)];
        match live_status(126.49, &v) {
            LiveStatus::Approaching { distance_m } => {
                assert!((distance_m - 49.0).abs() < 0.1);
            }
            other => panic!("expected Approaching, got {other:?}"),
        }
        assert_eq!(live_status(126.49, &v).label(), "列車接近中 約49m");
        // Moving away from the stop: just "running".
        let v = [obs(77.5, 8.0, false, -1.0)];
        assert_eq!(live_status(126.49, &v), LiveStatus::Running);
        // Approaching but farther than 150 m: still just "running".
        let v = [obs(0.0, 8.0, false, 1.0)];
        assert_eq!(live_status(200.0, &v), LiveStatus::Running);
        // Doors open but not at this stop: not dwelling here.
        let v = [obs(10.0, 0.0, true, 1.0)];
        assert_eq!(live_status(126.49, &v), LiveStatus::Running);
    }

    #[test]
    fn live_status_arriving_soon_from_eta() {
        // No vehicle near, but an autopilot ETA of 9 s: imminent arrival.
        let v = [obs(0.0, 8.0, false, 1.0)];
        assert_eq!(live_status_with_eta(126.49, &v, Some(9.0)), LiveStatus::ArrivingSoon);
        assert_eq!(live_status_with_eta(126.49, &v, Some(9.0)).label(), "まもなく到着します");
        // ETA exactly at the threshold counts; above it the status
        // falls through to the distance-based approach (the vehicle is
        // 126.49 m out, inside the 150 m band).
        assert_eq!(live_status_with_eta(126.49, &v, Some(APPROACH_ETA_S)), LiveStatus::ArrivingSoon);
        match live_status_with_eta(126.49, &v, Some(10.5)) {
            LiveStatus::Approaching { distance_m } => {
                assert!((distance_m - 126.49).abs() < 1e-9);
            }
            other => panic!("expected Approaching, got {other:?}"),
        }
        // A dwelling vehicle still wins over the ETA.
        let v = [obs(127.0, 0.0, true, 1.0)];
        assert_eq!(live_status_with_eta(126.49, &v, Some(5.0)), LiveStatus::Dwelling);
        // Without an ETA the behaviour is the session-9 one.
        let v = [obs(77.5, 8.0, false, 1.0)];
        match live_status_with_eta(126.49, &v, None) {
            LiveStatus::Approaching { .. } => {}
            other => panic!("expected Approaching, got {other:?}"),
        }
    }

    #[test]
    fn service_minutes_convert_real_seconds() {
        // 10 real seconds = 720 service seconds = 12 service minutes.
        assert_eq!(service_minutes(10.0), 12);
        assert_eq!(service_minutes(0.0), 0);
        // Just under one service minute (0.83 real s) rounds down to 0.
        assert_eq!(service_minutes(0.8), 0);
        assert_eq!(service_minutes(0.84), 1);
    }

    #[test]
    fn live_rows_format_like_the_java_boards() {
        let row = LiveRow { destination: "Airport Station".into(), minutes_until: 23, delay_min: 0 };
        assert_eq!(format_live_row(&row), "for Airport Station  23 min (live)");
        let row = LiveRow { destination: "Airport Station".into(), minutes_until: 0, delay_min: 0 };
        assert_eq!(format_live_row(&row), "for Airport Station  due (live)");
        let row = LiveRow { destination: "Central Station".into(), minutes_until: 49, delay_min: 49 };
        assert_eq!(format_live_row(&row), "for Central Station  49 min (live) 遅延 +49 min");
    }

    #[test]
    fn station_board_live_uses_live_rows_and_eta_status() {
        let line = crate::network::RouteLine::loop_line();
        let stops = line.stops();
        let rows = vec![LiveRow {
            destination: "Airport Station".into(),
            minutes_until: 4,
            delay_min: 3,
        }];
        // A train 9 s out from Harbor: live row + imminent-arrival status.
        let v = [obs(100.0, 10.0, false, 1.0)];
        let lines = station_board_live(stops, 1, 1200.0, 300.0, 0.0, &v, Some(9.0), &rows);
        assert_eq!(
            lines,
            vec![
                "for Airport Station  4 min (live) 遅延 +3 min".to_string(),
                "まもなく到着します".to_string(),
            ]
        );
        // No live rows: timetable rows, but the status line is ETA-aware.
        let lines = station_board_live(stops, 1, 1200.0, 300.0, 0.0, &v, Some(9.0), &[]);
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[2], "まもなく到着します");
        // Out-of-range input is safe.
        assert!(station_board_live(stops, 9, 1200.0, 300.0, 0.0, &[], None, &rows).is_empty());
    }

    #[test]
    fn station_board_combines_timetable_and_live_status() {
        let line = crate::network::RouteLine::loop_line();
        let stops = line.stops();
        // Harbor (index 1) at service time 0: next departures are at the
        // 150 s offset in both directions -> 2 min each.
        let lines = station_board(stops, 1, 1200.0, 300.0, 0.0, &[]);
        assert_eq!(
            lines,
            vec![
                "for Airport Station  2 min".to_string(),
                "for Central Station  2 min".to_string(),
                "列車なし".to_string(),
            ]
        );
        // Central (index 0) has only the forward direction.
        let lines = station_board(stops, 0, 1200.0, 300.0, 0.0, &[]);
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0], "for Airport Station  due"); // offset 0, now 0
        // A train dwelling at Central shows up in the status line.
        let v = [obs(0.0, 0.0, true, 1.0)];
        let lines = station_board(stops, 0, 1200.0, 300.0, 0.0, &v);
        assert_eq!(lines[1], "停車中");
        // Out-of-range input is safe.
        assert!(station_board(stops, 9, 1200.0, 300.0, 0.0, &[]).is_empty());
    }
}
