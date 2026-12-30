//! Rendering abstraction layer (`ut-render`).
//!
//! Platform-independent mesh descriptions + LOD selection. The Horizon
//! adapter turns these into instanced draw calls through the mod API's
//! rendering hooks; nothing here knows about any concrete graphics API,
//! and nothing here (or anywhere in this project) uses game entities.

use ut_core::math::Vec3;
use ut_core::vehicle::{VehicleDefinition, VehicleState};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Lod {
    /// All model parts, animated (doors, wheels, pantograph).
    Full,
    /// Body + wheels only.
    Reduced,
    /// Single body box.
    BodyOnly,
    /// Too far: do not draw.
    Culled,
}

pub fn lod_for_distance(distance: f64) -> Lod {
    match distance {
        d if d < 64.0 => Lod::Full,
        d if d < 160.0 => Lod::Reduced,
        d if d < 320.0 => Lod::BodyOnly,
        _ => Lod::Culled,
    }
}

/// One box-shaped model part in vehicle-local space.
#[derive(Debug, Clone, PartialEq)]
pub struct PartBox {
    pub part: String,
    pub center: Vec3,
    pub size: Vec3,
    /// 0xRRGGBB base colour (textures are a platform concern).
    pub color: u32,
}

/// Build the part list for a vehicle at a given LOD. Door parts slide when
/// `doors_open`, wheels carry a rotation angle, headlights emit a "glow"
/// marker part when lights are on — all computed here, drawn by the adapter.
pub fn build_parts(
    def: &VehicleDefinition,
    state: &VehicleState,
    lod: Lod,
    wheel_angle_deg: f64,
) -> Vec<PartBox> {
    if lod == Lod::Culled {
        return Vec::new();
    }
    let mut parts = Vec::new();
    let (l, w, h) = (def.length, def.width, def.height);
    // Body is always present. A few vehicles carry their own livery
    // colour (the Java edition's dedicated models do the same): the
    // maglev is pearl white, the tram is white with a green band.
    let body_color = match def.id.as_str() {
        "ut:maglev_shinkansen" => 0xEDEDF2,
        "ut:tram" => 0xE8E8E8,
        "ut:shinkansen_car" => 0xEDEFF2,
        "ut:express_front" | "ut:express_car" => 0xC8372D,
        "ut:helicopter" => 0xD9E2EA,
        _ => 0x3A6EA5,
    };
    parts.push(PartBox {
        part: "body".into(),
        center: Vec3::new(0.0, h * 0.45, 0.0),
        size: Vec3::new(w, h * 0.8, l),
        color: body_color,
    });
    if lod == Lod::BodyOnly {
        return parts;
    }
    if def.model_parts.iter().any(|p| p == "wheels") {
        for (sx, sz) in [(-1.0, 1.0), (1.0, 1.0), (-1.0, -1.0), (1.0, -1.0)] {
            parts.push(PartBox {
                part: format!("wheel_{:.0}", wheel_angle_deg % 360.0),
                center: Vec3::new(sx * (w / 2.0 - 0.2), 0.4, sz * (l / 2.0 - 1.5)),
                size: Vec3::new(0.3, 0.8, 0.8),
                color: 0x222222,
            });
        }
    }
    if lod == Lod::Reduced {
        return parts;
    }
    if def.model_parts.iter().any(|p| p == "doors_left" || p == "doors_right") {
        let slide = if state.doors_open { 0.9 } else { 0.0 };
        for side in [-1.0, 1.0] {
            parts.push(PartBox {
                part: "door".into(),
                center: Vec3::new(side * (w / 2.0 + 0.03), h * 0.45, 2.0 + slide),
                size: Vec3::new(0.06, h * 0.6, 1.6),
                color: 0xD8D8D8,
            });
        }
    }
    if def.model_parts.iter().any(|p| p == "cargo_box") {
        // Freight truck (session 17): a box cargo body over the rear
        // two-thirds, behind the cab-over cab at the front.
        parts.push(PartBox {
            part: "cargo_box".into(),
            center: Vec3::new(0.0, h * 0.52, -l * 0.14),
            size: Vec3::new(w * 0.98, h * 0.84, l * 0.62),
            color: 0xC8C8C8,
        });
    }
    if def.model_parts.iter().any(|p| p == "nose") {
        // Streamlined nose (shinkansen / maglev): a lower, narrower
        // box protruding at the front of the body. The maglev's nose
        // is much longer (8 m of its 28 m), so it reaches further.
        let nose_len = if def.id == "ut:maglev_shinkansen" { l * 0.28 } else { l * 0.12 };
        parts.push(PartBox {
            part: "nose".into(),
            center: Vec3::new(0.0, h * 0.32, l / 2.0 - nose_len / 2.0 + 0.3),
            size: Vec3::new(w * 0.72, h * 0.5, nose_len),
            color: body_color,
        });
    }
    if def.model_parts.iter().any(|p| p == "levitation_skirt") {
        // Maglev (session 20): no wheels — the car rides on a skirt
        // that wraps the guideway, drawn as a dark box slung under
        // the body along most of its length.
        parts.push(PartBox {
            part: "levitation_skirt".into(),
            center: Vec3::new(0.0, 0.28, 0.0),
            size: Vec3::new(w * 0.82, 0.56, l * 0.92),
            color: 0x2A2D3A,
        });
    }
    if def.model_parts.iter().any(|p| p == "pantograph") {
        let raise = if state.speed.abs() > 0.1 { 0.7 } else { 0.3 };
        parts.push(PartBox {
            part: "pantograph".into(),
            center: Vec3::new(0.0, h + raise / 2.0, -l / 4.0),
            size: Vec3::new(1.6, raise, 0.2),
            color: 0x555555,
        });
    }
    if def.model_parts.iter().any(|p| p == "rotor") {
        // Helicopter (2.0.0): two blades that turn once it flies.
        for turn in [0.0, 90.0] {
            let long = (wheel_angle_deg + turn).rem_euclid(180.0) < 90.0;
            parts.push(PartBox {
                part: "rotor".into(),
                center: Vec3::new(0.0, h, l * 0.05),
                size: if long { Vec3::new(9.4, 0.06, 0.3) } else { Vec3::new(0.3, 0.06, 9.4) },
                color: 0x2B2F33,
            });
        }
    }
    if def.model_parts.iter().any(|p| p == "skids") {
        for side in [-1.0, 1.0] {
            parts.push(PartBox {
                part: "skid".into(),
                center: Vec3::new(side * w * 0.42, 0.06, 0.0),
                size: Vec3::new(0.12, 0.12, l * 0.45),
                color: 0x50565B,
            });
        }
    }
    if state.lights_on && def.model_parts.iter().any(|p| p == "lights_front") {
        parts.push(PartBox {
            part: "headlight_glow".into(),
            center: Vec3::new(0.0, 1.0, l / 2.0 + 0.6),
            size: Vec3::new(w * 0.7, 0.5, 0.4),
            color: 0xFFF2B0,
        });
    }
    parts
}

