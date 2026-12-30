/**
 * Logic test harness for the Bedrock behavior-pack script.
 *
 * The game is not available in this environment, so this harness loads
 * scripts/main.js with stubbed @minecraft/server / server-ui objects and
 * executes its pure logic: definition parity against
 * common/vehicle-definitions.json, timetable math (using the same test
 * vectors as the Rust ut-core `signal` tests), route geometry, block
 * signalling, the simulated service, and the Dynamic Properties
 * save/load round trip. The follow-up update (pack 0.3.0) adds checks
 * for the freight truck, the Airport Express route, the multi-train
 * shuttle fleet with block-conflict avoidance, and the passenger
 * information functions (approach / delay / platform-door state /
 * transfer guidance). The session-22 update (pack 0.4.0) adds checks
 * for the tram and maglev definitions, the extra shuttle services,
 * retreat/yield in the fleet conflict pass, station structure plans
 * and platform-door cells, road terrain sampling, EV charging, the
 * vehicle-key predicate, and the road autopilot pathfinding (A* +
 * left-lane offset + parking scan). The session-5 update (pack
 * 0.5.0) adds checks for the taxi definition and the taxi phase
 * machine, return-spot choice (charger preferred), surveyed
 * landings (stuck recovery + teleport hop), the vehicle-chest
 * storage data, the SNS feed (post / like / timeline), the
 * notices / inbox stores, the settings toggle, and the shared
 * drive-waypoint planner. The session-5 second pass aligns the
 * SNS checks with the final Java semantics: unlimited history,
 * the newest-50 feed window, text normalization (trim + 140
 * chars), the 1-post-per-5-seconds rate limit, and author-only
 * deletion.
 *
 * Run: node bedrock/tests/logic-test.mjs   (exit code 0 = all passed)
 * This verifies LOGIC ONLY. In-game / Realms behaviour stays unverified.
 */
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const here = dirname(fileURLToPath(import.meta.url));
const mainSrc = readFileSync(join(here, "..", "behavior_packs", "ut_bp", "scripts", "main.js"), "utf8");
const common = JSON.parse(readFileSync(join(here, "..", "..", "common", "vehicle-definitions.json"), "utf8"));

const prelude = `
const __store = new Map();
const world = {
  afterEvents: { itemUse: { subscribe() {} }, playerSpawn: { subscribe() {} }, playerLeave: { subscribe() {} } },
  getDynamicProperty: (k) => __store.get(k),
  setDynamicProperty: (k, v) => { if (v === undefined) __store.delete(k); else __store.set(k, v); },
  getAllPlayers: () => [],
  sendMessage: () => {},
  getDimension: () => ({ id: "minecraft:overworld", getBlock: () => ({ setType: () => {} }) }),
  getAbsoluteTime: () => 0,
};
const system = { runInterval: () => {}, run: () => {} };
class ActionFormData {
  title() { return this; } body() { return this; } button() { return this; }
  async show() { return { canceled: true }; }
}
`;

const body = mainSrc
  .replace(/^import .*$/gm, "") // strip the two @minecraft imports (stubbed above)
  + `\nexport { DEFS, ROUTES, nextDepartures, departureBoardLines, simulatedService, simulatedFleet, simulatedExtras, arrivalEtaS, liveStatusLine, boardRows, platformDoorLine, transferGuidance, uniformBlocks, blockOccupancy, aspectFor, signalLines, spawnVehicle, loadVehicle, firstFreeSeat, vehicles, stationPlan, platformDoorCells, uniqueStations, roadStepTarget, chargeStep, hasKeyFor, astarCells, leftLaneWaypoints, scanRoadCells, findParkingCells, stopDriveUnit, nextTaxiPhase, chooseReturnSpot, TAXI_WAIT_TIMEOUT_TICKS, footprintClear, findRecoveryLanding, findTeleportHop, storageAdd, storageTake, snsAddPost, snsToggleLike, snsTimeline, snsNormalizeText, snsRateLimitWait, snsDeletePost, noticePush, noticeUnread, noticeSeen, inboxPush, inboxUnread, inboxSeen, settingsWithTpMode, planDriveWaypoints, PAINTS, bodyBlock, paintedBlock, signText, lightAspects, trainCloses, heldAhead, crossingCells, lightCells, LIGHT_HALF, __store };\n`;

const mod = await import("data:text/javascript;base64," + Buffer.from(prelude + body, "utf8").toString("base64"));
const { DEFS, ROUTES, nextDepartures, departureBoardLines, simulatedService, simulatedFleet, simulatedExtras, arrivalEtaS, liveStatusLine, boardRows, platformDoorLine, transferGuidance, uniformBlocks, blockOccupancy, aspectFor, signalLines, spawnVehicle, loadVehicle, firstFreeSeat, vehicles, stationPlan, platformDoorCells, uniqueStations, roadStepTarget, chargeStep, hasKeyFor, astarCells, leftLaneWaypoints, scanRoadCells, findParkingCells, stopDriveUnit, nextTaxiPhase, chooseReturnSpot, TAXI_WAIT_TIMEOUT_TICKS, footprintClear, findRecoveryLanding, findTeleportHop, storageAdd, storageTake, snsAddPost, snsToggleLike, snsTimeline, snsNormalizeText, snsRateLimitWait, snsDeletePost, noticePush, noticeUnread, noticeSeen, inboxPush, inboxUnread, inboxSeen, settingsWithTpMode, planDriveWaypoints, PAINTS, bodyBlock, paintedBlock, signText, lightAspects, trainCloses, heldAhead, crossingCells, lightCells, LIGHT_HALF, __store } = mod;

let failures = 0;
function check(name, cond, detail = "") {
  if (cond) console.log(`  ok - ${name}`);
  else { failures++; console.log(`  FAIL - ${name} ${detail}`); }
}
const approx = (a, b, eps = 0.05) => Math.abs(a - b) <= eps;

