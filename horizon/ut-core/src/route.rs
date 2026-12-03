//! Route graph: waypoints, stops and nearest-stop queries.

use crate::math::Vec3;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Stop {
    pub name: String,
    pub position: Vec3,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Route {
    pub id: String,
    pub name: String,
    pub category: String,
    pub stops: Vec<Stop>,
    pub path: Vec<Vec3>,
}

#[derive(Debug, Default)]
pub struct RouteGraph {
    routes: HashMap<String, Route>,
}

impl RouteGraph {
    pub fn new() -> Self {
        Self::default()
    }
    pub fn add(&mut self, route: Route) {
        self.routes.insert(route.id.clone(), route);
    }
    pub fn get(&self, id: &str) -> Option<&Route> {
        self.routes.get(id)
    }
    /// All routes, sorted by id for deterministic serialization
    /// (used by the world snapshot in `TransportWorld::save_snapshot_json`).
    pub fn routes(&self) -> Vec<Route> {
        let mut routes: Vec<Route> = self.routes.values().cloned().collect();
        routes.sort_by(|a, b| a.id.cmp(&b.id));
        routes
    }

    pub fn len(&self) -> usize {
        self.routes.len()
    }
    pub fn is_empty(&self) -> bool {
        self.routes.is_empty()
    }

    /// The next stop on `route_id` strictly ahead of arc position `from_pos`
    /// (nearest stop that is not the closest one already passed).
    pub fn next_stop(&self, route_id: &str, from_pos: Vec3) -> Option<&Stop> {
        let route = self.routes.get(route_id)?;
        route
            .stops
            .iter()
            .filter(|s| s.position.distance(&from_pos) > 2.0)
            .min_by(|a, b| {
                a.position
                    .distance(&from_pos)
                    .partial_cmp(&b.position.distance(&from_pos))
                    .unwrap_or(std::cmp::Ordering::Equal)
            })
    }

    /// Total path length in metres.
    pub fn path_length(route: &Route) -> f64 {
        route.path.windows(2).map(|w| w[0].distance(&w[1])).sum()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_route() -> Route {
        Route {
            id: "ut:loop".into(),
            name: "Loop".into(),
            category: "rail".into(),
            stops: vec![
                Stop { name: "A".into(), position: Vec3::new(0.0, 64.0, 0.0) },
                Stop { name: "B".into(), position: Vec3::new(100.0, 64.0, 0.0) },
            ],
            path: vec![Vec3::new(0.0, 64.0, 0.0), Vec3::new(100.0, 64.0, 0.0)],
        }
    }

    #[test]
    fn path_length_and_next_stop() {
        let mut g = RouteGraph::new();
        g.add(sample_route());
        assert!((RouteGraph::path_length(g.get("ut:loop").unwrap()) - 100.0).abs() < 1e-9);
        let next = g.next_stop("ut:loop", Vec3::new(1.0, 64.0, 0.0)).unwrap();
        assert_eq!(next.name, "B");
    }
}
