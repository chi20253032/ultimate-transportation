//! Road-vehicle terrain following and simple collision: the pure math
//! behind the Java edition's session-15 implementation
//! (`VehicleManager.applyRoadPhysics`).
//!
//! The platform layer samples the ground: at the vehicle's front,
//! centre and rear it finds the top face of the first block with a
//! collision shape, scanning from +2 m to -16 m around the vehicle's
//! current height (on a bridge the deck is the road; the water below is
//! not seen). Everything after sampling is decided here:
//!
//! * the target height is the mean of the front/rear samples, with
//!   crest protection (a higher centre sample wins), and the pitch is
//!   `atan2(front - rear, sample distance)`, nose-up positive;
//! * a rise of more than [`MAX_STEP_UP_M`] between neighbouring
//!   samples along the path is a wall, not a slope;
//! * the vertical follow is rate-limited: at most [`MAX_STEP_UP_M`]
//!   per 1/20 s tick upwards, [`MAX_FALL_MPS`] downwards, with a plain
//!   fall (and re-landing) when no sample finds ground;
//! * vehicle-vs-vehicle contact is a top-down SAT overlap test of the
//!   two oriented rectangles, tolerating [`CONTACT_ALLOWANCE_M`] of
//!   penetration.
//!
//! Open water on the path (fluid above solid ground) is a stop
//! condition in the Java edition's path scan; that scan lives in the
//! platform layer with block access, so it is not modelled here. See
//! docs/LIMITATIONS.md.

use crate::math::Vec3;

/// Largest rise (m) a road vehicle steps up automatically, per tick in
/// the Java edition (its scan runs at 20 Hz).
pub const MAX_STEP_UP_M: f64 = 1.15;
/// Fastest descent (m/s) while following terrain down.
pub const MAX_FALL_MPS: f64 = 14.0;
/// Penetration (m) still counted as mere contact in the
/// vehicle-vs-vehicle test.
pub const CONTACT_ALLOWANCE_M: f64 = 0.1;

/// Ground heights sampled around a road vehicle: the road surface y at
/// its front, centre and rear sample points (`None` = no ground found
/// in the scan range at that point).
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub struct GroundSamples {
    pub front: Option<f64>,
    pub center: Option<f64>,
    pub rear: Option<f64>,
}

/// Target ride height from the samples: mean of front and rear, with
/// crest protection — when the centre sample is higher than that mean
/// (straddling a crest), the centre wins. Missing front/rear samples
/// fall back to whichever samples exist; no samples at all returns
/// `None` (the vehicle is over a void and should simply fall).
pub fn target_height(samples: &GroundSamples) -> Option<f64> {
    let ends = match (samples.front, samples.rear) {
        (Some(f), Some(r)) => Some((f + r) / 2.0),
        (Some(f), None) => Some(f),
        (None, Some(r)) => Some(r),
        (None, None) => None,
    };
    match (ends, samples.center) {
        (Some(e), Some(c)) => Some(e.max(c)),
        (Some(e), None) => Some(e),
        (None, Some(c)) => Some(c),
        (None, None) => None,
    }
}

/// Pitch (degrees, nose-up positive) implied by the front/rear
/// samples, `atan2(front - rear, sample_distance_m)`. Returns 0 when
/// either end sample is missing.
pub fn pitch_deg(samples: &GroundSamples, sample_distance_m: f64) -> f64 {
    match (samples.front, samples.rear) {
        (Some(f), Some(r)) if sample_distance_m > 0.0 => {
            (f - r).atan2(sample_distance_m).to_degrees()
        }
        _ => 0.0,
    }
}

/// Is a rise of `rise_m` between two neighbouring path samples a wall
/// (stop) rather than a climbable slope?
pub fn is_wall(rise_m: f64) -> bool {
    rise_m > MAX_STEP_UP_M
}

/// One step of the vertical follow: move `current_y` towards
/// `target_y`, rising at most [`MAX_STEP_UP_M`] per 1/20 s tick and
/// sinking at most [`MAX_FALL_MPS`].
pub fn follow_y(current_y: f64, target_y: f64, dt: f64) -> f64 {
    let max_up = MAX_STEP_UP_M * (dt * 20.0);
    let max_down = MAX_FALL_MPS * dt;
    if target_y > current_y {
        (current_y + max_up).min(target_y)
    } else {
        (current_y - max_down).max(target_y)
    }
}

/// A vehicle footprint on the ground plane: centre, facing yaw
/// (degrees, ut-core convention) and length/width.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Footprint {
    pub center: Vec3,
    pub yaw_deg: f64,
    pub length: f64,
    pub width: f64,
}

impl Footprint {
    /// Corner offsets in the footprint's local frame (x = width axis,
    /// z = length axis), shrunk by `shrink` on every side.
    fn corners(&self, shrink: f64) -> [(f64, f64); 4] {
        let hl = (self.length / 2.0 - shrink).max(0.0);
        let hw = (self.width / 2.0 - shrink).max(0.0);
        let r = self.yaw_deg.to_radians();
        let (s, c) = (r.sin(), r.cos());
        // Local (x, z) -> world (x, z), the inverse of Vec3::rotate_y's
        // convention applied consistently to both footprints; SAT only
        // needs both in the same frame.
        [(-hw, -hl), (hw, -hl), (-hw, hl), (hw, hl)].map(|(lx, lz)| {
            (
                self.center.x + lx * c + lz * s,
                self.center.z - lx * s + lz * c,
            )
        })
    }

