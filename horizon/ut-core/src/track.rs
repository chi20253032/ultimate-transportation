//! Lines a player lays point by point (2.0.0), the same curve as the Java
//! edition's `dev.ut.infra.TrackCurve`: smooth through every point, level at
//! the stations, gentle slopes in between. The result is an ordinary
//! `RouteLine`, so signals, boards and the autopilot work on it unchanged.

use crate::math::Vec3;
use crate::network::RouteLine;

/// Distance (m) between two points of the finished curve.
pub const STEP: f64 = 2.0;
/// Half the length (m) of the level stretch at a station.
pub const LEVEL: f64 = 13.0;

/// A clicked point; a station carries its name.
#[derive(Debug, Clone, PartialEq)]
pub struct Node {
    pub at: Vec3,
    pub station: Option<String>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Curve {
    pub points: Vec<Vec3>,
    /// Where each clicked point ended up in `points`.
    pub node_index: Vec<usize>,
    /// The steepest slope, 0.03 being 3 %.
    pub steepest: f64,
    /// The smallest radius (m); infinite for a straight line.
    pub tightest: f64,
}

/// The curve through the nodes, or `None` for fewer than two.
pub fn curve(nodes: &[Node]) -> Option<Curve> {
    curve_through(nodes, false)
}

/// The curve that goes on from the last node to the first and ends where it
/// begins, or `None` for fewer than three.
pub fn ring_curve(nodes: &[Node]) -> Option<Curve> {
    curve_through(nodes, true)
}

fn curve_through(nodes: &[Node], ring: bool) -> Option<Curve> {
    let n = nodes.len();
    if n < if ring { 3 } else { 2 } {
        return None;
    }
    let p: Vec<[f64; 2]> = nodes.iter().map(|k| [k.at.x, k.at.z]).collect();
    let mut flat: Vec<[f64; 2]> = Vec::new();
    let mut node_index = Vec::with_capacity(n);
    for i in 0..if ring { n } else { n - 1 } {
        let (p1, p2) = (p[i], p[(i + 1) % n]);
        let p0 = if i > 0 || ring { p[(i + n - 1) % n] } else { mirror(p1, p2) };
        let p3 = if i + 2 < n || ring { p[(i + 2) % n] } else { mirror(p2, p1) };
        node_index.push(flat.len());
        let steps = ((dist(p1, p2) / STEP).round() as usize).max(1);
        for k in 0..steps {
            flat.push(centripetal([p0, p1, p2, p3], k as f64 / steps as f64));
        }
    }
    if !ring {
        node_index.push(flat.len());
    }
    flat.push(p[if ring { 0 } else { n - 1 }]);

    let mut arc = vec![0.0; flat.len()];
    for i in 1..arc.len() {
        arc[i] = arc[i - 1] + dist(flat[i], flat[i - 1]);
    }
    let y = if ring { ring_heights(nodes, &node_index, &arc) } else { heights(nodes, &node_index, &arc) };
    let (mut steepest, mut tightest) = (0.0f64, f64::INFINITY);
    for i in 1..arc.len() {
        if arc[i] > arc[i - 1] {
            steepest = steepest.max((y[i] - y[i - 1]).abs() / (arc[i] - arc[i - 1]));
        }
        if i > 1 {
            tightest = tightest.min(radius(flat[i - 2], flat[i - 1], flat[i]));
        } else if ring {
            tightest = tightest.min(radius(flat[flat.len() - 2], flat[0], flat[1]));
        }
    }
    let points = flat.iter().zip(&y).map(|(f, y)| Vec3::new(f[0], *y, f[1])).collect();
    Some(Curve { points, node_index, steepest, tightest })
}

/// A line from the clicked points. `None` when fewer than two of them are stations.
pub fn line(id: &str, nodes: &[Node], top_speed: f64) -> Option<RouteLine> {
    line_of(id, nodes, top_speed, curve(nodes)?)
}

/// A line that closes: its trains run round it, all the same way.
pub fn ring(id: &str, nodes: &[Node], top_speed: f64) -> Option<RouteLine> {
    Some(line_of(id, nodes, top_speed, ring_curve(nodes)?)?.into_ring())
}

fn line_of(id: &str, nodes: &[Node], top_speed: f64, c: Curve) -> Option<RouteLine> {
    let stops: Vec<_> = nodes.iter().enumerate().filter_map(|(i, n)| n.station.clone().map(|s| (i, s))).collect();
    if stops.len() < 2 {
        return None;
    }
    let length: f64 = c.points.windows(2).map(|w| w[0].distance(&w[1])).sum();
    let named = stops.into_iter().enumerate().map(|(k, (i, name))| (format!("{id}:{k}"), name, c.node_index[i])).collect();
    Some(RouteLine::new(c.points, named, length / (top_speed * 0.6).max(1.0)))
}

fn dist(a: [f64; 2], b: [f64; 2]) -> f64 {
    (a[0] - b[0]).hypot(a[1] - b[1])
}

fn mirror(at: [f64; 2], other: [f64; 2]) -> [f64; 2] {
    [2.0 * at[0] - other[0], 2.0 * at[1] - other[1]]
}

/// Catmull-Rom with centripetal spacing: passes every point, never loops back on itself.
fn centripetal(p: [[f64; 2]; 4], u: f64) -> [f64; 2] {
    let knot = |a, b| dist(a, b).sqrt().max(1e-3);
    let t0 = 0.0;
    let t1 = t0 + knot(p[0], p[1]);
    let t2 = t1 + knot(p[1], p[2]);
    let t3 = t2 + knot(p[2], p[3]);
    let t = t1 + (t2 - t1) * u;
    let mix = |a: f64, b: f64, ta: f64, tb: f64| a + (b - a) * (t - ta) / (tb - ta);
    let mut out = [0.0; 2];
    for (k, o) in out.iter_mut().enumerate() {
        let (a1, a2, a3) = (mix(p[0][k], p[1][k], t0, t1), mix(p[1][k], p[2][k], t1, t2), mix(p[2][k], p[3][k], t2, t3));
        let (b1, b2) = (mix(a1, a2, t0, t2), mix(a2, a3, t1, t3));
        *o = mix(b1, b2, t1, t2);
    }
    out
}

fn radius(a: [f64; 2], b: [f64; 2], c: [f64; 2]) -> f64 {
    let area = ((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])).abs() / 2.0;
    if area < 1e-9 {
        f64::INFINITY
    } else {
        dist(a, b) * dist(b, c) * dist(c, a) / (4.0 * area)
    }
}