#[cfg(test)]
mod tests {
    use super::*;
    use ut_core::vehicle::Category;

    fn def() -> VehicleDefinition {
        VehicleDefinition {
            id: "ut:t".into(),
            display_name: "T".into(),
            category: Category::Rail,
            max_speed: 30.0,
            acceleration: 1.0,
            brake_deceleration: 1.0,
            length: 20.0,
            width: 3.0,
            height: 3.6,
            couplable: true,
            is_train_head: true,
            power_type: "electric".into(),
            seats: vec![],
            model_parts: vec!["wheels".into(), "doors_left".into(), "pantograph".into(), "lights_front".into()],
        }
    }

    #[test]
    fn lod_bands() {
        assert_eq!(lod_for_distance(10.0), Lod::Full);
        assert_eq!(lod_for_distance(100.0), Lod::Reduced);
        assert_eq!(lod_for_distance(200.0), Lod::BodyOnly);
        assert_eq!(lod_for_distance(999.0), Lod::Culled);
    }

    #[test]
    fn freight_truck_gets_a_cargo_box() {
        // The session-17 freight truck definition (from the common
        // data): the cargo box appears at Full LOD only.
        let mut d = def();
        d.model_parts = vec!["body".into(), "cab".into(), "wheels".into(), "cargo_box".into()];
        let s = VehicleState::new("v", "ut:t", Vec3::default(), 0.0);
        let parts = build_parts(&d, &s, Lod::Full, 0.0);
        let cargo = parts.iter().find(|p| p.part == "cargo_box").expect("cargo box part");
        assert!(cargo.center.z < 0.0, "cargo box sits behind the cab");
        assert!(cargo.size.z > d.length * 0.5);
        assert!(!build_parts(&d, &s, Lod::Reduced, 0.0).iter().any(|p| p.part == "cargo_box"));
    }

