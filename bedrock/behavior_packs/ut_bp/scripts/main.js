/**
 * ULTIMATE TRANSPORTATION — Bedrock Edition (behavior pack scripts)
 *
 * HARD RULE: no entities are used for vehicles. Nothing in this file calls
 * spawnEntity, and the pack defines no custom entities. A vehicle is:
 *   1. a data object persisted in world Dynamic Properties, and
 *   2. a set of BLOCKS placed in the world (its "body pattern").
 * Movement re-places the block pattern step by step (1-block steps — the
 * only entity-free motion the official Bedrock API supports; see
 * docs/RESEARCH.md for the honest limitations).
 *
 * Realms: only stable APIs (@minecraft/server, @minecraft/server-ui) are
 * used. @minecraft/server-admin and @minecraft/server-net are NOT used
 * (they are disabled on Realms). Per-tick work is capped for the script
 * watchdog.
 *
 * Session 10 expansion: vehicle definitions now cover all 7 types of
 * common/vehicle-definitions.json with matching performance figures and
 * seat counts; the railway signal logic (block occupancy / aspects) is
 * ported from the shared core (Java SignalLogic / Rust `signal` module);
 * departure boards combine the timetable with a deterministic simulated
 * service state (the Bedrock counterpart of the Java autopilot), and the
 * forms gained signal / service-status views, seat assignment, consist
 * uncoupling and plane altitude steps.
 *
 * Follow-up update (2026-11-19, pack 0.3.0) — Bedrock parity with the
 * final Java state (sessions 13-18):
 *   - 8th vehicle type ut:freight_truck (Java session 17).
 *   - Second railway line ut:airport_express (Java session 13) with the
 *     same geometry as common/routes-example.json; departure boards are
 *     now station-centric with per-route sections and transfer guidance
 *     at the shared stations (Central / Airport).
 *   - Multi-train operation (Java session 16) is approximated by a
 *     deterministic shuttle FLEET simulation: trains shuttle end to end
 *     with station dwells, and a block-conflict pass holds a train back
 *     when it would close to within one consist span + 3 m of another
 *     train. Signal aspects and board live status derive from the
 *     fleet. There is still no physical autopilot on Bedrock.
 *   - Passenger information (Java session 18): "まもなく到着します"
 *     approach status from fleet ETAs, and "（N分遅れ）" on the board
 *     row served by a train that lost time to block conflicts.
 *   - Platform doors (Java session 14) cannot be rendered on Bedrock;
 *     the board shows their state only (ホームドア: 開/閉 from whether a
 *     fleet train is dwelling at the station). Station structure
 *     generation and road terrain following (Java sessions 14/15) are
 *     NOT ported — see bedrock/README.md and docs/LIMITATIONS.md.
 *
 * Session 22 update (2026-11-19, pack 0.4.0) — full Java parity pass:
 *   - 9th/10th vehicle types ut:tram and ut:maglev_shinkansen (Java
 *     sessions 19/20) with block patterns; both also run in the live
 *     layer as extra shuttle services (tram on the loop line, maglev
 *     on the Airport Express) whose positions feed signal occupancy
 *     and the service-status form.
 *   - Retreat/yield (Java session 16) is now approximated in the fleet
 *     conflict pass: a train held by an ONCOMING train retreats to
 *     the previous station (when that platform is clear) instead of
 *     only holding in place; the retreat distance counts as delay.
 *   - Station structures (Java session 14) ARE now generated: a menu
 *     action places platform / safety line / benches / lamps / roof
 *     per station from a fixed plan, and platform doors became
 *     physical glass-pane panels on the platform edge that open
 *     (panels removed) while a fleet train dwells at the station.
 *   - Road terrain following + simple collision (Java session 15):
 *     a road vehicle's step samples the ground ahead — it climbs or
 *     drops up to the scanned surface, and a rise of more than one
 *     block (wall) or a fluid surface stops it.
 *   - Insert-session ports (Java: road autopilot / EV / charging /
 *     keys): road vehicles are battery EVs (city_bus and
 *     freight_truck powerType aligned to the common data) with an
 *     energy level that drains while driving and blocks driving at
 *     zero; charging works on a parking spot with a charger nearby;
 *     vehicles can be locked and driven only by the holder of their
 *     key; and a form-driven autopilot drives a road vehicle to the
 *     nearest parking spot, preferring the road network (A* over
 *     road cells, left-lane offset) and falling back to a direct
 *     Manhattan drive. Java's custom blocks have no stable-API
 *     Bedrock counterpart in this pack, so vanilla stand-ins are
 *     used: road = black_concrete, parking = cyan_concrete,
 *     charger = lightning_rod, key = tripwire_hook with UT lore.
 *
 * Session 5 update (2026-11-22, pack 0.5.0) — Java sessions 2-4 parity:
 *   - 11th vehicle type ut:taxi (Java session 2) with the full taxi
 *     system as simulation logic: dispatch of the nearest idle taxi,
 *     pickup, destination by parking spot / station / raw coordinates
 *     (Java bug-fix round), and the RETURNING phase (Java session 2
 *     fix round) — after a ride, a mid-ride disembark or a pickup
 *     wait timeout the taxi drives itself back to the nearest
 *     parking spot, preferring one with a charger, else its dispatch
 *     position ("home").
 *   - Smartphone as script forms (Java sessions 2-4): taxi, vehicle
 *     management (battery / lock / summon), notices with an unread
 *     count, player-to-player messages, a text-only browser stand-in
 *     note, and the session-5 SNS feed (post / like / timeline).
 *     The SNS was first implemented independently (the Java Team S
 *     design, reports/session5-sns.md, was not available yet) and
 *     then aligned to the final Java semantics in the session-5
 *     second pass: unlimited stored history, newest-50 feed window,
 *     140-character posts, a 1-post-per-5-seconds rate limit,
 *     unique toggle likes, and author-only deletion.
 *   - Autopilot behaviour outcomes from Java session 4: exact-cell
 *     arrival (no overshoot — block steps already arrive exactly),
 *     stuck escalation, and a teleport mode (設定 form, default OFF):
 *     with it ON, an unmanned drive that cannot proceed hops toward
 *     its target in surveyed steps instead of giving up.
 *   - Buried/stuck recovery escalation (Java sessions 3/4): a road
 *     vehicle whose step is terrain-blocked repeatedly is teleported
 *     to the first surveyed landing (straight up, then widening
 *     rings) after 3 consecutive blocked steps.
 *   - Vehicle chest equivalent (Java session 4): per-vehicle storage
 *     data (27 stacks) persisted with the vehicle, moved through a
 *     form-based transfer UI — Bedrock has no container screen for
 *     data-only vehicles, so this is the honest approximation.
 *   - Java-client-only features (photoreal rendering, Web UI/CEF,
 *     FSR/frame generation, OreUI, navi screens, movement smoothing)
 *     are NOT portable and are listed as such in bedrock/PARITY.md.
 *
 * Pack 2.0.0 (2026-12-30) — Java 2.0.0 parity: four more vehicles
 * (shinkansen car, panorama express front and car, helicopter), paint,
 * words on the destination signs, traffic lights and level crossings
 * that the autopilot obeys.
 *
 * Pack 2.1.0: railway lines the players lay themselves, with trains that
 * run on them (see "Own railway lines" below), rides and drives that go on
 * after rejoining, and vehicles that never overwrite a block of the world.
 *
 * Pack 2.2.0: the driver drives with the movement keys, the stick or the
 * touch pad (see "Driving by hand" below), and sounds the horn by sneaking.
 * Tapping a vehicle gets in and out, and nobody breaks one by accident.
 */
import { world, system, ItemStack, BlockPermutation, BlockVolume, InputButton, ButtonState } from "@minecraft/server";
import { ActionFormData, ModalFormData } from "@minecraft/server-ui";

// ---------------------------------------------------------------------------
// Vehicle definitions. Performance figures, power type, model parts and
// seat counts mirror common/vehicle-definitions.json (the shared data all
// three platforms implement). Dimensions/patterns are the block-space
// reduction Bedrock can render: patterns are lists of
// [dx, dy, dz, blockTypeId] in vehicle-local space for yaw = 0 (facing +Z).
// Seat offsets are block-space cells inside the pattern footprint.
// ---------------------------------------------------------------------------
function buildBoxPattern(w, h, l, body, glass) {
  const cells = [];
  for (let x = 0; x < w; x++) {
    for (let z = 0; z < l; z++) {
      cells.push([x, 0, z - Math.floor(l / 2), body]); // floor
      cells.push([x, h - 1, z - Math.floor(l / 2), body]); // roof
      if (x === 0 || x === w - 1) {
        cells.push([x, 1, z - Math.floor(l / 2), glass]); // window band
      }
    }
  }
  return cells;
}

function rowCells(x0, x1, y, z, blockId) {
  const cells = [];
  for (let x = x0; x <= x1; x++) cells.push([x, y, z, blockId]);
  return cells;
}

/**
 * Block-space reduction of the Java maglev (session 20): grey
 * levitation-skirt floor (no wheels), pearl-white roof, glass window
 * band, an indigo (blue_concrete) band near the front, a magenta
 * accent at the rear, and a long streamlined nose stepping down ahead
 * of the box (+Z). Later duplicate cells overwrite earlier ones.
 */
function buildMaglevPattern() {
  const cells = [];
  const W = "minecraft:white_concrete", G = "minecraft:glass", SK = "minecraft:gray_concrete",
    BL = "minecraft:blue_concrete", MG = "minecraft:magenta_concrete";
  for (let z = -7; z <= 3; z++) {
    for (let x = 0; x < 3; x++) {
      cells.push([x, 0, z, SK]); // levitation skirt / floor
      cells.push([x, 2, z, W]); // roof
    }
    cells.push([0, 1, z, G], [2, 1, z, G]); // window band
  }
  for (const z of [2, 3]) cells.push([0, 1, z, BL], [2, 1, z, BL]); // indigo band
  cells.push([0, 1, -7, MG], [2, 1, -7, MG]); // magenta rear accent
  // Nose: full-width step, centre step, lit tip.
  cells.push([0, 0, 4, SK], [1, 0, 4, SK], [2, 0, 4, SK], [1, 1, 4, G]);
  cells.push([1, 0, 5, W], [1, 1, 5, MG]);
  cells.push([1, 0, 6, "minecraft:sea_lantern"]);
  return cells;
}

