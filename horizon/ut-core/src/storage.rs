//! In-vehicle storage ("chest") data model (Java edition, session
//! 4, Team C: `dev.ut.storage`).
//!
//! Every vehicle owns a 27-slot storage (one chest's worth), keyed
//! by the vehicle's uuid. The storage is pure data — item stacks in
//! an array — exactly like the vehicles themselves: no block entity
//! and no game entity is ever created for it. It persists with the
//! world (the platform serialises [`ChestStore`] alongside the
//! vehicle snapshot) and travels with the vehicle.
//!
//! ut-core has no item registry, so an item stack is the minimal
//! data triple (id, count, optional tag string standing in for the
//! Java edition's component/NBT data). The platform maps its native
//! item type onto this at the boundary.

use serde::{Deserialize, Serialize};
use std::collections::HashMap;

/// Slots per vehicle storage: one single chest (Java: `SLOTS`).
pub const CHEST_SLOTS: usize = 27;

/// One item stack in a storage slot. `tag` carries opaque
/// platform item data (the Java edition's stack components) as a
/// string; core logic never interprets it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ItemStack {
    pub id: String,
    pub count: u32,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub tag: Option<String>,
}

impl ItemStack {
    pub fn new(id: impl Into<String>, count: u32) -> Self {
        Self { id: id.into(), count, tag: None }
    }

    pub fn is_empty(&self) -> bool {
        self.count == 0 || self.id.is_empty()
    }
}

/// The 27 slots of one vehicle's storage.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct VehicleChest {
    pub slots: Vec<Option<ItemStack>>,
}

impl Default for VehicleChest {
    fn default() -> Self {
        Self { slots: vec![None; CHEST_SLOTS] }
    }
}

impl VehicleChest {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn get(&self, slot: usize) -> Option<&ItemStack> {
        self.slots.get(slot).and_then(|s| s.as_ref()).filter(|s| !s.is_empty())
    }

    pub fn is_empty(&self) -> bool {
        self.slots.iter().all(|s| s.as_ref().map_or(true, |i| i.is_empty()))
    }

    /// Place a stack, replacing the slot's contents; returns the
    /// previous contents (Java `Inventory.setStack` semantics).
    pub fn set(&mut self, slot: usize, stack: Option<ItemStack>) -> Option<ItemStack> {
        if slot >= CHEST_SLOTS {
            return None;
        }
        let stack = stack.filter(|s| !s.is_empty());
        std::mem::replace(&mut self.slots[slot], stack)
    }

    /// Take up to `amount` items from a slot (Java
    /// `Inventories.splitStack`): returns what was taken; the slot
    /// keeps the remainder or empties.
    pub fn split(&mut self, slot: usize, amount: u32) -> Option<ItemStack> {
        let cur = self.slots.get_mut(slot)?.as_mut()?;
        if cur.is_empty() || amount == 0 {
            return None;
        }
        let taken = amount.min(cur.count);
        let mut out = cur.clone();
        out.count = taken;
        cur.count -= taken;
        if cur.count == 0 {
            self.slots[slot] = None;
        }
        Some(out)
    }

    /// Remove and return a slot's whole stack (Java
    /// `Inventories.removeStack`).
    pub fn take_all(&mut self, slot: usize) -> Option<ItemStack> {
        if slot >= CHEST_SLOTS {
            return None;
        }
        self.slots[slot].take().filter(|s| !s.is_empty())
    }

    /// All non-empty stacks (for the removal drop, below).
    pub fn contents(&self) -> Vec<ItemStack> {
        self.slots.iter().filter_map(|s| s.clone()).filter(|s| !s.is_empty()).collect()
    }
}

/// Every vehicle's storage, keyed by vehicle uuid. Persisted as
/// JSON by the platform (the Java edition uses a PersistentState
/// keyed `ultimate_transportation_vehicle_chests`; the format here
/// is the same shape: uuid -> 27 slots).
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct ChestStore {
    pub chests: HashMap<String, VehicleChest>,
}

impl ChestStore {
    pub fn new() -> Self {
        Self::default()
    }

    /// The storage of a vehicle, created empty on first access
    /// (Java: lazy materialisation in `VehicleChestStore`).
    pub fn chest_mut(&mut self, vehicle_uuid: &str) -> &mut VehicleChest {
        self.chests.entry(vehicle_uuid.to_string()).or_default()
    }

    pub fn chest(&self, vehicle_uuid: &str) -> Option<&VehicleChest> {
        self.chests.get(vehicle_uuid)
    }

