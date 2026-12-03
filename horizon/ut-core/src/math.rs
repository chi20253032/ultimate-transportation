//! Math primitives for the transportation core. No platform dependency.

use serde::{Deserialize, Serialize};
use std::ops::{Add, Mul, Sub};

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize, Default)]
pub struct Vec3 {
    pub x: f64,
    pub y: f64,
    pub z: f64,
}

impl Vec3 {
    pub fn new(x: f64, y: f64, z: f64) -> Self {
        Self { x, y, z }
    }
    pub fn length(&self) -> f64 {
        (self.x * self.x + self.y * self.y + self.z * self.z).sqrt()
    }
    pub fn distance(&self, other: &Vec3) -> f64 {
        (*self - *other).length()
    }
    pub fn lerp(&self, other: &Vec3, t: f64) -> Vec3 {
        *self + (*other - *self) * t
    }
    pub fn normalized(&self) -> Vec3 {
        let l = self.length();
        if l < 1e-9 {
            Vec3::default()
        } else {
            *self * (1.0 / l)
        }
    }
    /// Rotate this vector around the Y axis by `yaw_deg` degrees (Minecraft convention:
    /// yaw 0 faces +Z/south, increasing yaw turns towards -X/west... we keep the
    /// standard math rotation and let adapters map conventions).
    pub fn rotate_y(&self, yaw_deg: f64) -> Vec3 {
        let r = yaw_deg.to_radians();
        let (s, c) = (r.sin(), r.cos());
        Vec3::new(self.x * c + self.z * s, self.y, -self.x * s + self.z * c)
    }
}

impl Add for Vec3 {
    type Output = Vec3;
    fn add(self, o: Vec3) -> Vec3 {
        Vec3::new(self.x + o.x, self.y + o.y, self.z + o.z)
    }
}
impl Sub for Vec3 {
    type Output = Vec3;
    fn sub(self, o: Vec3) -> Vec3 {
        Vec3::new(self.x - o.x, self.y - o.y, self.z - o.z)
    }
}
impl Mul<f64> for Vec3 {
    type Output = Vec3;
    fn mul(self, s: f64) -> Vec3 {
        Vec3::new(self.x * s, self.y * s, self.z * s)
    }
}

/// Axis-aligned bounding box used for vehicle collision queries.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct Aabb {
    pub min: Vec3,
    pub max: Vec3,
}

impl Aabb {
    /// Build the world-space AABB of a vehicle centred at `pos`, facing `yaw_deg`,
    /// from its local length (z) / width (x) / height (y).
    pub fn for_vehicle(pos: Vec3, yaw_deg: f64, length: f64, width: f64, height: f64) -> Aabb {
        let corners = [
            Vec3::new(-width / 2.0, 0.0, -length / 2.0),
            Vec3::new(width / 2.0, 0.0, -length / 2.0),
            Vec3::new(-width / 2.0, 0.0, length / 2.0),
            Vec3::new(width / 2.0, 0.0, length / 2.0),
        ];
        let mut min = Vec3::new(f64::MAX, pos.y, f64::MAX);
        let mut max = Vec3::new(f64::MIN, pos.y + height, f64::MIN);
        for c in corners {
            let w = c.rotate_y(yaw_deg) + pos;
            min.x = min.x.min(w.x);
            min.z = min.z.min(w.z);
            max.x = max.x.max(w.x);
            max.z = max.z.max(w.z);
        }
        Aabb { min, max }
    }
    pub fn intersects(&self, other: &Aabb) -> bool {
        self.min.x < other.max.x
            && self.max.x > other.min.x
            && self.min.y < other.max.y
            && self.max.y > other.min.y
            && self.min.z < other.max.z
            && self.max.z > other.min.z
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn distance_and_lerp() {
        let a = Vec3::new(0.0, 0.0, 0.0);
        let b = Vec3::new(3.0, 0.0, 4.0);
        assert!((a.distance(&b) - 5.0).abs() < 1e-9);
        let mid = a.lerp(&b, 0.5);
        assert!((mid.x - 1.5).abs() < 1e-9 && (mid.z - 2.0).abs() < 1e-9);
    }

    #[test]
    fn aabb_intersection() {
        let a = Aabb::for_vehicle(Vec3::new(0.0, 64.0, 0.0), 0.0, 20.0, 3.0, 3.6);
        let b = Aabb::for_vehicle(Vec3::new(0.0, 64.0, 5.0), 0.0, 20.0, 3.0, 3.6);
        let c = Aabb::for_vehicle(Vec3::new(100.0, 64.0, 100.0), 0.0, 4.0, 2.0, 1.5);
        assert!(a.intersects(&b));
        assert!(!a.intersects(&c));
    }
}