console.log("[1] Vehicle definition parity vs common/vehicle-definitions.json");
check("definition count matches common (15)", Object.keys(DEFS).length === common.vehicles.length, `got ${Object.keys(DEFS).length} vs ${common.vehicles.length}`);
for (const v of common.vehicles) {
  const d = DEFS[v.id];
  check(`${v.id} exists`, !!d);
  if (!d) continue;
  check(`${v.id} maxSpeed`, d.maxSpeed === v.maxSpeed, `${d.maxSpeed} != ${v.maxSpeed}`);
  check(`${v.id} acceleration`, d.acceleration === v.acceleration);
  check(`${v.id} brake`, d.brake === v.brakeDeceleration);
  check(`${v.id} seat count`, d.seats.length === v.seats.length, `${d.seats.length} != ${v.seats.length}`);
  check(`${v.id} first seat role`, d.seats[0].name === v.seats[0].name);
  check(`${v.id} powerType`, d.powerType === v.powerType);
  check(`${v.id} couplable`, d.couplable === v.couplable);
  check(`${v.id} pattern non-empty`, Array.isArray(d.pattern) && d.pattern.length > 0);
}

console.log("[2] Timetable math (Rust ut-core signal test vectors)");
check("nextDepartures(0,600,300,1000,3)", JSON.stringify(nextDepartures(0, 600, 300, 1000, 3)) === "[1500,2100,2700]",
  JSON.stringify(nextDepartures(0, 600, 300, 1000, 3)));
check("nextDepartures(3600,600,300,1000,2)", JSON.stringify(nextDepartures(3600, 600, 300, 1000, 2)) === "[3900,4500]");
const loop = ROUTES["ut:loop_line"];
const board0 = departureBoardLines(loop, 0, 0, 3);
check("board at t=0 first row is まもなく", board0[0].includes("まもなく"), board0[0]);
check("board at t=0 second row 約20分後 (headway 1200s)", board0[1].includes("約20分後"), board0[1]);

console.log("[3] Route geometry (Java RouteNetwork parity)");
check("loop length ≈ 252.98m", approx(loop.lengthM, 252.98, 0.01), `${loop.lengthM}`);
check("Harbor arc ≈ 126.49m", approx(loop.stops[1].arcM, 126.49, 0.01), `${loop.stops[1].arcM}`);
check("Airport arc = length", approx(loop.stops[2].arcM, loop.lengthM, 0.001));
check("loop headway 1200s / offsets 0,150,300",
  loop.headwayS === 1200 && loop.stops.map((s) => s.travelOffsetS).join(",") === "0,150,300");
const bus = ROUTES["ut:city_bus_1"];
check("bus route length ≈ 55.03m", approx(bus.lengthM, 55.03, 0.01), `${bus.lengthM}`);
check("bus route has 2 stops", bus.stops.length === 2);

console.log("[4] Block signalling (Java SignalLogic port)");
const blocks = uniformBlocks("ut-block", loop.lengthM, 60);
check("5 blocks of 60m over 252.98m", blocks.length === 5, `${blocks.length}`);
check("last block ends at route length", approx(blocks[4].endM, loop.lengthM, 0.001));
const occ = blockOccupancy(blocks, [126.49]);
check("occupancy only block 2", JSON.stringify(occ) === "[false,false,true,false,false]", JSON.stringify(occ));
check("aspect of occupied block = RED", aspectFor(2, occ) === "RED");
check("aspect of preceding block = YELLOW", aspectFor(1, occ) === "YELLOW");
check("aspect of clear block = GREEN", aspectFor(0, occ) === "GREEN" && aspectFor(4, occ) === "GREEN");
check("no trains -> all GREEN", blockOccupancy(blocks, []).every((o) => !o));

console.log("[5] Simulated service + live board status");
const moving = simulatedService(loop, 10);
check("t=10s: active & moving", moving.active && !moving.dwelling, JSON.stringify(moving));
check("t=10s: arc ≈ 8.43m", approx(moving.arcM, 8.43), `${moving.arcM}`);
const dwelling = simulatedService(loop, 160);
check("t=160s: dwelling at Harbor (stop 1)", dwelling.active && dwelling.dwelling && dwelling.stopIndex === 1, JSON.stringify(dwelling));
check("t=160s: arc = Harbor arc", approx(dwelling.arcM, loop.stops[1].arcM, 0.01));
check("t=400s: service finished (inactive)", simulatedService(loop, 400).active === false);
check("t=1210s: next service active", simulatedService(loop, 1210).active === true);
check("live status: Harbor 停車中", liveStatusLine(loop, 1, 160) === "Harbor Station: 停車中", liveStatusLine(loop, 1, 160));
check("live status: Airport 列車接近中 約126m", liveStatusLine(loop, 2, 160).includes("列車接近中 約126m"), liveStatusLine(loop, 2, 160));
const sig = signalLines(loop, 160);
check("signal 3 RED + occupied at t=160s", sig[2].includes("赤（停止）") && sig[2].includes("列車在線"), sig[2]);
check("signal 2 YELLOW at t=160s", sig[1].includes("黄（注意）"), sig[1]);
check("signal 1 GREEN at t=160s", sig[0].includes("青（進行）"), sig[0]);
check("signal 4 RED + occupied at t=160s (tram extra in block 3)", sig[3].includes("赤（停止）") && sig[3].includes("列車在線"), sig[3]);