    /// The vehicle was removed from the world: its storage entry is
    /// dropped and the contents are returned so the platform can
    /// scatter them as item drops at the vehicle's last position
    /// (Java session 4 chose "drop on the spot", the vanilla broken-
    /// chest behaviour; the drops are items in the world, never a
    /// vehicle entity).
    pub fn on_vehicle_removed(&mut self, vehicle_uuid: &str) -> Vec<ItemStack> {
        match self.chests.remove(vehicle_uuid) {
            Some(chest) => chest.contents(),
            None => Vec::new(),
        }
    }

    pub fn save_json(&self) -> Result<String, serde_json::Error> {
        serde_json::to_string(self)
    }

    pub fn load_json(&mut self, json: &str) -> Result<usize, serde_json::Error> {
        let other: ChestStore = serde_json::from_str(json)?;
        let n = other.chests.len();
        self.chests = other.chests;
        Ok(n)
    }
}

/// May `player` open this vehicle's storage right now? Mirrors the
/// Java edition's server-side validation (which is also re-checked
/// continuously while the screen is open):
///
/// * the player is aboard the vehicle (any seat, sitting or
///   standing), OR
/// * the player stands within `vehicle_length / 2 + 8` metres of the
///   vehicle centre,
///
/// and, for a locked road vehicle, the player must hold its key —
/// exactly the boarding rule.
pub fn can_open_storage(
    aboard: bool,
    distance_m: f64,
    vehicle_length_m: f64,
    locked: bool,
    has_key: bool,
) -> bool {
    let near = aboard || distance_m <= vehicle_length_m / 2.0 + 8.0;
    near && (!locked || has_key)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn chest_holds_27_slots_and_stacks_split_and_take() {
        let mut chest = VehicleChest::new();
        assert_eq!(chest.slots.len(), CHEST_SLOTS);
        assert!(chest.is_empty());
        chest.set(0, Some(ItemStack::new("minecraft:dirt", 64)));
        chest.set(26, Some(ItemStack::new("minecraft:stone", 3)));
        assert_eq!(chest.get(0).unwrap().count, 64);
        // Split leaves the remainder.
        let taken = chest.split(0, 10).unwrap();
        assert_eq!(taken.count, 10);
        assert_eq!(chest.get(0).unwrap().count, 54);
        // Splitting more than present empties the slot.
        let taken = chest.split(0, 100).unwrap();
        assert_eq!(taken.count, 54);
        assert!(chest.get(0).is_none());
        // Take-all returns the whole stack once.
        assert_eq!(chest.take_all(26).unwrap().count, 3);
        assert!(chest.take_all(26).is_none());
        // Out-of-range slots are inert.
        assert!(chest.set(27, Some(ItemStack::new("minecraft:dirt", 1))).is_none());
        assert!(chest.is_empty());
    }

    #[test]
    fn store_persists_and_removal_returns_the_contents_for_dropping() {
        let mut store = ChestStore::new();
        store.chest_mut("veh-1").set(4, Some(ItemStack::new("minecraft:iron_ingot", 7)));
        store.chest_mut("veh-2").set(0, Some(ItemStack::new("minecraft:apple", 1)));
        let json = store.save_json().unwrap();
        let mut back = ChestStore::new();
        assert_eq!(back.load_json(&json).unwrap(), 2);
        assert_eq!(back.chest("veh-1").unwrap().get(4).unwrap().count, 7);
        // Removal: contents come back for the drop, entry is gone,
        // the other vehicle's storage is untouched.
        let dropped = back.on_vehicle_removed("veh-1");
        assert_eq!(dropped.len(), 1);
        assert_eq!(dropped[0].id, "minecraft:iron_ingot");
        assert!(back.chest("veh-1").is_none());
        assert!(back.chest("veh-2").is_some());
        assert!(back.on_vehicle_removed("veh-unknown").is_empty());
    }

    #[test]
    fn open_rule_matches_the_java_boarding_rule() {
        // Aboard: always in reach.
        assert!(can_open_storage(true, 500.0, 4.4, false, false));
        // Standing by: within length/2 + 8 m (4.4 m car -> 10.2 m).
        assert!(can_open_storage(false, 10.2, 4.4, false, false));
        assert!(!can_open_storage(false, 10.3, 4.4, false, false));
        // Locked: the key is required even aboard.
        assert!(!can_open_storage(true, 0.0, 4.4, true, false));
        assert!(can_open_storage(true, 0.0, 4.4, true, true));
        assert!(!can_open_storage(false, 50.0, 4.4, true, true), "key does not extend reach");
    }
}