    /// The two separating axes of this footprint (its local x and z
    /// directions in world space).
    fn axes(&self) -> [(f64, f64); 2] {
        let r = self.yaw_deg.to_radians();
        let (s, c) = (r.sin(), r.cos());
        [(c, -s), (s, c)]
    }
}

fn project(corners: &[(f64, f64); 4], axis: (f64, f64)) -> (f64, f64) {
    let mut lo = f64::INFINITY;
    let mut hi = f64::NEG_INFINITY;
    for &(x, z) in corners {
        let d = x * axis.0 + z * axis.1;
        lo = lo.min(d);
        hi = hi.max(d);
    }
    (lo, hi)
}

/// Top-down SAT overlap test of two oriented footprints, tolerating
/// [`CONTACT_ALLOWANCE_M`] of penetration (both footprints are shrunk
/// by half the allowance): true when the vehicles are in contact or
/// overlapping beyond the allowance.
pub fn footprints_overlap(a: &Footprint, b: &Footprint) -> bool {
    let shrink = CONTACT_ALLOWANCE_M / 2.0;
    let ca = a.corners(shrink);
    let cb = b.corners(shrink);
    for axis in a.axes().into_iter().chain(b.axes()) {
        let (alo, ahi) = project(&ca, axis);
        let (blo, bhi) = project(&cb, axis);
        if ahi < blo || bhi < alo {
            return false;
        }
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    fn samples(front: f64, center: f64, rear: f64) -> GroundSamples {
        GroundSamples { front: Some(front), center: Some(center), rear: Some(rear) }
    }

    #[test]
    fn target_height_averages_the_ends_and_protects_crests() {
        // On a uniform slope: mean of the ends.
        assert_eq!(target_height(&samples(104.0, 103.0, 102.0)), Some(103.0));
        // Straddling a crest: the higher centre wins.
        assert_eq!(target_height(&samples(102.0, 104.0, 102.0)), Some(104.0));
        // Missing ends fall back gracefully; nothing at all -> None.
        let s = GroundSamples { front: None, center: Some(70.0), rear: None };
        assert_eq!(target_height(&s), Some(70.0));
        assert_eq!(target_height(&GroundSamples::default()), None);
        // The session-15 in-world bus case: front/rear mean 102.5 with
        // centre crest 103.0 -> the bus rode at 103.0.
        assert_eq!(target_height(&samples(103.0, 103.0, 102.0)), Some(103.0));
    }

    #[test]
    fn pitch_follows_the_slope() {
        // 8.4 m sample spacing (a bus), 2 m rise front over rear.
        let p = pitch_deg(&samples(104.0, 103.0, 102.0), 8.4);
        assert!((p - 13.39).abs() < 0.05, "pitch {p}");
        // Downhill is nose-down (negative).
        assert!(pitch_deg(&samples(102.0, 103.0, 104.0), 8.4) < 0.0);
        // Missing samples: level.
        let s = GroundSamples { front: None, center: Some(1.0), rear: Some(1.0) };
        assert_eq!(pitch_deg(&s, 8.4), 0.0);
    }

    #[test]
    fn wall_threshold_and_follow_rates() {
        assert!(!is_wall(1.0)); // one-block step: climbable
        assert!(!is_wall(MAX_STEP_UP_M));
        assert!(is_wall(2.0)); // two-block wall: stop
        // One tick (1/20 s) up a step: at most 1.15 m of rise.
        assert_eq!(follow_y(100.0, 105.0, 0.05), 101.15);
        // Downhill: at most 14 m/s * dt.
        assert!((follow_y(105.0, 100.0, 0.05) - 104.3).abs() < 1e-9);
        // Already at the target: no motion.
        assert_eq!(follow_y(100.0, 100.0, 0.05), 100.0);
    }

    #[test]
    fn footprint_contact_matches_the_session15_numbers() {
        // Session 15: a car (4.4 m) stopped against a parked bus
        // (11.0 m), same heading, at a centre distance of
        // (4.4 + 11.0) / 2 - 0.1 allowance = 7.6 m.
        let bus = Footprint { center: Vec3::new(0.0, 64.0, 0.0), yaw_deg: 0.0, length: 11.0, width: 2.5 };
        let car_at = |z: f64| Footprint { center: Vec3::new(0.0, 64.0, z), yaw_deg: 0.0, length: 4.4, width: 1.8 };
        assert!(footprints_overlap(&car_at(-7.59), &bus), "contact just inside the threshold");
        assert!(!footprints_overlap(&car_at(-7.8), &bus), "clear 0.2 m before it");
        // Side by side with a lane gap: no contact.
        let side = Footprint { center: Vec3::new(3.0, 64.0, 0.0), yaw_deg: 0.0, length: 4.4, width: 1.8 };
        assert!(!footprints_overlap(&side, &bus));
        // Crossing at 90 degrees through the bus's middle: contact.
        let cross = Footprint { center: Vec3::new(0.0, 64.0, 0.0), yaw_deg: 90.0, length: 4.4, width: 1.8 };
        assert!(footprints_overlap(&cross, &bus));
    }
}