console.log("[6] Dynamic Properties persistence round trip");
const dimStub = { id: "minecraft:overworld", getBlock: () => ({ setType: () => {} }) };
const v = spawnVehicle("ut:city_car", { x: 10, y: 64, z: 10 }, dimStub);
check("spawn returns vehicle", !!v && vehicles.has(v.uuid));
const storedJson = __store.get(`ut:vehicle:${v.uuid}:0`) ?? "";
check("stored state chunk < 32767 chars", storedJson.length > 0 && storedJson.length < 32767, `len=${storedJson.length}`);
const restored = loadVehicle(v.uuid);
check("loadVehicle round trip", restored && restored.uuid === v.uuid && restored.definitionId === "ut:city_car");
check("index contains uuid", JSON.parse(__store.get("ut:vehicle_index")).includes(v.uuid));
check("firstFreeSeat empty -> 0", firstFreeSeat(v) === 0);
v.riders = { p1: 0, p2: 1 };
check("firstFreeSeat skips taken -> 2", firstFreeSeat(v) === 2);
v.riders = { p1: 0, p2: 1, p3: 2, p4: 3 };
check("firstFreeSeat full -> -1", firstFreeSeat(v) === -1);

console.log("[7] Freight truck (follow-up: Java session 17 parity)");
const truck = DEFS["ut:freight_truck"];
check("truck exists, road category", !!truck && truck.category === "road");
check("truck modelParts include cargo_box", truck.modelParts.includes("cargo_box"), truck.modelParts.join(","));
check("truck has 2 seats (driver+passenger)", truck.seats.length === 2 && truck.seats[0].name === "driver" && truck.seats[1].name === "passenger");
check("truck slower than bus (19.4 < 22.2)", truck.maxSpeed === 19.4 && truck.maxSpeed < DEFS["ut:city_bus"].maxSpeed);

console.log("[8] Airport Express route (follow-up: Java session 13 parity)");
const express = ROUTES["ut:airport_express"];
check("express exists, rail", !!express && express.category === "rail");
check("express length ≈ 243.17m", approx(express.lengthM, 243.17, 0.01), `${express.lengthM}`);
check("express has 2 stops (Central/Airport)", express.stops.length === 2 &&
  express.stops[0].name === "Central Station" && express.stops[1].name === "Airport Station");
check("express stop arcs 0 / full length", approx(express.stops[0].arcM, 0, 0.001) && approx(express.stops[1].arcM, express.lengthM, 0.001));
check("express headway 900s / offsets 0,240",
  express.headwayS === 900 && express.stops.map((s) => s.travelOffsetS).join(",") === "0,240");
const expBoard = departureBoardLines(express, 0, 0, 2);
check("express board t=0 first row まもなく", expBoard[0].includes("まもなく"), expBoard[0]);
check("express board t=0 second row 約15分後 (headway 900s)", expBoard[1].includes("約15分後"), expBoard[1]);

console.log("[9] Shuttle fleet + block conflict avoidance (follow-up: Java session 16)");
const fleet160 = simulatedFleet(loop, 160);
check("loop fleet has 2 trains", fleet160.length === 2, `${fleet160.length}`);
check("t=160 train 1 dwelling at Harbor", fleet160[0].dwelling && fleet160[0].stopIndex === 1, JSON.stringify(fleet160[0]));
check("t=160 train 1 arc = Harbor arc", approx(fleet160[0].arcM, loop.stops[1].arcM, 0.01), `${fleet160[0].arcM}`);
check("t=160 train 2 on return leg in block 3 (180-240m)", !fleet160[1].dwelling && fleet160[1].arcM >= 180 && fleet160[1].arcM <= 240, `${fleet160[1].arcM}`);
check("t=160 no delays (gap 75.9m > 45m)", fleet160.every((t) => t.delayS === 0), JSON.stringify(fleet160.map((t) => t.delayS)));
const fleet550 = simulatedFleet(loop, 550);
check("t=550 train 1 (priority) unimpeded, delay 0", approx(fleet550[0].arcM, 92.76, 0.05) && fleet550[0].delayS === 0 && !fleet550[0].retreating,
  `${fleet550[0].arcM}/${fleet550[0].delayS}`);
// Session 22: the conflict at t=550 is head-on (both trains at
// 92.76m, opposite directions), so train 2 now RETREATS to the
// previous station (Central, arc 0) instead of holding in place;
// the retreated 92.76m at the route average speed is ≈110 s delay.
check("t=550 train 2 retreated to Central (arc ≈ 0)", approx(fleet550[1].arcM, 0, 0.05) && fleet550[1].retreating === true,
  `${fleet550[1].arcM} retreating=${fleet550[1].retreating}`);
check("t=550 train 2 dwelling at Central after retreat", fleet550[1].dwelling && fleet550[1].stopIndex === 0,
  JSON.stringify({ dwelling: fleet550[1].dwelling, stopIndex: fleet550[1].stopIndex }));
check("t=550 train 2 retreat delay ≈ 110s", approx(fleet550[1].delayS, 110.0, 1.0), `${fleet550[1].delayS}`);
check("t=550 post-pass spacing ≥ 45m", Math.abs(fleet550[0].arcM - fleet550[1].arcM) >= 45 - 0.001,
  `${fleet550[0].arcM} vs ${fleet550[1].arcM}`);
// Invariant sweep: after the conflict pass, two trains are never
// closer than the 45m gap unless one of them is dwelling (holding
// at a gap point or retreated to a platform).
let spacingOk = true;
for (let t = 0; t <= 2040 && spacingOk; t += 37) {
  const fl = simulatedFleet(loop, t);
  for (let i = 0; i < fl.length; i++) {
    for (let j = i + 1; j < fl.length; j++) {
      if (Math.abs(fl[i].arcM - fl[j].arcM) < 45 - 0.001 && !fl[i].dwelling && !fl[j].dwelling) spacingOk = false;
    }
  }
}
check("fleet spacing invariant holds over a 2040s sweep", spacingOk);
const expFleet = simulatedFleet(express, 100);
check("express fleet has 1 train", expFleet.length === 1, `${expFleet.length}`);
check("express t=100 arc ≈ 101.32m", approx(expFleet[0].arcM, 101.32, 0.05), `${expFleet[0].arcM}`);
check("ETA: loop train at t=145 reaches Harbor in ≈5s", approx(arrivalEtaS(loop, simulatedFleet(loop, 145)[0], 1), 5, 0.1),
  `${arrivalEtaS(loop, simulatedFleet(loop, 145)[0], 1)}`);