const DEFS = {
  "ut:commuter_train_front": {
    displayName: "通勤電車（先頭車）", category: "rail",
    maxSpeed: 33.3, acceleration: 0.9, brake: 1.1,
    powerType: "electric", couplable: true, isTrainHead: true,
    modelParts: ["body", "cab", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear", "pantograph"],
    length: 10, width: 3, height: 3,
    seats: [
      { name: "driver", offset: [1, 1, 4] },
      { name: "passenger", offset: [2, 1, 2] },
      { name: "passenger", offset: [0, 1, 0] },
      { name: "passenger", offset: [2, 1, -2] },
    ],
    pattern: buildBoxPattern(3, 3, 10, "minecraft:white_concrete", "minecraft:glass"),
  },
  "ut:commuter_train_car": {
    displayName: "通勤電車（中間車）", category: "rail",
    maxSpeed: 33.3, acceleration: 0.9, brake: 1.1,
    powerType: "electric", couplable: true, isTrainHead: false,
    modelParts: ["body", "wheels", "doors_left", "doors_right", "lights_rear", "pantograph"],
    length: 10, width: 3, height: 3,
    seats: [
      { name: "passenger", offset: [2, 1, 2] },
      { name: "passenger", offset: [0, 1, 0] },
      { name: "passenger", offset: [2, 1, -2] },
    ],
    pattern: buildBoxPattern(3, 3, 10, "minecraft:light_gray_concrete", "minecraft:glass"),
  },
  "ut:shinkansen_front": {
    displayName: "新幹線（先頭車）", category: "rail",
    maxSpeed: 88.9, acceleration: 0.7, brake: 0.9,
    powerType: "electric", couplable: true, isTrainHead: true,
    modelParts: ["body", "nose", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear", "pantograph"],
    length: 14, width: 3, height: 3,
    seats: [
      { name: "driver", offset: [1, 1, 5] },
      { name: "passenger", offset: [2, 1, 2] },
      { name: "passenger", offset: [0, 1, -2] },
    ],
    pattern: [
      ...buildBoxPattern(3, 3, 14, "minecraft:white_concrete", "minecraft:glass"),
      // Sloped nose cells ahead of the box front (+Z end).
      [0, 0, 7, "minecraft:white_concrete"], [1, 0, 7, "minecraft:white_concrete"],
      [2, 0, 7, "minecraft:white_concrete"], [1, 1, 7, "minecraft:glass"],
      [1, 0, 8, "minecraft:light_blue_concrete"],
    ],
  },
  "ut:city_car": {
    displayName: "乗用車", category: "road",
    maxSpeed: 27.8, acceleration: 3.0, brake: 6.0,
    powerType: "battery", couplable: false, isTrainHead: false,
    modelParts: ["body", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear"],
    length: 4, width: 2, height: 2,
    seats: [
      { name: "driver", offset: [0, 1, 0] },
      { name: "passenger", offset: [1, 1, 0] },
      { name: "passenger", offset: [0, 1, -1] },
      { name: "passenger", offset: [1, 1, -1] },
    ],
    pattern: [
      [0, 0, -1, "minecraft:blue_concrete"], [1, 0, -1, "minecraft:blue_concrete"],
      [0, 0, 0, "minecraft:blue_concrete"], [1, 0, 0, "minecraft:blue_concrete"],
      [0, 0, 1, "minecraft:blue_concrete"], [1, 0, 1, "minecraft:blue_concrete"],
      [0, 1, 0, "minecraft:glass"], [1, 1, 0, "minecraft:glass"],
      [0, 0, 2, "minecraft:sea_lantern"], [1, 0, 2, "minecraft:sea_lantern"],
      // Session 5 visual pass (Java session 4 photoreal detail,
      // block-space reduction): full-width rear light bar.
      [0, 1, -1, "minecraft:red_concrete"], [1, 1, -1, "minecraft:red_concrete"],
    ],
  },
  "ut:taxi": {
    displayName: "タクシー", category: "road",
    maxSpeed: 25.0, acceleration: 2.6, brake: 5.5,
    powerType: "battery", couplable: false, isTrainHead: false,
    modelParts: ["body", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear", "taxi_sign"],
    length: 4, width: 2, height: 2,
    seats: [
      { name: "driver", offset: [0, 1, 0] },
      { name: "passenger", offset: [1, 1, 0] },
      { name: "passenger", offset: [0, 1, -1] },
      { name: "passenger", offset: [1, 1, -1] },
    ],
    // Block-space reduction of the Java taxi (session 2): yellow
    // body, glass band, checker band (black/white) along the sides,
    // lit roof sign (sea_lantern on a white base), headlights ahead
    // and the session-4 full-width rear light bar.
    pattern: [
      [0, 0, -1, "minecraft:yellow_concrete"], [1, 0, -1, "minecraft:yellow_concrete"],
      [0, 0, 0, "minecraft:yellow_concrete"], [1, 0, 0, "minecraft:yellow_concrete"],
      [0, 0, 1, "minecraft:yellow_concrete"], [1, 0, 1, "minecraft:yellow_concrete"],
      [0, 1, 0, "minecraft:glass"], [1, 1, 0, "minecraft:glass"],
      [0, 0, 2, "minecraft:sea_lantern"], [1, 0, 2, "minecraft:sea_lantern"],
      [0, 1, -1, "minecraft:red_concrete"], [1, 1, -1, "minecraft:red_concrete"],
      // checker band at floor level on both sides
      [0, 0, -1, "minecraft:black_concrete"], [1, 0, 0, "minecraft:black_concrete"],
      [0, 0, 1, "minecraft:white_concrete"], [1, 0, -1, "minecraft:white_concrete"],
      // roof sign
      [0, 1, 1, "minecraft:white_concrete"], [1, 1, 1, "minecraft:white_concrete"],
      [0, 2, 1, "minecraft:sea_lantern"], [1, 2, 1, "minecraft:sea_lantern"],
    ],
  },
  "ut:city_bus": {
    displayName: "路線バス", category: "road",
    maxSpeed: 22.2, acceleration: 1.8, brake: 4.0,
    powerType: "battery", couplable: false, isTrainHead: false,
    modelParts: ["body", "wheels", "doors_right", "lights_front", "lights_rear", "destination_sign"],
    length: 8, width: 2, height: 3,
    seats: [
      { name: "driver", offset: [0, 1, 3] },
      { name: "passenger", offset: [1, 1, 2] },
      { name: "passenger", offset: [0, 1, 0] },
      { name: "passenger", offset: [1, 1, -2] },
      { name: "passenger", offset: [0, 1, -3] },
    ],
    pattern: buildBoxPattern(2, 3, 8, "minecraft:yellow_concrete", "minecraft:glass"),
  },
  "ut:freight_truck": {
    displayName: "トラック", category: "road",
    maxSpeed: 19.4, acceleration: 1.2, brake: 3.5,
    powerType: "battery", couplable: false, isTrainHead: false,
    modelParts: ["body", "cab", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear", "cargo_box"],
    length: 6, width: 2, height: 3,
    seats: [
      { name: "driver", offset: [0, 1, 1] },
      { name: "passenger", offset: [1, 1, 1] },
    ],
    // Block-space reduction of the Java truck: cab-over cab at the
    // front (+Z) with a glass windshield band, box cargo body behind
    // it (orange stripe row + white upper box), headlights ahead.
    pattern: [
      // chassis / floor
      ...rowCells(0, 1, 0, -3, "minecraft:gray_concrete"), ...rowCells(0, 1, 0, -2, "minecraft:gray_concrete"),
      ...rowCells(0, 1, 0, -1, "minecraft:gray_concrete"), ...rowCells(0, 1, 0, 0, "minecraft:gray_concrete"),
      ...rowCells(0, 1, 0, 1, "minecraft:gray_concrete"), ...rowCells(0, 1, 0, 2, "minecraft:gray_concrete"),
      // cargo box (z=-3..0): orange stripe row, white upper box / roof
      ...rowCells(0, 1, 1, -3, "minecraft:orange_concrete"), ...rowCells(0, 1, 1, -2, "minecraft:orange_concrete"),
      ...rowCells(0, 1, 1, -1, "minecraft:orange_concrete"), ...rowCells(0, 1, 1, 0, "minecraft:orange_concrete"),
      ...rowCells(0, 1, 2, -3, "minecraft:white_concrete"), ...rowCells(0, 1, 2, -2, "minecraft:white_concrete"),
      ...rowCells(0, 1, 2, -1, "minecraft:white_concrete"), ...rowCells(0, 1, 2, 0, "minecraft:white_concrete"),
      // cab (z=1..2): orange body, glass windshield at the front
      ...rowCells(0, 1, 1, 1, "minecraft:orange_concrete"), ...rowCells(0, 1, 1, 2, "minecraft:orange_concrete"),
      [0, 2, 1, "minecraft:orange_concrete"], [1, 2, 1, "minecraft:orange_concrete"],
      [0, 2, 2, "minecraft:glass"], [1, 2, 2, "minecraft:glass"],
      // headlights ahead of the cab front
      [0, 1, 3, "minecraft:sea_lantern"], [1, 1, 3, "minecraft:sea_lantern"],
    ],
  },
  "ut:small_plane": {
    displayName: "軽飛行機", category: "air",
    maxSpeed: 70.0, acceleration: 2.5, brake: 3.0,
    powerType: "diesel", couplable: false, isTrainHead: false,
    modelParts: ["body", "wings", "propeller", "tail", "lights_front"],
    length: 8, width: 9, height: 3,
    seats: [
      { name: "driver", offset: [1, 1, 1] },
      { name: "passenger", offset: [1, 1, -1] },
    ],
    // Block-step approximation of the airframe: fuselage + main wing +
    // tail. Altitude is changed in 1-block steps from the control form
    // (上昇/下降); there is no flight physics model on Bedrock.
    pattern: [
      [1, 0, -3, "minecraft:iron_block"],
      [1, 0, -2, "minecraft:white_concrete"], [1, 0, -1, "minecraft:white_concrete"],
      [1, 0, 0, "minecraft:white_concrete"], [1, 0, 1, "minecraft:white_concrete"],
      [1, 0, 2, "minecraft:white_concrete"], [1, 0, 3, "minecraft:white_concrete"],
      [1, 1, 1, "minecraft:glass"], [1, 1, 2, "minecraft:glass"],
      [1, 1, 3, "minecraft:sea_lantern"],
      ...rowCells(-3, 5, 1, 0, "minecraft:iron_block"),
      ...rowCells(0, 2, 1, -3, "minecraft:iron_block"),
      [1, 2, -3, "minecraft:iron_block"],
    ],
  },
  "ut:ferry": {
    displayName: "フェリー", category: "water",
    maxSpeed: 12.0, acceleration: 0.5, brake: 0.6,
    powerType: "diesel", couplable: false, isTrainHead: false,
    modelParts: ["body", "bridge", "lights_front", "lights_rear"],
    length: 12, width: 4, height: 4,
    seats: [
      { name: "driver", offset: [1, 1, 4] },
      { name: "passenger", offset: [2, 1, 0] },
      { name: "passenger", offset: [1, 1, -3] },
    ],
    // Hull + deckhouse as a hollow box; funnel and mast above the roof.
    // Spawn it at water level: Bedrock has no buoyancy model, the hull
    // simply rests where it is placed.
    pattern: [
      ...buildBoxPattern(4, 3, 12, "minecraft:white_concrete", "minecraft:glass"),
      [1, 3, -3, "minecraft:red_concrete"], [2, 3, -3, "minecraft:red_concrete"],
      [2, 3, 4, "minecraft:iron_block"], [2, 4, 4, "minecraft:sea_lantern"],
    ],
  },
  "ut:tram": {
    displayName: "路面電車", category: "rail",
    maxSpeed: 16.7, acceleration: 1.0, brake: 1.3,
    powerType: "electric", couplable: false, isTrainHead: true,
    modelParts: ["body", "cab", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear", "pantograph"],
    length: 8, width: 2, height: 3,
    seats: [
      { name: "driver", offset: [0, 1, 3] },
      { name: "passenger", offset: [1, 1, 1] },
      { name: "passenger", offset: [0, 1, 0] },
      { name: "passenger", offset: [1, 1, -2] },
      { name: "passenger", offset: [0, 1, -3] },
    ],
    // Block-space reduction of the Java tram (session 19): white body
    // with a green band at both ends, glass window band, single-arm
    // pantograph (iron bars) and roof equipment, headlights ahead.
    pattern: [
      ...buildBoxPattern(2, 3, 8, "minecraft:white_concrete", "minecraft:glass"),
      // green end bands (later cells overwrite the glass band)
      [0, 1, -4, "minecraft:green_concrete"], [1, 1, -4, "minecraft:green_concrete"],
      [0, 0, 4, "minecraft:green_concrete"], [1, 0, 4, "minecraft:green_concrete"],
      [0, 1, 4, "minecraft:sea_lantern"], [1, 1, 4, "minecraft:sea_lantern"],
      // roof equipment + pantograph
      [0, 2, -2, "minecraft:gray_concrete"], [1, 2, -2, "minecraft:gray_concrete"],
      [0, 3, -1, "minecraft:iron_bars"], [1, 3, -1, "minecraft:iron_bars"],
      [0, 3, 0, "minecraft:iron_bars"], [1, 3, 0, "minecraft:iron_bars"],
    ],
  },
  // Pack 2.0.0: the four new vehicles of the Java edition.
  "ut:shinkansen_car": {
    displayName: "新幹線（中間車）", category: "rail",
    maxSpeed: 88.9, acceleration: 0.7, brake: 0.9,
    powerType: "electric", couplable: true, isTrainHead: false,
    modelParts: ["body", "wheels", "doors_left", "doors_right", "lights_rear", "pantograph"],
    length: 12, width: 3, height: 3,
    seats: [
      { name: "passenger", offset: [2, 1, 3] },
      { name: "passenger", offset: [0, 1, 1] },
      { name: "passenger", offset: [2, 1, -1] },
      { name: "passenger", offset: [0, 1, -3] },
    ],
    pattern: [
      ...buildBoxPattern(3, 3, 12, "minecraft:white_concrete", "minecraft:glass"),
      ...[-6, 5].flatMap((z) => [[0, 1, z, "minecraft:blue_concrete"], [2, 1, z, "minecraft:blue_concrete"]]),
      [1, 3, -2, "minecraft:iron_bars"],
    ],
  },
  "ut:express_front": {
    displayName: "展望特急（先頭車）", category: "rail",
    maxSpeed: 44.4, acceleration: 0.9, brake: 1.1,
    powerType: "electric", couplable: true, isTrainHead: true,
    modelParts: ["body", "cab", "wheels", "doors_left", "doors_right", "lights_front", "lights_rear", "pantograph"],
    length: 10, width: 3, height: 3,
    seats: [
      { name: "driver", offset: [1, 1, 3] },
      { name: "passenger", offset: [2, 1, 2] },
      { name: "passenger", offset: [0, 1, 2] },
      { name: "passenger", offset: [2, 1, -1] },
    ],
    // A front of glass from side to side, so that the passengers look out ahead.
    pattern: [
      ...buildBoxPattern(3, 3, 10, "minecraft:red_concrete", "minecraft:glass"),
      ...rowCells(0, 2, 1, 5, "minecraft:glass"),
      [0, 0, 5, "minecraft:sea_lantern"], [1, 0, 5, "minecraft:red_concrete"], [2, 0, 5, "minecraft:sea_lantern"],
      [0, 1, -5, "minecraft:white_concrete"], [2, 1, -5, "minecraft:white_concrete"],
      [1, 3, -2, "minecraft:iron_bars"],
    ],
  },
  "ut:express_car": {
    displayName: "展望特急（中間車）", category: "rail",
    maxSpeed: 44.4, acceleration: 0.9, brake: 1.1,
    powerType: "electric", couplable: true, isTrainHead: false,
    modelParts: ["body", "wheels", "doors_left", "doors_right", "lights_rear"],
    length: 10, width: 3, height: 3,
    seats: [
      { name: "passenger", offset: [2, 1, 2] },
      { name: "passenger", offset: [0, 1, 0] },
      { name: "passenger", offset: [2, 1, -2] },
    ],
    pattern: [
      ...buildBoxPattern(3, 3, 10, "minecraft:red_concrete", "minecraft:glass"),
      ...[-5, 4].flatMap((z) => [[0, 1, z, "minecraft:white_concrete"], [2, 1, z, "minecraft:white_concrete"]]),
    ],
  },
  "ut:helicopter": {
    displayName: "ヘリコプター", category: "air",
    maxSpeed: 55.0, acceleration: 5.0, brake: 7.0,
    powerType: "diesel", couplable: false, isTrainHead: false,
    modelParts: ["body", "rotor", "tail", "skids", "doors_left", "doors_right", "lights_front"],
    length: 7, width: 3, height: 4,
    seats: [
      { name: "driver", offset: [2, 1, 1] },
      { name: "passenger", offset: [0, 1, 1] },
      { name: "passenger", offset: [2, 1, 0] },
      { name: "passenger", offset: [0, 1, 0] },
    ],
    pattern: [
      ...[0, 1, 2].flatMap((x) => [-1, 0, 1].map((z) => [x, 0, z, "minecraft:orange_concrete"])),
      ...rowCells(0, 2, 1, 2, "minecraft:glass"), [1, 0, 2, "minecraft:sea_lantern"],
      ...[0, 1, 2].flatMap((x) => [-1, 0, 1].map((z) => [x, 2, z, "minecraft:orange_concrete"])),
      [1, 1, -1, "minecraft:orange_concrete"],
      ...[-2, -3, -4].map((z) => [1, 1, z, "minecraft:orange_concrete"]), [1, 2, -4, "minecraft:gray_concrete"],
      ...rowCells(-2, 4, 3, 0, "minecraft:iron_bars"),
      ...[-3, -2, -1, 1, 2, 3].map((z) => [1, 3, z, "minecraft:iron_bars"]),
    ],
  },
  "ut:maglev_shinkansen": {
    displayName: "リニア新幹線", category: "rail",
    maxSpeed: 138.9, acceleration: 2.0, brake: 1.4,
    powerType: "electric", couplable: false, isTrainHead: true,
    modelParts: ["body", "nose", "doors_left", "doors_right", "lights_front", "lights_rear", "levitation_skirt"],
    length: 14, width: 3, height: 3,
    seats: [
      { name: "driver", offset: [1, 1, 2] },
      { name: "passenger", offset: [2, 1, 0] },
      { name: "passenger", offset: [0, 1, -3] },
    ],
    pattern: buildMaglevPattern(),
  },
};

// ---------------------------------------------------------------------------
// Persistence: vehicle states are chunked JSON in world dynamic properties.
// Size budget: one vehicle state serializes to a few hundred characters
// (patterns and definitions are NOT stored — they are re-derived from
// DEFS), and the index grows by ~20 chars per vehicle, so every property
// stays far below the 32,767-char string limit of a dynamic property.
// ---------------------------------------------------------------------------
const DP_INDEX = "ut:vehicle_index";
const DP_PREFIX = "ut:vehicle:";
const CHUNK = 12000;

function saveVehicle(v) {
  const json = JSON.stringify(v);
  const parts = Math.ceil(json.length / CHUNK);
  for (let i = 0; i < parts; i++) {
    world.setDynamicProperty(DP_PREFIX + v.uuid + ":" + i, json.slice(i * CHUNK, (i + 1) * CHUNK));
  }
  world.setDynamicProperty(DP_PREFIX + v.uuid + ":parts", parts);
  const index = loadIndex();
  if (!index.includes(v.uuid)) {
    index.push(v.uuid);
    world.setDynamicProperty(DP_INDEX, JSON.stringify(index));
  }
}

let indexCache;
function loadIndex() {
  if (!indexCache) {
    const raw = world.getDynamicProperty(DP_INDEX);
    indexCache = raw ? JSON.parse(String(raw)) : [];
  }
  return indexCache;
}

function loadVehicle(uuid) {
  const parts = Number(world.getDynamicProperty(DP_PREFIX + uuid + ":parts") ?? 0);
  if (!parts) return undefined;
  let json = "";
  for (let i = 0; i < parts; i++) json += world.getDynamicProperty(DP_PREFIX + uuid + ":" + i) ?? "";
  try { return JSON.parse(json); } catch { return undefined; }
}

function deleteVehicleData(uuid) {
  const parts = Number(world.getDynamicProperty(DP_PREFIX + uuid + ":parts") ?? 0);
  for (let i = 0; i < parts; i++) world.setDynamicProperty(DP_PREFIX + uuid + ":" + i, undefined);
  world.setDynamicProperty(DP_PREFIX + uuid + ":parts", undefined);
  indexCache = loadIndex().filter((u) => u !== uuid);
  world.setDynamicProperty(DP_INDEX, JSON.stringify(indexCache));
}

// ---------------------------------------------------------------------------
// Runtime state
// ---------------------------------------------------------------------------
/** @type {Map<string, any>} uuid -> vehicle state */
const vehicles = new Map();
let idCounter = Date.now() % 100000;

function nextUuid() {
  idCounter += 1;
  return "ut-" + idCounter.toString(36) + "-" + Math.floor(Math.random() * 1e6).toString(36);
}

function rotate(dx, dz, yawSteps) {
  // yawSteps: 0=+Z, 1=+X, 2=-Z, 3=-X (90-degree steps)
  switch (((yawSteps % 4) + 4) % 4) {
    case 0: return [dx, dz];
    case 1: return [dz, -dx];
    case 2: return [-dx, -dz];
    default: return [-dz, dx];
  }
}

/** Paints a player can choose (pack 2.0.0; the Java edition's names), as concrete. */
const PAINTS = {
  "赤": "red_concrete", "オレンジ": "orange_concrete", "黄": "yellow_concrete", "黄緑": "lime_concrete", "緑": "green_concrete",
  "水色": "light_blue_concrete", "青": "blue_concrete", "紫": "purple_concrete", "ピンク": "pink_concrete", "茶": "brown_concrete",
  "黒": "black_concrete", "白": "white_concrete", "金": "gold_block",
};

/** The block most of a vehicle's body is made of: that one is painted. */
function bodyBlock(def) {
  const count = {};
  for (const [, , , id] of def.pattern) if (id.endsWith("_concrete")) count[id] = (count[id] ?? 0) + 1;
  return Object.keys(count).sort((a, b) => count[b] - count[a])[0];
}

function paintedBlock(def, paint, blockId) {
  return PAINTS[paint] && blockId === bodyBlock(def) ? `minecraft:${PAINTS[paint]}` : blockId;
}

/** What a vehicle or a track may take the place of: air and the plants one walks through. */
const SOFT = new Set(["air", "short_grass", "tall_grass", "fern", "large_fern", "deadbush", "snow_layer", "leaf_litter"].map((n) => "minecraft:" + n));

/** The cells of a pattern, each once: where it names one twice, the later block counts. */
function patternCells(def) {
  if (!def.cells) {
    const last = new Map();
    for (const c of def.pattern) last.set(`${c[0]},${c[1]},${c[2]}`, c);
    def.cells = [...last.values()];
  }
  return def.cells;
}

/** Where every block of a vehicle belongs: [key, x, y, z, blockId, index in the pattern]. */
function cellsOf(v) {
  const def = DEFS[v.definitionId];
  if (!def) return [];
  const x0 = Math.floor(v.position.x), y0 = Math.floor(v.position.y), z0 = Math.floor(v.position.z);
  return patternCells(def).map(([dx, dy, dz, id], i) => {
    const [rx, rz] = rotate(dx, dz, v.yawSteps);
    const x = x0 + rx, y = y0 + dy, z = z0 + rz;
    return [`${x},${y},${z}`, x, y, z, paintedBlock(def, v.paint, id), i];
  });
}

function blockIn(dimension, x, y, z) {
  try { return dimension.getBlock({ x, y, z }); } catch { return undefined; } // not loaded
}

/** The rails of the players' lines: "dimension|x,y,z" -> rail_direction. A train covers them and leaves them behind again. */
const railAt = new Map();

/**
 * Changes vehicles and puts their blocks where they belong then. A vehicle never takes the place of a block of the
 * world: where something stands, that part of it stays hidden (v.hidden), and only its own blocks are taken away
 * again. Cells that keep their block are not touched.
 */
function redraw(dimension, cars, change) {
  const before = new Map();
  for (const v of cars) {
    const hidden = new Set(v.hidden ?? []);
    if (!v.gone) for (const c of cellsOf(v)) if (!hidden.has(c[5]) && !before.has(c[0])) before.set(c[0], c);
  }
  change();
  const after = new Map();
  for (const v of cars) {
    v.hidden = [];
    if (v.gone) continue;
    for (const c of cellsOf(v)) {
      if (after.has(c[0])) { v.hidden.push(c[5]); continue; }
      const was = before.get(c[0]);
      if (!was || was[4] !== c[4]) {
        const block = blockIn(dimension, c[1], c[2], c[3]);
        const free = block && (SOFT.has(block.typeId) || (was && block.typeId === was[4]) ||
          (block.typeId === "minecraft:rail" && railAt.has(`${dimension.id}|${c[0]}`)));
        if (!free) { v.hidden.push(c[5]); continue; }
        try { block.setType(c[4]); } catch { v.hidden.push(c[5]); continue; }
      }
      after.set(c[0], c);
    }
  }
  for (const [key, c] of before) {
    if (after.has(key)) continue;
    const block = blockIn(dimension, c[1], c[2], c[3]);
    if (!block || block.typeId !== c[4]) continue; // somebody put another block there
    const rail = railAt.get(`${dimension.id}|${key}`);
    try {
      if (rail === undefined) block.setType("minecraft:air");
      else block.setPermutation(BlockPermutation.resolve("minecraft:rail", { rail_direction: rail }));
    } catch { /* not loaded */ }
  }
}

function drawVehicle(dimension, v) {
  v.hidden = cellsOf(v).map((c) => c[5]);
  redraw(dimension, [v], () => {});
}

function eraseVehicle(dimension, v) {
  redraw(dimension, [v], () => { v.gone = true; });
  delete v.gone;
}

/** Turns a vehicle on the spot. */
function turnVehicle(v, yawSteps) {
  redraw(world.getDimension(v.dimensionId), [v], () => { v.yawSteps = ((yawSteps % 4) + 4) % 4; });
}

/** Whether the world is loaded around a vehicle, so that nothing of it is lost when it moves. */
function loadedAround(v, reach = 1) {
  const def = DEFS[v.definitionId], dim = world.getDimension(v.dimensionId), half = Math.ceil(def.length / 2) + reach;
  return [[-half, -half], [half, -half], [-half, half], [half, half]].every(([dx, dz]) =>
    blockIn(dim, Math.floor(v.position.x) + dx, Math.floor(v.position.y), Math.floor(v.position.z) + dz) !== undefined);
}

/** Move a vehicle vertically by whole blocks (plane altitude steps). */
function moveVehicleY(v, dy) {
  redraw(world.getDimension(v.dimensionId), [v], () => { v.position.y = Math.max(-63, Math.min(312, v.position.y + dy)); });
  saveVehicle(v);
  followRiders(v);
}

/** The data of a new vehicle that is nowhere yet. */
function newVehicle(definitionId, position, dimension) {
  return {
    uuid: nextUuid(), definitionId,
    position: { x: position.x, y: position.y, z: position.z },
    yawSteps: 0, speed: 0, throttle: 0, brake: 0,
    doorsOpen: false, lightsOn: false,
    dimensionId: dimension.id,
    consistId: undefined, consistIndex: 0,
    stepAccumulator: 0,
    riders: {}, // playerId -> seatIndex
    // Insert-session ports: battery charge 0..1 for powerType
    // "battery" vehicles (others keep 1 and never drain), the
    // vehicle-key lock flag, and the road autopilot state.
    energy: 1,
    locked: false,
    autoDrive: undefined,
    // Session 5 fields: consecutive terrain-blocked steps (stuck
    // recovery escalation), the taxi service state (taxis only),
    // an unmanned summon drive, and the vehicle-chest storage
    // (27 stacks of {typeId, count} — data only, no container).
    stuckSteps: 0,
    taxi: undefined,
    summon: undefined,
    storage: [],
  };
}

function spawnVehicle(definitionId, position, dimension, yawSteps = 0) {
  if (!DEFS[definitionId]) return undefined;
  const v = newVehicle(definitionId, position, dimension);
  v.yawSteps = yawSteps;
  vehicles.set(v.uuid, v);
  drawVehicle(dimension, v);
  saveVehicle(v);
  return v;
}

/** All cars of the train a vehicle belongs to, first car first; a single vehicle is its own train. */
function trainOf(v) {
  if (!v.consistId) return [v];
  return [...vehicles.values()].filter((o) => o.consistId === v.consistId).sort((a, b) => a.consistIndex - b.consistIndex);
}

function removeVehicle(v) {
  if (!loadedAround(v, 0)) {
    // Its blocks can only be taken away where the world is loaded: it goes when somebody comes near.
    v.scrap = true;
    delete v.run;
    v.throttle = 0;
    saveVehicle(v);
    return;
  }
  const rest = trainOf(v).filter((o) => o !== v);
  eraseVehicle(world.getDimension(v.dimensionId), v);
  vehicles.delete(v.uuid);
  deleteVehicleData(v.uuid);
  // Without its first car a train has nobody who pulls: the cars that are left close up.
  rest.forEach((o, i) => {
    o.consistIndex = i;
    if (rest.length === 1) o.consistId = undefined;
    saveVehicle(o);
  });
}

/** Lowest seat index not taken by a rider, or -1 when full. */
function firstFreeSeat(v) {
  const def = DEFS[v.definitionId];
  const taken = new Set(Object.values(v.riders));
  for (let i = 0; i < def.seats.length; i++) if (!taken.has(i)) return i;
  return -1;
}

// ---------------------------------------------------------------------------
// Simulation tick (runs every game tick; work capped for the watchdog).
// Vehicles move in whole-block steps: speed (m/s) is accumulated and each
// full block of travel re-places the pattern. Followers of a consist copy
// the head's movement delta.
// ---------------------------------------------------------------------------
const MAX_MOVES_PER_TICK = 8;
let tickCount = 0;

system.runInterval(() => {
  tickCount++;
  let moves = 0;
  // Road autopilot (insert-session port) writes throttle/yaw first,
  // exactly like a driver's form input would.
  for (const v of vehicles.values()) if (v.riders && Object.keys(v.riders).length > 0) tickDriver(v);
  for (const v of vehicles.values()) if (v.autoDrive) tickAutoDrive(v);
  // Session 5: the taxi service and smartphone summoning drive
  // unmanned vehicles the same way.
  for (const v of vehicles.values()) if (v.taxi) tickTaxi(v);
  for (const v of vehicles.values()) if (v.summon) tickSummon(v);
  // Group consist followers by consist id.
  const byConsist = new Map();
  for (const v of vehicles.values()) {
    if (v.consistId) {
      if (!byConsist.has(v.consistId)) byConsist.set(v.consistId, []);
      byConsist.get(v.consistId).push(v);
    }
  }
  for (const group of byConsist.values()) group.sort((a, b) => a.consistIndex - b.consistIndex);

  for (const v of vehicles.values()) {
    const def = DEFS[v.definitionId];
    if (!def) continue;
    const isFollower = v.consistId && v.consistIndex > 0;
    if (isFollower) continue; // moved together with the head below
    if (v.run) { moves += tickRun(v); continue; } // a train on a player's line
    if (v.scrap) continue;

    // Physics (same model as the shared core).
    // EV gate (insert-session port, mirrors the Java VehicleState):
    // a battery road vehicle with a flat battery produces no drive.
    const thr = def.powerType === "battery" && v.energy <= 0 ? 0 : v.throttle;
    let accel = 0;
    if (thr > 0) accel += def.acceleration * thr;
    else if (thr < 0) accel += def.brake * thr;
    if (v.brake > 0 && v.speed > 0) accel -= def.brake;
    if (v.brake > 0 && v.speed < 0) accel += def.brake;
    // Drag calibrated like Java/Rust: terminal velocity 1.25x maxSpeed,
    // so maxSpeed itself is reachable in finite time. (The old fixed
    // 0.02 coefficient capped the maglev at sqrt(1.0/0.02) = 7.1 m/s.)
    accel -= def.maxSpeed > 0
      ? def.acceleration * Math.abs(v.speed) * v.speed / Math.pow(1.25 * def.maxSpeed, 2)
      : 0;
    v.speed += accel * 0.05;
    if (v.brake > 0 && thr === 0) {
      if (accel < 0 && v.speed < 0) v.speed = 0;
      if (accel > 0 && v.speed > 0) v.speed = 0;
    }
    v.speed = Math.max(-def.maxSpeed * 0.3, Math.min(def.maxSpeed, v.speed));
    // Battery drain: 0.005/s at full throttle (Java rate), per tick.
    if (def.powerType === "battery" && thr !== 0) {
      v.energy = Math.max(0, v.energy - 0.005 * 0.05 * Math.abs(thr));
    }

    v.stepAccumulator += Math.abs(v.speed) * 0.05;
    v.stepAccumulator = Math.min(v.stepAccumulator, 8); // what was not done in time is not made up for later
    while (v.stepAccumulator >= 1 && moves < MAX_MOVES_PER_TICK) {
      v.stepAccumulator -= 1;
      moves++;
      stepVehicle(v, Math.sign(v.speed));
    }
  }

  // EV charging (insert-session port): a stopped battery vehicle on a
  // parking spot with a charger nearby regains charge (Java rate:
  // full in ~25 s). Persist at most once per second while charging.
  for (const v of vehicles.values()) {
    const def = DEFS[v.definitionId];
    if (!def || def.powerType !== "battery" || Math.abs(v.speed) > 0.01 || v.energy >= 1) continue;
    const dim = world.getDimension(v.dimensionId);
    if (chargeStep((x, y, z) => blockTypeAt(dim, x, y, z), v).charging) {
      v.energy = Math.min(1, v.energy + CHARGE_PER_SECOND * 0.05);
      if (tickCount % 20 === 0) saveVehicle(v);
    }
  }

  // Platform-door panels follow the fleet (once per second is plenty
  // for a dwell-length event).
  if (tickCount % 20 === 0) updatePlatformDoors();
  if (tickCount % 20 === 10) {
    for (const v of [...vehicles.values()]) if (v.scrap && loadedAround(v, 0)) removeVehicle(v);
    tickLines();
  }
  if (tickCount % 10 === 0 && roadside.lights.length + roadside.crossings.length > 0) tickRoadside(tickCount);
}, 1);

function stepVehicle(head, dirSign) {
  const group = [head];
  for (const v of vehicles.values()) {
    if (v.consistId && v.consistId === head.consistId && v !== head) group.push(v);
  }
  group.sort((a, b) => a.consistIndex - b.consistIndex);
  if (!group.every((v) => loadedAround(v))) {
    // At the edge of what is loaded it waits; moving on would leave half of it behind.
    head.speed = 0;
    head.stepAccumulator = 0;
    return;
  }
  const [fx, fz] = rotate(0, dirSign, head.yawSteps);
  // Road terrain following + simple collision (Java session 15 port):
  // sample the ground in the target centre cell, ignoring the head's
  // own pattern cells. A wall (surface rising more than 1 block above
  // the current base) or a fluid surface cancels the step and stops
  // the vehicle; otherwise the base y follows the sampled surface.
  let targetY;
  const headDef = DEFS[head.definitionId];
  if (headDef && headDef.category === "road") {
    const dim = world.getDimension(head.dimensionId);
    const own = new Set();
    const hidden = new Set(head.hidden ?? []);
    for (const c of cellsOf(head)) if (!hidden.has(c[5])) own.add(c[0]);
    const res = roadStepTarget(
      (x, y, z) => (own.has(`${x},${y},${z}`) ? "minecraft:air" : blockTypeAt(dim, x, y, z)),
      Math.floor(head.position.x) + fx, head.position.y, Math.floor(head.position.z) + fz);
    if (res.blocked) {
      head.speed = 0;
      head.stepAccumulator = 0;
      // Stuck recovery escalation (session 5; Java sessions 3/4):
      // after 3 consecutive terrain-blocked steps the vehicle is
      // teleported to the first surveyed landing (straight up,
      // then widening rings). Only a vehicle actually trying to
      // move counts — a parked vehicle against a wall is not stuck.
      // Whoever drives by hand backs up instead.
      if ((head.throttle !== 0 && !drivenByHand(head)) || head.autoDrive || head.taxi || head.summon) {
        head.stuckSteps = (head.stuckSteps ?? 0) + 1;
        if (head.stuckSteps >= 3) {
          const landing = findRecoveryLanding(
            (x, y, z) => (own.has(`${x},${y},${z}`) ? "minecraft:air" : blockTypeAt(dim, x, y, z)),
            headDef, head.position, head.yawSteps);
          if (landing) {
            applyVehicleTeleport(head, landing);
            for (const pid of Object.keys(head.riders)) {
              pushNotice(pid, "車両が埋没から復旧しました（テレポート）");
            }
          }
        }
      }
      saveVehicle(head);
      return;
    }
    targetY = res.y;
    head.stuckSteps = 0;
  }
  redraw(world.getDimension(head.dimensionId), group, () => {
    for (const v of group) {
      v.position.x += fx;
      v.position.z += fz;
      if (v === head && targetY !== undefined) v.position.y = targetY;
      v.speed = head.speed;
      v.yawSteps = head.yawSteps;
    }
  });
  for (const v of group) {
    saveVehicle(v);
    followRiders(v);
  }
}

// ---------------------------------------------------------------------------
// Driving by hand (pack 2.2.0). Forward drives where the driver looks, back
// brakes and, from a stand, backs up; letting go stops. Sneaking sounds the
// horn, in the air jumping climbs and sneaking comes down.
// ---------------------------------------------------------------------------
const STICK_MIN = 0.3, BACK_SPEED = 3.5, BACK_AFTER_T = 8, TURN_AFTER_T = 8, TURN_DEG = 60;
/** What each driver does with the keys: playerId -> {uuid, held, stood, turned, horn} */
const hands = new Map();

function drivenByHand(v) {
  for (const h of hands.values()) if (h.held && h.unit === v.uuid) return true;
  return false;
}

/** The quarter turn a driver looks along (Minecraft yaw: 0 = +Z, 90 = -X), or the present one unless they look well past it. Pure. */
function lookSteps(yawDeg, yawSteps) {
  const off = ((yawDeg + yawSteps * 90 + 540) % 360 + 360) % 360 - 180;
  return Math.abs(off) < TURN_DEG ? yawSteps : ((Math.round(-yawDeg / 90) % 4) + 4) % 4;
}

/** The pedals for a stick pushed by [push] (-1..1) at [speed], [stood] ticks after it came to a stand. Pure. */
function pedalsFor(push, speed, stood) {
  if (push >= STICK_MIN) return speed < -0.05 ? { throttle: 0, brake: true } : { throttle: Math.min(1, push), brake: false };
  if (push <= -STICK_MIN) {
    if (speed > 0.05 || (stood < BACK_AFTER_T && speed >= -0.05)) return { throttle: 0, brake: true };
    return { throttle: speed > -BACK_SPEED ? -0.35 : 0, brake: false };
  }
  return { throttle: 0, brake: true };
}

const HORNS = { road: ["note.didgeridoo", 1.35], big: ["note.didgeridoo", 0.95], rail: ["note.flute", 0.6], tram: ["note.bell", 1.2], water: ["note.didgeridoo", 0.5] };

function soundHorn(v) {
  const def = DEFS[v.definitionId];
  if (def.category === "air") return;
  const kind = v.definitionId === "ut:tram" ? "tram" : ["ut:city_bus", "ut:freight_truck"].includes(v.definitionId) ? "big" : def.category;
  const [sound, pitch] = HORNS[kind] ?? HORNS.road;
  try { world.getDimension(v.dimensionId).playSound(sound, { x: v.position.x, y: v.position.y + 1, z: v.position.z }, { volume: 2.5, pitch }); } catch { /* not loaded */ }
}

function tickDriver(v) {
  const def = DEFS[v.definitionId];
  const id = Object.keys(v.riders).find((p) => v.riders[p] === 0);
  const player = id !== undefined && def ? world.getAllPlayers().find((p) => p.id === id) : undefined;
  if (!player || player.dimension.id !== v.dimensionId) { hands.delete(id); return; }
  let push, jump, sneak;
  try {
    push = player.inputInfo.getMovementVector().y;
    jump = player.inputInfo.getButtonState(InputButton.Jump) === ButtonState.Pressed;
    sneak = player.inputInfo.getButtonState(InputButton.Sneak) === ButtonState.Pressed;
  } catch { return; } // the menu still drives
  const unit = v.consistId && v.consistIndex > 0 ? [...vehicles.values()].find((o) => o.consistId === v.consistId && o.consistIndex === 0) ?? v : v;
  let h = hands.get(id);
  if (h?.uuid !== v.uuid) hands.set(id, h = { uuid: v.uuid, unit: unit.uuid, held: false, stood: 0, turned: 0, horn: sneak, lifted: 0 });
  if (sneak && !h.horn) soundHorn(v);
  h.horn = sneak;
  // A train on a line, a taxi and a car on its way to its owner go by themselves.
  if (unit.run || unit.taxi || unit.summon) return;
  const active = Math.abs(push) >= STICK_MIN;
  if (active && !h.held) {
    if (unit.locked && !playerHasKey(player, unit.uuid)) return;
    if (unit.autoDrive) { unit.autoDrive = undefined; player.sendMessage("§e[UT] 手で運転を始めたので、自動運転を止めました"); }
  }
  if (active || h.held) {
    const pedals = pedalsFor(push, unit.speed, h.stood);
    unit.throttle = pedals.throttle;
    unit.brake = pedals.brake ? def.brake : 0;
    h.stood = active && push < 0 && unit.speed <= 0.05 ? h.stood + 1 : 0;
    h.held = active;
    if (!active) saveVehicle(unit);
  }
  if (h.turned > 0) h.turned--;
  if (push >= STICK_MIN && def.category !== "rail" && h.turned === 0) {
    const to = lookSteps(player.getRotation().y, v.yawSteps);
    if (to !== v.yawSteps) { turnVehicle(v, to); followRiders(v); h.turned = TURN_AFTER_T; }
  }
  if (def.category === "air" && jump !== sneak && --h.lifted <= 0) { h.lifted = 5; moveVehicleY(v, jump ? 1 : -1); }
  if (active) {
    // The keys would carry the driver out of the seat.
    const [sx, sz] = rotate(def.seats[0].offset[0], def.seats[0].offset[2], v.yawSteps);
    const at = player.location;
    if (Math.hypot(at.x - (Math.floor(v.position.x) + sx + 0.5), at.z - (Math.floor(v.position.z) + sz + 0.5)) > 0.45) followRiders(v);
  }
  if (tickCount % 5 === 0 && (active || Math.abs(unit.speed) > 0.05)) {
    const battery = def.powerType === "battery" ? `  電池 ${Math.round((unit.energy ?? 1) * 100)}%` : "";
    try { player.onScreenDisplay.setActionBar(`${unit.speed < -0.05 ? "バック " : ""}${Math.round(Math.abs(unit.speed) * 3.6)} km/h${battery}`); } catch { /* gone */ }
  }
}

function followRiders(v) {
  const def = DEFS[v.definitionId];
  for (const [playerId, seatIndex] of Object.entries(v.riders)) {
    const player = world.getAllPlayers().find((p) => p.id === playerId);
    if (!player) continue;
    const seat = def.seats[seatIndex];
    if (!seat) continue;
    const [rx, rz] = rotate(seat.offset[0], seat.offset[2], v.yawSteps);
    player.teleport({
      x: Math.floor(v.position.x) + rx + 0.5,
      y: Math.floor(v.position.y) + seat.offset[1],
      z: Math.floor(v.position.z) + rz + 0.5,
    });
  }
}

// ---------------------------------------------------------------------------
// Routes, timetable, live service simulation and signals.
//
// Route geometry mirrors common/routes-example.json; the loop line's stop
// arc lengths and scheduled travel offsets match the Java RouteNetwork
// (arc-proportional split of the 300 s end-to-end run), so all platforms
// show the same board. Timetable math (nextDepartures / departureBoard-
// Lines) is the same pure computation as ut-core's `signal` module.
//
// Bedrock has no route autopilot driving a physical train, so the "live"
// layer is deterministic simulation in two layers:
//   1. simulatedService — the timetable layer: where the current
//      timetable service is (one-way run from the origin, repeated every
//      headway). Used for the timetable itself.
//   2. simulatedFleet — the live layer (follow-up update): a shuttle
//      fleet per route (route.fleetOffsetsS phase offsets). Trains run
//      end to end and back with station dwells, like the Java autopilot
//      shuttles, and a block-conflict pass holds a train back when it
//      would close to within FLEET_MIN_GAP_M of another train — the
//      deterministic counterpart of Java session 16's block spacing.
//      Departure-board live status, signal aspects and delay figures
//      are derived from the fleet.
// ---------------------------------------------------------------------------
function routeWithArcs(path, stops) {
  const cumulative = [0];
  for (let i = 1; i < path.length; i++) {
    cumulative.push(cumulative[i - 1] + Math.hypot(path[i].x - path[i - 1].x, path[i].z - path[i - 1].z));
  }
  return {
    lengthM: cumulative[cumulative.length - 1],
    path,
    stops: stops.map((s) => ({ ...s, arcM: cumulative[s.pathIndex], pos: path[s.pathIndex] })),
  };
}

const ROUTES = {
  "ut:loop_line": {
    name: "中央線",
    category: "rail",
    headwayS: 1200,
    firstDepartureS: 0,
    endToEndS: 300,
    dwellS: 20,
    // Two shuttle trains, phase-shifted by 240 service seconds — the
    // Java world runs 2 autopilot trains on this line (session 16).
    fleetOffsetsS: [0, 240],
    // Extra shuttle services (session 22): the tram runs on this line
    // in the Java world (session 19). Simulated as an independent
    // single-train shuttle — it feeds signal occupancy and the
    // service-status form but does not interact with the fleet's
    // conflict pass (documented approximation).
    extraServices: [{ type: "ut:tram", offsetsS: [120] }],
    ...routeWithArcs(
      [
        { x: 0, y: 64, z: 0 }, { x: 60, y: 64, z: 20 }, { x: 120, y: 64, z: 40 },
        { x: 180, y: 64, z: 20 }, { x: 240, y: 64, z: 0 },
      ],
      [
        { name: "中央駅", pathIndex: 0, travelOffsetS: 0 },
        { name: "港駅", pathIndex: 2, travelOffsetS: 150 },
        { name: "空港駅", pathIndex: 4, travelOffsetS: 300 },
      ]),
  },
  "ut:airport_express": {
    name: "空港特急線",
    category: "rail",
    headwayS: 900,
    firstDepartureS: 0,
    endToEndS: 240,
    dwellS: 20,
    // One shuttle train, as in the Java world (session 13/16).
    fleetOffsetsS: [0],
    // Extra shuttle service (session 22): the maglev as an additional
    // express shuttle (independent simulation; see the loop line note).
    extraServices: [{ type: "ut:maglev_shinkansen", offsetsS: [450] }],
    // Geometry mirrors common/routes-example.json: nonstop
    // Central<->Airport on the north side (z<=0), 243.2 m end to end.
    ...routeWithArcs(
      [
        { x: 0, y: 64, z: 0 }, { x: 80, y: 64, z: -16 },
        { x: 160, y: 64, z: -16 }, { x: 240, y: 64, z: 0 },
      ],
      [
        { name: "中央駅", pathIndex: 0, travelOffsetS: 0 },
        { name: "空港駅", pathIndex: 3, travelOffsetS: 240 },
      ]),
  },
  "ut:city_bus_1": {
    name: "路線バス1号系統",
    category: "road",
    headwayS: 900,
    firstDepartureS: 0,
    endToEndS: 120,
    dwellS: 0,
    fleetOffsetsS: [0],
    ...routeWithArcs(
      [{ x: 8, y: 64, z: 12 }, { x: 60, y: 64, z: 30 }],
      [
        { name: "中央バス停", pathIndex: 0, travelOffsetS: 0 },
        { name: "駅前", pathIndex: 1, travelOffsetS: 120 },
      ]),
  },
};

/** Next `count` departure times (service-clock seconds) at a stop. Pure. */
function nextDepartures(firstS, headwayS, travelOffsetS, nowS, count) {
  if (headwayS <= 0 || count <= 0) return [];
  const base = firstS + travelOffsetS;
  const k0 = nowS <= base ? 0 : Math.ceil((nowS - base) / headwayS);
  return Array.from({ length: count }, (_, i) => base + (k0 + i) * headwayS);
}

/** Formatted departure-board lines for one stop of one route. Pure. */
function departureBoardLines(route, stopIndex, nowS, count = 3) {
  const stop = route.stops[stopIndex];
  const dest = route.stops[route.stops.length - 1].name;
  return nextDepartures(route.firstDepartureS, route.headwayS, stop.travelOffsetS, nowS, count)
    .map((t) => {
      const mins = Math.floor((t - nowS) / 60);
      return `${stop.name} → ${dest} : ${mins <= 0 ? "まもなく" : `約${mins}分後`}`;
    });
}

/**
 * Simulated position of the current service on a route at service time
 * nowS. The service departs the origin every headwayS, runs each leg in
 * arc-proportional time (total running time = endToEndS) and dwells
 * dwellS at intermediate stops. Returns { active:false } when no service
 * is between departure and final arrival. Pure.
 */
function simulatedService(route, nowS) {
  if (nowS < route.firstDepartureS) return { active: false };
  const k = Math.floor((nowS - route.firstDepartureS) / route.headwayS);
  const phase = nowS - (route.firstDepartureS + k * route.headwayS);
  let t = 0;
  for (let i = 0; i < route.stops.length - 1; i++) {
    const a = route.stops[i], b = route.stops[i + 1];
    const legS = route.endToEndS * (b.arcM - a.arcM) / route.lengthM;
    if (phase < t + legS) {
      const frac = legS <= 0 ? 1 : (phase - t) / legS;
      return { active: true, arcM: a.arcM + frac * (b.arcM - a.arcM), dwelling: false, stopIndex: -1, legIndex: i };
    }
    t += legS;
    if (i + 1 < route.stops.length - 1 && route.dwellS > 0) {
      if (phase < t + route.dwellS) {
        return { active: true, arcM: b.arcM, dwelling: true, stopIndex: i + 1, legIndex: i };
      }
      t += route.dwellS;
    }
  }
  return { active: false };
}

/**
 * Segment timeline of one shuttle cycle: out-legs with intermediate
 * dwells, terminus dwell, back-legs with intermediate dwells, origin
 * dwell. Leg durations are arc-proportional (total running time per
 * direction = route.endToEndS), matching simulatedService's model.
 * Pure.
 */
function shuttleSegments(route) {
  const segs = [];
  const n = route.stops.length;
  const legS = (a, b) => route.endToEndS * Math.abs(b.arcM - a.arcM) / route.lengthM;
  for (let i = 0; i < n - 1; i++) {
    segs.push({ type: "run", from: route.stops[i].arcM, to: route.stops[i + 1].arcM, durS: legS(route.stops[i], route.stops[i + 1]) });
    if (i + 1 < n - 1 && route.dwellS > 0) {
      segs.push({ type: "dwell", at: route.stops[i + 1].arcM, stopIndex: i + 1, durS: route.dwellS });
    }
  }
  if (route.dwellS > 0) segs.push({ type: "dwell", at: route.stops[n - 1].arcM, stopIndex: n - 1, durS: route.dwellS });
  for (let i = n - 1; i > 0; i--) {
    segs.push({ type: "run", from: route.stops[i].arcM, to: route.stops[i - 1].arcM, durS: legS(route.stops[i], route.stops[i - 1]) });
    if (i - 1 > 0 && route.dwellS > 0) {
      segs.push({ type: "dwell", at: route.stops[i - 1].arcM, stopIndex: i - 1, durS: route.dwellS });
    }
  }
  if (route.dwellS > 0) segs.push({ type: "dwell", at: route.stops[0].arcM, stopIndex: 0, durS: route.dwellS });
  return segs;
}

/** Unimpeded state of one shuttle train at service time nowS. Pure. */
function shuttleState(route, nowS) {
  const segs = shuttleSegments(route);
  const cycleS = segs.reduce((a, s) => a + s.durS, 0);
  let phase = (nowS - route.firstDepartureS) % cycleS;
  if (phase < 0) phase += cycleS;
  for (let i = 0; i < segs.length; i++) {
    const s = segs[i];
    if (phase < s.durS || i === segs.length - 1) {
      const elapsed = Math.min(phase, s.durS);
      if (s.type === "dwell") {
        return { arcM: s.at, dwelling: true, stopIndex: s.stopIndex, dir: 0, segIndex: i, segElapsedS: elapsed, segs };
      }
      const frac = s.durS <= 0 ? 1 : elapsed / s.durS;
      return {
        arcM: s.from + frac * (s.to - s.from), dwelling: false, stopIndex: -1,
        dir: Math.sign(s.to - s.from), segIndex: i, segElapsedS: elapsed, segs,
      };
    }
    phase -= s.durS;
  }
  return { arcM: 0, dwelling: false, stopIndex: -1, dir: 1, segIndex: 0, segElapsedS: 0, segs };
}

/**
 * Minimum centre-to-centre spacing between two simulated trains:
 * a 2-car consist span (~41.6 m, Java session 16) + the 3 m gap the
 * Java autopilot keeps to the preceding consist (MIN_GAP), rounded.
 */
const FLEET_MIN_GAP_M = 45;

/**
 * The route's shuttle fleet at service time nowS, with the
 * block-conflict pass applied: trains are placed in priority order
 * (dwelling trains first, then by fleet index) and any train that
 * would close to within FLEET_MIN_GAP_M of an already-placed train is
 * held back along its own line of travel. The arc distance lost is
 * converted to delayS at the route's average speed — the same "time
 * actually lost to conflicts" definition the Java delay display uses
 * (session 18), here as a stateless deterministic approximation.
 * Returns [{ index, arcM, dwelling, stopIndex, dir, delayS, ... }].
 * Pure.
 */
function simulatedFleet(route, nowS) {
  const offsets = route.fleetOffsetsS && route.fleetOffsetsS.length ? route.fleetOffsetsS : [0];
  const avgSpeed = route.lengthM / route.endToEndS;
  const trains = offsets.map((off, i) => ({ index: i, ...shuttleState(route, nowS + off), delayS: 0, retreating: false }));
  const order = [...trains].sort((a, b) => (Number(b.dwelling) - Number(a.dwelling)) || (a.index - b.index));
  const placed = [];
  for (const t of order) {
    let arc = t.arcM;
    let delayS = 0;
    let rec = null;
    if (!t.dwelling) {
      for (const p of placed) {
        if (Math.abs(arc - p.arcM) >= FLEET_MIN_GAP_M) continue;
        const dir = t.dir === 0 ? 1 : t.dir;
        // Retreat/yield (Java session 16, session-22 port): when the
        // conflicting train is ONCOMING, retreat to the previous
        // station behind the direction of travel — provided that
        // platform is clear of every already-placed train. The
        // retreated distance counts as delay, as in Java. When no
        // clear platform exists (or the conflict is with a dwelling /
        // same-direction train), fall back to holding in place.
        if (!p.dwelling && p.dir !== 0 && dir !== 0 && p.dir === -dir) {
          /** @type {any} */
          let target = null;
          route.stops.forEach((s, si) => {
            const behind = dir > 0 ? s.arcM <= arc + 0.001 : s.arcM >= arc - 0.001;
            if (!behind || Math.abs(s.arcM - arc) < 0.5) return;
            if (target === null || Math.abs(s.arcM - arc) < Math.abs(target.arcM - arc)) {
              target = { arcM: s.arcM, stopIndex: si };
            }
          });
          if (target && placed.every((q) => Math.abs(target.arcM - q.arcM) >= FLEET_MIN_GAP_M)) {
            rec = {
              ...t, arcM: target.arcM, dwelling: true, stopIndex: target.stopIndex,
              retreating: true, delayS: Math.abs(arc - target.arcM) / avgSpeed,
            };
            break;
          }
        }
        arc = Math.max(0, Math.min(route.lengthM, p.arcM - dir * FLEET_MIN_GAP_M));
        delayS = Math.abs(arc - t.arcM) / avgSpeed;
      }
    }
    if (!rec) rec = { ...t, arcM: arc, delayS };
    placed.push(rec);
    trains[t.index] = rec;
  }
  return trains;
}

/**
 * Extra shuttle services of a route (session 22): vehicle types that
 * share the line in the Java world (tram on the loop line, maglev on
 * the express) as independent single-train shuttles. Their positions
 * feed signal occupancy and the service-status form; they do not take
 * part in the fleet conflict pass (documented approximation). Pure.
 */
function simulatedExtras(route, nowS) {
  const out = [];
  for (const svc of route.extraServices ?? []) {
    for (const off of svc.offsetsS ?? [0]) {
      out.push({ type: svc.type, ...shuttleState(route, nowS + off) });
    }
  }
  return out;
}

/**
 * Service seconds until the train in `state` next reaches stop
 * `stopIndex`, following its shuttle cycle (0 when already dwelling
 * there). Walks at most one full cycle. Pure.
 */
function arrivalEtaS(route, state, stopIndex) {
  const target = route.stops[stopIndex].arcM;
  if (state.dwelling && state.stopIndex === stopIndex) return 0;
  const segs = state.segs;
  const cur = segs[state.segIndex];
  let eta = 0;
  if (cur.type === "run") {
    const total = Math.abs(cur.to - cur.from);
    const ahead = cur.to > cur.from
      ? (target >= state.arcM && target <= cur.to)
      : (target <= state.arcM && target >= cur.to);
    if (ahead) return total <= 0 ? 0 : cur.durS * Math.abs(target - state.arcM) / total;
    eta += cur.durS - state.segElapsedS;
  } else {
    eta += cur.durS - state.segElapsedS;
  }
  for (let k = 1; k <= segs.length; k++) {
    const s = segs[(state.segIndex + k) % segs.length];
    if (s.type === "dwell") {
      if (s.at === target) return eta;
      eta += s.durS;
    } else {
      const lo = Math.min(s.from, s.to), hi = Math.max(s.from, s.to);
      if (target >= lo && target <= hi) {
        const total = Math.abs(s.to - s.from);
        return eta + (total <= 0 ? 0 : s.durS * Math.abs(target - s.from) / total);
      }
      eta += s.durS;
    }
  }
  return null;
}

/** Fleet train with the smallest ETA to a stop, or null. Pure. */
function nextArrival(route, stopIndex, nowS) {
  let best = null;
  for (const t of simulatedFleet(route, nowS)) {
    const eta = arrivalEtaS(route, t, stopIndex);
    if (eta !== null && (best === null || eta < best.eta)) best = { eta, train: t };
  }
  return best;
}

/**
 * Live status line for one stop, from the shuttle fleet. Mirrors the
 * Java liveStatus stages (session 18): dwelling here, then
 * "まもなく到着します" when the next arrival is within 10 service
 * seconds, then the distance-based approach line within 150 m, then
 * dwelling elsewhere. Pure.
 */
function liveStatusLine(route, stopIndex, nowS) {
  const stop = route.stops[stopIndex];
  const trains = simulatedFleet(route, nowS);
  if (trains.length === 0) return `${stop.name}: 現在運行中の便はありません`;
  if (trains.some((t) => t.dwelling && t.stopIndex === stopIndex)) return `${stop.name}: 停車中`;
  const next = nextArrival(route, stopIndex, nowS);
  if (next && next.eta <= 10) return `${stop.name}: まもなく到着します`;
  if (next && Math.abs(stop.arcM - next.train.arcM) <= 150) {
    return `${stop.name}: 列車接近中 約${Math.round(Math.abs(stop.arcM - next.train.arcM))}m`;
  }
  const dw = trains.find((t) => t.dwelling);
  if (dw) return `${stop.name}: ${route.stops[dw.stopIndex].name} に停車中`;
  return `${stop.name}: 通過済み（終点へ走行中）`;
}

/**
 * Departure-board rows for one stop: the timetable rows, with
 * "（N分遅れ）" appended to the first row when the train that will
 * serve this stop next has lost at least one service minute to block
 * conflicts (Java session 18 format; on-time trains get no suffix).
 * Pure.
 */
function boardRows(route, stopIndex, nowS, count = 3) {
  const rows = departureBoardLines(route, stopIndex, nowS, count);
  const next = nextArrival(route, stopIndex, nowS);
  const delayMin = next ? Math.floor(next.train.delayS / 60) : 0;
  if (rows.length > 0 && delayMin >= 1) rows[0] += `（${delayMin}分遅れ）`;
  return rows;
}

/**
 * Platform-door state line for one stop: open exactly when a fleet
 * train is dwelling at this stop (its doors are open). Since session
 * 22 the built station structures also carry physical glass-pane
 * door panels driven by the same state (see updatePlatformDoors);
 * this line remains the board's text representation. Pure.
 */
function platformDoorLine(route, stopIndex, nowS) {
  const open = simulatedFleet(route, nowS).some((t) => t.dwelling && t.stopIndex === stopIndex);
  return `ホームドア: ${open ? "開" : "閉"}`;
}

/**
 * Transfer guidance lines for a station (Java session 13): for every
 * other station shared by at least two rail routes serving this
 * station, compare the next timetable departure on each such route
 * and name the earliest. Pure.
 */
function transferGuidance(stationName, nowS) {
  const railRoutes = Object.values(ROUTES).filter((r) => r.category === "rail");
  const here = railRoutes.filter((r) => r.stops.some((s) => s.name === stationName));
  if (here.length < 2) return [];
  const lines = [];
  const destNames = new Set();
  for (const r of here) for (const s of r.stops) if (s.name !== stationName) destNames.add(s.name);
  for (const dest of destNames) {
    const options = [];
    for (const r of here) {
      const fromIdx = r.stops.findIndex((s) => s.name === stationName);
      if (!r.stops.some((s) => s.name === dest)) continue;
      const dep = nextDepartures(r.firstDepartureS, r.headwayS, r.stops[fromIdx].travelOffsetS, nowS, 1)[0];
      if (dep !== undefined) options.push({ route: r, dep });
    }
    if (options.length < 2) continue;
    options.sort((a, b) => a.dep - b.dep);
    const mins = Math.floor((options[0].dep - nowS) / 60);
    lines.push(`乗り換え: ${dest}へは${options[0].route.name}が先（${mins <= 0 ? "まもなく" : `あと${mins}分`}）`);
  }
  return lines;
}

// ---------------------------------------------------------------------------
// Railway block signalling — direct port of the shared logic (Java
// dev.ut.infra.SignalLogic / Rust ut-core `signal`). Blocks are stretches
// of route arc length; occupancy derives from train head positions.
// ---------------------------------------------------------------------------
function uniformBlocks(prefix, lengthM, blockLengthM) {
  const blocks = [];
  if (lengthM <= 0 || blockLengthM <= 0) return blocks;
  let i = 0;
  for (let start = 0; start < lengthM; start += blockLengthM, i++) {
    blocks.push({ id: `${prefix}-${i}`, startM: start, endM: Math.min(lengthM, start + blockLengthM) });
  }
  return blocks;
}

function blockOccupancy(blocks, trainPositionsM) {
  return blocks.map((b) => trainPositionsM.some((p) => p >= b.startM && p < b.endM));
}

/** Aspect for a train about to enter block `index`: "RED"|"YELLOW"|"GREEN". */
function aspectFor(index, occupied) {
  if (index >= 0 && index < occupied.length && occupied[index]) return "RED";
  if (index + 1 < occupied.length && occupied[index + 1]) return "YELLOW";
  return "GREEN";
}

/** Signal status lines for a route, from the fleet + extra-service positions. */
function signalLines(route, nowS) {
  const blocks = uniformBlocks("ut-block", route.lengthM, 60);
  const trains = simulatedFleet(route, nowS);
  const extras = simulatedExtras(route, nowS);
  const occupied = blockOccupancy(blocks, [...trains, ...extras].map((t) => t.arcM));
  const aspectJa = { RED: "赤（停止）", YELLOW: "黄（注意）", GREEN: "青（進行）" };
  return blocks.map((b, i) =>
    `Signal ${i + 1} [${b.startM.toFixed(0)}–${b.endM.toFixed(0)}m): ${aspectJa[aspectFor(i, occupied)]}${occupied[i] ? "（列車在線）" : ""}`);
}

/** Service clock: world absolute time in seconds (20 ticks = 1 s). */
function serviceNowS() {
  return (typeof world.getAbsoluteTime === "function" ? world.getAbsoluteTime() : 0) / 20;
}

// ---------------------------------------------------------------------------
// Block-based systems (session 22 ports). Java's insert session added
// custom blocks (road / parking / charger) and a key item; Bedrock
// has no stable-API way to ship matching custom blocks in this pack,
// so vanilla stand-ins are used (documented approximation):
//   road    = black_concrete   (asphalt)
//   parking = cyan_concrete    (parking spot marker)
//   charger = lightning_rod    (charging equipment)
//   key     = tripwire_hook with "UT-KEY:<uuid>" lore
// ---------------------------------------------------------------------------
const UT_ROAD_BLOCK_ID = "minecraft:black_concrete";
const UT_PARKING_BLOCK_ID = "minecraft:cyan_concrete";
const UT_CHARGER_BLOCK_ID = "minecraft:lightning_rod";
const KEY_ITEM_ID = "minecraft:tripwire_hook";
const CHARGE_PER_SECOND = 0.04; // Java VehicleManager rate (full ~25 s)

function blockTypeAt(dimension, x, y, z) {
  try {
    const b = dimension.getBlock({ x, y, z });
    return b ? b.typeId : undefined;
  } catch { return undefined; }
}

/** blockTypeAt for one dimension; its find() lets the game itself look through a box, which is far quicker. */
function blocksOf(dimension) {
  const blockAt = (x, y, z) => blockTypeAt(dimension, x, y, z);
  blockAt.find = (types, x0, x1, y0, y1, z0, z1) => {
    const out = [];
    for (let x = x0; x <= x1; x += 32) for (let z = z0; z <= z1; z += 32) {
      const box = new BlockVolume({ x, y: y0, z }, { x: Math.min(x1, x + 31), y: y1, z: Math.min(z1, z + 31) });
      try { for (const at of dimension.getBlocks(box, { includeTypes: types }, true).getBlockLocationIterator()) out.push(at); } catch { /* outside the world */ }
    }
    return out;
  };
  return blockAt;
}

function isFluidId(id) {
  return !!id && (id.includes("water") || id.includes("lava"));
}

/** Plants, lamps and the like stand on the ground; they are not the ground. */
const NO_GROUND = /(?:_grass|:fern|_fern|deadbush|dandelion|poppy|orchid|allium|bluet|tulip|daisy|cornflower|lily_of_the_valley|wither_rose|sunflower|lilac|rose_bush|peony|torch|_carpet|snow_layer|rail|redstone_wire|_button|_pressure_plate|_sapling|brown_mushroom|red_mushroom|vine|leaf_litter|petals|light_block)$/;

function isSolidId(id) {
  return !!id && id !== "minecraft:air" && !isFluidId(id) && !NO_GROUND.test(id);
}

/**
 * Terrain sampling for one road step (Java session 15 port). Scans
 * the target column from y+2 down to y-6: the first fluid surface
 * blocks the step (vehicles do not enter water), the first solid
 * surface becomes the new base height, and a surface rising more
 * than 1 block above the current base is a wall (blocked). When no
 * surface is found the height is kept. `blockAt(x, y, z)` returns a
 * block type id or undefined (unknown / unloaded = keep scanning).
 * Pure given blockAt.
 */
function roadStepTarget(blockAt, cellX, y, cellZ) {
  const y0 = Math.floor(y);
  for (let yy = y0 + 2; yy >= y0 - 6; yy--) {
    const id = blockAt(cellX, yy, cellZ);
    if (id === undefined) continue;
    if (isFluidId(id)) return { blocked: true, reason: "fluid" };
    if (isSolidId(id)) {
      const top = yy + 1;
      if (top - y > 1.0) return { blocked: true, reason: "wall" };
      return { y: top };
    }
  }
  return { y };
}

/**
 * One tick of EV charging (Java VehicleManager.tryCharge port): the
 * vehicle charges while stopped on a parking block with a charger
 * block within 2 blocks horizontally. Pure given blockAt.
 */
function chargeStep(blockAt, v) {
  const cx = Math.floor(v.position.x), cy = Math.floor(v.position.y), cz = Math.floor(v.position.z);
  if (blockAt(cx, cy - 1, cz) !== UT_PARKING_BLOCK_ID) return { charging: false };
  for (let dx = -2; dx <= 2; dx++) {
    for (let dz = -2; dz <= 2; dz++) {
      for (let dy = -1; dy <= 1; dy++) {
        if (blockAt(cx + dx, cy + dy, cz + dz) === UT_CHARGER_BLOCK_ID) return { charging: true };
      }
    }
  }
  return { charging: false };
}

// ---------------------------------------------------------------------------
// Vehicle keys (insert-session port). A key is a tripwire hook whose
// lore carries "UT-KEY:<vehicle uuid>". A locked vehicle can only be
// driven (via its control form — the only driving path on Bedrock)
// by a player holding its key.
// ---------------------------------------------------------------------------
function keyLoreFor(uuid) {
  return `UT-KEY:${uuid}`;
}

/** Pure: does an item list ({typeId, lore[]}) contain the key for uuid? */
function hasKeyFor(items, uuid) {
  return items.some((it) => it && it.typeId === KEY_ITEM_ID && Array.isArray(it.lore) &&
    it.lore.some((l) => typeof l === "string" && l.includes(uuid)));
}

function playerKeyItems(player) {
  try {
    const inv = player.getComponent("minecraft:inventory")?.container;
    if (!inv) return [];
    const out = [];
    for (let i = 0; i < inv.size; i++) {
      const it = inv.getItem(i);
      if (!it) continue;
      let lore = [];
      try { lore = it.getLore() ?? []; } catch { /* no lore */ }
      out.push({ typeId: it.typeId, lore });
    }
    return out;
  } catch { return []; }
}

function playerHasKey(player, uuid) {
  return hasKeyFor(playerKeyItems(player), uuid);
}

function giveKey(player, v) {
  try {
    const inv = player.getComponent("minecraft:inventory")?.container;
    if (!inv) return false;
    const stack = new ItemStack(KEY_ITEM_ID, 1);
    stack.nameTag = "UT Vehicle Key";
    stack.setLore([keyLoreFor(v.uuid), DEFS[v.definitionId]?.displayName ?? v.definitionId]);
    inv.addItem(stack);
    return true;
  } catch { return false; }
}

function notifyPlayer(playerId, msg) {
  const p = world.getAllPlayers().find((pl) => pl.id === playerId);
  if (p) p.sendMessage(msg);
}

// ---------------------------------------------------------------------------
// Road autopilot (insert-session port of Java's RoadDriveManager).
// Destinations are parking spots (cyan_concrete) found by scanning
// around the vehicle. The route prefers the road network: A* over
// road/parking cells, waypoints shifted one cell to the LEFT of the
// direction of travel (left-hand traffic) where that cell is also
// road. Without a road path the vehicle drives straight at the
// target in Manhattan steps (movement is 90-degree block steps).
// Terrain following / wall / water stops apply via stepVehicle.
// ---------------------------------------------------------------------------
function packCell(x, z) {
  return `${x},${z}`;
}

function unpackCell(key) {
  const [x, z] = key.split(",").map(Number);
  return { x, z };
}

/** Road + parking cells in a box; a column counts once (topmost hit). */
function scanRoadCells(blockAt, minX, maxX, minZ, maxZ, yRef) {
  const cells = new Set();
  if (blockAt.find) {
    for (const at of blockAt.find([UT_ROAD_BLOCK_ID, UT_PARKING_BLOCK_ID], minX, maxX, yRef - 10, yRef + 6, minZ, maxZ)) cells.add(packCell(at.x, at.z));
    return cells;
  }
  for (let x = minX; x <= maxX; x++) {
    for (let z = minZ; z <= maxZ; z++) {
      for (let y = yRef + 6; y >= yRef - 10; y--) {
        const id = blockAt(x, y, z);
        if (id === UT_ROAD_BLOCK_ID || id === UT_PARKING_BLOCK_ID) {
          cells.add(packCell(x, z));
          break;
        }
      }
    }
  }
  return cells;
}

/** Parking spot cells (topmost per column) within radius of pos. */
function findParkingCells(blockAt, pos, radius) {
  const out = [];
  const cx = Math.floor(pos.x), cz = Math.floor(pos.z), cy = Math.floor(pos.y);
  if (blockAt.find) {
    const seen = new Set();
    for (const at of blockAt.find([UT_PARKING_BLOCK_ID], cx - radius, cx + radius, cy - 10, cy + 10, cz - radius, cz + radius)) {
      const key = packCell(at.x, at.z);
      if (!seen.has(key)) { seen.add(key); out.push({ x: at.x, z: at.z }); }
    }
    return out;
  }
  for (let x = cx - radius; x <= cx + radius; x++) {
    for (let z = cz - radius; z <= cz + radius; z++) {
      for (let y = cy + 10; y >= cy - 10; y--) {
        if (blockAt(x, y, z) === UT_PARKING_BLOCK_ID) {
          out.push({ x, z });
          break;
        }
      }
    }
  }
  return out;
}

function heapPush(heap, item) {
  let i = heap.push(item) - 1;
  while (i > 0) {
    const up = (i - 1) >> 1;
    if (heap[up].f <= heap[i].f) break;
    [heap[up], heap[i]] = [heap[i], heap[up]];
    i = up;
  }
}

function heapPop(heap) {
  const top = heap[0], last = heap.pop();
  if (heap.length === 0) return top;
  heap[0] = last;
  for (let i = 0; ;) {
    let least = i;
    for (const k of [2 * i + 1, 2 * i + 2]) if (k < heap.length && heap[k].f < heap[least].f) least = k;
    if (least === i) return top;
    [heap[least], heap[i]] = [heap[i], heap[least]];
    i = least;
  }
}

/** A* over a Set of "x,z" cells, 4-directional. Returns key array or null. Pure. */
function astarCells(cells, startKey, goalKey) {
  if (!cells.has(startKey) || !cells.has(goalKey)) return null;
  if (startKey === goalKey) return [startKey];
  const goal = unpackCell(goalKey);
  const came = new Map();
  const g = new Map([[startKey, 0]]);
  const open = [{ key: startKey, f: 0 }];
  const closed = new Set();
  let iter = 0;
  while (open.length > 0 && iter++ < 200000) {
    const cur = heapPop(open).key;
    if (cur === goalKey) {
      const path = [cur];
      let c = cur;
      while (came.has(c)) { c = came.get(c); path.unshift(c); }
      return path;
    }
    if (closed.has(cur)) continue;
    closed.add(cur);
    const { x, z } = unpackCell(cur);
    const gc = g.get(cur) ?? Infinity;
    for (const [dx, dz] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
      const nk = packCell(x + dx, z + dz);
      if (!cells.has(nk)) continue;
      const ng = gc + 1;
      if (ng < (g.get(nk) ?? Infinity)) {
        g.set(nk, ng);
        came.set(nk, cur);
        const n = unpackCell(nk);
        heapPush(open, { key: nk, f: ng + Math.abs(n.x - goal.x) + Math.abs(n.z - goal.z) });
      }
    }
  }
  return null;
}

/**
 * Convert an A* cell path to drive waypoints: direction-change
 * points only, each intermediate point shifted one cell to the left
 * of travel when that cell is also road (left-hand traffic). The
 * final point is never shifted (it is the parking target). Pure.
 */
function leftLaneWaypoints(path, cells) {
  const pts = path.map(unpackCell);
  if (pts.length <= 2) return pts;
  const simplified = [pts[0]];
  for (let i = 1; i < pts.length - 1; i++) {
    const pdx = Math.sign(pts[i].x - pts[i - 1].x), pdz = Math.sign(pts[i].z - pts[i - 1].z);
    const ndx = Math.sign(pts[i + 1].x - pts[i].x), ndz = Math.sign(pts[i + 1].z - pts[i].z);
    if (pdx !== ndx || pdz !== ndz) simplified.push(pts[i]);
  }
  simplified.push(pts[pts.length - 1]);
  return simplified.map((p, i) => {
    if (i === 0 || i === simplified.length - 1) return p;
    // Left of the incoming segment direction (dx, dz) is (dz, -dx).
    const prev = simplified[i - 1];
    const dx = Math.sign(p.x - prev.x), dz = Math.sign(p.z - prev.z);
    const lx = p.x + dz, lz = p.z - dx;
    return cells.has(packCell(lx, lz)) ? { x: lx, z: lz } : p;
  });
}

function nearestRoadCell(cells, x, z, maxDist) {
  let best = null;
  let bestSq = maxDist * maxDist;
  for (const key of cells) {
    const c = unpackCell(key);
    const dx = c.x + 0.5 - x, dz = c.z + 0.5 - z;
    const sq = dx * dx + dz * dz;
    if (sq < bestSq) { bestSq = sq; best = key; }
  }
  return best;
}

function startAutoDrive(player, v) {
  const dim = player.dimension;
  const blockAt = blocksOf(dim);
  const parkings = findParkingCells(blockAt, v.position, 64);
  if (parkings.length === 0) {
    player.sendMessage("§c[UT] 64m以内に駐車スポット（シアンのコンクリート）が見つかりません");
    return;
  }
  const manhattan = (a) => Math.abs(a.x - v.position.x) + Math.abs(a.z - v.position.z);
  parkings.sort((a, b) => manhattan(a) - manhattan(b));
  const target = parkings[0];
  driveTo(player, v, { x: target.x, z: target.z, label: `駐車スポット (${target.x}, ${target.z})` });
}

/** Lets a car drive its driver to a cell by itself. */
function driveTo(player, v, target) {
  const blockAt = blocksOf(world.getDimension(v.dimensionId));
  let minX = Math.min(Math.floor(v.position.x), target.x) - 28;
  let maxX = Math.max(Math.floor(v.position.x), target.x) + 28;
  let minZ = Math.min(Math.floor(v.position.z), target.z) - 28;
  let maxZ = Math.max(Math.floor(v.position.z), target.z) + 28;
  if (maxX - minX > 384) { minX = Math.floor(v.position.x) - 192; maxX = Math.floor(v.position.x) + 192; }
  if (maxZ - minZ > 384) { minZ = Math.floor(v.position.z) - 192; maxZ = Math.floor(v.position.z) + 192; }
  const cells = scanRoadCells(blockAt, minX, maxX, minZ, maxZ, Math.floor(v.position.y));
  cells.add(packCell(target.x, target.z)); // the parking cell itself is drivable
  const start = nearestRoadCell(cells, Math.floor(v.position.x) + 0.5, Math.floor(v.position.z) + 0.5, 64);
  let waypoints = null;
  if (start) {
    const path = astarCells(cells, start, packCell(target.x, target.z));
    if (path) waypoints = leftLaneWaypoints(path, cells);
  }
  const viaRoad = !!waypoints && waypoints.length > 1;
  if (!waypoints) waypoints = [{ x: target.x, z: target.z }];
  v.autoDrive = {
    driverId: player.id, waypoints, wpIndex: 0,
    label: target.label, target: { x: target.x, z: target.z },
    stuckTicks: 0, lastX: Math.floor(v.position.x), lastZ: Math.floor(v.position.z),
  };
  saveVehicle(v);
  player.sendMessage(`§a[UT] 自動運転を開始しました: ${target.label}${viaRoad ? "（道路ブロック経由・左側通行）" : "（道路なし: 直行します）"}`);
}

function cancelAutoDrive(v, msg) {
  const ad = v.autoDrive;
  v.autoDrive = undefined;
  v.throttle = 0;
  v.brake = DEFS[v.definitionId]?.brake ?? 1;
  saveVehicle(v);
  if (ad && msg) notifyPlayer(ad.driverId, "§e[UT] " + msg);
}

/**
 * Stop the unit that actually integrates physics for vehicle v: v
 * itself, or the head of its consist when v is a follower (followers
 * never integrate their own throttle — the head's step moves them).
 * Called when the seat-0 driver gets out (control form or world
 * leave): the form sets a PERSISTENT throttle, so without this the
 * vehicle kept its last throttle and ran on driverless — the same
 * unmanned-acceleration bug the Java edition found in session 21,
 * present here too until this fix. Mirrors the Java VehicleManager
 * disembark fix (throttle 0 + brake applied on the drive unit).
 */
function stopDriveUnit(v) {
  let drive = v;
  if (v.consistId && v.consistIndex > 0) {
    drive = [...vehicles.values()].find(
      (o) => o.consistId === v.consistId && o.consistIndex === 0) ?? v;
  }
  drive.throttle = 0;
  drive.brake = DEFS[drive.definitionId]?.brake ?? 1;
  saveVehicle(drive);
}

/** Stands still in the cell it is in: what is left of its speed does not carry it on. */
function haltNow(v, def) {
  v.throttle = 0;
  v.brake = def.brake;
  v.speed = 0;
  v.stepAccumulator = 0;
}

/** The speed (m/s) from which a car that brakes gently still stops within so many blocks. Pure. */
function speedToStopIn(blocks, brake) {
  return 1.5 + Math.sqrt(2 * 0.6 * brake * Math.max(0, blocks - 1));
}

/** Per-tick autopilot control; writes throttle/yaw like a driver. */
function tickAutoDrive(v) {
  const def = DEFS[v.definitionId];
  const ad = v.autoDrive;
  if (!def || !ad) { v.autoDrive = undefined; return; }
  const driverId = Object.keys(v.riders).find((pid) => v.riders[pid] === 0);
  if (!driverId || driverId !== ad.driverId) {
    cancelAutoDrive(v, "運転席を離れたため自動運転を終了しました");
    return;
  }
  if (def.powerType === "battery" && v.energy <= 0) {
    cancelAutoDrive(v, "バッテリー切れのため自動運転を終了しました");
    return;
  }
  const cx = Math.floor(v.position.x), cz = Math.floor(v.position.z);
  let wp = ad.waypoints[ad.wpIndex];
  while (wp && cx === wp.x && cz === wp.z) { ad.wpIndex++; wp = ad.waypoints[ad.wpIndex]; }
  if (!wp) {
    haltNow(v, def);
    v.autoDrive = undefined;
    saveVehicle(v);
    notifyPlayer(ad.driverId, `§a[UT] 到着しました: ${ad.label}`);
    return;
  }
  const dx = wp.x - cx, dz = wp.z - cz;
  let yaw = v.yawSteps;
  if (Math.abs(dx) >= Math.abs(dz) && dx !== 0) yaw = dx > 0 ? 1 : 3;
  else if (dz !== 0) yaw = dz > 0 ? 0 : 2;
  if (yaw !== v.yawSteps) turnVehicle(v, yaw);
  if (heldAhead(v, roadside.lights, lightNow, roadside.crossings, closedNow)) {
    // A red light or a closed crossing: wait, this is not being stuck.
    haltNow(v, def);
    ad.stuckTicks = 0;
    return;
  }
  v.throttle = 0.6;
  v.brake = 0;
  v.speed = Math.min(v.speed, speedToStopIn(Math.abs(dx) + Math.abs(dz), def.brake));
  if (ad.lastX === cx && ad.lastZ === cz) ad.stuckTicks++;
  else { ad.stuckTicks = 0; ad.lastX = cx; ad.lastZ = cz; }
  if (ad.stuckTicks > 120) {
    cancelAutoDrive(v, "障害物で進行できないため自動運転を終了しました");
  }
}

// ---------------------------------------------------------------------------
// Session 5 additions: settings, per-player stores (notices /
// messages), the SNS feed, surveyed landings (stuck recovery +
// teleport hops), an unmanned waypoint driver shared by the taxi
// system and vehicle summoning, the taxi system itself, and the
// vehicle-chest storage data. Pure logic is kept separate from the
// world-touching wrappers so the logic harness can test it.
// ---------------------------------------------------------------------------

// --- Settings (Java session 5 also moved settings into the GUI;
// here the 設定 form edits this object). Stored as one small JSON.
const DP_SETTINGS = "ut:settings";

function loadSettings() {
  try {
    const raw = world.getDynamicProperty(DP_SETTINGS);
    const s = raw ? JSON.parse(String(raw)) : {};
    return { tpMode: s.tpMode === true };
  } catch { return { tpMode: false }; }
}

function saveSettings(s) {
  world.setDynamicProperty(DP_SETTINGS, JSON.stringify({ tpMode: s.tpMode === true }));
}

/** Pure: settings copy with the teleport-mode flag set. */
function settingsWithTpMode(settings, on) {
  return { ...settings, tpMode: on === true };
}

// --- Player directory (id -> display name), for messages / SNS.
const DP_PLAYERS = "ut:players";

function loadPlayerDirectory() {
  try {
    const raw = world.getDynamicProperty(DP_PLAYERS);
    return raw ? JSON.parse(String(raw)) : {};
  } catch { return {}; }
}

function rememberPlayer(player) {
  try {
    const dir = loadPlayerDirectory();
    if (dir[player.id] !== player.name) {
      dir[player.id] = player.name;
      world.setDynamicProperty(DP_PLAYERS, JSON.stringify(dir));
    }
  } catch { /* directory is best-effort */ }
}

// --- Notices （お知らせ）: per-player list, newest last, cap 30.
// Entries: { text, timeS, seen }. Opening the notices tab marks all
// seen (the Java session-4 unread-badge behaviour).
const NOTICE_CAP = 30;

function loadNotices(playerId) {
  try {
    const raw = world.getDynamicProperty("ut:notices:" + playerId);
    return raw ? JSON.parse(String(raw)) : [];
  } catch { return []; }
}

function saveNotices(playerId, list) {
  world.setDynamicProperty("ut:notices:" + playerId, JSON.stringify(list.slice(-NOTICE_CAP)));
}

/** Pure: list with a new unseen notice appended (capped). */
function noticePush(list, text, timeS) {
  return [...list, { text, timeS, seen: false }].slice(-NOTICE_CAP);
}

/** Pure: number of unseen notices. */
function noticeUnread(list) {
  return list.filter((n) => !n.seen).length;
}

/** Pure: copy of the list with every notice marked seen. */
function noticeSeen(list) {
  return list.map((n) => ({ ...n, seen: true }));
}

function pushNotice(playerId, text) {
  saveNotices(playerId, noticePush(loadNotices(playerId), text, serviceNowS()));
  notifyPlayer(playerId, "§b[UT] お知らせ: " + text);
}

// --- Messages: per-player inbox, cap 50. Entries:
// { fromId, fromName, text, timeS, read }.
const INBOX_CAP = 50;

function loadInbox(playerId) {
  try {
    const raw = world.getDynamicProperty("ut:inbox:" + playerId);
    return raw ? JSON.parse(String(raw)) : [];
  } catch { return []; }
}

function saveInbox(playerId, list) {
  world.setDynamicProperty("ut:inbox:" + playerId, JSON.stringify(list.slice(-INBOX_CAP)));
}

/** Pure: inbox with a message appended (capped). */
function inboxPush(inbox, msg) {
  return [...inbox, { ...msg, read: false }].slice(-INBOX_CAP);
}

/** Pure: number of unread messages. */
function inboxUnread(inbox) {
  return inbox.filter((m) => !m.read).length;
}

/** Pure: copy of the inbox with every message marked read. */
function inboxSeen(inbox) {
  return inbox.map((m) => ({ ...m, read: true }));
}

// --- SNS feed (session 5; semantics aligned to the final Java
// design in the second pass — reports/session5-sns.md plus the
// integration change that removed the Java history cap entirely).
// Posts have an author (always the player object the form was
// shown to — never anything the client supplies), a timestamp on
// the service clock, and a set of liking player ids. Posts live in
// chunked dynamic properties like vehicle states. Stored history
// is UNLIMITED (the Java cap was abolished by user directive);
// only the feed projection is windowed, to the newest 50 posts
// (Java SnsService.MAX_FEED_SHOWN).
const SNS_MAX_TEXT = 140;
const SNS_FEED_LIMIT = 50;
const SNS_POST_INTERVAL_S = 5;
const DP_SNS_PREFIX = "ut:sns:";
let snsCache = null;
// Runtime-only last-post timestamps (playerId -> service seconds),
// mirroring Java's runtime-only rate-limit map (never persisted).
const snsLastPostAtS = new Map();

function loadSnsPosts() {
  if (snsCache) return snsCache;
  const parts = Number(world.getDynamicProperty(DP_SNS_PREFIX + "parts") ?? 0);
  if (!parts) { snsCache = []; return snsCache; }
  let json = "";
  for (let i = 0; i < parts; i++) json += world.getDynamicProperty(DP_SNS_PREFIX + i) ?? "";
  try { snsCache = JSON.parse(json); } catch { snsCache = []; }
  return snsCache;
}

function saveSnsPosts() {
  const json = JSON.stringify(snsCache ?? []);
  const parts = Math.ceil(json.length / CHUNK) || 1;
  for (let i = 0; i < parts; i++) {
    world.setDynamicProperty(DP_SNS_PREFIX + i, json.slice(i * CHUNK, (i + 1) * CHUNK));
  }
  world.setDynamicProperty(DP_SNS_PREFIX + "parts", parts);
}

/**
 * Pure: post body as Java stores it — trimmed, then truncated to
 * SNS_MAX_TEXT characters. Whitespace-only input normalizes to ""
 * (and is rejected by the caller, like Java).
 */
function snsNormalizeText(text) {
  const t = String(text ?? "").trim();
  return t.length > SNS_MAX_TEXT ? t.slice(0, SNS_MAX_TEXT) : t;
}

/** Pure: posts with a new post appended. History is unlimited. */
function snsAddPost(posts, post) {
  return [...posts, post];
}

/**
 * Pure: seconds the player must still wait before posting again
 * (Java SnsService: 1 post per SNS_POST_INTERVAL_S per player).
 * 0 means posting is allowed. lastPostS may be undefined.
 */
function snsRateLimitWait(lastPostS, nowS) {
  if (lastPostS === undefined || lastPostS === null) return 0;
  const remaining = SNS_POST_INTERVAL_S - (nowS - lastPostS);
  return remaining > 0 ? Math.ceil(remaining) : 0;
}

/**
 * Pure: posts with postId removed — only when the post exists and
 * playerId is its author (Java: author-only delete, enforced
 * server-side; here the check lives in the data function itself,
 * so no caller can delete someone else's post).
 */
function snsDeletePost(posts, postId, playerId) {
  return posts.filter((p) => !(p.id === postId && p.authorId === playerId));
}

/** Pure: posts with playerId's like toggled on postId. */
function snsToggleLike(posts, postId, playerId) {
  return posts.map((p) => {
    if (p.id !== postId) return p;
    const likes = Array.isArray(p.likes) ? p.likes : [];
    return { ...p, likes: likes.includes(playerId) ? likes.filter((x) => x !== playerId) : [...likes, playerId] };
  });
}

/**
 * Pure: newest-first timeline, at most `limit` posts (default:
 * the 50-post feed window). Ties on the service-clock second keep
 * insertion order reversed — Java orders by its monotonically
 * increasing post id, which is insertion order.
 */
function snsTimeline(posts, limit = SNS_FEED_LIMIT) {
  return posts
    .map((p, i) => [p, i])
    .sort((a, b) => (b[0].timeS - a[0].timeS) || (b[1] - a[1]))
    .slice(0, limit)
    .map(([p]) => p);
}

// --- Surveyed landings: stuck recovery + teleport hops.
// A landing is valid when the vehicle's whole block pattern fits
// (every pattern cell is air) and the centre column has solid
// ground under the pattern base. blockAt returns a type id, or
// undefined for unknown/unloaded (treated as NOT clear).
function footprintClear(blockAt, def, cx, cy, cz, yawSteps) {
  for (const [dx, dy, dz] of def.pattern) {
    const [rx, rz] = rotate(dx, dz, yawSteps);
    const id = blockAt(cx + rx, cy + dy, cz + rz);
    if (id !== "minecraft:air") return false;
  }
  return isSolidId(blockAt(cx, cy - 1, cz));
}

/**
 * Recovery landing search (Java sessions 3/4 escalation): straight
 * up first (1..16 blocks), then widening rings (radius 2..24) using
 * the road terrain sampler for the base height. Returns
 * { x, y, z } (pattern-base position) or null. Pure given blockAt.
 */
function findRecoveryLanding(blockAt, def, pos, yawSteps) {
  const cx = Math.floor(pos.x), cy = Math.floor(pos.y), cz = Math.floor(pos.z);
  for (let dy = 1; dy <= 16; dy++) {
    if (footprintClear(blockAt, def, cx, cy + dy, cz, yawSteps)) return { x: cx, y: cy + dy, z: cz };
  }
  for (let r = 2; r <= 24; r += 2) {
    for (const [ox, oz] of [[r, 0], [-r, 0], [0, r], [0, -r], [r, r], [r, -r], [-r, r], [-r, -r]]) {
      const nx = cx + ox, nz = cz + oz;
      const res = roadStepTarget(blockAt, nx, cy, nz);
      if (res.blocked) continue;
      if (footprintClear(blockAt, def, nx, res.y, nz, yawSteps)) return { x: nx, y: res.y, z: nz };
    }
  }
  return null;
}

/** Furthest teleport-hop distance (Java TeleportRescue: 48 m). */
const TP_HOP_MAX_M = 48;

/**
 * One teleport hop toward a target (Java session 4 TeleportRescue):
 * candidate landings at growing distances toward the target (3 m,
 * then every 2 m, up to 48 m), each with lateral offsets
 * 0/±2/±4/±8; the first surveyed landing STRICTLY closer to the
 * target than the current position wins. Pure given blockAt.
 */
function findTeleportHop(blockAt, def, pos, yawSteps, target) {
  const cx = Math.floor(pos.x), cy = Math.floor(pos.y), cz = Math.floor(pos.z);
  const distNow = Math.hypot(target.x - (cx + 0.5), target.z - (cz + 0.5));
  const ang = Math.atan2(target.z - (cz + 0.5), target.x - (cx + 0.5));
  const ux = Math.cos(ang), uz = Math.sin(ang);
  const px = -uz, pz = ux; // perpendicular
  for (let d = 3; d <= TP_HOP_MAX_M; d += 2) {
    for (const lat of [0, 2, -2, 4, -4, 8, -8]) {
      const nx = Math.round(cx + ux * d + px * lat);
      const nz = Math.round(cz + uz * d + pz * lat);
      if (Math.hypot(target.x - (nx + 0.5), target.z - (nz + 0.5)) >= distNow) continue;
      const res = roadStepTarget(blockAt, nx, cy, nz);
      if (res.blocked) continue;
      if (footprintClear(blockAt, def, nx, res.y, nz, yawSteps)) return { x: nx, y: res.y, z: nz };
    }
  }
  return null;
}

/** Teleport a vehicle (and its consist) by a delta to a landing. */
function applyVehicleTeleport(v, landing) {
  const dim = world.getDimension(v.dimensionId);
  const group = [v];
  for (const o of vehicles.values()) {
    if (o.consistId && o.consistId === v.consistId && o !== v) group.push(o);
  }
  const dx = landing.x - Math.floor(v.position.x);
  const dy = landing.y - Math.floor(v.position.y);
  const dz = landing.z - Math.floor(v.position.z);
  redraw(dim, group, () => {
    for (const o of group) {
      o.position.x += dx; o.position.y += dy; o.position.z += dz;
      o.speed = 0; o.stepAccumulator = 0; o.stuckSteps = 0;
    }
  });
  for (const o of group) { saveVehicle(o); followRiders(o); }
}

/** Try one teleport hop toward a target; true when the vehicle moved. */
function tryTeleportHop(v, target) {
  const def = DEFS[v.definitionId];
  if (!def) return false;
  const dim = world.getDimension(v.dimensionId);
  const blockAt = blocksOf(dim);
  const landing = findTeleportHop(blockAt, def, v.position, v.yawSteps, target);
  if (!landing) return false;
  applyVehicleTeleport(v, landing);
  return true;
}

// --- Route planning shared by the taxi / summon drivers: the same
// road-network preference as startAutoDrive (A* over road cells
// with the left-lane offset), falling back to a direct target.
function planDriveWaypoints(blockAt, fromPos, targetCell) {
  const minX = Math.min(Math.floor(fromPos.x), targetCell.x) - 28;
  const maxX = Math.max(Math.floor(fromPos.x), targetCell.x) + 28;
  const minZ = Math.min(Math.floor(fromPos.z), targetCell.z) - 28;
  const maxZ = Math.max(Math.floor(fromPos.z), targetCell.z) + 28;
  const cells = scanRoadCells(blockAt,
    Math.max(minX, Math.floor(fromPos.x) - 192), Math.min(maxX, Math.floor(fromPos.x) + 192),
    Math.max(minZ, Math.floor(fromPos.z) - 192), Math.min(maxZ, Math.floor(fromPos.z) + 192),
    Math.floor(fromPos.y));
  cells.add(packCell(targetCell.x, targetCell.z));
  const start = nearestRoadCell(cells, Math.floor(fromPos.x) + 0.5, Math.floor(fromPos.z) + 0.5, 64);
  if (start) {
    const path = astarCells(cells, start, packCell(targetCell.x, targetCell.z));
    if (path) {
      const wps = leftLaneWaypoints(path, cells);
      if (wps.length > 1) return { waypoints: wps, viaRoad: true };
    }
  }
  return { waypoints: [{ x: targetCell.x, z: targetCell.z }], viaRoad: false };
}

function newDriveState(waypoints, targetCell) {
  return { waypoints, wpIndex: 0, stuckTicks: 0, lastX: null, lastZ: null, target: { x: targetCell.x, z: targetCell.z } };
}

/**
 * One tick of the unmanned waypoint driver (taxi / summon). Sets
 * throttle/yaw exactly like tickAutoDrive does for the manned
 * autopilot. Returns "moving" | "arrived" | "stuck" (no progress
 * for >120 ticks). Arrival is exact-cell: block steps cannot
 * overshoot a waypoint (the Java session-4 overshoot class does
 * not exist in this movement model).
 */
function tickUnmannedDrive(v, st) {
  const def = DEFS[v.definitionId];
  if (!def || !st) return "arrived";
  const cx = Math.floor(v.position.x), cz = Math.floor(v.position.z);
  let wp = st.waypoints[st.wpIndex];
  while (wp && cx === wp.x && cz === wp.z) { st.wpIndex++; wp = st.waypoints[st.wpIndex]; }
  if (!wp) {
    haltNow(v, def);
    return "arrived";
  }
  const dx = wp.x - cx, dz = wp.z - cz;
  let yaw = v.yawSteps;
  if (Math.abs(dx) >= Math.abs(dz) && dx !== 0) yaw = dx > 0 ? 1 : 3;
  else if (dz !== 0) yaw = dz > 0 ? 0 : 2;
  if (yaw !== v.yawSteps) turnVehicle(v, yaw);
  if (heldAhead(v, roadside.lights, lightNow, roadside.crossings, closedNow)) {
    haltNow(v, def);
    st.stuckTicks = 0;
    return "moving";
  }
  v.throttle = 0.6;
  v.brake = 0;
  v.speed = Math.min(v.speed, speedToStopIn(Math.abs(dx) + Math.abs(dz), def.brake));
  if (st.lastX === cx && st.lastZ === cz) st.stuckTicks++;
  else { st.stuckTicks = 0; st.lastX = cx; st.lastZ = cz; }
  return st.stuckTicks > 120 ? "stuck" : "moving";
}

// --- Taxi system (Java session 2 + bug-fix round, as simulation
// logic). Phases: toPickup -> waitingPickup -> toDest -> unloading
// -> returning -> (state cleared). The decision core is pure.
const TAXI_WAIT_TIMEOUT_TICKS = 600; // 30 s, then the taxi returns

/**
 * Pure taxi phase transition. ev: { arrived, gaveUp, aboard,
 * destSet, waitTicks, leftRide }. Returns the next phase, the same
 * phase when nothing changes, or "done" (service finished).
 */
function nextTaxiPhase(taxi, ev) {
  switch (taxi.phase) {
    case "toPickup":
      if (ev.gaveUp) return "returning";
      return ev.arrived ? "waitingPickup" : "toPickup";
    case "waitingPickup":
      if (ev.aboard && ev.destSet) return "toDest";
      if (ev.waitTicks > TAXI_WAIT_TIMEOUT_TICKS) return "returning";
      return "waitingPickup";
    case "toDest":
      if (ev.leftRide) return "returning";
      if (ev.arrived || ev.gaveUp) return "unloading";
      return "toDest";
    case "unloading":
      return ev.aboard ? "unloading" : "returning";
    case "returning":
      return ev.arrived || ev.gaveUp ? "done" : "returning";
    default:
      return "done";
  }
}

/**
 * Pure: choose the return spot from parking cells
 * [{ x, z, dist, hasCharger }] (any order): a charging spot wins
 * over a plain one (Java charges while parked after returning);
 * within the same class the nearest wins. Null when empty.
 */
function chooseReturnSpot(cells) {
  if (!cells || cells.length === 0) return null;
  const sorted = [...cells].sort((a, b) =>
    (Number(b.hasCharger) - Number(a.hasCharger)) || (a.dist - b.dist));
  return sorted[0];
}

/** Plan (or replan) the taxi's current drive leg toward a cell. */
function planTaxiLeg(v, targetCell) {
  const dim = world.getDimension(v.dimensionId);
  const blockAt = blocksOf(dim);
  const { waypoints } = planDriveWaypoints(blockAt, v.position, targetCell);
  v.taxi.drive = newDriveState(waypoints, targetCell);
}

/** Plan the return leg: nearest parking spot (charger preferred), else home. */
function planTaxiReturn(v) {
  const dim = world.getDimension(v.dimensionId);
  const blockAt = blocksOf(dim);
  const cells = findParkingCells(blockAt, v.position, 64).map((c) => ({
    x: c.x, z: c.z,
    dist: Math.abs(c.x - v.position.x) + Math.abs(c.z - v.position.z),
    hasCharger: chargeStep(blockAt, { position: { x: c.x + 0.5, y: v.position.y, z: c.z + 0.5 } }).charging,
  }));
  const spot = chooseReturnSpot(cells);
  planTaxiLeg(v, spot ? { x: spot.x, z: spot.z } : { x: Math.floor(v.taxi.home.x), z: Math.floor(v.taxi.home.z) });
}

function playerCell(player) {
  return { x: Math.floor(player.location.x), z: Math.floor(player.location.z) };
}

function tickTaxi(v) {
  const t = v.taxi;
  if (!t) return;
  const def = DEFS[v.definitionId];
  const passenger = world.getAllPlayers().find((p) => p.id === t.passengerId);
  const aboard = v.riders[t.passengerId] !== undefined;
  if (aboard) t.wasAboard = true;

  // Flat battery: the service cannot continue (Java EV gate).
  if (def.powerType === "battery" && v.energy <= 0 && t.phase !== "returning") {
    pushNotice(t.passengerId, "タクシーがバッテリー切れのため運行を終了しました");
    v.taxi = undefined;
    v.throttle = 0; v.brake = def.brake;
    saveVehicle(v);
    return;
  }

  const ev = { arrived: false, gaveUp: false, aboard, destSet: !!t.dest, waitTicks: t.waitTicks ?? 0, leftRide: false };
  if (t.phase === "toDest" && t.wasAboard && !aboard) ev.leftRide = true;

  // Drive the current leg, replanning the pickup leg when the
  // passenger has moved away from the planned target.
  if (t.phase === "toPickup" || t.phase === "toDest" || t.phase === "returning") {
    if (t.phase === "toPickup" && passenger) {
      const cell = playerCell(passenger);
      if (!t.drive || Math.abs(cell.x - t.drive.target.x) + Math.abs(cell.z - t.drive.target.z) >= 8) {
        planTaxiLeg(v, cell);
      }
    }
    if (!t.drive) { ev.gaveUp = true; }
    else {
      const status = tickUnmannedDrive(v, t.drive);
      if (status === "arrived") ev.arrived = true;
      else if (status === "stuck") {
        const targetPos = t.phase === "toDest" && t.dest ? t.dest
          : t.phase === "returning" ? t.drive.target
          : passenger ? { x: passenger.location.x, z: passenger.location.z } : t.drive.target;
        if (loadSettings().tpMode && tryTeleportHop(v, { x: targetPos.x + 0.5, z: targetPos.z + 0.5 })) {
          t.drive = null; // replan from the landing next tick
          pushNotice(t.passengerId, "タクシーが通行できない区間をテレポートで通過しました");
        } else ev.gaveUp = true;
      }
    }
  }
  if (t.phase === "waitingPickup") t.waitTicks = (t.waitTicks ?? 0) + 1;

  const next = nextTaxiPhase(t, ev);
  if (next === t.phase) { if (tickCount % 20 === 0) saveVehicle(v); return; }
  t.phase = next;
  t.waitTicks = 0;
  if (next === "done") {
    v.taxi = undefined;
    v.throttle = 0; v.brake = def.brake;
    saveVehicle(v);
    return;
  }
  if (next === "waitingPickup") {
    v.throttle = 0; v.brake = def.brake;
    pushNotice(t.passengerId, "タクシーが到着しました。乗車して、スマホで行き先を選んでください");
  }
  if (next === "toDest" && t.dest) planTaxiLeg(v, { x: t.dest.x, z: t.dest.z });
  if (next === "unloading") {
    v.throttle = 0; v.brake = def.brake;
    pushNotice(t.passengerId, `目的地に到着しました: ${t.dest?.label ?? ""}`);
  }
  if (next === "returning") {
    t.drive = null;
    planTaxiReturn(v);
  }
  saveVehicle(v);
}

/** The taxi currently serving a player (as its passenger), if any. */
function taxiServing(playerId) {
  for (const v of vehicles.values()) {
    if (v.taxi && v.taxi.passengerId === playerId) return v;
  }
  return undefined;
}

/**
 * Dispatch the nearest idle taxi to the player; when the world has
 * no idle taxi, one is placed nearby first (Java dispatches a fresh
 * taxi when none is waiting — here it appears 12 blocks east, the
 * documented Bedrock approximation).
 */
function dispatchTaxi(player) {
  let best = null, bestD = Infinity;
  for (const v of vehicles.values()) {
    if (v.definitionId !== "ut:taxi" || v.taxi || v.dimensionId !== player.dimension.id) continue;
    const d = Math.hypot(v.position.x - player.location.x, v.position.z - player.location.z);
    if (d < bestD) { bestD = d; best = v; }
  }
  if (!best) {
    best = spawnVehicle("ut:taxi",
      { x: Math.floor(player.location.x) + 12, y: Math.floor(player.location.y), z: Math.floor(player.location.z) },
      player.dimension);
    if (!best) { player.sendMessage("§c[UT] タクシーを手配できませんでした"); return; }
  }
  if (best.energy <= 0.05) {
    player.sendMessage("§c[UT] 近くのタクシーはバッテリー切れです");
    return;
  }
  best.taxi = {
    phase: "toPickup", passengerId: player.id,
    home: { ...best.position }, dest: null, drive: null, waitTicks: 0, wasAboard: false,
  };
  saveVehicle(best);
  player.sendMessage("§a[UT] タクシーを手配しました。迎えに向かっています");
}

/** Cancel the player's active taxi service (it returns by itself). */
function cancelTaxiService(player) {
  const v = taxiServing(player.id);
  if (!v || !v.taxi) { player.sendMessage("§e[UT] 利用中のタクシーはありません"); return; }
  v.taxi.phase = "returning";
  v.taxi.drive = null;
  planTaxiReturn(v);
  saveVehicle(v);
  player.sendMessage("§a[UT] タクシーをキャンセルしました（タクシーは駐車スポットへ戻ります）");
}

// --- Vehicle summoning (smartphone 車両管理）: an unmanned drive to
// the owner, road vehicles only, same stuck/teleport behaviour.
function tickSummon(v) {
  const s = v.summon;
  if (!s) return;
  const player = world.getAllPlayers().find((p) => p.id === s.playerId);
  if (!player) { v.summon = undefined; saveVehicle(v); return; }
  const cell = playerCell(player);
  if (!s.drive || Math.abs(cell.x - s.drive.target.x) + Math.abs(cell.z - s.drive.target.z) >= 8) {
    const dim = world.getDimension(v.dimensionId);
    const blockAt = blocksOf(dim);
    const { waypoints } = planDriveWaypoints(blockAt, v.position, cell);
    s.drive = newDriveState(waypoints, cell);
  }
  const status = tickUnmannedDrive(v, s.drive);
  if (status === "arrived") {
    v.summon = undefined;
    saveVehicle(v);
    pushNotice(s.playerId, "車両が到着しました");
  } else if (status === "stuck") {
    if (loadSettings().tpMode && tryTeleportHop(v, { x: player.location.x, z: player.location.z })) {
      s.drive = null;
    } else {
      v.summon = undefined;
      v.throttle = 0;
      saveVehicle(v);
      pushNotice(s.playerId, "車両の呼び寄せが障害物で中止されました");
    }
  }
}

// --- Vehicle chest equivalent (Java session 4): per-vehicle
// storage data, 27 stacks of at most 64, persisted with the
// vehicle state. Bedrock has no container screen for a data-only
// vehicle, so transfers go through the control form (one stack
// action per tap) — see bedrock/PARITY.md.
const STORAGE_SLOTS = 27;
const STACK_MAX = 64;

/** Whether an item can come back out as it went in: only its kind and number are kept, no name, damage or enchantment. */
function storable(item) {
  try { return item.maxAmount > 1 && item.isStackableWith(new ItemStack(item.typeId, 1)); } catch { return false; }
}

/** Pure: add count of typeId into storage; returns the leftover. */
function storageAdd(storage, typeId, count) {
  let left = count;
  for (const s of storage) {
    if (left <= 0) break;
    if (s.typeId === typeId && s.count < STACK_MAX) {
      const move = Math.min(STACK_MAX - s.count, left);
      s.count += move; left -= move;
    }
  }
  while (left > 0 && storage.length < STORAGE_SLOTS) {
    const move = Math.min(STACK_MAX, left);
    storage.push({ typeId, count: move });
    left -= move;
  }
  return left;
}

/** Pure: take up to count from storage[index]; returns the taken stack or null. */
function storageTake(storage, index, count) {
  const s = storage[index];
  if (!s || count <= 0) return null;
  const take = Math.min(s.count, count);
  s.count -= take;
  if (s.count <= 0) storage.splice(index, 1);
  return { typeId: s.typeId, count: take };
}

// ---------------------------------------------------------------------------
// Station structures + platform doors (Java session 14 port).
// Bedrock route coordinates are world coordinates, so each station
// gets a fixed-plan structure: platform with a yellow safety line,
// benches, lamp posts, roof pillars and a slab roof, placed beside
// the track (south side, +Z). Platform doors are physical glass-pane
// panels on the platform edge: present = closed, removed = open
// while a fleet/extra train dwells at the station. Building is an
// explicit menu action (never automatic), and clearing removes only
// cells still matching the plan.
// ---------------------------------------------------------------------------
const DP_STATIONS = "ut:stations_built";

/** Pure: the structure plan for a station at pos ({x,y,z}). */
function stationPlan(pos) {
  const cells = [];
  const B = "minecraft:stone_bricks", Y = "minecraft:yellow_concrete",
    W = "minecraft:oak_planks", L = "minecraft:sea_lantern", S = "minecraft:stone_brick_slab";
  for (let dx = -6; dx <= 5; dx++) {
    for (let dz = 2; dz <= 4; dz++) {
      cells.push([pos.x + dx, pos.y - 1, pos.z + dz, dz === 2 ? Y : B]);
    }
  }
  cells.push([pos.x - 4, pos.y, pos.z + 3, W], [pos.x + 2, pos.y, pos.z + 3, W]); // benches
  for (const lx of [-3, 3]) {
    cells.push([pos.x + lx, pos.y, pos.z + 4, B], [pos.x + lx, pos.y + 1, pos.z + 4, L]); // lamp posts
  }
  for (const px of [-6, 5]) {
    for (let dy = 0; dy <= 3; dy++) cells.push([pos.x + px, pos.y + dy, pos.z + 4, B]); // roof pillars
  }
  for (let dx = -7; dx <= 6; dx++) {
    for (let dz = 1; dz <= 5; dz++) cells.push([pos.x + dx, pos.y + 4, pos.z + dz, S]); // roof
  }
  return cells;
}

/** Pure: platform-door panel cells (platform edge, 2 high). */
function platformDoorCells(pos) {
  const cells = [];
  for (let dx = -5; dx <= 4; dx++) {
    cells.push([pos.x + dx, pos.y, pos.z + 2, "minecraft:glass_pane"]);
    cells.push([pos.x + dx, pos.y + 1, pos.z + 2, "minecraft:glass_pane"]);
  }
  return cells;
}

/**
 * Unique stations across routes, with their serving routes. With
 * railOnly, only rail stations are returned — station structures
 * and platform doors are a rail feature (Java session 14), bus
 * stops get no structure.
 */
function uniqueStations(railOnly = false) {
  const map = new Map();
  for (const route of Object.values(ROUTES)) {
    if (railOnly && route.category !== "rail") continue;
    route.stops.forEach((s, si) => {
      if (!map.has(s.name)) map.set(s.name, { name: s.name, pos: s.pos, serves: [] });
      map.get(s.name).serves.push({ route, stopIndex: si });
    });
  }
  return [...map.values()];
}

function stationDoorsOpen(st, nowS) {
  return st.serves.some(({ route, stopIndex }) =>
    simulatedFleet(route, nowS).some((t) => t.dwelling && t.stopIndex === stopIndex) ||
    simulatedExtras(route, nowS).some((t) => t.dwelling && t.stopIndex === stopIndex));
}

function buildStations(dimension) {
  let placed = 0;
  for (const st of uniqueStations(true)) {
    for (const [x, y, z, id] of stationPlan(st.pos)) {
      try {
        const b = dimension.getBlock({ x, y, z });
        if (b) { b.setType(id); placed++; }
      } catch { /* chunk not loaded: skip cell */ }
    }
  }
  world.setDynamicProperty(DP_STATIONS, true);
  updatePlatformDoors(dimension);
  return placed;
}

function clearStations(dimension) {
  let removed = 0;
  for (const st of uniqueStations(true)) {
    for (const [x, y, z, id] of [...stationPlan(st.pos), ...platformDoorCells(st.pos)]) {
      try {
        const b = dimension.getBlock({ x, y, z });
        if (b && b.typeId === id) { b.setType("minecraft:air"); removed++; }
      } catch { /* chunk not loaded: skip cell */ }
    }
  }
  world.setDynamicProperty(DP_STATIONS, false);
  return removed;
}

function updatePlatformDoors(dimension) {
  if (!world.getDynamicProperty(DP_STATIONS)) return;
  const dim = dimension ?? world.getDimension("minecraft:overworld");
  const nowS = serviceNowS();
  for (const st of uniqueStations(true)) {
    const open = stationDoorsOpen(st, nowS);
    for (const [x, y, z] of platformDoorCells(st.pos)) {
      try {
        const b = dim.getBlock({ x, y, z });
        if (b) b.setType(open ? "minecraft:air" : "minecraft:glass_pane");
      } catch { /* chunk not loaded: skip cell */ }
    }
  }
}

// ---------------------------------------------------------------------------
// Player interaction: use a stick to open the transport menu. (Scripts
// cannot register real slash commands without extra manifest machinery,
// so all management goes through forms.)
// ---------------------------------------------------------------------------
world.afterEvents.itemUse.subscribe((ev) => {
  const player = ev.source;
  if (!player) return;
  if (ev.itemStack?.typeId === TRACK_TOOL) return useTrackTool(player);
  if (ev.itemStack?.typeId === "minecraft:stick") openMainForm(player);
});

/** The vehicle one of whose blocks is at a place. */
function vehicleAt(dimensionId, at) {
  const key = `${at.x},${at.y},${at.z}`;
  for (const v of vehicles.values()) {
    const def = DEFS[v.definitionId];
    if (!def || v.dimensionId !== dimensionId || Math.hypot(at.x - v.position.x, at.z - v.position.z) > def.length + 3) continue;
    if (cellsOf(v).some((c) => c[0] === key && !v.hidden?.includes(c[5]))) return v;
  }
  return undefined;
}

/** Where people stand after they got off: beside the vehicle, else before or behind it, where there is room. */
function besideOf(v) {
  const def = DEFS[v.definitionId], dim = world.getDimension(v.dimensionId), side = Math.ceil(def.width / 2) + 1, end = Math.ceil(def.length / 2) + 1;
  const free = (x, y, z) => { const b = blockIn(dim, x, y, z); return !!b && SOFT.has(b.typeId); };
  const x0 = Math.floor(v.position.x), y0 = Math.floor(v.position.y), z0 = Math.floor(v.position.z);
  for (const [dx, dz] of [[side, 0], [-side, 0], [side + 1, 0], [-side - 1, 0], [0, -end], [0, end]]) {
    const [rx, rz] = rotate(dx, dz, v.yawSteps);
    for (const dy of [0, 1, -1, -2]) {
      const x = x0 + rx, y = y0 + dy, z = z0 + rz;
      if (free(x, y, z) && free(x, y + 1, z) && !free(x, y - 1, z)) return { x: x + 0.5, y, z: z + 0.5 };
    }
  }
  return undefined;
}

/** Sits down on the first free seat of a vehicle, or of its train. What to say then. */
function sitDown(player, v) {
  for (const o of vehicles.values()) if (o.riders[player.id] !== undefined) return "§c[UT] 先に、今の乗り物から降りてください";
  const running = trainOf(v)[0].run;
  const car = (running ? [v, ...trainOf(v)] : [v]).find((c) => firstFreeSeat(c) >= 0);
  if (!car) return "§c[UT] 空席がありません";
  const taken = new Set(Object.values(car.riders)), seats = DEFS[car.definitionId].seats.map((_, i) => i).filter((i) => !taken.has(i));
  // The driver's seat of a train that drives itself is the last one to be given.
  const seat = seats[running && seats.length > 1 && seats[0] === 0 ? 1 : 0];
  car.riders[player.id] = seat;
  followRiders(car);
  saveVehicle(car);
  if (seat !== 0 || running) return "§a[UT] 座席に座りました。止まっているときにタップすると降ります";
  return `§a[UT] 運転席に座りました。§7前へ進む操作で、見ている方へ走ります。離すと止まり、後ろでバックします。${DEFS[car.definitionId].category === "air" ? "ジャンプで上がり、しゃがむと下がります" : "しゃがむと警笛が鳴ります"}。止まっているときにタップすると降ります`;
}

/** Gets off, and stands beside the vehicle. A driver's vehicle stops (see stopDriveUnit). */
function getOff(player, v) {
  const wasDriver = v.riders[player.id] === 0;
  delete v.riders[player.id];
  hands.delete(player.id);
  if (wasDriver && !trainOf(v)[0].run) stopDriveUnit(v);
  saveVehicle(v);
  const at = besideOf(v);
  if (at) player.teleport(at);
  return "§a[UT] 降りました";
}

/** Somebody tapped a vehicle: they get in, or off when it stands. Sneaking opens the form. */
function tapVehicle(player, v) {
  if (!vehicles.has(v.uuid)) return;
  const mine = [...vehicles.values()].find((o) => o.riders[player.id] !== undefined);
  if (!mine && player.isSneaking) return openControlForm(player, v);
  if (mine) {
    const head = trainOf(mine)[0], moves = head.run ? head.run.dwell <= 0 : Math.abs(head.speed) > 0.05;
    if (moves) return player.onScreenDisplay.setActionBar("止まってからタップすると降ります");
    return player.onScreenDisplay.setActionBar(getOff(player, mine));
  }
  if (v.locked && !playerHasKey(player, v.uuid)) return player.onScreenDisplay.setActionBar("§c施錠されています。この乗り物の鍵が必要です");
  player.sendMessage(sitDown(player, v));
}

world.beforeEvents.playerInteractWithBlock.subscribe((ev) => {
  if (ev.itemStack?.typeId === "minecraft:stick" || ev.itemStack?.typeId === TRACK_TOOL) return;
  const v = vehicleAt(ev.player.dimension.id, ev.block.location);
  if (!v) return;
  ev.cancel = true; // no block is put onto it
  const player = ev.player;
  if (ev.isFirstEvent) system.run(() => tapVehicle(player, v));
});
world.beforeEvents.playerBreakBlock.subscribe((ev) => {
  if (!vehicleAt(ev.player.dimension.id, ev.block.location)) return;
  ev.cancel = true;
  const player = ev.player;
  system.run(() => player.onScreenDisplay.setActionBar("乗り物は壊せません。消すには、棒のメニューの「近くの乗り物を操作」から「削除」"));
});

world.afterEvents.playerSpawn.subscribe((ev) => {
  rememberPlayer(ev.player);
  if (!ev.initialSpawn) return;
  system.runTimeout(() => rejoinRide(ev.player), 20);
  ev.player.sendMessage("§b[UT]§r 棒を持って使うと、乗り物のメニューが開きます。乗り物をタップ（右クリック）すると乗れます。");
});

// Who sat where when they left, and where their car was driving by itself: coming back they sit there again and
// the journey goes on (the Java edition's RideMemory).
const DP_RIDES = "ut:rides";

function loadRides() {
  try { return JSON.parse(String(world.getDynamicProperty(DP_RIDES) ?? "{}")); } catch { return {}; }
}

/** Takes a player who is gone out of their seat and remembers it. A driver's vehicle stops. */
function rememberRide(rides, v, playerId) {
  const seat = v.riders[playerId];
  if (seat === undefined) return;
  const ad = seat === 0 && v.autoDrive?.driverId === playerId ? v.autoDrive : undefined;
  rides[playerId] = { uuid: v.uuid, seat, auto: ad?.target ? { ...ad.target, label: ad.label } : undefined };
  delete v.riders[playerId];
  if (ad) v.autoDrive = undefined;
  if (seat === 0 && !v.run) stopDriveUnit(v);
}

function rejoinRide(player) {
  const rides = loadRides(), ride = rides[player.id];
  if (!ride) return;
  delete rides[player.id];
  world.setDynamicProperty(DP_RIDES, JSON.stringify(rides));
  const v = vehicles.get(ride.uuid);
  if (!v || v.dimensionId !== player.dimension.id || Object.values(v.riders).includes(ride.seat) ||
    Math.hypot(v.position.x - player.location.x, v.position.z - player.location.z) > 48) return;
  v.riders[player.id] = ride.seat;
  followRiders(v);
  saveVehicle(v);
  if (ride.auto && ride.seat === 0) {
    player.sendMessage("§b[UT] 前回の続きを走ります");
    driveTo(player, v, ride.auto);
  }
}

world.afterEvents.playerLeave.subscribe((ev) => {
  const rides = loadRides();
  for (const v of vehicles.values()) {
    if (v.riders[ev.playerId] === undefined) continue;
    rememberRide(rides, v, ev.playerId);
    saveVehicle(v);
  }
  world.setDynamicProperty(DP_RIDES, JSON.stringify(rides));
});

function nearestVehicle(player, maxDist) {
  let best;
  let bestD = maxDist;
  for (const v of vehicles.values()) {
    if (v.dimensionId !== player.dimension.id) continue;
    // From the nearest end of it, so that a long car is as easy to reach as a short one.
    const def = DEFS[v.definitionId], [fx, fz] = rotate(0, 1, v.yawSteps), half = def ? def.length / 2 : 0;
    const dx = player.location.x - v.position.x, dz = player.location.z - v.position.z;
    const along = Math.max(-half, Math.min(half, dx * fx + dz * fz));
    const d = Math.hypot(dx - along * fx, dz - along * fz);
    if (d < bestD) { bestD = d; best = v; }
  }
  return best;
}

async function openMainForm(player) {
  const form = new ActionFormData()
    .title("ULTIMATE TRANSPORTATION")
    .body("エンティティを使わない交通システム。車両はデータ+ブロックで表現されます。")
    .button("乗り物を出す")
    .button("近くの乗り物を操作")
    .button("乗り物の一覧")
    .button("発車案内（全駅・路線別・乗換案内つき）")
    .button("信号現示（鉄道路線）")
    .button("運行状況（複数列車シミュレーション）")
    .button("スマートフォン")
    .button("設定")
    .button("駅構造物を建築（全駅）")
    .button("駅構造物を解体（全駅）")
    .button("踏切と信号機")
    .button("線路づくり（自分の線路と電車）");
  const res = await form.show(player);
  if (res.canceled) return;
  if (res.selection === 0) return openSpawnForm(player);
  if (res.selection === 1) {
    const v = nearestVehicle(player, 24);
    if (!v) { player.sendMessage("§c[UT] 24m以内に車両がありません"); return; }
    return openControlForm(player, v);
  }
  if (res.selection === 2) {
    const lines = [...vehicles.values()].map(
      (v) => `- ${v.scrap ? "（片づけ待ち）" : ""}${DEFS[v.definitionId]?.displayName ?? v.definitionId} ${(Math.abs(v.speed) * 3.6).toFixed(0)} km/h（${v.uuid}）`);
    player.sendMessage("§b[UT] 車両一覧§r\n" + (lines.join("\n") || "(なし)"));
  }
  if (res.selection === 3) {
    // Station-centric board (Java session 13 layout): per station, a
    // section per serving route with board rows (incl. delay), the
    // live status line and the platform-door state, then transfer
    // guidance at shared stations.
    const nowS = serviceNowS();
    const lines = [];
    const stationNames = [...new Set(Object.values(ROUTES).flatMap((r) => r.stops.map((s) => s.name)))];
    for (const name of stationNames) {
      lines.push(`— ${name} —`);
      for (const route of Object.values(ROUTES)) {
        const si = route.stops.findIndex((s) => s.name === name);
        if (si < 0) continue;
        lines.push(`[${route.name}]`);
        lines.push(...boardRows(route, si, nowS, 2));
        lines.push("  " + liveStatusLine(route, si, nowS));
        lines.push("  " + platformDoorLine(route, si, nowS));
      }
      lines.push(...transferGuidance(name, nowS));
    }
    player.sendMessage("§b[UT] 発車案内§r\n" + lines.join("\n"));
  }
  if (res.selection === 4) {
    const nowS = serviceNowS();
    const lines = [];
    for (const route of Object.values(ROUTES)) {
      if (route.category !== "rail") continue;
      lines.push(`— ${route.name} —`);
      lines.push(...signalLines(route, nowS));
    }
    player.sendMessage("§b[UT] 信号現示（フリートシミュレーションの位置から算出）§r\n" + lines.join("\n"));
  }
  if (res.selection === 5) {
    const nowS = serviceNowS();
    const lines = [];
    for (const route of Object.values(ROUTES)) {
      const trains = simulatedFleet(route, nowS);
      trains.forEach((t, i) => {
        lines.push(`${route.name} 列車${i + 1}: 起点から ${t.arcM.toFixed(0)}m` +
          `${t.dwelling ? `、${route.stops[t.stopIndex].name} に${t.retreating ? "退避" : ""}停車中` : ""}` +
          `${t.delayS >= 60 ? `（${Math.floor(t.delayS / 60)}分遅れ）` : ""}`);
      });
      for (const ex of simulatedExtras(route, nowS)) {
        lines.push(`${route.name} ${DEFS[ex.type]?.displayName ?? ex.type}: 起点から ${ex.arcM.toFixed(0)}m` +
          `${ex.dwelling ? `、${route.stops[ex.stopIndex].name} に停車中` : ""}（追加シミュレーション）`);
      }
    }
    player.sendMessage("§b[UT] 運行状況（複数列車シミュレーション）§r\n" + lines.join("\n"));
  }
  if (res.selection === 6) return openPhoneForm(player);
  if (res.selection === 7) return openSettingsForm(player);
  if (res.selection === 8) {
    const placed = buildStations(player.dimension);
    player.sendMessage(`§a[UT] 駅構造物を建築しました（${placed} ブロック）。ホームドアは列車の停車に連動します`);
  }
  if (res.selection === 9) {
    const removed = clearStations(player.dimension);
    player.sendMessage(`§a[UT] 駅構造物を解体しました（${removed} ブロック）`);
  }
  if (res.selection === 10) return openRoadsideForm(player);
  if (res.selection === 11) return openLinesForm(player);
}

/**
 * Where a new vehicle stands: before the player and heading away from them, on the ground, a ferry on the water.
 * Undefined for a ferry where there is no water. Pure.
 */
function spawnSpot(typeAt, at, yawDeg, def) {
  const yawSteps = ((Math.round(-yawDeg / 90) % 4) + 4) % 4, ahead = Math.ceil(def.length / 2) + 2;
  const [fx, fz] = rotate(0, ahead, yawSteps);
  const x = Math.floor(at.x) + fx, y0 = Math.floor(at.y), z = Math.floor(at.z) + fz, water = def.category === "water";
  for (let y = y0 + 3; y >= y0 - 8; y--) {
    const id = typeAt(x, y - 1, z);
    if (water ? isFluidId(id) && !isFluidId(typeAt(x, y, z)) : isSolidId(id) || isFluidId(id)) return { x, y, z, yawSteps };
  }
  return water ? undefined : { x, y: y0, z, yawSteps };
}

async function openSpawnForm(player) {
  const ids = Object.keys(DEFS);
  const form = new ActionFormData().title("乗り物を出す").body("見ている方の、すぐ前に出ます。フェリーは水を見て出してください");
  for (const id of ids) form.button(DEFS[id].displayName);
  const res = await form.show(player);
  if (res.canceled) return;
  const defId = ids[res.selection];
  const dim = player.dimension;
  const spot = spawnSpot((x, y, z) => blockTypeAt(dim, x, y, z), player.location, player.getRotation().y, DEFS[defId]);
  if (!spot) { player.sendMessage("§c[UT] フェリーは、水の前に立って、水の方を見て出してください"); return; }
  const v = spawnVehicle(defId, spot, dim, spot.yawSteps);
  if (v) player.sendMessage(`§a[UT] ${DEFS[defId].displayName}を出しました。タップすると乗れます`);
}

async function openControlForm(player, v) {
  const def = DEFS[v.definitionId];
  // Vehicle-key gate (insert-session port): a locked vehicle can
  // only be operated by the holder of its key. All Bedrock driving
  // goes through this form, so the gate lives here.
  if (v.locked && !playerHasKey(player, v.uuid)) {
    const lockForm = new ActionFormData()
      .title(def.displayName)
      .body("この車両は施錠されています。操作するには対応する鍵（UT Vehicle Key）が必要です。")
      .button("閉じる");
    await lockForm.show(player);
    return;
  }
  const running = trainOf(v)[0].run;
  if (running) return openRunningTrainForm(player, v);
  const riderCount = Object.keys(v.riders).length;
  const consistInfo = v.consistId ? `\n編成: ${v.consistId} の ${v.consistIndex + 1} 両目` : "";
  const mySeat = v.riders[player.id];
  const seatInfo = mySeat !== undefined ? `\nあなたの座席: ${mySeat === 0 && def.seats[0].name === "driver" ? "運転席" : `${mySeat + 1}番の席`}` : "";
  const actions = [];
  const add = (label, run) => actions.push({ label, run });
  // Manual driving input cancels the road autopilot (Java behaviour).
  const manual = () => { v.autoDrive = undefined; };
  add("加速", () => { manual(); v.throttle = Math.min(1, v.throttle + 0.25); v.brake = 0; });
  add("減速", () => { manual(); v.throttle = Math.max(-1, v.throttle - 0.25); });
  add("停止", () => { manual(); v.throttle = 0; v.brake = def.brake; });
  // Facing +Z, right is -X.
  add("右を向く", () => { manual(); turnVehicle(v, v.yawSteps - 1); });
  add("左を向く", () => { manual(); turnVehicle(v, v.yawSteps + 1); });
  if (def.category === "air") {
    add("上昇（1ブロック）", () => moveVehicleY(v, 1));
    add("下降（1ブロック）", () => moveVehicleY(v, -1));
    if (v.definitionId === "ut:helicopter") {
      add("上昇（10ブロック）", () => moveVehicleY(v, 10));
      add("下降（10ブロック）", () => moveVehicleY(v, -10));
    }
  }
  if (def.category !== "air") add("警笛を鳴らす", () => soundHorn(v));
  add("ドア開閉", () => { v.doorsOpen = !v.doorsOpen; });
  add("ライト切替", () => { v.lightsOn = !v.lightsOn; });
  add(`塗装を変える（今: ${v.paint ?? "元"}）`, () => {
    const names = [undefined, ...Object.keys(PAINTS)];
    redraw(world.getDimension(v.dimensionId), [v], () => { v.paint = names[(names.indexOf(v.paint) + 1) % names.length]; });
  });
  if (SIGNED.has(v.definitionId)) add("行先表示を書く", () => openSignForm(player, v));
  add("収納を開く", () => { openChestForm(player, v); });
  add(mySeat !== undefined ? "降車" : "乗車", () => {
    player.sendMessage(v.riders[player.id] !== undefined ? getOff(player, v) : sitDown(player, v));
  });
  if (def.couplable && !v.consistId) {
    add("連結（近くの列車）", () => {
      // Couple all couplable vehicles within 30 m into one consist.
      const cars = [...vehicles.values()]
        .filter((o) => DEFS[o.definitionId]?.couplable && !o.consistId && o.dimensionId === v.dimensionId &&
          Math.hypot(o.position.x - v.position.x, o.position.z - v.position.z) < 30)
        .sort((a, b) => b.position.z - a.position.z);
      if (cars.length >= 2) {
        const cid = "consist-" + nextUuid();
        cars.forEach((c, i) => { c.consistId = cid; c.consistIndex = i; saveVehicle(c); });
        player.sendMessage(`§a[UT] ${cars.length}両を連結しました`);
      } else player.sendMessage("§c[UT] 連結できる車両が近くに2両以上ありません");
    });
  }
  if (v.consistId) {
    add("連結を解除", () => {
      for (const o of vehicles.values()) {
        if (o.consistId === v.consistId) { o.consistId = undefined; o.consistIndex = 0; saveVehicle(o); }
      }
      player.sendMessage("§a[UT] 連結を解除しました");
    });
  }
  // Vehicle key (insert-session port).
  if (!playerHasKey(player, v.uuid)) {
    add("鍵を発行", () => {
      if (giveKey(player, v)) player.sendMessage("§a[UT] この車両の鍵を発行しました");
      else player.sendMessage("§c[UT] 鍵の発行に失敗しました");
    });
  }
  if (!v.locked) {
    add("施錠", () => {
      // Issue a key first so the owner is never locked out.
      if (!playerHasKey(player, v.uuid)) giveKey(player, v);
      v.locked = true;
      player.sendMessage("§a[UT] 施錠しました（鍵を持つ人だけが操作できます）");
    });
  } else {
    add("解錠", () => { v.locked = false; player.sendMessage("§a[UT] 解錠しました"); });
  }
  // Road autopilot (insert-session port): drive to the nearest
  // parking spot, preferring the road-block network.
  if (def.category === "road") {
    if (v.autoDrive) {
      add("自動運転を停止", () => cancelAutoDrive(v, "自動運転を停止しました"));
    } else {
      add("自動運転: 近くの駐車スポットへ", () => {
        if (v.riders[player.id] !== 0) {
          player.sendMessage("§c[UT] 自動運転は運転席に座ってから開始してください");
          return;
        }
        startAutoDrive(player, v);
      });
    }
  }
  add("削除", () => {
    if (!emptyChest(player, v)) { player.sendMessage("§c[UT] 収納の中身を持ちきれません。持ち物を空けてから、もう一度どうぞ"); return; }
    removeVehicle(v);
    player.sendMessage("§a[UT] 車両を削除しました");
  });

  const batteryInfo = def.powerType === "battery" ? `\nバッテリー: ${Math.round((v.energy ?? 1) * 100)}%` : "";
  const lockInfo = `\n施錠: ${v.locked ? "ロック中" : "解除"}`;
  const form = new ActionFormData()
    .title(def.displayName)
    .body(`速度: ${v.speed.toFixed(1)} / ${def.maxSpeed} m/s\n位置: ${Math.floor(v.position.x)}, ${Math.floor(v.position.y)}, ${Math.floor(v.position.z)}\nドア: ${v.doorsOpen ? "開" : "閉"} / ライト: ${v.lightsOn ? "ON" : "OFF"}${v.sign ? `\n行先: ${v.sign}` : ""}${batteryInfo}${lockInfo}\n乗車中: ${riderCount} / ${def.seats.length} 席${consistInfo}${seatInfo}`);
  for (const a of actions) form.button(a.label);
  const res = await form.show(player);
  if (res.canceled) return;
  const action = actions[res.selection];
  if (!action) return;
  action.run();
  if (vehicles.has(v.uuid)) saveVehicle(v);
}

// ---------------------------------------------------------------------------
// Pack 2.0.0: words on the destination signs, traffic lights and level
// crossings. Same rules as the Java edition (LightPhases / Roadside);
// drawn with vanilla blocks, kept in dynamic properties.
// ---------------------------------------------------------------------------
const SIGNED = new Set(["ut:commuter_train_front", "ut:commuter_train_car", "ut:shinkansen_front", "ut:shinkansen_car",
  "ut:express_front", "ut:express_car", "ut:tram", "ut:city_bus"]);
const SIGN_MAX = 24;

function signText(text) {
  return [...String(text ?? "").replace(/[\u0000-\u001f§]/g, "").trim()].slice(0, SIGN_MAX).join("") || undefined;
}

async function openSignForm(player, v) {
  const res = await new ModalFormData().title("行先表示").textField(`${SIGN_MAX}文字まで（空にすると消えます）`, "動物園 ゆき").show(player);
  if (res.canceled) return;
  v.sign = signText(res.formValues[0]);
  if (vehicles.has(v.uuid)) saveVehicle(v);
  player.sendMessage(v.sign ? `§a[UT] 行先を「${v.sign}」にしました` : "§a[UT] 行先を消しました");
}

const DP_ROADSIDE = "ut:roadside";
const ROADSIDE_MAX = 60;
const JUNCTION_M = 26, GREEN_T = 240, YELLOW_T = 50, LIGHT_HALF = GREEN_T + YELLOW_T + 30;
/** lights and crossings: {x, y, z, yaw (0-3 as for vehicles), dimensionId} */
let roadside = { lights: [], crossings: [] };
const roadsideShown = new Map();

function loadRoadside() {
  try { roadside = { lights: [], crossings: [], ...JSON.parse(String(world.getDynamicProperty(DP_ROADSIDE) ?? "{}")) }; } catch { /* keep none */ }
}

function saveRoadside() {
  world.setDynamicProperty(DP_ROADSIDE, JSON.stringify(roadside));
}

/** What every light shows at a tick: 0 green, 1 yellow, 2 red. Along the same street of a junction all are green together. */
function lightAspects(lights, tick) {
  const first = lights.map(() => -1);
  lights.forEach((_, i) => {
    if (first[i] >= 0) return;
    first[i] = i;
    const open = [i];
    while (open.length) {
      const a = lights[open.pop()];
      lights.forEach((b, k) => {
        if (first[k] < 0 && a.dimensionId === b.dimensionId && Math.abs(a.y - b.y) < 8 && Math.hypot(a.x - b.x, a.z - b.z) <= JUNCTION_M) {
          first[k] = i;
          open.push(k);
        }
      });
    }
  });
  return lights.map((l, i) => {
    const across = (((l.yaw - lights[first[i]].yaw) % 2) + 2) % 2 === 1;
    const t = (tick + (across ? LIGHT_HALF : 0)) % (2 * LIGHT_HALF);
    return t < GREEN_T ? 0 : t < GREEN_T + YELLOW_T ? 1 : 2;
  });
}

/** Whether a rail vehicle makes the crossing close: standing on it, or on its way there. */
function trainCloses(crossing, v) {
  const def = DEFS[v.definitionId];
  if (!def || def.category !== "rail" || v.dimensionId !== crossing.dimensionId || Math.abs(v.position.y - crossing.y) > 5) return false;
  const [fx, fz] = rotate(0, v.speed < 0 ? -1 : 1, v.yawSteps);
  const dx = crossing.x - v.position.x, dz = crossing.z - v.position.z;
  const along = dx * fx + dz * fz, aside = Math.abs(dx * fz - dz * fx);
  if (aside > 3) return false;
  const half = def.length / 2;
  if (Math.abs(along) <= half + 2) return true;
  return along > 0 && Math.abs(v.speed) > 0.3 && along - half < Math.max(28, Math.abs(v.speed) * 8);
}

/** Whether something ahead holds a car that drives itself: a red light facing it, or a closed crossing. */
function heldAhead(v, lights, aspects, crossings, closed) {
  const def = DEFS[v.definitionId];
  const [fx, fz] = rotate(0, 1, v.yawSteps);
  const near = (o, wide) => {
    if (o.dimensionId !== v.dimensionId || Math.abs(o.y - v.position.y) > 6) return Infinity;
    const dx = o.x - v.position.x, dz = o.z - v.position.z;
    return Math.abs(dx * fz - dz * fx) > wide ? Infinity : dx * fx + dz * fz - def.length / 2;
  };
  // One step is one block, and it stops within one: the look ahead stays short.
  const held = (gap) => gap >= 0 && gap <= 3 + Math.abs(v.speed) * 0.5;
  return lights.some((l, i) => aspects[i] !== 0 && (l.yaw - v.yawSteps + 8) % 4 === 2 && held(near(l, 9) - 1)) ||
    crossings.some((c, i) => closed[i] && held(near(c, 4) - 3));
}

function setBlockAt(dimension, x, y, z, id) {
  try { dimension.getBlock({ x, y, z })?.setType(id); } catch { /* chunk not loaded */ }
}

/** The blocks of a light: a post with one lamp, whose color is the aspect. [dx, dy, dz, id] */
function lightCells(aspect) {
  return [[0, 0, 0, "minecraft:iron_bars"], [0, 1, 0, "minecraft:iron_bars"], [0, 2, 0, "minecraft:iron_bars"],
    [0, 3, 0, ["minecraft:lime_concrete", "minecraft:yellow_concrete", "minecraft:red_concrete"][aspect]], [0, 4, 0, "minecraft:sea_lantern"]];
}

/** The blocks of a crossing over a track that runs along Z: posts on both sides, bars across the road when closed. */
function crossingCells(closed) {
  const cells = [];
  for (const [side, z] of [[-1, -4], [1, 4]]) {
    cells.push([side * 3, 0, z, "minecraft:yellow_concrete"], [side * 3, 1, z, "minecraft:black_concrete"],
      [side * 3, 2, z, "minecraft:yellow_concrete"], [side * 3, 3, z, closed ? "minecraft:redstone_block" : "minecraft:black_concrete"]);
  }
  // The road runs along X, so the bars stand along Z, one block off the post.
  for (const x of [-3, 3]) for (let z = -3; z <= 3; z++) cells.push([x, 1, z, closed ? "minecraft:iron_bars" : "minecraft:air"]);
  return cells;
}

function drawRoadside(o, cells, erase = false) {
  const dim = world.getDimension(o.dimensionId);
  for (const [dx, dy, dz, id] of cells) {
    const [rx, rz] = rotate(dx, dz, o.yaw);
    setBlockAt(dim, o.x + rx, o.y + dy, o.z + rz, erase ? "minecraft:air" : id);
  }
}

let lightNow = [], closedNow = [];

/** Every half second: new colors, crossings that open and close, and their bell. */
function tickRoadside(tick) {
  lightNow = lightAspects(roadside.lights, tick);
  closedNow = roadside.crossings.map((c) => [...vehicles.values()].some((v) => trainCloses(c, v)));
  roadside.lights.forEach((l, i) => {
    const key = `l${l.x},${l.y},${l.z}`;
    if (roadsideShown.get(key) !== lightNow[i]) { roadsideShown.set(key, lightNow[i]); drawRoadside(l, lightCells(lightNow[i])); }
  });
  roadside.crossings.forEach((c, i) => {
    const key = `c${c.x},${c.y},${c.z}`;
    if (roadsideShown.get(key) !== closedNow[i]) { roadsideShown.set(key, closedNow[i]); drawRoadside(c, crossingCells(closedNow[i])); }
    if (closedNow[i]) {
      try { world.getDimension(c.dimensionId).playSound("note.bell", { x: c.x, y: c.y + 3, z: c.z }, { volume: 1.5, pitch: tick % 20 === 0 ? 0.84 : 0.71 }); } catch { /* not loaded */ }
    }
  });
}

/** Puts one up where the player stands, or takes the nearest within 6 m away. */
async function openRoadsideForm(player) {
  const res = await new ActionFormData().title("踏切と信号機")
    .body(`信号機 ${roadside.lights.length} 本 / 踏切 ${roadside.crossings.length} か所\n信号機は、来る車のほうを向いて置いてください。踏切は、線路の上で線路に沿って向いて置いてください。`)
    .button("ここに信号機を立てる").button("ここに踏切を作る").button("近くのものを外す").show(player);
  if (res.canceled) return;
  const yaw = ((Math.round(-player.getRotation().y / 90) % 4) + 4) % 4;
  const at = { x: Math.floor(player.location.x), y: Math.floor(player.location.y), z: Math.floor(player.location.z), yaw, dimensionId: player.dimension.id };
  if (res.selection === 2) {
    for (const [list, cells] of [[roadside.lights, lightCells(0)], [roadside.crossings, crossingCells(true)]]) {
      const i = list.findIndex((o) => o.dimensionId === at.dimensionId && Math.hypot(o.x - at.x, o.z - at.z) < 6);
      if (i < 0) continue;
      drawRoadside(list[i], cells, true);
      list.splice(i, 1);
      roadsideShown.clear();
      saveRoadside();
      player.sendMessage("§a[UT] 外しました");
      return;
    }
    player.sendMessage("§c[UT] 6m以内にありません");
    return;
  }
  const list = res.selection === 0 ? roadside.lights : roadside.crossings;
  if (list.length >= ROADSIDE_MAX) { player.sendMessage(`§c[UT] ${ROADSIDE_MAX}か所までです`); return; }
  // One step to the side, so that the player does not stand inside the post.
  const [dx, dz] = res.selection === 0 ? rotate(0, 2, yaw) : [0, 0];
  list.push({ ...at, x: at.x + dx, z: at.z + dz });
  roadsideShown.clear();
  saveRoadside();
  player.sendMessage(res.selection === 0 ? "§a[UT] 信号機を立てました。近くの信号機とは交互に変わります" : "§a[UT] 踏切を作りました。列車が近づくと閉まります");
}

// ---------------------------------------------------------------------------
// Smartphone forms (session 5; Java sessions 2-4 feature set as
// script forms). The Java phone is an item with screens; here the
// same feature set hangs off the main menu's スマートフォン entry.
// ---------------------------------------------------------------------------
async function openPhoneForm(player) {
  const notices = noticeUnread(loadNotices(player.id));
  const unread = inboxUnread(loadInbox(player.id));
  const form = new ActionFormData()
    .title("スマートフォン")
    .body("アプリを選んでください")
    .button("タクシー")
    .button("車両管理")
    .button(notices > 0 ? `お知らせ（未読 ${notices}）` : "お知らせ")
    .button(unread > 0 ? `メッセージ（未読 ${unread}）` : "メッセージ")
    .button("SNS")
    .button("ブラウザについて")
    .button("戻る");
  const res = await form.show(player);
  if (res.canceled) return;
  if (res.selection === 0) return openPhoneTaxiForm(player);
  if (res.selection === 1) return openPhoneVehiclesForm(player);
  if (res.selection === 2) return openPhoneNoticesForm(player);
  if (res.selection === 3) return openPhoneMessagesForm(player);
  if (res.selection === 4) return openSnsForm(player);
  if (res.selection === 5) {
    const info = new ActionFormData()
      .title("ブラウザについて")
      .body("Bedrock 版にはブラウザアプリはありません。\n\nJava 版のスマホ内ブラウザ（Web表示＋テキストブラウザ）は、ゲーム内から HTTP 通信する手段が Realms 対応の安定 API に存在しないため移植できません（server-net は Realms で無効）。Web の閲覧はゲーム外のブラウザをご利用ください。")
      .button("戻る");
    await info.show(player);
    return openPhoneForm(player);
  }
}

async function openPhoneTaxiForm(player) {
  const v = taxiServing(player.id);
  if (!v || !v.taxi) {
    const form = new ActionFormData()
      .title("タクシー")
      .body("タクシーを呼びます（近くの空車が迎えに来ます。空車がなければ近くに手配されます）")
      .button("タクシーを呼ぶ")
      .button("戻る");
    const res = await form.show(player);
    if (res.canceled) return;
    if (res.selection === 0) dispatchTaxi(player);
    return;
  }
  const phaseJa = {
    toPickup: "迎えに向かっています", waitingPickup: "到着しました（乗車してください）",
    toDest: "目的地へ走行中", unloading: "到着しました", returning: "帰投中",
  }[v.taxi.phase] ?? v.taxi.phase;
  const form = new ActionFormData()
    .title("タクシー")
    .body(`状態: ${phaseJa}\n行き先: ${v.taxi.dest ? v.taxi.dest.label : "（未設定）"}\nバッテリー: ${Math.round((v.energy ?? 1) * 100)}%`)
    .button("行き先: 最寄りの駐車スポット")
    .button("行き先: 駅から選ぶ")
    .button("行き先: 座標を入力")
    .button("タクシーをキャンセル")
    .button("戻る");
  const res = await form.show(player);
  if (res.canceled) return;
  if (res.selection === 0) {
    const blockAt = blocksOf(player.dimension);
    const cells = findParkingCells(blockAt, player.location, 64);
    if (cells.length === 0) { player.sendMessage("§c[UT] 64m以内に駐車スポットがありません"); return; }
    cells.sort((a, b) =>
      (Math.abs(a.x - player.location.x) + Math.abs(a.z - player.location.z)) -
      (Math.abs(b.x - player.location.x) + Math.abs(b.z - player.location.z)));
    setTaxiDest(player, v, { x: cells[0].x, z: cells[0].z, label: `駐車スポット (${cells[0].x}, ${cells[0].z})` });
  }
  if (res.selection === 1) {
    const stations = uniqueStations();
    const sf = new ActionFormData().title("行き先の駅").body("駅を選んでください");
    for (const st of stations) sf.button(st.name);
    const sr = await sf.show(player);
    if (sr.canceled) return;
    const st = stations[sr.selection];
    if (st) setTaxiDest(player, v, { x: Math.floor(st.pos.x), z: Math.floor(st.pos.z), label: st.name });
  }
  if (res.selection === 2) {
    const mf = new ModalFormData()
      .title("座標で行き先を指定")
      .textField("X 座標", "例: 120")
      .textField("Z 座標", "例: -45");
    const mr = await mf.show(player);
    if (mr.canceled) return;
    const x = parseInt(String(mr.formValues[0]), 10);
    const z = parseInt(String(mr.formValues[1]), 10);
    if (Number.isNaN(x) || Number.isNaN(z)) { player.sendMessage("§c[UT] 座標は整数で入力してください"); return; }
    setTaxiDest(player, v, { x, z, label: `座標 (${x}, ${z})` });
  }
  if (res.selection === 3) cancelTaxiService(player);
}

function setTaxiDest(player, v, dest) {
  if (!v.taxi) return;
  v.taxi.dest = dest;
  // Already aboard with no destination: start the ride now.
  if (v.taxi.phase === "waitingPickup" && v.riders[player.id] !== undefined) {
    v.taxi.phase = "toDest";
    planTaxiLeg(v, { x: dest.x, z: dest.z });
  }
  saveVehicle(v);
  player.sendMessage(`§a[UT] 行き先を設定しました: ${dest.label}`);
}

async function openPhoneVehiclesForm(player) {
  const mine = [...vehicles.values()]
    .filter((v) => !v.locked || playerHasKey(player, v.uuid))
    .sort((a, b) =>
      Math.hypot(a.position.x - player.location.x, a.position.z - player.location.z) -
      Math.hypot(b.position.x - player.location.x, b.position.z - player.location.z))
    .slice(0, 12);
  if (mine.length === 0) {
    player.sendMessage("§e[UT] 管理できる車両がありません（施錠中の車両は鍵が必要です）");
    return;
  }
  const form = new ActionFormData().title("車両管理").body("車両を選んでください");
  for (const v of mine) {
    const def = DEFS[v.definitionId];
    const d = Math.round(Math.hypot(v.position.x - player.location.x, v.position.z - player.location.z));
    const batt = def?.powerType === "battery" ? ` ・ バッテリー${Math.round((v.energy ?? 1) * 100)}%` : "";
    form.button(`${def?.displayName ?? v.definitionId} — ${d}m${batt} ・ ${v.locked ? "施錠中" : "解錠中"}`);
  }
  const res = await form.show(player);
  if (res.canceled) return;
  const v = mine[res.selection];
  if (!v) return;
  const def = DEFS[v.definitionId];
  const sub = new ActionFormData()
    .title(def?.displayName ?? v.definitionId)
    .body(`位置: ${Math.floor(v.position.x)}, ${Math.floor(v.position.y)}, ${Math.floor(v.position.z)}\n収納: ${(v.storage ?? []).length} スタック`)
    .button(def?.category === "road" ? "呼び寄せる（自動運転）" : "呼び寄せは道路車両のみ")
    .button(v.locked ? "解錠" : "施錠")
    .button("収納を開く")
    .button("戻る");
  const sr = await sub.show(player);
  if (sr.canceled) return;
  if (sr.selection === 0) {
    if (def?.category !== "road") { player.sendMessage("§c[UT] 呼び寄せは道路車両のみ対応です"); return; }
    if (Object.keys(v.riders).length > 0) { player.sendMessage("§c[UT] 乗車中の車両は呼び寄せできません"); return; }
    if (v.taxi) { player.sendMessage("§c[UT] 運行中のタクシーは呼び寄せできません"); return; }
    v.summon = { playerId: player.id, drive: null };
    saveVehicle(v);
    player.sendMessage("§a[UT] 車両を呼び寄せています");
  }
  if (sr.selection === 1) {
    if (!v.locked && !playerHasKey(player, v.uuid)) giveKey(player, v);
    v.locked = !v.locked;
    saveVehicle(v);
    player.sendMessage(`§a[UT] ${v.locked ? "施錠" : "解錠"}しました`);
  }
  if (sr.selection === 2) return openChestForm(player, v);
}

async function openPhoneNoticesForm(player) {
  const list = loadNotices(player.id);
  const lines = [...list].reverse().slice(0, 15)
    .map((n) => `・${n.text}`).join("\n");
  const form = new ActionFormData()
    .title("お知らせ")
    .body(lines || "お知らせはありません")
    .button("戻る");
  saveNotices(player.id, noticeSeen(list)); // opening the tab marks all seen
  await form.show(player);
}

async function openPhoneMessagesForm(player) {
  const inbox = loadInbox(player.id);
  const lines = [...inbox].reverse().slice(0, 15)
    .map((m) => `${m.fromName}: ${m.text}`).join("\n");
  const form = new ActionFormData()
    .title("メッセージ")
    .body(lines || "メッセージはありません")
    .button("メッセージを送る")
    .button("戻る");
  saveInbox(player.id, inboxSeen(inbox));
  const res = await form.show(player);
  if (res.canceled || res.selection !== 0) return;
  const dir = loadPlayerDirectory();
  const others = Object.entries(dir).filter(([id]) => id !== player.id);
  if (others.length === 0) { player.sendMessage("§e[UT] 送信先のプレイヤーがまだいません"); return; }
  const pf = new ActionFormData().title("送信先").body("プレイヤーを選んでください");
  for (const [, name] of others) pf.button(name);
  const pr = await pf.show(player);
  if (pr.canceled) return;
  const [toId, toName] = others[pr.selection];
  const mf = new ModalFormData()
    .title(`${toName} へのメッセージ`)
    .textField("本文", "メッセージを入力");
  const mr = await mf.show(player);
  if (mr.canceled) return;
  const text = String(mr.formValues[0] ?? "").trim();
  if (!text) { player.sendMessage("§c[UT] 本文が空です"); return; }
  saveInbox(toId, inboxPush(loadInbox(toId),
    { fromId: player.id, fromName: player.name, text, timeS: serviceNowS() }));
  pushNotice(toId, `${player.name} からメッセージが届きました`);
  player.sendMessage(`§a[UT] ${toName} にメッセージを送りました`);
}

// --- SNS forms (session 5; second pass aligned to the final Java
// semantics): timeline (newest 50) with like buttons, posting with
// the 5-second rate limit, and author-only deletion. Tapping your
// own post opens a small action form (like / delete / back);
// tapping someone else's post toggles your like directly. The
// author of a post is always the player object this form was
// shown to — Bedrock forms run server-side, so there is no
// client-supplied author to distrust (Java takes it from the
// connection the same way).
async function openSnsForm(player) {
  const posts = snsTimeline(loadSnsPosts());
  const form = new ActionFormData()
    .title("SNS")
    .body(posts.length === 0 ? "まだ投稿がありません" : "タイムライン（新しい順・タップで いいね 切替、自分の投稿はタップで削除も可）")
    .button("投稿する");
  for (const p of posts) {
    const liked = (p.likes ?? []).includes(player.id);
    const text = p.text.length > 40 ? p.text.slice(0, 40) + "…" : p.text;
    form.button(`${liked ? "♥" : "♡"} ${(p.likes ?? []).length} ${p.authorName}: ${text}`);
  }
  const res = await form.show(player);
  if (res.canceled) return;
  if (res.selection === 0) {
    const mf = new ModalFormData()
      .title("SNSに投稿")
      .textField("本文（140文字まで）", "いま何してる？");
    const mr = await mf.show(player);
    if (mr.canceled) return;
    const text = snsNormalizeText(mr.formValues[0]);
    if (!text) { player.sendMessage("§c[UT] 投稿が空です"); return; }
    const nowS = serviceNowS();
    const wait = snsRateLimitWait(snsLastPostAtS.get(player.id), nowS);
    if (wait > 0) {
      player.sendMessage(`§c[UT] 投稿が早すぎます。あと${wait}秒待ってください`);
      return;
    }
    snsCache = snsAddPost(loadSnsPosts(), {
      id: nextUuid(), authorId: player.id, authorName: player.name,
      text, timeS: nowS, likes: [],
    });
    snsLastPostAtS.set(player.id, nowS);
    saveSnsPosts();
    player.sendMessage("§a[UT] 投稿しました");
    return openSnsForm(player);
  }
  const post = posts[res.selection - 1];
  if (!post) return;
  if (post.authorId !== player.id) {
    snsCache = snsToggleLike(loadSnsPosts(), post.id, player.id);
    saveSnsPosts();
    return openSnsForm(player);
  }
  // Own post: choose like toggle or delete (Java shows both
  // actions on your own posts; deletion is author-only).
  const liked = (post.likes ?? []).includes(player.id);
  const sub = new ActionFormData()
    .title("自分の投稿")
    .body(`${post.authorName}: ${post.text}`)
    .button(liked ? "♥ いいねを取り消す" : "♡ いいね")
    .button("この投稿を削除")
    .button("戻る");
  const sr = await sub.show(player);
  if (sr.canceled || sr.selection === 2) return openSnsForm(player);
  if (sr.selection === 0) {
    snsCache = snsToggleLike(loadSnsPosts(), post.id, player.id);
    saveSnsPosts();
    return openSnsForm(player);
  }
  if (sr.selection === 1) {
    const current = loadSnsPosts().find((p) => p.id === post.id);
    if (current && current.authorId !== player.id) {
      player.sendMessage("§c[UT] 自分の投稿だけ削除できます");
      return openSnsForm(player);
    }
    snsCache = snsDeletePost(loadSnsPosts(), post.id, player.id);
    saveSnsPosts();
    player.sendMessage("§a[UT] 投稿を削除しました");
    return openSnsForm(player);
  }
}

// --- Settings form (session 5): the teleport mode toggle.
async function openSettingsForm(player) {
  const s = loadSettings();
  const mf = new ModalFormData()
    .title("設定")
    .toggle("自動運転テレポートモード（通れない区間をテレポートで通過）", { defaultValue: s.tpMode });
  const res = await mf.show(player);
  if (res.canceled) return;
  const next = settingsWithTpMode(s, res.formValues[0] === true);
  saveSettings(next);
  player.sendMessage(`§a[UT] テレポートモードを ${next.tpMode ? "ON" : "OFF"} にしました`);
}

/** Puts items into an inventory, in stacks as large as that item allows. Returns how many fitted. */
function giveItems(inv, typeId, count) {
  let left = count;
  while (left > 0) {
    const stack = new ItemStack(typeId, 1);
    stack.amount = Math.min(left, stack.maxAmount);
    const back = inv.addItem(stack);
    left -= stack.amount - (back ? back.amount : 0);
    if (back) break;
  }
  return count - left;
}

/** Gives the player what is stored in a vehicle before it goes away; false when it does not all fit. */
function emptyChest(player, v) {
  const inv = player.getComponent("minecraft:inventory")?.container;
  while (v.storage?.length) {
    const added = inv ? giveItems(inv, v.storage[0].typeId, v.storage[0].count) : 0;
    if (added < v.storage[0].count) {
      if (added > 0) storageTake(v.storage, 0, added);
      saveVehicle(v);
      return false;
    }
    v.storage.shift();
  }
  return true;
}

// --- Vehicle chest form (session 5): form-based item transfer
// against the vehicle's storage data. One stack action per tap.
async function openChestForm(player, v) {
  if (!Array.isArray(v.storage)) v.storage = [];
  const def = DEFS[v.definitionId];
  const inv = player.getComponent("minecraft:inventory")?.container;
  const lines = v.storage.length === 0
    ? "収納は空です"
    : v.storage.map((s, i) => `${i + 1}. ${s.typeId.replace("minecraft:", "")} x${s.count}`).join("\n");
  const form = new ActionFormData()
    .title(`車両収納（${def?.displayName ?? v.definitionId}）`)
    .body(lines)
    .button("アイテムを預ける")
    .button("アイテムを取り出す")
    .button("戻る");
  const res = await form.show(player);
  if (res.canceled) return;
  if (res.selection === 2) return;
  if (!inv) { player.sendMessage("§c[UT] インベントリにアクセスできません"); return; }
  if (res.selection === 0) {
    // Deposit: pick one of the player's stacks.
    const slots = [];
    for (let i = 0; i < inv.size; i++) {
      const it = inv.getItem(i);
      if (it && storable(it)) slots.push({ slot: i, typeId: it.typeId, count: it.amount });
    }
    if (slots.length === 0) { player.sendMessage("§e[UT] 預けられるアイテムがありません（道具や、名前・効果のついた物は預けられません）"); return; }
    const df = new ActionFormData().title("預けるアイテム").body("スタックごと預けます");
    for (const s of slots) df.button(`${s.typeId.replace("minecraft:", "")} x${s.count}`);
    const dr = await df.show(player);
    if (dr.canceled) return;
    const pick = slots[dr.selection];
    if (!pick) return;
    const leftover = storageAdd(v.storage, pick.typeId, pick.count);
    const moved = pick.count - leftover;
    if (moved <= 0) { player.sendMessage("§c[UT] 収納がいっぱいです"); return; }
    inv.setItem(pick.slot, leftover > 0 ? new ItemStack(pick.typeId, leftover) : undefined);
    saveVehicle(v);
    player.sendMessage(`§a[UT] ${pick.typeId.replace("minecraft:", "")} x${moved} を預けました`);
    return openChestForm(player, v);
  }
  if (res.selection === 1) {
    if (v.storage.length === 0) { player.sendMessage("§e[UT] 収納は空です"); return; }
    const wf = new ActionFormData().title("取り出すアイテム").body("スタックごと取り出します");
    v.storage.forEach((s) => wf.button(`${s.typeId.replace("minecraft:", "")} x${s.count}`));
    const wr = await wf.show(player);
    if (wr.canceled) return;
    const idx = wr.selection;
    const stack = v.storage[idx];
    if (!stack) return;
    const added = giveItems(inv, stack.typeId, stack.count);
    if (added <= 0) { player.sendMessage("§c[UT] インベントリがいっぱいです"); return; }
    storageTake(v.storage, idx, added);
    saveVehicle(v);
    player.sendMessage(`§a[UT] ${stack.typeId.replace("minecraft:", "")} x${added} を取り出しました`);
    return openChestForm(player, v);
  }
}

// ---------------------------------------------------------------------------
// Own railway lines (pack 2.1.0; the Java edition's track tool). A line is a
// row of clicked points, some of them stations. Between two points the track
// runs straight along one axis and then along the other, because blocks turn
// by 90 degrees only; heights change by one block every three. It consists of
// blocks: a bed, a rail in its middle and platforms. What the bed replaced is
// remembered and comes back when the line is taken away; nothing else of the
// world is touched. Trains are ordinary vehicles whose first car has a `run`.
// ---------------------------------------------------------------------------
const DP_LINES = "ut:own_lines:";
const TRACK_TOOL = "minecraft:blaze_rod";
const BED = "minecraft:andesite";
const LINES_MAX = 12, NODES_MAX = 80, LEG_MAX = 64, STRAIGHT = 7, DWELL_T = 120, RUN_MPS = 12;
/** lines: {id, name, dimensionId, ring, draft (who lays it), nodes: [{x, y, z, station}], was: [per leg], platforms, gone} */
let ownLines = [];
/** line id -> {cells: [[x, y, z, yaw]], at: [index of every node]}, computed when needed */
const tracks = new Map();

function loadLines() {
  try {
    const parts = Number(world.getDynamicProperty(DP_LINES + "parts") ?? 0);
    let json = "";
    for (let i = 0; i < parts; i++) json += world.getDynamicProperty(DP_LINES + i) ?? "";
    ownLines = json ? JSON.parse(json) : [];
  } catch { ownLines = []; }
  tracks.clear();
  met = undefined;
  railAt.clear();
  for (const line of ownLines) knowRails(line);
}

function saveLines() {
  met = undefined;
  const json = JSON.stringify(ownLines), parts = Math.ceil(json.length / CHUNK);
  for (let i = 0; i < parts; i++) world.setDynamicProperty(DP_LINES + i, json.slice(i * CHUNK, (i + 1) * CHUNK));
  world.setDynamicProperty(DP_LINES + "parts", parts);
}

/**
 * The cells from one point to the next, without the last one, or {error}. Pure.
 * @param yaw  the direction the track arrives at `a` with, or undefined at its beginning
 * @param need the direction it has to arrive at `b` with (where a ring closes), or undefined
 */
function trackLeg(a, b, yaw, need) {
  const dx = b.x - a.x, dz = b.z - a.z, n = Math.abs(dx) + Math.abs(dz);
  if (n < 4) return { error: "近すぎます。もう少し先にしてください" };
  if (n > LEG_MAX) return { error: `遠すぎます（${n}ブロック）。${LEG_MAX}ブロックまでで区切ってください` };
  const alongX = dx !== 0 ? { yaw: dx > 0 ? 1 : 3, n: Math.abs(dx) } : undefined, alongZ = dz !== 0 ? { yaw: dz > 0 ? 0 : 2, n: Math.abs(dz) } : undefined;
  const ways = [[alongX, alongZ], [alongZ, alongX]].map((w) => w.filter(Boolean));
  let why = "ここからは後ろへ戻れません。横か前へのばしてください";
  const good = ways.filter((w) => {
    const first = w[0], last = w[w.length - 1];
    if (yaw !== undefined && first.yaw === (yaw + 2) % 4) return false;
    if (a.station && (first.n < STRAIGHT || (yaw !== undefined && first.yaw !== yaw))) { why = `駅の先は、まっすぐ${STRAIGHT}ブロック以上のばしてください`; return false; }
    if (b.station && last.n < STRAIGHT) { why = `駅の手前は、まっすぐ${STRAIGHT}ブロック以上にしてください`; return false; }
    if (need !== undefined && last.yaw !== need) { why = "始まりの駅へは、駅の後ろ側からまっすぐ戻ってきてください"; return false; }
    return true;
  });
  if (good.length === 0) return { error: why };
  good.sort((p, q) => Number(q[0].yaw === yaw) - Number(p[0].yaw === yaw) || q[0].n - p[0].n);
  const cells = [];
  let x = a.x, z = a.z;
  for (const part of good[0]) {
    const [fx, fz] = rotate(0, 1, part.yaw);
    for (let i = 0; i < part.n; i++, x += fx, z += fz) cells.push([x, a.y, z, part.yaw]);
  }
  const dy = b.y - a.y;
  if (dy !== 0) {
    const from = a.station ? STRAIGHT : 1, to = n - (b.station ? STRAIGHT : 1), corner = good[0].length > 1 ? good[0][0].n : -9;
    let y = a.y, last = -9;
    for (let i = 1; i < n; i++) {
      // The first cell after a bend and the bend itself stay level: a rail cannot do both.
      const want = a.y + Math.round(dy * Math.max(0, Math.min(1, (i - from) / Math.max(1, to - from))));
      if (y !== want && i - last >= 3 && i >= from && i <= to && i !== corner && i !== corner + 1) { y += Math.sign(dy); last = i; }
      cells[i][1] = y;
    }
    if (y !== b.y) return { error: "坂が急すぎます。高さ1ブロックにつき3ブロック以上の長さがいります" };
  }
  return { cells, yaw: good[0][good[0].length - 1].yaw };
}

/** The whole track of a line. Cells of a ring go round; an open line ends with its last point. */
function trackOf(line) {
  const known = tracks.get(line.id);
  if (known) return known;
  const cells = [], at = [];
  let yaw;
  for (let i = 0; i < line.nodes.length; i++) {
    at.push(cells.length);
    const b = i + 1 < line.nodes.length ? line.nodes[i + 1] : line.ring ? line.nodes[0] : undefined;
    if (!b) { cells.push([line.nodes[i].x, line.nodes[i].y, line.nodes[i].z, yaw ?? 0]); break; }
    const leg = trackLeg(line.nodes[i], b, yaw, i + 1 === line.nodes.length ? cells[0][3] : undefined);
    if (leg.error) break;
    cells.push(...leg.cells);
    yaw = leg.yaw;
  }
  const track = { cells, at };
  tracks.set(line.id, track);
  return track;
}

// --- Where tracks meet: on the level the trains of both take turns; a track above another one leaves room for a train.
/** Middles of tracks this near (blocks) leave no room for a train on each; a track this much higher passes over the other. */
const NEAR = 4, OVER = 5;
/** Cells of one line this near each other along the track are simply its next ones. */
const NEXT = 12;
/** {grid: "dimension|x/8,z/8" -> [[line, i, cell]], zones: line id -> [{key, from, to}]}, made when needed */
let met;

function forgetTrack(line) {
  tracks.delete(line.id);
  met = undefined;
}

/** How far apart two cells of one line are along the track. */
function along(line, n, i, j) {
  const d = Math.abs(i - j);
  return line.ring ? Math.min(d, n - d) : d;
}

function trackMap() {
  if (met) return met;
  const grid = new Map(), zones = new Map(), pairs = new Map(), live = ownLines.filter((l) => !l.gone);
  met = { grid, zones };
  for (const line of live) {
    zones.set(line.id, []);
    trackOf(line).cells.forEach((cell, i) => {
      const key = `${line.dimensionId}|${cell[0] >> 3},${cell[2] >> 3}`, there = grid.get(key);
      if (there) there.push([line, i, cell]);
      else grid.set(key, [[line, i, cell]]);
    });
  }
  // Every two cells that are too near, then the ones that belong together.
  for (const line of live) {
    const { cells } = trackOf(line);
    if (!line.draft) cells.forEach((cell, i) => eachNear(line.dimensionId, cell[0], cell[2], NEAR, (other, j, c) => {
      if (other.draft || Math.abs(c[1] - cell[1]) >= OVER) return;
      if (other === line ? j <= i || along(line, cells.length, i, j) <= NEXT : other.id < line.id) return;
      const key = `${line.id}x${other.id}`, hits = pairs.get(key);
      if (hits) hits.hits.push([i, j]);
      else pairs.set(key, { a: line.id, b: other.id, hits: [[i, j]] });
    }));
  }
  for (const [key, { a, b, hits }] of pairs) {
    const open = [];
    for (const [i, j] of hits.sort((p, q) => p[0] - q[0] || p[1] - q[1])) {
      const m = open.find((o) => i - o[1] < 8 && j > o[2] - 8 && j < o[3] + 8);
      if (m) { m[1] = Math.max(m[1], i); m[2] = Math.min(m[2], j); m[3] = Math.max(m[3], j); }
      else open.push([i, i, j, j]);
    }
    for (const [from, to, from2, to2] of open) {
      zones.get(a).push({ key: `${key}@${from},${from2}`, from, to });
      zones.get(b).push({ key: `${key}@${from},${from2}`, from: from2, to: to2 });
    }
  }
  return met;
}

/** Everything on a track within some blocks of a place, whatever its height: see(line, i, cell). */
function eachNear(dimensionId, x, z, reach, see) {
  const { grid } = trackMap();
  for (let gx = (x - reach) >> 3; gx <= (x + reach) >> 3; gx++) for (let gz = (z - reach) >> 3; gz <= (z + reach) >> 3; gz++) {
    for (const [line, i, cell] of grid.get(`${dimensionId}|${gx},${gz}`) ?? []) {
      if (Math.abs(cell[0] - x) <= reach && Math.abs(cell[2] - z) <= reach) see(line, i, cell);
    }
  }
}

/** What stands against new cells of a line because of the tracks that are there already, or undefined. */
function tooNear(line, added) {
  const n = trackOf(line).cells.length;
  let beside = 0, steep = false;
  for (let k = 0; k < added.length; k++) {
    const [x, y, z] = added[k];
    let level = false;
    eachNear(line.dimensionId, x, z, NEAR, (other, i, c) => {
      // The cells before the new ones, and the first ones of a ring that closes here.
      if (other === line && (n - 1 + k - i <= NEXT || (line.ring && added.length - k + i <= NEXT))) return;
      const up = Math.abs(c[1] - y);
      if (up === 0) level = true;
      else if (up < OVER && Math.max(Math.abs(c[0] - x), Math.abs(c[2] - z)) < NEAR) steep = true;
    });
    if (steep) return `ほかの線路と高さが合いません。同じ高さで平らに交わるか、${OVER}ブロック以上、上か下を通してください`;
    beside = level ? beside + 1 : 0;
    if (beside > 14) return `ほかの線路に近すぎます。並べるときは、${NEAR + 1}ブロック以上あけてください`;
  }
  return undefined;
}

/** Whether a train on a track other than the one a platform belongs to passes through a place. */
function inTheWay(line, node, x, y, z) {
  let hit = false;
  eachNear(line.dimensionId, x, z, 2, (other, i, c) => {
    if (y - c[1] < -1 || y - c[1] > 3) return;
    if (other !== line || along(line, trackOf(line).cells.length, i, node) > NEXT) hit = true;
  });
  return hit;
}

/** Platforms that reach into some cells of track, or gave way to them, are taken away; tickLines builds them anew. */
function freePlatforms(dimensionId, cells) {
  for (const line of ownLines) {
    if (line.gone || line.dimensionId !== dimensionId) continue;
    for (const k of Object.keys(line.platforms)) {
      const node = line.nodes[k];
      if (cells.some((c) => Math.abs(c[0] - node.x) <= 9 && Math.abs(c[2] - node.z) <= 9 && Math.abs(c[1] - node.y) <= OVER)) clearPlatform(line, Number(k));
    }
  }
}

/** Whether a train that reaches from lo to hi on its line stands in a zone. */
function touches(line, lo, hi, zone) {
  if (!line.ring) return lo <= zone.to && hi >= zone.from;
  const n = trackOf(line).cells.length, mod = (a) => ((a % n) + n) % n;
  return mod(zone.from - lo) <= hi - lo || mod(lo - zone.from) <= zone.to - zone.from;
}

function reachOf(run) {
  return [run.at - run.offs[run.offs.length - 1] - run.half, run.at + run.half];
}

/** Whether a train of whatever line is in one of some places where tracks meet, or has been let in. */
function meetTaken(keys, head) {
  for (const o of vehicles.values()) {
    if (!o.run || o === head) continue;
    const line = ownLines.find((l) => l.id === o.run.line && !l.gone);
    if (!line) continue;
    const [lo, hi] = reachOf(o.run);
    if ((trackMap().zones.get(line.id) ?? []).some((z) => keys.includes(z.key) && (o.run.hold?.[z.key] !== undefined || touches(line, lo, hi, z)))) return true;
  }
  return false;
}

/**
 * How many blocks a train may go before it has to wait for one on a crossing track. A train is let in only when it
 * can leave again: every place that it would still stand in while it reaches the next one is asked for together, and
 * on a ring there has to be room behind the last of them. Whoever has waited longest goes first.
 */
function roomToMeet(line, head, toGo) {
  const zones = trackMap().zones.get(line.id) ?? [], run = head.run;
  if (zones.length === 0) { delete run.hold; delete run.wait; return Infinity; }
  const n = trackOf(line).cells.length, [lo, hi] = reachOf(run), long = hi - lo + 1, hold = (run.hold ??= {});
  const inside = new Set(zones.filter((z) => touches(line, lo, hi, z)).map((z) => z.key));
  for (const key of Object.keys(hold)) if (!inside.has(key) && (hold[key] === 1 || !zones.some((z) => z.key === key))) delete hold[key];
  for (const key of inside) hold[key] = 1;
  const ahead = zones.filter((z) => !touches(line, lo, hi, z)).map((z) => {
    const d = run.dir > 0 ? z.from - hi - 1 : lo - z.to - 1;
    return { z, d: line.ring ? ((d % n) + n) % n : d };
  }).filter((o) => o.d >= 0).sort((p, q) => p.d - q.d);
  const first = ahead.findIndex((o) => hold[o.z.key] === undefined);
  if (first < 0 || ahead[first].d >= toGo) return Infinity;
  const { d } = ahead[first];
  if (d > 60) return d;
  const keys = [];
  let end = d;
  for (const o of ahead.slice(first)) {
    if (keys.length > 0 && o.d - end >= long) break;
    keys.push(o.z.key);
    end = Math.max(end, o.d + o.z.to - o.z.from + 1);
  }
  const waited = run.wait && tickCount - run.wait.seen >= 0 && tickCount - run.wait.seen <= 5 ? run.wait : { since: tickCount, seen: tickCount };
  if (line.ring && freeAhead(line, head) < end + long + 4 && tickCount - waited.since < 1200) {
    // The train ahead has to go on first. Meanwhile the others need not wait for this one.
    if (d < 2) run.wait = { ...waited, seen: tickCount, keys: [] };
    return d;
  }
  if (!trainOf(head).every((car) => loadedAround(car))) return d;
  const earlier = [...vehicles.values()].some((o) => o !== head && o.run?.wait && tickCount - o.run.wait.seen >= 0 && tickCount - o.run.wait.seen <= 5
    && o.run.wait.since < (run.wait ? waited.since : tickCount) && o.run.wait.keys.some((k) => keys.includes(k)));
  if (earlier || meetTaken(keys, head)) {
    if (d < 2) run.wait = { ...waited, seen: tickCount, keys };
    return d;
  }
  for (const key of keys) hold[key] = 0;
  delete run.wait;
  return Infinity;
}

/** A place on the track by its number: round and round on a ring; past an open end it goes straight on. */
function trackCell(line, cells, i) {
  const n = cells.length;
  if (line.ring) return cells[((i % n) + n) % n];
  if (i >= 0 && i < n) return cells[i];
  const end = i < 0 ? cells[0] : cells[n - 1], over = i < 0 ? i : i - n + 1, [fx, fz] = rotate(0, 1, end[3]);
  return [end[0] + fx * over, end[1], end[2] + fz * over, end[3]];
}

/** The rail_direction of a rail between its two neighbours. Pure. */
function railDirection(before, cell, after) {
  const way = (o) => (o[2] > cell[2] ? 0 : o[0] > cell[0] ? 1 : o[2] < cell[2] ? 2 : 3);
  for (const o of [after, before]) if (o[1] > cell[1]) return [5, 2, 4, 3][way(o)];
  const ways = [way(before), way(after)].sort();
  return { "0,2": 0, "1,3": 1, "0,1": 6, "0,3": 7, "2,3": 8, "1,2": 9 }[ways.join(",")] ?? 0;
}

function railOf(line, cells, i) {
  return railDirection(trackCell(line, cells, i - 1), cells[i], trackCell(line, cells, i + 1));
}

function knowRails(line) {
  if (line.gone) return;
  const { cells } = trackOf(line);
  cells.forEach((c, i) => railAt.set(`${line.dimensionId}|${c[0]},${c[1]},${c[2]}`, railOf(line, cells, i)));
}

/** The cells of the bed below some cells of track: three wide, and a full square where it bends. Pure. */
function bedCells(line, cells, from, to) {
  const out = new Map();
  for (let i = from; i < to; i++) {
    const [x, y, z, yaw] = cells[i], bend = trackCell(line, cells, i - 1)[3] !== yaw;
    for (let a = -1; a <= 1; a++) for (let b = bend ? -1 : 0; b <= (bend ? 1 : 0); b++) {
      const [rx, rz] = rotate(a, b, yaw);
      out.set(`${x + rx},${y - 1},${z + rz}`, [x + rx, y - 1, z + rz]);
    }
  }
  return [...out.values()];
}

/** A list of block names, short: a palette and runs of numbers. */
function packNames(names) {
  const palette = [...new Set(names)], runs = [];
  for (const n of names) {
    const k = palette.indexOf(n), last = runs[runs.length - 1];
    if (last && last[0] === k) last[1]++;
    else runs.push([k, 1]);
  }
  return { p: palette, r: runs.map((r) => r.join("*")).join(",") };
}

function unpackNames(packed) {
  return packed.r ? packed.r.split(",").flatMap((run) => { const [k, n] = run.split("*").map(Number); return Array(n).fill(packed.p[k]); }) : [];
}

/** From where to where the leg that starts at a node goes. */
function legRange(line, i) {
  const { cells, at } = trackOf(line);
  return [at[i], i + 1 < at.length ? at[i + 1] : cells.length];
}

/** Lays the leg that starts at node i. Blocks that hold things stay where they are. */
function layLeg(line, i) {
  const dim = world.getDimension(line.dimensionId), { cells } = trackOf(line), [from, to] = legRange(line, i);
  const was = bedCells(line, cells, from, to).map(([x, y, z]) => {
    const block = blockIn(dim, x, y, z);
    if (!block) return "";
    const id = block.typeId;
    let holds = false;
    try { holds = !!block.getComponent("minecraft:inventory"); } catch { /* holds nothing */ }
    if (id === BED || holds) return "";
    try { block.setType(BED); } catch { return ""; }
    return id;
  });
  line.was[i] = packNames(was);
  layRails(line, from - 1, to);
}

function layRails(line, from, to) {
  const dim = world.getDimension(line.dimensionId), { cells } = trackOf(line);
  for (let i = Math.max(0, from); i < Math.min(cells.length, to); i++) {
    const [x, y, z] = cells[i], rail = railOf(line, cells, i);
    railAt.set(`${line.dimensionId}|${x},${y},${z}`, rail);
    const block = blockIn(dim, x, y, z);
    if (!block || !(SOFT.has(block.typeId) || block.typeId === "minecraft:rail")) continue;
    try { block.setPermutation(BlockPermutation.resolve("minecraft:rail", { rail_direction: rail })); } catch { /* not loaded */ }
  }
}

/** Leaves what a bed replaced to another leg, of this line or another one, that has its bed in the same place. */
function handOver(line, leg, key, x, z, id) {
  const seen = new Set();
  let done = false;
  eachNear(line.dimensionId, x, z, 1, (other, i) => {
    if (done) return;
    const { at } = trackOf(other);
    let k = at.length - 1;
    while (at[k] > i) k--;
    if (!other.was[k]) k--;
    if (k < 0 || !other.was[k] || (other === line && (line.gone || k === leg)) || seen.has(`${other.id}:${k}`)) return;
    seen.add(`${other.id}:${k}`);
    const { cells } = trackOf(other), index = bedCells(other, cells, ...legRange(other, k)).findIndex((c) => `${c[0]},${c[1]},${c[2]}` === key);
    if (index < 0) return;
    const names = unpackNames(other.was[k]);
    if (!names[index]) names[index] = id;
    other.was[k] = packNames(names);
    done = true;
  });
  return done;
}

/** Takes the leg that starts at node i up again. False while a part of it is not loaded. */
function liftLeg(line, i) {
  const dim = world.getDimension(line.dimensionId), { cells } = trackOf(line), [from, to] = legRange(line, i);
  const bed = bedCells(line, cells, from, to);
  if (bed.some(([x, y, z]) => !blockIn(dim, x, y, z))) return false;
  // The last leg of an open line takes the rail at its end along.
  for (let k = from; k < (!line.ring && i === line.nodes.length - 2 ? cells.length : to); k++) {
    const [x, y, z] = cells[k], block = blockIn(dim, x, y, z);
    const key = `${line.dimensionId}|${x},${y},${z}`;
    railAt.delete(key);
    // Where another track crosses, its rail comes back.
    eachNear(line.dimensionId, x, z, 0, (other, i, c) => { if (other !== line && c[1] === y) railAt.set(key, railOf(other, trackOf(other).cells, i)); });
    if (block?.typeId !== "minecraft:rail") continue;
    if (railAt.has(key)) try { block.setPermutation(BlockPermutation.resolve("minecraft:rail", { rail_direction: railAt.get(key) })); } catch { /* stays as it is */ }
    else block.setType("minecraft:air");
  }
  const was = unpackNames(line.was[i] ?? { p: [], r: "" });
  bed.forEach(([x, y, z], k) => {
    const block = blockIn(dim, x, y, z);
    // The bed of another track stays, and that one remembers from now on what was here.
    if (was[k] && handOver(line, i, `${x},${y},${z}`, x, z, was[k])) return;
    if (was[k] && block.typeId === BED) try { block.setType(was[k]); } catch { block.setType("minecraft:air"); }
  });
  return true;
}

// --- Platforms: beside every station, at the height of the train's floor. Only in free cells.
function platformBlocks(node, yaw) {
  const out = [];
  const put = (along, aside, dy, id) => {
    const [rx, rz] = rotate(aside, along, yaw);
    out.push([node.x + rx, node.y + dy, node.z + rz, id]);
  };
  for (let a = -6; a <= 6; a++) for (let s = 2; s <= 4; s++) {
    put(a, s, 0, s === 2 ? "minecraft:yellow_concrete" : "minecraft:stone_bricks");
    put(a, s, -1, "minecraft:stone_bricks");
  }
  for (const a of [-6, 6]) for (let dy = 1; dy <= 3; dy++) put(a, 4, dy, "minecraft:stone_bricks");
  for (let a = -6; a <= 6; a++) for (let s = 3; s <= 4; s++) put(a, s, 4, "minecraft:stone_brick_slab");
  for (const a of [-3, 3]) put(a, 4, 1, "minecraft:oak_planks");
  put(0, 4, 3, "minecraft:sea_lantern");
  return out;
}

function buildPlatform(line, k) {
  const { cells, at } = trackOf(line), node = line.nodes[k], dim = world.getDimension(line.dimensionId);
  const plan = platformBlocks(node, cells[at[k]][3]);
  if (plan.some(([x, y, z]) => !blockIn(dim, x, y, z))) return false;
  const left = [];
  plan.forEach(([x, y, z, id], i) => {
    const block = blockIn(dim, x, y, z);
    if (SOFT.has(block.typeId) && !inTheWay(line, at[k], x, y, z)) block.setType(id);
    else left.push(i);
  });
  // The name stands on a sign that looks at the track.
  const [sx, sz] = rotate(4, 5, cells[at[k]][3]), sign = blockIn(dim, node.x + sx, node.y + 1, node.z + sz);
  if (sign && SOFT.has(sign.typeId)) {
    try {
      sign.setPermutation(BlockPermutation.resolve("minecraft:standing_sign", { ground_sign_direction: [4, 0, 12, 8][cells[at[k]][3]] }));
      sign.getComponent("minecraft:sign")?.setText(`${node.station}\n${line.name}`);
    } catch { /* without a sign, then */ }
  }
  line.platforms[k] = left;
  return true;
}

function clearPlatform(line, k) {
  const left = line.platforms[k];
  if (!left) return true;
  const { cells, at } = trackOf(line), node = line.nodes[k], dim = world.getDimension(line.dimensionId);
  const plan = platformBlocks(node, cells[at[k]][3]);
  if (plan.some(([x, y, z]) => !blockIn(dim, x, y, z))) return false;
  const [sx, sz] = rotate(4, 5, cells[at[k]][3]), sign = blockIn(dim, node.x + sx, node.y + 1, node.z + sz);
  if (sign?.typeId === "minecraft:standing_sign") sign.setType("minecraft:air");
  for (let i = plan.length - 1; i >= 0; i--) {
    const [x, y, z, id] = plan[i], block = blockIn(dim, x, y, z);
    if (!left.includes(i) && block.typeId === id) block.setType("minecraft:air");
  }
  delete line.platforms[k];
  return true;
}

/** Once a second: platforms are built, and lines that were given up go away, where the world is loaded. */
function tickLines() {
  let changed = false;
  for (const line of [...ownLines]) {
    if (line.gone) {
      for (const k of Object.keys(line.platforms)) if (clearPlatform(line, Number(k))) changed = true;
      for (let i = 0; i < line.was.length; i++) if (line.was[i] && liftLeg(line, i)) { line.was[i] = null; changed = true; }
      if (line.was.every((w) => !w) && Object.keys(line.platforms).length === 0) {
        ownLines = ownLines.filter((l) => l !== line);
        freePlatforms(line.dimensionId, trackOf(line).cells);
        forgetTrack(line);
        changed = true;
      }
    } else if (!line.draft) {
      line.nodes.forEach((node, k) => { if (node.station && !line.platforms[k] && buildPlatform(line, k)) changed = true; });
    }
  }
  if (changed) saveLines();
}

// --- Laying
function draftOf(player) {
  return ownLines.find((l) => l.draft === player.id && !l.gone);
}

function nextStationName(line) {
  for (let i = 1; ; i++) if (!line.nodes.some((n) => n.station === `${i}番駅`)) return `${i}番駅`;
}

/** Adds a point to the line a player is laying, or begins one. Returns what to tell them. */
function addTrackPoint(player, at, station) {
  let line = draftOf(player);
  const here = { x: Math.floor(at.x), y: Math.floor(at.y), z: Math.floor(at.z) };
  if (!line) {
    if (ownLines.filter((l) => !l.gone).length >= LINES_MAX) return `§c線路は${LINES_MAX}本までです`;
    let number = 1;
    while (ownLines.some((l) => l.id === `L${number}`)) number++;
    line = { id: `L${number}`, name: `路線${number}`, dimensionId: player.dimension.id, ring: false, draft: player.id,
      nodes: [{ ...here, station: "1番駅" }], was: [], platforms: {} };
    ownLines.push(line);
    forgetTrack(line);
    saveLines();
    return "§a1番駅の場所を決めました。次の場所で使ってください。しゃがんで使うと駅になります";
  }
  if (line.dimensionId !== player.dimension.id) return "§c作りかけの線路は別の世界にあります";
  const first = line.nodes[0];
  if (line.nodes.length >= 3 && Math.abs(first.x - here.x) + Math.abs(first.z - here.z) <= 3) return finishTrack(player, true);
  if (line.nodes.length >= NODES_MAX) return `§c1本の線路に置ける点は${NODES_MAX}個までです`;
  const node = { ...here, station: station ? nextStationName(line) : undefined };
  const error = extendTrack(line, node);
  if (error) return "§c" + error;
  const length = trackOf(line).cells.length;
  return `§a${node.station ? node.station + "を置きました" : `${line.nodes.length}点め`}。全長 ${length} m。空に向けて使うと、完成やひとつ戻すが選べます`;
}

/** Lays the track to a new last point. Returns what stands against it, or undefined. */
function extendTrack(line, node) {
  const { cells } = trackOf(line), last = line.nodes[line.nodes.length - 1];
  const leg = trackLeg(last, node, line.nodes.length > 1 ? cells[cells.length - 1][3] : undefined);
  const error = leg.error ?? tooNear(line, [...leg.cells.slice(1), [node.x, node.y, node.z]]);
  if (error) return error;
  line.nodes.push(node);
  forgetTrack(line);
  layLeg(line, line.nodes.length - 2);
  layRails(line, trackOf(line).cells.length - 1, trackOf(line).cells.length);
  freePlatforms(line.dimensionId, leg.cells);
  saveLines();
  return undefined;
}

function undoTrackPoint(line) {
  const last = line.nodes.length - 1;
  if (last === 0) { ownLines = ownLines.filter((l) => l !== line); forgetTrack(line); saveLines(); return "§e線路づくりをやめました"; }
  if (!liftLeg(line, last - 1)) return "§cその区間の近くで使ってください";
  line.was.pop();
  line.nodes.pop();
  forgetTrack(line);
  if (line.nodes.length > 1) layRails(line, trackOf(line).cells.length - 1, trackOf(line).cells.length);
  saveLines();
  return `§aひとつ戻しました（残り${line.nodes.length}点）`;
}

function finishTrack(player, ring = false) {
  const line = draftOf(player);
  if (!line) return "§c作りかけの線路はありません";
  if (line.nodes.length < (ring ? 3 : 2)) return ring ? "§c輪にするには、点が3つ以上いります" : "§cまだ駅がひとつです。次の場所を決めてから完成させてください";
  const last = line.nodes[line.nodes.length - 1];
  if (ring) {
    if (line.nodes.filter((n) => n.station).length < 2) return "§c輪にするには、駅が2つ以上いります";
    const { cells } = trackOf(line), leg = trackLeg(last, line.nodes[0], cells[cells.length - 1][3], cells[0][3]);
    if (leg.error) return "§c輪にできません。" + leg.error;
    line.ring = true;
    const near = tooNear(line, leg.cells.slice(1));
    if (near) { line.ring = false; return "§c輪にできません。" + near; }
    forgetTrack(line);
    layLeg(line, line.nodes.length - 1);
    layRails(line, 0, 1);
    freePlatforms(line.dimensionId, leg.cells);
  } else if (!last.station) {
    // A line ends at a station, so that trains can turn back there.
    const before = line.nodes[line.nodes.length - 2], error = undoTrackPoint(line).startsWith("§c") ? "線路の終わりの近くで使ってください"
      : extendTrack(line, { ...last, station: nextStationName(line) });
    if (error) {
      if (line.nodes[line.nodes.length - 1] === before) extendTrack(line, last);
      return "§c完成できません。" + error;
    }
  }
  delete line.draft;
  saveLines();
  tickLines();
  return `§a「${line.name}」が${ring ? "輪になりました" : "できました"}：駅 ${line.nodes.filter((n) => n.station).length}、全長 ${trackOf(line).cells.length} m。空に向けて道具を使うと、電車を走らせられます`;
}

/** Takes a line away with its trains. What is far off goes when somebody comes near it. */
function removeTrack(line) {
  for (const head of trainsOn(line)) for (const car of trainOf(head).reverse()) removeVehicle(car);
  line.gone = true;
  delete line.draft;
  saveLines();
  tickLines();
}

/** Digs the way free: three wide and four high, never what holds things. */
function digTrack(line) {
  const dim = world.getDimension(line.dimensionId), { cells } = trackOf(line);
  let dug = 0;
  for (const [x, y, z, yaw] of cells) for (let a = -1; a <= 1; a++) for (let dy = 0; dy <= 3; dy++) {
    const [rx, rz] = rotate(a, 0, yaw), block = blockIn(dim, x + rx, y + dy, z + rz);
    if (!block || SOFT.has(block.typeId) || block.typeId === "minecraft:rail" || block.typeId === "minecraft:bedrock") continue;
    if ([...vehicles.values()].some((v) => v.dimensionId === line.dimensionId && cellsOf(v).some((c) => c[1] === x + rx && c[2] === y + dy && c[3] === z + rz))) continue;
    let holds = false;
    try { holds = !!block.getComponent("minecraft:inventory"); } catch { /* holds nothing */ }
    if (!holds) { block.setType("minecraft:air"); dug++; }
  }
  layRails(line, 0, cells.length);
  return dug;
}

// --- Trains
const TRAINS = {
  "通勤電車（3両）": ["ut:commuter_train_front", "ut:commuter_train_car", "ut:commuter_train_front"],
  "新幹線（3両）": ["ut:shinkansen_front", "ut:shinkansen_car", "ut:shinkansen_front"],
  "展望特急（3両）": ["ut:express_front", "ut:express_car", "ut:express_front"],
  "路面電車": ["ut:tram"],
};

function trainsOn(line) {
  return [...vehicles.values()].filter((v) => v.run?.line === line.id);
}

function halfOf(v) {
  return Math.ceil(DEFS[v.definitionId].length / 2) + 1;
}

/** Puts every car of a train where the first car's place on the track says. */
function seatTrain(line, head, cars) {
  const { cells } = trackOf(line), run = head.run;
  cars.forEach((car, i) => {
    const [x, y, z, yaw] = trackCell(line, cells, run.at - run.offs[i]), def = DEFS[car.definitionId];
    // The last car of a train looks back when it has a cab.
    const back = i > 0 && i === cars.length - 1 && def.isTrainHead;
    car.yawSteps = (yaw + (back ? 2 : 0)) % 4;
    const [cx, cz] = rotate(Math.floor((def.width - 1) / 2), 0, car.yawSteps);
    car.position = { x: x - cx, y, z: z - cz };
    car.speed = run.v * run.dir * (back ? -1 : 1);
    car.doorsOpen = run.dwell > 0;
  });
}

/** Where the first car stands when the train is at a stop: the middle of the train at the platform, no car past the end. */
function haltAt(line, run, k) {
  const { cells, at } = trackOf(line), long = run.offs[run.offs.length - 1], want = at[k] + Math.round(long / 2);
  if (line.ring) return want % cells.length;
  return Math.max(long + run.half - 1, Math.min(cells.length - run.half, want));
}

function stationsOf(line) {
  return line.nodes.map((n, k) => (n.station ? k : -1)).filter((k) => k >= 0);
}

/** Free track (m) between a train's front and the next train on the same ring. */
function freeAhead(line, head) {
  const n = trackOf(line).cells.length, front = head.run.at + head.run.half;
  let free = Infinity;
  for (const o of trainsOn(line)) {
    if (o === head) continue;
    const rear = o.run.at - o.run.offs[o.run.offs.length - 1] - o.run.half;
    free = Math.min(free, (((rear - front) % n) + n) % n);
  }
  return free;
}

/** Puts a train on a line and lets it run. Returns what to tell. */
function startTrain(line, kind) {
  const ids = TRAINS[kind], dim = world.getDimension(line.dimensionId), { cells } = trackOf(line), stations = stationsOf(line);
  const others = trainsOn(line);
  if (!line.ring && others.length > 0) return "§c行き止まりのある線路に置ける電車は1本です。輪にすると何本でも走れます";
  const offs = [0];
  for (let i = 1; i < ids.length; i++) offs.push(offs[i - 1] + Math.ceil((DEFS[ids[i - 1]].length + DEFS[ids[i]].length) / 2) + 1);
  const half = Math.ceil(DEFS[ids[0]].length / 2) + 1, long = offs[offs.length - 1] + 2 * half;
  if (cells.length < long + (line.ring ? 12 : 0)) return `§c線路が短すぎます。この電車には ${long + (line.ring ? 12 : 0)} m 以上いります`;
  for (const stop of stations) {
    const run = { line: line.id, at: 0, dir: 1, offs, half, stop, dwell: DWELL_T, v: 0, acc: 0 };
    run.at = haltAt(line, run, stop);
    const n = cells.length, taken = others.some((o) => {
      const rear = run.at - offs[offs.length - 1] - half, oRear = o.run.at - o.run.offs[o.run.offs.length - 1] - o.run.half;
      const mod = (a) => ((a % n) + n) % n;
      return mod(oRear - rear) < long + 3 || mod(rear - oRear) < o.run.offs[o.run.offs.length - 1] + 2 * o.run.half + 3;
    });
    const [x, y, z] = trackCell(line, cells, run.at);
    const [lo, hi] = reachOf(run), here = (trackMap().zones.get(line.id) ?? []).filter((o) => touches(line, lo, hi, o)).map((o) => o.key);
    if (taken || !blockIn(dim, x, y, z) || (here.length > 0 && meetTaken(here))) continue;
    const cid = "consist-" + nextUuid();
    const cars = ids.map((id, i) => ({ ...newVehicle(id, { x, y, z }, dim), consistId: ids.length > 1 ? cid : undefined, consistIndex: i }));
    cars[0].run = run;
    for (const car of cars) { car.hidden = cellsOf(car).map((c) => c[5]); vehicles.set(car.uuid, car); }
    redraw(dim, cars, () => seatTrain(line, cars[0], cars));
    for (const car of cars) saveVehicle(car);
    return `§a「${line.name}」の${line.nodes[stop].station}に${kind}を置きました。まもなく発車します`;
  }
  return "§c空いている駅が近くにありません。駅の近くで、もう一度どうぞ";
}

function tellRiders(cars, text) {
  for (const car of cars) for (const id of Object.keys(car.riders)) {
    try { world.getAllPlayers().find((p) => p.id === id)?.onScreenDisplay.setActionBar(text); } catch { /* gone */ }
  }
}

/** One tick of a train on a line. Returns how many blocks it moved. */
function tickRun(head) {
  const run = head.run, line = ownLines.find((l) => l.id === run.line && !l.gone);
  if (!line) { delete head.run; head.speed = 0; return 0; }
  const n = trackOf(line).cells.length, stations = stationsOf(line);
  if (run.dwell > 0) {
    if (--run.dwell > 0) return 0;
    const cars = trainOf(head), i = stations.indexOf(run.stop);
    if (line.ring) {
      if (freeAhead(line, head) < 8) { run.dwell = 20; return 0; }
      run.stop = stations[(i + 1) % stations.length];
    } else {
      if (i + run.dir < 0 || i + run.dir >= stations.length) {
        run.dir = -run.dir;
        // What lay ahead is behind now.
        for (const key of Object.keys(run.hold ?? {})) if (run.hold[key] === 0) delete run.hold[key];
      }
      run.stop = stations[i + run.dir];
    }
    for (const car of cars) { car.doorsOpen = false; saveVehicle(car); }
    tellRiders(cars, `次は ${line.nodes[run.stop].station}`);
    return 0;
  }
  const goal = haltAt(line, run, run.stop);
  const toGo = line.ring ? (((goal - run.at) % n) + n) % n : (goal - run.at) * run.dir;
  if (toGo <= 0) {
    const cars = trainOf(head);
    run.v = 0;
    run.acc = 0;
    run.dwell = DWELL_T;
    for (const car of cars) { car.speed = 0; car.doorsOpen = true; saveVehicle(car); }
    tellRiders(cars, `${line.nodes[run.stop].station}です`);
    return 0;
  }
  const left = Math.min(toGo, line.ring ? freeAhead(line, head) - 4 : Infinity, roomToMeet(line, head, toGo));
  const want = left <= 0 ? 0 : Math.min(RUN_MPS, DEFS[head.definitionId].maxSpeed, 0.8 + Math.sqrt(1.6 * left));
  run.v = run.v < want ? Math.min(want, run.v + 0.06) : Math.max(want, run.v - 0.12);
  run.acc += run.v * 0.05;
  if (run.acc < 1 || left <= 0) return 0;
  const cars = trainOf(head);
  if (!cars.every((car) => loadedAround(car))) { run.v = 0; run.acc = 0; return 0; }
  run.acc -= 1;
  redraw(world.getDimension(head.dimensionId), cars, () => {
    run.at += run.dir;
    if (line.ring) run.at %= n;
    seatTrain(line, head, cars);
  });
  for (const car of cars) { saveVehicle(car); followRiders(car); }
  return 1;
}

// --- Forms and the tool
function useTrackTool(player) {
  const hit = player.getBlockFromViewDirection({ maxDistance: 48 });
  if (!hit) return openLinesForm(player);
  const at = hit.block.location, y = SOFT.has(hit.block.typeId) || hit.block.typeId === "minecraft:rail" ? at.y : at.y + 1;
  player.sendMessage("[UT] " + addTrackPoint(player, { x: at.x, y, z: at.z }, player.isSneaking));
}

async function openLinesForm(player) {
  const draft = draftOf(player), actions = [];
  const form = new ActionFormData().title("線路づくり");
  const add = (label, run) => { form.button(label); actions.push(run); };
  const say = (text) => player.sendMessage("[UT] " + text);
  if (draft) {
    form.body(`作りかけの「${draft.name}」：${draft.nodes.length}点、全長 ${trackOf(draft).cells.length} m\n始まりの駅の後ろ側から戻ると、輪にできます。`);
    add("いる場所まで線路をのばす", () => say(addTrackPoint(player, player.location, false)));
    add("いる場所に駅を作る", () => say(addTrackPoint(player, player.location, true)));
    add("ひとつ戻す", () => say(undoTrackPoint(draft)));
    add("ここで完成（最後の点が駅になります）", () => say(finishTrack(player)));
    add("輪にして完成", () => say(finishTrack(player, true)));
    add("やめて元に戻す", () => { removeTrack(draft); say("§e作りかけの線路を消しました"); });
  } else {
    form.body("線路は、いる場所か、道具（ブレイズロッド）で見た場所をつないで作ります。曲がり角は直角です。電車はエンティティではなくブロックで走ります。");
    add("新しい線路を始める（いる場所が最初の駅）", () => say(addTrackPoint(player, player.location, true)));
    add("道具（ブレイズロッド）をもらう", () => {
      player.getComponent("minecraft:inventory")?.container?.addItem(new ItemStack(TRACK_TOOL, 1));
      say("§a地面に向けて使うと線路がのび、しゃがんで使うと駅になります");
    });
  }
  for (const line of ownLines.filter((l) => !l.gone && !l.draft)) {
    add(`${line.name}（駅 ${stationsOf(line).length}・電車 ${trainsOn(line).length}本${line.ring ? "・環状" : ""}）`, () => openLineForm(player, line));
  }
  const res = await form.show(player);
  if (!res.canceled) return actions[res.selection]?.();
}

async function openLineForm(player, line) {
  const form = new ActionFormData().title(line.name), actions = [];
  const add = (label, run) => { form.button(label); actions.push(run); };
  const say = (text) => player.sendMessage("[UT] " + text);
  form.body(`${stationsOf(line).map((k) => line.nodes[k].station).join("・")}\n全長 ${trackOf(line).cells.length} m / 電車 ${trainsOn(line).length}本`);
  for (const kind of Object.keys(TRAINS)) add(`${kind}を走らせる`, () => say(startTrain(line, kind)));
  add("電車を片づける", () => {
    for (const head of trainsOn(line)) for (const car of trainOf(head).reverse()) removeVehicle(car);
    say("§a電車を片づけました");
  });
  add("名前を変える", async () => {
    const stations = stationsOf(line), ask = new ModalFormData().title("名前").textField("路線の名前", line.name);
    for (const k of stations) ask.textField(line.nodes[k].station, "そのままなら空に");
    const res = await ask.show(player);
    if (res.canceled) return;
    const [name, ...names] = res.formValues.map((v) => signText(String(v ?? "")));
    if (name) line.name = name;
    names.forEach((n, i) => { if (n && !line.nodes.some((o) => o.station === n)) line.nodes[stations[i]].station = n; });
    for (const k of stations) clearPlatform(line, k);
    saveLines();
    say("§a名前を変えました");
  });
  add("線路の上のじゃまなブロックを掘る", () => say(`§a${digTrack(line)}個のブロックを掘りました`));
  add("この線路を片づける", () => { removeTrack(line); say("§a線路を片づけました。遠い所は、近くへ行くと元に戻ります"); });
  const res = await form.show(player);
  if (!res.canceled) return actions[res.selection]?.();
}

/** What one can do with a train that runs by itself: ride it, paint it, or take it away. */
async function openRunningTrainForm(player, v) {
  const cars = trainOf(v), head = cars[0], line = ownLines.find((l) => l.id === head.run.line), seat = v.riders[player.id];
  const form = new ActionFormData().title(DEFS[v.definitionId].displayName)
    .body(`${line?.name ?? ""}：${head.run.dwell > 0 ? "停車中" : `次は ${line?.nodes[head.run.stop]?.station ?? ""}`}\n速度: ${head.run.v.toFixed(1)} m/s${head.sign ? `\n行先: ${head.sign}` : ""}`)
    .button(seat !== undefined ? "降りる" : "乗る").button(`塗装を変える（今: ${head.paint ?? "元"}）`).button("行先表示を書く").button("電車を片づける");
  const res = await form.show(player);
  if (res.canceled || !vehicles.has(v.uuid)) return;
  if (res.selection === 0) {
    player.sendMessage(seat !== undefined ? getOff(player, v) : sitDown(player, v));
  }
  if (res.selection === 1) {
    const names = [undefined, ...Object.keys(PAINTS)], paint = names[(names.indexOf(head.paint) + 1) % names.length];
    redraw(world.getDimension(v.dimensionId), cars, () => { for (const car of cars) car.paint = paint; });
    for (const car of cars) saveVehicle(car);
  }
  if (res.selection === 2) return openSignForm(player, head);
  if (res.selection === 3) for (const car of cars.reverse()) removeVehicle(car);
}

// ---------------------------------------------------------------------------
// Restore persisted vehicles on script load.
// ---------------------------------------------------------------------------
system.run(() => {
  loadRoadside();
  loadLines();
  const rides = loadRides();
  for (const uuid of loadIndex()) {
    const v = loadVehicle(uuid);
    if (v) {
      // Saves from pack <= 0.3.0 have no EV / key / autopilot fields.
      if (v.energy === undefined) v.energy = 1;
      if (v.locked === undefined) v.locked = false;
      // The world was closed with people aboard: they come back one by one.
      for (const playerId of Object.keys(v.riders)) rememberRide(rides, v, playerId);
      v.autoDrive = undefined;
      // Saves from pack <= 0.4.0 have no session-5 fields. Taxi and
      // summon drives are transient: a taxi restored mid-ride simply
      // becomes idle again (documented approximation).
      if (v.stuckSteps === undefined) v.stuckSteps = 0;
      if (!Array.isArray(v.storage)) v.storage = [];
      // Whatever drove without a driver stands still now.
      if ((v.taxi || v.summon) && !v.run) { v.throttle = 0; v.brake = 1; }
      v.taxi = undefined;
      v.summon = undefined;
      vehicles.set(v.uuid, v);
    }
  }
  world.setDynamicProperty(DP_RIDES, JSON.stringify(rides));
});