/// Three times round, of which the middle one counts: so it meets itself without a step or a kink.
fn ring_heights(nodes: &[Node], index: &[usize], arc: &[f64]) -> Vec<f64> {
    let m = arc.len() - 1;
    let laps: Vec<Node> = (0..3).flat_map(|_| nodes.iter().cloned()).collect();
    let places: Vec<usize> = (0..3).flat_map(|lap| index.iter().map(move |i| lap * m + i)).collect();
    let mut arcs: Vec<f64> = (0..3).flat_map(|lap| arc[..m].iter().map(move |s| lap as f64 * arc[m] + s)).collect();
    arcs.push(3.0 * arc[m]);
    heights(&laps, &places, &arcs)[m..=2 * m].to_vec()
}

struct Knot {
    at: f64,
    y: f64,
    station: bool,
    middle: f64,
}

/// The height along the track: through every node without overshooting, level around the stations.
fn heights(nodes: &[Node], index: &[usize], arc: &[f64]) -> Vec<f64> {
    let total = *arc.last().unwrap();
    let mut knots: Vec<Knot> = Vec::new();
    for (node, &i) in nodes.iter().zip(index) {
        let (at, y) = (arc[i], node.at.y);
        if node.station.is_some() {
            let (from, to) = ((at - LEVEL).max(0.0), (at + LEVEL).min(total));
            knots.retain(|k| k.at < from - 1e-6 || k.station);
            if knots.last().is_some_and(|k| k.at >= from) {
                // Two platforms closer than their level stretches share the way between them.
                let last = knots.pop().unwrap();
                let half = (last.middle + at) / 2.0;
                knots.push(Knot { at: last.middle.max(half - 1.0), ..last });
                knots.push(Knot { at: half + 1.0, y, station: true, middle: at });
            } else {
                knots.push(Knot { at: from, y, station: true, middle: at });
            }
            if to > knots.last().unwrap().at + 1e-6 {
                knots.push(Knot { at: to, y, station: true, middle: at });
            }
        } else if knots.last().is_none_or(|k| at > k.at + 1e-6) {
            knots.push(Knot { at, y, station: false, middle: at });
        }
    }
    let n = knots.len();
    let slope = |i: usize| (knots[i + 1].y - knots[i].y) / (knots[i + 1].at - knots[i].at);
    let mut m = vec![0.0; n];
    if n > 1 {
        for i in 1..n - 1 {
            let (l, r) = (slope(i - 1), slope(i));
            m[i] = if l * r <= 0.0 { 0.0 } else { 2.0 * l * r / (l + r) };
        }
        m[0] = slope(0);
        m[n - 1] = slope(n - 2);
    }
    let mut k = 0;
    arc.iter()
        .map(|&s| {
            while k + 2 < n && s > knots[k + 1].at {
                k += 1;
            }
            if n == 1 || s <= knots[0].at {
                return knots[0].y;
            }
            if s >= knots[n - 1].at {
                return knots[n - 1].y;
            }
            let (a, b) = (&knots[k], &knots[k + 1]);
            let h = b.at - a.at;
            let t = (s - a.at) / h;
            let (t2, t3) = (t * t, t * t * t);
            (2.0 * t3 - 3.0 * t2 + 1.0) * a.y
                + (t3 - 2.0 * t2 + t) * h * m[k]
                + (-2.0 * t3 + 3.0 * t2) * b.y
                + (t3 - t2) * h * m[k + 1]
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn node(x: f64, y: f64, z: f64, station: bool) -> Node {
        Node { at: Vec3::new(x, y, z), station: station.then(|| format!("{x}")) }
    }

    /// The numbers come from the Java edition's `TrackCurve` for the same clicks.
    #[test]
    fn same_curve_as_the_java_edition() {
        let nodes = [
            node(0.0, 64.0, 0.0, true),
            node(60.0, 66.0, 25.0, false),
            node(110.0, 71.0, 90.0, true),
            node(60.0, 80.0, 150.0, false),
            node(-20.0, 72.0, 160.0, true),
        ];
        let c = curve(&nodes).unwrap();
        assert_eq!(c.points.len(), JAVA_COUNT);
        for (i, x, y, z) in JAVA {
            let p = c.points[i];
            assert!((p.x - x).abs() < 1e-6 && (p.y - y).abs() < 1e-6 && (p.z - z).abs() < 1e-6, "{i}: {p:?}");
        }
        assert!((c.steepest - JAVA_STEEPEST).abs() < 1e-6 && (c.tightest - JAVA_TIGHTEST).abs() < 1e-6);
    }

    #[test]
    fn a_line_needs_two_stations_and_works_like_any_other() {
        let mut nodes = vec![node(0.0, 64.0, 0.0, true), node(50.0, 64.0, 0.0, false), node(120.0, 68.0, 30.0, false)];
        assert!(line("own:1", &nodes, 33.3).is_none());
        nodes[2].station = Some("終点".into());
        let l = line("own:1", &nodes, 33.3).unwrap();
        assert_eq!(l.stops().len(), 2);
        assert!(l.stops()[0].arc_m == 0.0 && (l.stops()[1].arc_m - l.length()).abs() < 1e-9);
        assert!(l.position_at(l.length()).distance(&nodes[2].at) < 1e-6);
        // Level where the train stands.
        assert!((l.position_at(10.0).y - 64.0).abs() < 1e-9 && (l.position_at(l.length() - 10.0).y - 68.0).abs() < 1e-9);
    }

    fn corners() -> [Node; 6] {
        [
            node(0.0, 64.0, 0.0, true),
            node(80.0, 64.0, 0.0, false),
            node(110.0, 70.0, 50.0, false),
            node(80.0, 70.0, 110.0, true),
            node(0.0, 66.0, 110.0, false),
            node(-30.0, 64.0, 50.0, false),
        ]
    }

    #[test]
    fn same_ring_as_the_java_edition() {
        let c = ring_curve(&corners()).unwrap();
        assert_eq!((c.points.len(), c.node_index.clone()), (207, vec![0, 40, 69, 103, 143, 177]));
        for (i, x, y, z) in JAVA_RING {
            let p = c.points[i];
            assert!((p.x - x).abs() < 1e-6 && (p.y - y).abs() < 1e-6 && (p.z - z).abs() < 1e-6, "{i}: {p:?}");
        }
        assert_eq!(c.points[0], c.points[206]);
        assert!((c.steepest - 0.14900580315202447).abs() < 1e-6 && (c.tightest - 32.54064078040793).abs() < 1e-6);
    }

    #[test]
    fn a_ring_counts_round_and_round() {
        assert!(ring_curve(&corners()[..2]).is_none());
        let l = ring("own:2", &corners(), 33.3).unwrap();
        assert!(l.is_ring() && l.stops().len() == 2);
        assert!(l.position_at(-10.0).distance(&l.position_at(l.length() - 10.0)) < 1e-9);
        assert!((l.apart(5.0, l.length() - 5.0) + 10.0).abs() < 1e-9);
        assert!((l.ahead(l.length() - 5.0, 5.0) - 10.0).abs() < 1e-9);
    }

    const JAVA_RING: [(usize, f64, f64, f64); 7] = [
        (0, 0.0, 64.0, 0.0),
        (29, 60.1711917349061, 64.0, -6.298941275221003),
        (58, 104.28311620081698, 68.14485402823786, 28.559302352807148),
        (87, 100.61732057805996, 70.0, 85.16093675598768),
        (116, 55.89331066780838, 69.73423860416123, 117.5032669483654),
        (145, -2.946895844760982, 65.86069019018001, 107.95427178031244),
        (203, -4.838493497204706, 64.0, 3.2301327291602675),
    ];

    const JAVA_COUNT: usize = 154;
    const JAVA_STEEPEST: f64 = 0.199298013963234;
    const JAVA_TIGHTEST: f64 = 22.790026475889523;
    const JAVA: [(usize, f64, f64, f64); 10] = [
        (0, 0.0, 64.0, 0.0),
        (17, 31.847515426061975, 64.44544661605708, 10.886883864890711),
        (34, 61.46285872600736, 66.09690278234295, 26.132986816867355),
        (51, 88.76211916986111, 69.23908803000386, 51.0307695609977),
        (68, 108.31496589047667, 71.00000000000001, 80.32066284526164),
        (85, 103.80570592697279, 71.25420096120543, 108.59066362775549),
        (102, 78.96206984070128, 77.56343448545965, 136.79088745902322),
        (119, 49.594822816093206, 79.41776264002473, 154.28333439461312),
        (136, 15.528371865422654, 74.04654115632326, 158.4173621281709),
        (153, -20.0, 72.0, 160.0),
    ];
}