console.log("[10] Passenger information: approach / delay / platform doors / transfer (follow-up: Java sessions 13/14/18)");
check("approach status at t=145 Harbor", liveStatusLine(loop, 1, 145) === "Harbor Station: まもなく到着します", liveStatusLine(loop, 1, 145));
const harborDelay = boardRows(loop, 1, 560, 2);
// Session 22: at t=560 the serving train has retreated to Central
// (120 s lost), so the suffix grew from +1 min (hold-in-place era)
// to +2 min.
check("Harbor board t=560 first row has 遅延 +2 min (retreat)", harborDelay[0].includes("遅延 +2 min"), harborDelay[0]);
const harborOnTime = boardRows(loop, 1, 160, 2);
check("Harbor board t=160 has no delay suffix", !harborOnTime[0].includes("遅延"), harborOnTime[0]);
check("platform door open while dwelling (Harbor t=160)", platformDoorLine(loop, 1, 160) === "ホームドア: 開", platformDoorLine(loop, 1, 160));
check("platform door closed otherwise (Central t=160)", platformDoorLine(loop, 0, 160) === "ホームドア: 閉", platformDoorLine(loop, 0, 160));
const guideCentral = transferGuidance("Central Station", 100);
check("transfer guidance at Central picks the express (13 min)", guideCentral.length === 1 &&
  guideCentral[0] === "乗換案内: Airport 行き次発は Airport Express Line (13 min)", JSON.stringify(guideCentral));
const guideAirport = transferGuidance("Airport Station", 100);
check("transfer guidance at Airport picks the express (2 min)", guideAirport.length === 1 &&
  guideAirport[0] === "乗換案内: Central 行き次発は Airport Express Line (2 min)", JSON.stringify(guideAirport));
check("no transfer guidance at Harbor (single route)", transferGuidance("Harbor Station", 100).length === 0);

console.log("[11] Tram + maglev (session 22: Java sessions 19/20 parity)");
const tram = DEFS["ut:tram"];
check("tram exists, rail head, not couplable", !!tram && tram.category === "rail" && tram.isTrainHead === true && tram.couplable === false);
check("tram has 5 seats, driver first", tram.seats.length === 5 && tram.seats[0].name === "driver");
check("tram slower than commuter (16.7 < 33.3)", tram.maxSpeed === 16.7 && tram.maxSpeed < DEFS["ut:commuter_train_front"].maxSpeed);
check("tram pattern has pantograph part", tram.modelParts.includes("pantograph"));
const maglev = DEFS["ut:maglev_shinkansen"];
check("maglev exists, rail head, not couplable", !!maglev && maglev.category === "rail" && maglev.isTrainHead === true && maglev.couplable === false);
check("maglev fastest rail vehicle (138.9 > 88.9)", maglev.maxSpeed === 138.9 && maglev.maxSpeed > DEFS["ut:shinkansen_front"].maxSpeed);
check("maglev has levitation_skirt, no wheels/pantograph",
  maglev.modelParts.includes("levitation_skirt") && !maglev.modelParts.includes("wheels") && !maglev.modelParts.includes("pantograph"));
check("maglev has 3 seats, driver first", maglev.seats.length === 3 && maglev.seats[0].name === "driver");
check("bus/truck are battery EVs (common parity)", DEFS["ut:city_bus"].powerType === "battery" && DEFS["ut:freight_truck"].powerType === "battery");
const tramEx = simulatedExtras(loop, 160);
check("loop extras: 1 tram shuttle", tramEx.length === 1 && tramEx[0].type === "ut:tram", JSON.stringify(tramEx.map((t) => t.type)));
check("tram extra at t=160 arc ≈ 219.24m (block 3)", approx(tramEx[0].arcM, 219.24, 0.05) && !tramEx[0].dwelling, `${tramEx[0].arcM}`);
const magEx = simulatedExtras(express, 100);
check("express extras: 1 maglev shuttle", magEx.length === 1 && magEx[0].type === "ut:maglev_shinkansen");
check("maglev extra at t=100 arc ≈ 30.40m", approx(magEx[0].arcM, 30.40, 0.05), `${magEx[0].arcM}`);
check("bus route has no extras", simulatedExtras(bus, 0).length === 0);

console.log("[12] Station structures + platform doors (session 22: Java session 14 port)");
const stations = uniqueStations(true);
check("3 unique rail stations across routes", stations.length === 3, `${stations.length}`);
check("5 unique stops including bus stops", uniqueStations().length === 5, `${uniqueStations().length}`);
const central = stations.find((s) => s.name === "Central Station");
check("Central served by 2 routes, Airport by 2, Harbor by 1",
  central.serves.length === 2 &&
  stations.find((s) => s.name === "Airport Station").serves.length === 2 &&
  stations.find((s) => s.name === "Harbor Station").serves.length === 1);
check("stop world positions retained (Central = origin)", loop.stops[0].pos.x === 0 && loop.stops[0].pos.y === 64 && loop.stops[0].pos.z === 0,
  JSON.stringify(loop.stops[0].pos));
