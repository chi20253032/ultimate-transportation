//! Taxi service state machine (Java edition: session 2's taxi +
//! the post-session-2 bug-fix round — `TaxiService` phases and the
//! RETURNING behaviour).
//!
//! A taxi is an ordinary road vehicle driven by the road autopilot
//! (`crate::roadnav::RoadAutopilot`); this module owns only the
//! service phases around the drives:
//!
//! ```text
//! Idle --dispatch--> ToPickup --arrived--> Waiting --boarded--> ToDestination
//!   ^                                                              |
//!   |                                                        ride complete /
//!   |                                                        mid-ride disembark /
//!   +---- parked ---- Returning <----------- waiting timeout -----+
//! ```
//!
//! After a ride ends for ANY reason (completion, the passenger
//! getting out mid-ride, or nobody boarding before the waiting
//! timeout), the taxi returns by itself: to the nearest reachable
//! parking spot, else to its dispatch spawn point ("home"), else it
//! is released on the spot. Re-boarding during the return rejoins
//! the session instead of cancelling it (bug-fix round).
//!
//! The platform runs the actual drives and feeds this machine the
//! events; parking-spot reachability is the platform's answer (it
//! owns the planner), supplied as an ordered candidate list.

use crate::math::Vec3;

/// How long a taxi waits at the pickup point for its passenger
/// before giving up and returning. (Assumption: the Java edition's
/// waiting timeout value was not recoverable from its reports; the
/// behaviour — timeout triggers the same return as a completed
/// ride — is the ported part. Flagged in horizon/PARITY.md.)
pub const WAITING_TIMEOUT_S: f64 = 60.0;

/// Taxi service phases.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TaxiPhase {
    /// Available for dispatch.
    Idle,
    /// Driving to the requesting player.
    ToPickup,
    /// At the pickup point, waiting for the passenger to board.
    Waiting,
    /// Carrying the passenger to the destination.
    ToDestination,
    /// Driving itself back to parking / home after a ride.
    Returning,
}

/// Why a ride ended (drives the return decision uniformly).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RideEnd {
    Completed,
    PassengerDisembarked,
    WaitingTimedOut,
}

/// What the platform should do next, as decided by the machine.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum TaxiAction {
    /// Nothing new: keep running the current drive / wait.
    None,
    /// Start a drive to this point (pickup, destination, or the
    /// chosen return target).
    DriveTo(Vec3),
    /// The session is over: release the taxi where it stands.
    Release,
}

/// One taxi's service state.
#[derive(Debug, Clone)]
pub struct TaxiService {
    phase: TaxiPhase,
    /// The player who requested the current ride.
    requester: Option<String>,
    /// Where this taxi was dispatched from (its return fallback).
    home: Vec3,
    wait_s: f64,
}

impl TaxiService {
    pub fn new(home: Vec3) -> Self {
        Self { phase: TaxiPhase::Idle, requester: None, home, wait_s: 0.0 }
    }

    pub fn phase(&self) -> TaxiPhase {
        self.phase
    }

    pub fn requester(&self) -> Option<&str> {
        self.requester.as_deref()
    }

    pub fn home(&self) -> Vec3 {
        self.home
    }

    /// Dispatch an idle taxi to pick up `requester` at
    /// `pickup_pos`. Refused (returns [`TaxiAction::None`] with the
    /// phase unchanged) when the taxi is not idle — except during
    /// [`TaxiPhase::Returning`], where a NEW request simply takes
    /// the taxi over (it is already out and available).
    pub fn dispatch(&mut self, requester: &str, pickup_pos: Vec3) -> TaxiAction {
        match self.phase {
            TaxiPhase::Idle | TaxiPhase::Returning => {
                self.phase = TaxiPhase::ToPickup;
                self.requester = Some(requester.to_string());
                self.wait_s = 0.0;
                TaxiAction::DriveTo(pickup_pos)
            }
            _ => TaxiAction::None,
        }
    }

    /// The current drive leg arrived. `parking_candidates` is the
    /// platform's nearest-first list of reachable parking spots
    /// (used only when a return begins).
    pub fn on_arrived(&mut self, parking_candidates: &[Vec3]) -> TaxiAction {
        match self.phase {
            TaxiPhase::ToPickup => {
                self.phase = TaxiPhase::Waiting;
                self.wait_s = 0.0;
                TaxiAction::None
            }
            TaxiPhase::ToDestination => self.begin_return(RideEnd::Completed, parking_candidates),
            TaxiPhase::Returning => {
                self.phase = TaxiPhase::Idle;
                self.requester = None;
                TaxiAction::None
            }
            _ => TaxiAction::None,
        }
    }

    /// The passenger boarded while the taxi was waiting: start the
    /// ride to `destination`. Also honoured during
    /// [`TaxiPhase::Returning`] — re-boarding rejoins the session
    /// (the return is abandoned, the ride continues).
    pub fn on_boarded(&mut self, destination: Vec3) -> TaxiAction {
        match self.phase {
            TaxiPhase::Waiting | TaxiPhase::Returning => {
                self.phase = TaxiPhase::ToDestination;
                TaxiAction::DriveTo(destination)
            }
            _ => TaxiAction::None,
        }
    }

    /// The passenger got out mid-ride: the ride ends and the taxi
    /// returns, exactly as if it had completed.
    pub fn on_disembarked(&mut self, parking_candidates: &[Vec3]) -> TaxiAction {
        match self.phase {
            TaxiPhase::ToDestination => self.begin_return(RideEnd::PassengerDisembarked, parking_candidates),
            _ => TaxiAction::None,
        }
    }