    #[test]
    fn maglev_rides_on_a_skirt_not_wheels() {
        // Session 20: the maglev definition carries a levitation
        // skirt and a nose, and pointedly no wheels or pantograph.
        let mut d = def();
        d.id = "ut:maglev_shinkansen".into();
        d.length = 28.0;
        d.model_parts = vec![
            "body".into(),
            "nose".into(),
            "doors_left".into(),
            "doors_right".into(),
            "lights_front".into(),
            "lights_rear".into(),
            "levitation_skirt".into(),
        ];
        let s = VehicleState::new("v", "ut:maglev_shinkansen", Vec3::default(), 0.0);
        let parts = build_parts(&d, &s, Lod::Full, 0.0);
        let skirt = parts.iter().find(|p| p.part == "levitation_skirt").expect("skirt part");
        assert!(skirt.center.y < 0.6, "skirt is slung under the body");
        assert!(skirt.size.z > d.length * 0.8, "skirt runs along the car");
        assert!(parts.iter().any(|p| p.part == "nose"), "nose part present");
        assert!(
            !parts.iter().any(|p| p.part.starts_with("wheel")),
            "a maglev has no wheels to draw"
        );
        assert!(!parts.iter().any(|p| p.part == "pantograph"), "a maglev has no pantograph");
        // Pearl-white livery, unlike the default body colour.
        let body = parts.iter().find(|p| p.part == "body").unwrap();
        assert_eq!(body.color, 0xEDEDF2);
        // The skirt is a Full-LOD detail.
        assert!(!build_parts(&d, &s, Lod::Reduced, 0.0)
            .iter()
            .any(|p| p.part == "levitation_skirt"));
    }

    #[test]
    fn tram_keeps_wheels_and_pantograph() {
        // Session 19: the tram is a wheeled rail vehicle with a
        // single-arm pantograph — the generic parts cover it.
        let mut d = def();
        d.id = "ut:tram".into();
        d.model_parts = vec![
            "body".into(),
            "cab".into(),
            "wheels".into(),
            "doors_left".into(),
            "doors_right".into(),
            "lights_front".into(),
            "lights_rear".into(),
            "pantograph".into(),
        ];
        let s = VehicleState::new("v", "ut:tram", Vec3::default(), 0.0);
        let parts = build_parts(&d, &s, Lod::Full, 0.0);
        assert!(parts.iter().any(|p| p.part.starts_with("wheel")));
        assert!(parts.iter().any(|p| p.part == "pantograph"));
        assert!(!parts.iter().any(|p| p.part == "levitation_skirt"));
    }

    #[test]
    fn parts_respect_lod_and_state() {
        let d = def();
        let mut s = VehicleState::new("v", "ut:t", Vec3::default(), 0.0);
        assert_eq!(build_parts(&d, &s, Lod::BodyOnly, 0.0).len(), 1);
        assert!(build_parts(&d, &s, Lod::Full, 0.0).len() >= 6);
        s.lights_on = true;
        let parts = build_parts(&d, &s, Lod::Full, 0.0);
        assert!(parts.iter().any(|p| p.part == "headlight_glow"));
        assert!(build_parts(&d, &s, Lod::Culled, 0.0).is_empty());
    }

    #[test]
    fn helicopter_has_a_rotor_and_skids_instead_of_wheels() {
        let mut d = def();
        d.id = "ut:helicopter".into();
        d.model_parts = ["body", "rotor", "tail", "skids", "lights_front"].map(String::from).to_vec();
        let s = VehicleState::new("v", "ut:helicopter", Vec3::default(), 0.0);
        let parts = build_parts(&d, &s, Lod::Full, 0.0);
        assert_eq!(parts.iter().filter(|p| p.part == "rotor").count(), 2);
        assert_eq!(parts.iter().filter(|p| p.part == "skid").count(), 2);
        assert!(!parts.iter().any(|p| p.part.starts_with("wheel")));
    }
}