const plan = stationPlan({ x: 0, y: 64, z: 0 });
check("station plan has 120 cells", plan.length === 120, `${plan.length}`);
check("station plan cells are unique", new Set(plan.map((c) => c.slice(0, 3).join(","))).size === plan.length);
check("station plan has safety line + roof slabs",
  plan.some((c) => c[3] === "minecraft:yellow_concrete") && plan.some((c) => c[3] === "minecraft:stone_brick_slab"));
check("station plan platform sits one below track level (y=63)", plan.some((c) => c[1] === 63 && c[3] === "minecraft:stone_bricks"));
const doorCells = platformDoorCells({ x: 0, y: 64, z: 0 });
check("platform door cells: 20 glass panes on the platform edge (z=+2)",
  doorCells.length === 20 && doorCells.every((c) => c[3] === "minecraft:glass_pane" && c[2] === 2), `${doorCells.length}`);

console.log("[13] Road terrain sampling (session 22: Java session 15 port)");
const gridAt = (fn) => (x, y, z) => fn(x, y, z);
const flatAt = gridAt((x, y) => (y <= 63 ? "minecraft:stone" : "minecraft:air"));
check("flat ground: base height kept (64)", roadStepTarget(flatAt, 10, 64, 10).y === 64, JSON.stringify(roadStepTarget(flatAt, 10, 64, 10)));
const climbAt = gridAt((x, y) => (y <= 64 ? "minecraft:stone" : "minecraft:air"));
check("1-block rise: climbs to 65", roadStepTarget(climbAt, 10, 64, 10).y === 65);
const wallAt = gridAt((x, y) => (y <= 65 ? "minecraft:stone" : "minecraft:air"));
const wallRes = roadStepTarget(wallAt, 10, 64, 10);
check("2-block rise: blocked as wall", wallRes.blocked === true && wallRes.reason === "wall", JSON.stringify(wallRes));
const waterAt = gridAt((x, y) => (y === 63 ? "minecraft:water" : y <= 60 ? "minecraft:stone" : "minecraft:air"));
const waterRes = roadStepTarget(waterAt, 10, 64, 10);
check("water surface: blocked as fluid", waterRes.blocked === true && waterRes.reason === "fluid", JSON.stringify(waterRes));
const downAt = gridAt((x, y) => (y <= 60 ? "minecraft:stone" : "minecraft:air"));
check("downhill: descends to the lower surface (61)", roadStepTarget(downAt, 10, 64, 10).y === 61);

console.log("[14] EV charging + vehicle key (session 22: insert-session port)");
const chargeWorld = new Map([["10,64,10", "minecraft:cyan_concrete"], ["11,65,10", "minecraft:lightning_rod"]]);
const chargeAt = (x, y, z) => chargeWorld.get(`${x},${y},${z}`) ?? "minecraft:air";
const evState = { position: { x: 10.5, y: 65, z: 10.5 } };
check("charging on parking spot with charger nearby", chargeStep(chargeAt, evState).charging === true);
chargeWorld.delete("11,65,10");
check("no charging without a charger", chargeStep(chargeAt, evState).charging === false);
chargeWorld.set("11,65,10", "minecraft:lightning_rod");
chargeWorld.delete("10,64,10");
check("no charging off the parking spot", chargeStep(chargeAt, evState).charging === false);
const keyItems = [{ typeId: "minecraft:tripwire_hook", lore: ["UT-KEY:ut-abc-1", "City Car"] }, { typeId: "minecraft:stick", lore: [] }];
check("hasKeyFor matches the vehicle's key", hasKeyFor(keyItems, "ut-abc-1") === true);
check("hasKeyFor rejects another vehicle's uuid", hasKeyFor(keyItems, "ut-xyz-9") === false);
check("hasKeyFor rejects non-key items", hasKeyFor([{ typeId: "minecraft:stick", lore: ["UT-KEY:ut-abc-1"] }], "ut-abc-1") === false);

console.log("[15] Road autopilot pathfinding (session 22: insert-session port)");
const roadCells = new Set();
for (let x = 0; x <= 4; x++) for (let z = 0; z <= 4; z++) roadCells.add(`${x},${z}`);
const path44 = astarCells(roadCells, "0,0", "4,4");
check("A* finds a path across an open road grid (9 cells)", Array.isArray(path44) && path44.length === 9, `${path44 && path44.length}`);
check("A* path starts/ends at start/goal", path44[0] === "0,0" && path44[path44.length - 1] === "4,4");
check("A* returns null when the goal is not road", astarCells(roadCells, "0,0", "9,9") === null);
const laneCells = new Set(["0,0", "1,0", "2,0", "2,1", "2,2", "2,-1"]);
const lanePath = astarCells(laneCells, "0,0", "2,2");
const laneWp = leftLaneWaypoints(lanePath, laneCells);
check("left-lane: corner waypoint shifts left onto the left road cell",
  laneWp.some((p) => p.x === 2 && p.z === -1), JSON.stringify(laneWp));
check("left-lane: final waypoint is the unshifted target",
  laneWp[laneWp.length - 1].x === 2 && laneWp[laneWp.length - 1].z === 2, JSON.stringify(laneWp));
const scanWorld = new Map();
for (let x = 0; x <= 4; x++) scanWorld.set(`${x},63,0`, "minecraft:black_concrete");
scanWorld.set("5,63,5", "minecraft:cyan_concrete");
const scanAt = (x, y, z) => scanWorld.get(`${x},${y},${z}`) ?? "minecraft:air";
const scanned = scanRoadCells(scanAt, -2, 8, -2, 8, 64);
check("road scan finds the road row + parking cell", scanned.has("0,0") && scanned.has("4,0") && scanned.has("5,5"), `${scanned.size}`);
const parkings = findParkingCells(scanAt, { x: 0, y: 64, z: 0 }, 8);
check("parking scan finds the spot", parkings.length === 1 && parkings[0].x === 5 && parkings[0].z === 5, JSON.stringify(parkings));