    /// Per-tick update (the waiting timeout lives here).
    pub fn tick(&mut self, dt: f64, parking_candidates: &[Vec3]) -> TaxiAction {
        if self.phase == TaxiPhase::Waiting {
            self.wait_s += dt;
            if self.wait_s >= WAITING_TIMEOUT_S {
                return self.begin_return(RideEnd::WaitingTimedOut, parking_candidates);
            }
        }
        TaxiAction::None
    }

    /// The uniform return decision: nearest reachable parking spot
    /// first, then home, then release on the spot.
    fn begin_return(&mut self, _reason: RideEnd, parking_candidates: &[Vec3]) -> TaxiAction {
        self.requester = None;
        if let Some(&spot) = parking_candidates.first() {
            self.phase = TaxiPhase::Returning;
            TaxiAction::DriveTo(spot)
        } else if self.phase != TaxiPhase::Idle {
            // No parking known: fall back to the dispatch point.
            // (When even that is unreachable the platform reports
            // the leg as failed and calls on_return_failed.)
            self.phase = TaxiPhase::Returning;
            TaxiAction::DriveTo(self.home)
        } else {
            TaxiAction::Release
        }
    }

    /// The return leg itself failed (no route to parking or home):
    /// release the taxi on the spot (Java: "else is released on the
    /// spot").
    pub fn on_return_failed(&mut self) -> TaxiAction {
        if self.phase == TaxiPhase::Returning {
            self.phase = TaxiPhase::Idle;
            self.requester = None;
        }
        TaxiAction::Release
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn svc() -> TaxiService {
        TaxiService::new(Vec3::new(0.0, 64.0, 0.0))
    }

    #[test]
    fn full_ride_cycle_returns_to_the_nearest_parking_spot() {
        let mut t = svc();
        let pickup = Vec3::new(50.0, 64.0, 0.0);
        let dest = Vec3::new(120.0, 64.0, 30.0);
        let parking = vec![Vec3::new(118.0, 64.0, 28.0), Vec3::new(10.0, 64.0, 0.0)];
        assert_eq!(t.dispatch("alice", pickup), TaxiAction::DriveTo(pickup));
        assert_eq!(t.phase(), TaxiPhase::ToPickup);
        // A second dispatch while busy is refused.
        assert_eq!(t.dispatch("bob", pickup), TaxiAction::None);
        assert_eq!(t.on_arrived(&parking), TaxiAction::None);
        assert_eq!(t.phase(), TaxiPhase::Waiting);
        assert_eq!(t.on_boarded(dest), TaxiAction::DriveTo(dest));
        assert_eq!(t.phase(), TaxiPhase::ToDestination);
        // Ride completes: return to the NEAREST parking candidate.
        assert_eq!(t.on_arrived(&parking), TaxiAction::DriveTo(parking[0]));
        assert_eq!(t.phase(), TaxiPhase::Returning);
        assert_eq!(t.on_arrived(&parking), TaxiAction::None);
        assert_eq!(t.phase(), TaxiPhase::Idle);
    }

    #[test]
    fn waiting_timeout_and_midride_disembark_also_return() {
        let mut t = svc();
        let parking = vec![Vec3::new(5.0, 64.0, 5.0)];
        t.dispatch("alice", Vec3::new(50.0, 64.0, 0.0));
        t.on_arrived(&parking);
        // Nobody boards: after the timeout the taxi returns.
        let mut act = TaxiAction::None;
        for _ in 0..(WAITING_TIMEOUT_S as usize + 2) {
            let a = t.tick(1.0, &parking);
            if a != TaxiAction::None {
                act = a;
                break;
            }
        }
        assert_eq!(act, TaxiAction::DriveTo(parking[0]));
        assert_eq!(t.phase(), TaxiPhase::Returning);
        // Re-boarding during the return rejoins the session.
        let dest = Vec3::new(80.0, 64.0, 0.0);
        assert_eq!(t.on_boarded(dest), TaxiAction::DriveTo(dest));
        assert_eq!(t.phase(), TaxiPhase::ToDestination);
        // Mid-ride disembark: same return behaviour.
        assert_eq!(t.on_disembarked(&parking), TaxiAction::DriveTo(parking[0]));
        assert_eq!(t.phase(), TaxiPhase::Returning);
    }

    #[test]
    fn return_falls_back_to_home_then_release() {
        let mut t = svc();
        // No parking candidates at all: return home.
        t.dispatch("alice", Vec3::new(50.0, 64.0, 0.0));
        t.on_arrived(&[]);
        t.on_boarded(Vec3::new(90.0, 64.0, 0.0));
        assert_eq!(t.on_arrived(&[]), TaxiAction::DriveTo(Vec3::new(0.0, 64.0, 0.0)));
        assert_eq!(t.phase(), TaxiPhase::Returning);
        // The home leg fails too: released on the spot, idle again.
        assert_eq!(t.on_return_failed(), TaxiAction::Release);
        assert_eq!(t.phase(), TaxiPhase::Idle);
        // And an idle taxi can be dispatched again (the Java round
        // verified re-dispatch after return in every cycle).
        assert_eq!(
            t.dispatch("carol", Vec3::new(20.0, 64.0, 0.0)),
            TaxiAction::DriveTo(Vec3::new(20.0, 64.0, 0.0))
        );
    }
}