console.log("[16] Driver alighting stops the vehicle (post-final-report fix: Java session-21 bug)");
const drv = spawnVehicle("ut:city_car", { x: 40, y: 64, z: 40 }, dimStub);
drv.throttle = 1; drv.brake = 0;
stopDriveUnit(drv);
check("alighting zeroes the throttle and applies the brake",
  drv.throttle === 0 && drv.brake === DEFS["ut:city_car"].brake, `throttle=${drv.throttle} brake=${drv.brake}`);
const headCar = spawnVehicle("ut:commuter_train_front", { x: 60, y: 64, z: 60 }, dimStub);
const followerCar = spawnVehicle("ut:commuter_train_car", { x: 60, y: 64, z: 80 }, dimStub);
headCar.consistId = "consist-test"; headCar.consistIndex = 0;
followerCar.consistId = "consist-test"; followerCar.consistIndex = 1;
headCar.throttle = 0.75; headCar.brake = 0;
stopDriveUnit(followerCar);
check("alighting from a follower stops the consist head",
  headCar.throttle === 0 && headCar.brake === DEFS["ut:commuter_train_front"].brake,
  `throttle=${headCar.throttle} brake=${headCar.brake}`);

console.log("[17] Taxi definition + phase machine (session 5: Java session 2 + fix round)");
const taxi = DEFS["ut:taxi"];
check("taxi exists, road battery EV", !!taxi && taxi.category === "road" && taxi.powerType === "battery");
check("taxi has taxi_sign part", taxi.modelParts.includes("taxi_sign"));
check("taxi top speed 25.0 (slower than city_car 27.8)", taxi.maxSpeed === 25.0 && taxi.maxSpeed < DEFS["ut:city_car"].maxSpeed);
check("taxi pattern includes a lit roof sign", taxi.pattern.some((c) => c[3] === "minecraft:sea_lantern" && c[1] === 2));
const evBase = { arrived: false, gaveUp: false, aboard: false, destSet: false, waitTicks: 0, leftRide: false };
check("taxi toPickup + arrived -> waitingPickup", nextTaxiPhase({ phase: "toPickup" }, { ...evBase, arrived: true }) === "waitingPickup");
check("taxi toPickup + gaveUp -> returning", nextTaxiPhase({ phase: "toPickup" }, { ...evBase, gaveUp: true }) === "returning");
check("taxi toPickup still driving -> toPickup", nextTaxiPhase({ phase: "toPickup" }, evBase) === "toPickup");
check("taxi waitingPickup + aboard + dest -> toDest", nextTaxiPhase({ phase: "waitingPickup" }, { ...evBase, aboard: true, destSet: true }) === "toDest");
check("taxi waitingPickup + aboard, no dest -> waits", nextTaxiPhase({ phase: "waitingPickup" }, { ...evBase, aboard: true }) === "waitingPickup");
check("taxi waitingPickup timeout -> returning",
  nextTaxiPhase({ phase: "waitingPickup" }, { ...evBase, waitTicks: TAXI_WAIT_TIMEOUT_TICKS + 1 }) === "returning");
check("taxi toDest + arrived -> unloading", nextTaxiPhase({ phase: "toDest" }, { ...evBase, arrived: true, aboard: true }) === "unloading");
check("taxi toDest + gaveUp -> unloading (stops where it is)", nextTaxiPhase({ phase: "toDest" }, { ...evBase, gaveUp: true, aboard: true }) === "unloading");
check("taxi toDest + passenger left mid-ride -> returning", nextTaxiPhase({ phase: "toDest" }, { ...evBase, leftRide: true }) === "returning");
check("taxi unloading while aboard -> stays", nextTaxiPhase({ phase: "unloading" }, { ...evBase, aboard: true }) === "unloading");
check("taxi unloading after alighting -> returning", nextTaxiPhase({ phase: "unloading" }, evBase) === "returning");
check("taxi returning + arrived -> done", nextTaxiPhase({ phase: "returning" }, { ...evBase, arrived: true }) === "done");
check("taxi returning + gaveUp -> done (released on the spot)", nextTaxiPhase({ phase: "returning" }, { ...evBase, gaveUp: true }) === "done");
check("return spot: charger preferred over nearer plain spot",
  chooseReturnSpot([{ x: 1, z: 0, dist: 2, hasCharger: false }, { x: 9, z: 0, dist: 9, hasCharger: true }]).x === 9);
check("return spot: nearest within the same class",
  chooseReturnSpot([{ x: 5, z: 0, dist: 5, hasCharger: false }, { x: 2, z: 0, dist: 2, hasCharger: false }]).x === 2);
check("return spot: empty -> null", chooseReturnSpot([]) === null);

console.log("[18] Surveyed landings: stuck recovery + teleport hop (session 5: Java sessions 3/4)");
const carDef = DEFS["ut:city_car"];
const buriedAt = (x, y, z) => (y <= 64 ? "minecraft:stone" : "minecraft:air");
check("footprint clear above the burial layer", footprintClear(buriedAt, carDef, 10, 65, 10, 0) === true);
check("footprint NOT clear inside the burial layer", footprintClear(buriedAt, carDef, 10, 64, 10, 0) === false);
const noGroundAt = () => "minecraft:air";
check("footprint NOT clear without ground", footprintClear(noGroundAt, carDef, 10, 65, 10, 0) === false);
const landing = findRecoveryLanding(buriedAt, carDef, { x: 10.5, y: 64, z: 10.5 }, 0);
check("recovery landing lifts straight up to y=65", !!landing && landing.x === 10 && landing.y === 65 && landing.z === 10, JSON.stringify(landing));
const flatWorldAt = (x, y, z) => (y <= 63 ? "minecraft:stone" : "minecraft:air");
const hop = findTeleportHop(flatWorldAt, carDef, { x: 0.5, y: 64, z: 0.5 }, 0, { x: 20.5, z: 0.5 });
check("teleport hop moves 3m toward the target on flat ground", !!hop && hop.x === 3 && hop.y === 64 && hop.z === 0, JSON.stringify(hop));
check("teleport hop: no landing when the world is bottomless", findTeleportHop(noGroundAt, carDef, { x: 0.5, y: 64, z: 0.5 }, 0, { x: 20.5, z: 0.5 }) === null);
check("recovery landing: none in a bottomless world", findRecoveryLanding(noGroundAt, carDef, { x: 0.5, y: 64, z: 0.5 }, 0) === null);

console.log("[19] Vehicle chest storage data (session 5: Java session 4 approximation)");
const store1 = [];
check("storageAdd 100 dirt -> leftover 0", storageAdd(store1, "minecraft:dirt", 100) === 0);
check("storageAdd stacks 64 + 36", store1.length === 2 && store1[0].count === 64 && store1[1].count === 36, JSON.stringify(store1));
check("storageAdd merges into the partial stack first", storageAdd(store1, "minecraft:dirt", 28) === 0 && store1[1].count === 64 && store1.length === 2);
const store2 = [];
for (let i = 0; i < 27; i++) store2.push({ typeId: "minecraft:stone", count: 64 });
check("storageAdd into a full 27-stack storage -> all leftover", storageAdd(store2, "minecraft:dirt", 10) === 10 && store2.length === 27);
const store3 = [{ typeId: "minecraft:dirt", count: 50 }];
const taken = storageTake(store3, 0, 20);
check("storageTake partial", taken && taken.count === 20 && store3[0].count === 30, JSON.stringify({ taken, store3 }));
const takenAll = storageTake(store3, 0, 99);
check("storageTake drains and removes the stack", takenAll && takenAll.count === 30 && store3.length === 0);
check("storageTake invalid index -> null", storageTake(store3, 0, 1) === null);
const taxiV = spawnVehicle("ut:taxi", { x: 90, y: 64, z: 90 }, dimStub);
check("spawned taxi persists + round-trips", !!taxiV && loadVehicle(taxiV.uuid)?.definitionId === "ut:taxi");
check("spawned vehicle has empty storage + zero stuck steps",
  Array.isArray(taxiV.storage) && taxiV.storage.length === 0 && taxiV.stuckSteps === 0);

console.log("[20] SNS feed: post / like / timeline (session 5)");
let posts = [];
posts = snsAddPost(posts, { id: "p1", authorId: "a", authorName: "A", text: "first", timeS: 10, likes: [] });
posts = snsAddPost(posts, { id: "p2", authorId: "b", authorName: "B", text: "second", timeS: 20, likes: [] });
check("sns timeline is newest first", snsTimeline(posts).map((p) => p.id).join(",") === "p2,p1");
check("sns timeline limit applies", snsTimeline(posts, 1).length === 1 && snsTimeline(posts, 1)[0].id === "p2");
const liked = snsToggleLike(posts, "p1", "player-1");
check("sns like adds the player", liked.find((p) => p.id === "p1").likes.join(",") === "player-1");
check("sns like does not mutate the original", posts.find((p) => p.id === "p1").likes.length === 0);
const unliked = snsToggleLike(liked, "p1", "player-1");
check("sns like toggles off", unliked.find((p) => p.id === "p1").likes.length === 0);
check("sns like on a missing post is a no-op", snsToggleLike(posts, "nope", "x").length === posts.length);
let bigFeed = [];
for (let i = 0; i < 105; i++) bigFeed = snsAddPost(bigFeed, { id: "p" + i, authorId: "a", authorName: "A", text: "t", timeS: i, likes: [] });
check("sns history is unlimited (pass 2: cap abolished like Java)", bigFeed.length === 105 && bigFeed[0].id === "p0", `${bigFeed.length}/${bigFeed[0]?.id}`);
check("sns feed window is the newest 50", snsTimeline(bigFeed).length === 50 && snsTimeline(bigFeed)[0].id === "p104");
const sameSecond = [
  { id: "s1", authorId: "a", authorName: "A", text: "1", timeS: 100, likes: [] },
  { id: "s2", authorId: "a", authorName: "A", text: "2", timeS: 100, likes: [] },
  { id: "s3", authorId: "a", authorName: "A", text: "3", timeS: 100, likes: [] },
];
check("sns same-second posts keep reverse insertion order", snsTimeline(sameSecond).map((p) => p.id).join(",") === "s3,s2,s1");
check("sns text is trimmed", snsNormalizeText("  hello  ") === "hello");
check("sns text is truncated to 140 chars", snsNormalizeText("x".repeat(150)).length === 140);
check("sns whitespace-only text normalizes to empty", snsNormalizeText("   ") === "");
check("sns rate limit: no history -> allowed", snsRateLimitWait(undefined, 100) === 0);
check("sns rate limit: within 5 s -> remaining wait", snsRateLimitWait(100, 103) === 2);
check("sns rate limit: after 5 s -> allowed", snsRateLimitWait(100, 105) === 0 && snsRateLimitWait(100, 200) === 0);
const afterDelete = snsDeletePost(posts, "p1", "a");
check("sns author can delete their own post", afterDelete.length === posts.length - 1 && !afterDelete.some((p) => p.id === "p1"));
check("sns delete does not mutate the original", posts.some((p) => p.id === "p1"));
check("sns non-author cannot delete", snsDeletePost(posts, "p1", "b").length === posts.length);
check("sns delete of a missing post is a no-op", snsDeletePost(posts, "nope", "a").length === posts.length);

console.log("[21] Notices / inbox / settings stores (session 5)");
let notices = [];
notices = noticePush(notices, "hello", 1);
notices = noticePush(notices, "world", 2);
check("notices: 2 unread after 2 pushes", noticeUnread(notices) === 2);
const seenNotices = noticeSeen(notices);
check("notices: marking seen zeroes the unread count", noticeUnread(seenNotices) === 0 && seenNotices.length === 2);
let manyNotices = [];
for (let i = 0; i < 35; i++) manyNotices = noticePush(manyNotices, "n" + i, i);
check("notices capped at 30", manyNotices.length === 30 && manyNotices[0].text === "n5");
let inbox = [];
inbox = inboxPush(inbox, { fromId: "a", fromName: "A", text: "hi", timeS: 1 });
check("inbox: 1 unread after push", inboxUnread(inbox) === 1 && inbox[0].read === false);
check("inbox: marking seen zeroes unread", inboxUnread(inboxSeen(inbox)) === 0);
const settings0 = { tpMode: false };
const settings1 = settingsWithTpMode(settings0, true);
check("settings toggle returns an updated copy", settings1.tpMode === true && settings0.tpMode === false);

console.log("[22] Shared drive-waypoint planner (session 5)");
const gridWorld = new Map();
for (let x = 0; x <= 4; x++) for (let z = 0; z <= 4; z++) gridWorld.set(`${x},63,${z}`, "minecraft:black_concrete");
const planAt = (x, y, z) => gridWorld.get(`${x},${y},${z}`) ?? "minecraft:air";
const planned = planDriveWaypoints(planAt, { x: 0, y: 64, z: 0 }, { x: 4, z: 4 });
check("planner prefers the road network when a path exists", planned.viaRoad === true, JSON.stringify(planned));
check("planner route ends at the target cell",
  planned.waypoints[planned.waypoints.length - 1].x === 4 && planned.waypoints[planned.waypoints.length - 1].z === 4);
const directPlan = planDriveWaypoints(planAt, { x: 0, y: 64, z: 0 }, { x: 40, z: 40 });
check("planner falls back to a direct target off-network",
  directPlan.viaRoad === false && directPlan.waypoints.length === 1 && directPlan.waypoints[0].x === 40 && directPlan.waypoints[0].z === 40,
  JSON.stringify(directPlan));

console.log("[23] Pack 2.0.0: paint, signs, traffic lights, level crossings");
for (const [id, d] of Object.entries(DEFS)) {
  check(`${id}: seats lie inside the vehicle`, d.seats.every((s) => d.pattern.some(([x, , z]) => x === s.offset[0] && Math.abs(z - s.offset[2]) <= 1)));
  check(`${id}: has a body to paint`, !!bodyBlock(d));
}
const panorama = DEFS["ut:express_front"];
check("paint changes the body only", paintedBlock(panorama, "青", "minecraft:red_concrete") === "minecraft:blue_concrete" &&
  paintedBlock(panorama, "青", "minecraft:glass") === "minecraft:glass" && paintedBlock(panorama, undefined, "minecraft:red_concrete") === "minecraft:red_concrete");
check("sign: 24 letters, no color codes, empty clears", signText("§動物園 ゆき" + "0".repeat(30)) === "動物園 ゆき" + "0".repeat(18) && signText("  ") === undefined);
const L = (x, z, yaw) => ({ x, y: 64, z, yaw, dimensionId: "o" });
const four = [L(0, 0, 0), L(8, 8, 2), L(8, 0, 1), L(0, 8, 3)];
let together = false, greens = [0, 0];
for (let t = 0; t < 2 * LIGHT_HALF; t++) {
  const a = lightAspects(four, t);
  if (a[0] !== a[1] || a[2] !== a[3] || (a[0] !== 2 && a[2] !== 2)) together = true;
  if (a[0] === 0) greens[0]++;
  if (a[2] === 0) greens[1]++;
}
check("crossing streets are never open together, both get green", !together && greens[0] === 240 && greens[1] === 240, String(greens));
const X = { x: 100, y: 64, z: 0, yaw: 1, dimensionId: "o" };
const train = (x, speed, yawSteps = 1) => ({ definitionId: "ut:tram", position: { x, y: 64, z: 0 }, yawSteps, speed, dimensionId: "o" });
check("crossing closes for a coming train", trainCloses(X, train(60, 15)) && !trainCloses(X, train(-100, 15)));
check("crossing opens behind the train and for one that stands far off", !trainCloses(X, train(110, 15)) && !trainCloses(X, train(80, 0)));
check("crossing stays closed under a standing train", trainCloses(X, train(98, 0)));
check("a train that goes the other way closes it too", trainCloses(X, train(130, 15, 3)) && !trainCloses(X, train(60, 15, 3)));
const car = (x, speed = 5) => ({ definitionId: "ut:city_car", position: { x, y: 64, z: 0 }, yawSteps: 1, speed, dimensionId: "o" });
check("car waits before a closed crossing, not before an open one or behind it",
  heldAhead(car(92), [], [], [X], [true]) && !heldAhead(car(92), [], [], [X], [false]) && !heldAhead(car(101), [], [], [X], [true]) && !heldAhead(car(60), [], [], [X], [true]));
const facing = L(50, 3, 3), away = L(50, 3, 1);
check("car waits for the red light that faces it only", heldAhead(car(45), [facing], [2], [], []) && !heldAhead(car(45), [facing], [0], [], []) && !heldAhead(car(45), [away], [2], [], []));
check("a closed crossing has bars on both sides, an open one none",
  crossingCells(true).filter((c) => c[3] === "minecraft:iron_bars").length === 14 && !crossingCells(false).some((c) => c[3] === "minecraft:iron_bars"));

console.log(failures === 0 ? "\nALL CHECKS PASSED" : `\n${failures} CHECK(S) FAILED`);
process.exit(failures === 0 ? 0 : 1);
