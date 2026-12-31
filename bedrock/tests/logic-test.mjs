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
/** A flat world of blocks: grass up to y 63, air above, and whatever was set. */
class FakeDimension {
  constructor(id) { this.id = id; this.blocks = new Map(); this.states = new Map(); this.loaded = () => true; this.chests = new Set(); }
  typeAt(x, y, z) { return this.blocks.get(x + "," + y + "," + z) ?? (y <= 63 ? "minecraft:grass_block" : "minecraft:air"); }
  put(x, y, z, id, states) {
    const key = x + "," + y + "," + z;
    this.states.delete(key);
    if (states) this.states.set(key, states);
    if (id === (y <= 63 ? "minecraft:grass_block" : "minecraft:air")) this.blocks.delete(key); else this.blocks.set(key, id);
  }
  getBlock({ x, y, z }) {
    if (![x, y, z].every(Number.isInteger)) throw new Error("not a cell: " + [x, y, z]);
    if (!this.loaded(x, z) || y < -64 || y > 319) return undefined;
    const dim = this;
    return {
      get typeId() { return dim.typeAt(x, y, z); }, location: { x, y, z },
      setType(id) { if (!/^minecraft:[a-z_]+$/.test(id)) throw new Error(id); dim.put(x, y, z, id); },
      setPermutation(p) { dim.put(x, y, z, p.id, p.states); },
      getComponent(name) { return name === "minecraft:inventory" && dim.chests.has(dim.typeAt(x, y, z)) ? {} : name === "minecraft:sign" ? { setText() {} } : undefined; },
    };
  }
  getBlocks(box, filter) {
    const out = [];
    for (let x = box.a.x; x <= box.b.x; x++) for (let y = box.a.y; y <= box.b.y; y++) for (let z = box.a.z; z <= box.b.z; z++) if (filter.includeTypes.includes(this.typeAt(x, y, z))) out.push({ x, y, z });
    return { getBlockLocationIterator: () => out };
  }
  playSound() {}
}
class BlockVolume { constructor(a, b) { this.a = a; this.b = b; } }
const BlockPermutation = { resolve: (id, states) => ({ id, states }) };
class ItemStack {
  constructor(typeId, amount = 1) { this.typeId = typeId; this.amount = amount; this.maxAmount = /sword|pickaxe/.test(typeId) ? 1 : /pearl/.test(typeId) ? 16 : 64; }
  isStackableWith(o) { return this.maxAmount > 1 && this.typeId === o.typeId && this.nameTag === o.nameTag; }
}
const __dims = { "minecraft:overworld": new FakeDimension("minecraft:overworld") };
const InputButton = { Jump: "Jump", Sneak: "Sneak" }, ButtonState = { Pressed: "Pressed", Released: "Released" };
const __players = [];
const __events = {};
let __ran = false, __tick = () => {}, __start = () => {};
const world = {
  beforeEvents: { playerInteractWithBlock: { subscribe(f) { __events.interact = f; } }, playerBreakBlock: { subscribe(f) { __events.breaking = f; } } },
  afterEvents: { itemUse: { subscribe(f) { __events.itemUse = f; } }, playerSpawn: { subscribe(f) { __events.playerSpawn = f; } }, playerLeave: { subscribe(f) { __events.playerLeave = f; } } },
  getDynamicProperty: (k) => __store.get(k),
  setDynamicProperty: (k, v) => { if (typeof v === "string" && v.length > 32767) throw new Error("too long"); if (v === undefined) __store.delete(k); else __store.set(k, v); },
  getAllPlayers: () => __players,
  sendMessage: () => {},
  getDimension: (id) => __dims[id] ?? __dims["minecraft:overworld"],
  getAbsoluteTime: () => 0,
};
const system = { runInterval: (f) => { __tick = f; }, run: (f) => { if (__ran) f(); else { __ran = true; __start = f; } }, runTimeout: (f) => f() };
class ActionFormData {
  title() { return this; } body() { return this; } button() { return this; }
  async show() { return { canceled: true }; }
}
`;

const body = mainSrc
  .replace(/^import .*$/gm, "") // strip the two @minecraft imports (stubbed above)
  + `\nexport { DEFS, ROUTES, nextDepartures, departureBoardLines, simulatedService, simulatedFleet, simulatedExtras, arrivalEtaS, liveStatusLine, boardRows, platformDoorLine, transferGuidance, uniformBlocks, blockOccupancy, aspectFor, signalLines, spawnVehicle, loadVehicle, firstFreeSeat, vehicles, stationPlan, platformDoorCells, uniqueStations, roadStepTarget, chargeStep, hasKeyFor, astarCells, leftLaneWaypoints, scanRoadCells, findParkingCells, stopDriveUnit, nextTaxiPhase, chooseReturnSpot, TAXI_WAIT_TIMEOUT_TICKS, footprintClear, findRecoveryLanding, findTeleportHop, storageAdd, storageTake, snsAddPost, snsToggleLike, snsTimeline, snsNormalizeText, snsRateLimitWait, snsDeletePost, noticePush, noticeUnread, noticeSeen, inboxPush, inboxUnread, inboxSeen, settingsWithTpMode, planDriveWaypoints, PAINTS, bodyBlock, paintedBlock, signText, lightAspects, trainCloses, heldAhead, crossingCells, lightCells, LIGHT_HALF, __store, __dims, __players, __events, trackLeg, trackOf, railDirection, packNames, unpackNames, addTrackPoint, undoTrackPoint, finishTrack, removeTrack, startTrain, trainsOn, trainOf, cellsOf, removeVehicle, turnVehicle, moveVehicleY, saveVehicle, storable, giveItems, driveTo, isSolidId, TRAINS, lookSteps, pedalsFor, spawnSpot };\nexport const tick = () => __tick(), restart = () => { vehicles.clear(); indexCache = undefined; __start(); }, linesNow = () => ownLines, newItem = (id, n) => new ItemStack(id, n);\n`;

const mod = await import("data:text/javascript;base64," + Buffer.from(prelude + body, "utf8").toString("base64"));
const { DEFS, ROUTES, nextDepartures, departureBoardLines, simulatedService, simulatedFleet, simulatedExtras, arrivalEtaS, liveStatusLine, boardRows, platformDoorLine, transferGuidance, uniformBlocks, blockOccupancy, aspectFor, signalLines, spawnVehicle, loadVehicle, firstFreeSeat, vehicles, stationPlan, platformDoorCells, uniqueStations, roadStepTarget, chargeStep, hasKeyFor, astarCells, leftLaneWaypoints, scanRoadCells, findParkingCells, stopDriveUnit, nextTaxiPhase, chooseReturnSpot, TAXI_WAIT_TIMEOUT_TICKS, footprintClear, findRecoveryLanding, findTeleportHop, storageAdd, storageTake, snsAddPost, snsToggleLike, snsTimeline, snsNormalizeText, snsRateLimitWait, snsDeletePost, noticePush, noticeUnread, noticeSeen, inboxPush, inboxUnread, inboxSeen, settingsWithTpMode, planDriveWaypoints, PAINTS, bodyBlock, paintedBlock, signText, lightAspects, trainCloses, heldAhead, crossingCells, lightCells, LIGHT_HALF, __store, __dims, __players, __events, trackLeg, trackOf, railDirection, packNames, unpackNames, addTrackPoint, undoTrackPoint, finishTrack, removeTrack, startTrain, trainsOn, trainOf, cellsOf, removeVehicle, turnVehicle, moveVehicleY, saveVehicle, storable, giveItems, driveTo, isSolidId, TRAINS, lookSteps, pedalsFor, spawnSpot, tick, restart, linesNow, newItem } = mod;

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
check("live status: Harbor 停車中", liveStatusLine(loop, 1, 160) === "港駅: 停車中", liveStatusLine(loop, 1, 160));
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
  express.stops[0].name === "中央駅" && express.stops[1].name === "空港駅");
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
check("approach status at t=145 Harbor", liveStatusLine(loop, 1, 145) === "港駅: まもなく到着します", liveStatusLine(loop, 1, 145));
const harborDelay = boardRows(loop, 1, 560, 2);
// Session 22: at t=560 the serving train has retreated to Central
// (120 s lost), so the suffix grew from +1 min (hold-in-place era)
// to +2 min.
check("Harbor board t=560 first row has 遅延 +2 min (retreat)", harborDelay[0].includes("2分遅れ"), harborDelay[0]);
const harborOnTime = boardRows(loop, 1, 160, 2);
check("Harbor board t=160 has no delay suffix", !harborOnTime[0].includes("遅れ"), harborOnTime[0]);
check("platform door open while dwelling (Harbor t=160)", platformDoorLine(loop, 1, 160) === "ホームドア: 開", platformDoorLine(loop, 1, 160));
check("platform door closed otherwise (Central t=160)", platformDoorLine(loop, 0, 160) === "ホームドア: 閉", platformDoorLine(loop, 0, 160));
const guideCentral = transferGuidance("中央駅", 100);
check("transfer guidance at Central picks the express (13 min)", guideCentral.length === 1 &&
  guideCentral[0] === "乗り換え: 空港駅へは空港特急線が先（あと13分）", JSON.stringify(guideCentral));
const guideAirport = transferGuidance("空港駅", 100);
check("transfer guidance at Airport picks the express (2 min)", guideAirport.length === 1 &&
  guideAirport[0] === "乗り換え: 中央駅へは空港特急線が先（あと2分）", JSON.stringify(guideAirport));
check("no transfer guidance at Harbor (single route)", transferGuidance("港駅", 100).length === 0);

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
const central = stations.find((s) => s.name === "中央駅");
check("Central served by 2 routes, Airport by 2, Harbor by 1",
  central.serves.length === 2 &&
  stations.find((s) => s.name === "空港駅").serves.length === 2 &&
  stations.find((s) => s.name === "港駅").serves.length === 1);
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

{
console.log("[24] Pack 2.1.0: a vehicle never takes the place of a block of the world");
const over = __dims["minecraft:overworld"];
const picture = () => JSON.stringify([...over.blocks].sort());
const ticks = (n, each) => { for (let i = 0; i < n; i++) { tick(); each?.(i); } };
for (const v of [...vehicles.values()]) removeVehicle(v);
over.blocks.clear();
for (let y = 64; y <= 68; y++) for (let x = -6; x <= 8; x++) over.put(x, y, 30, "minecraft:diamond_block");
over.put(0, 64, 12, "minecraft:short_grass");
const untouched = picture();
const wild = spawnVehicle("ut:commuter_train_front", { x: 0, y: 64, z: 0 }, over);
wild.throttle = 1;
ticks(400);
check("a train without a track drives through a wall and leaves it standing", wild.position.z > 45 && [...over.blocks.values()].filter((b) => b === "minecraft:diamond_block").length === 75, `z ${wild.position.z}`);
turnVehicle(wild, wild.yawSteps + 1);
removeVehicle(wild);
check("and nothing of it is left behind", picture() === untouched.replace('["0,64,12","minecraft:short_grass"],', ""), picture().slice(0, 300));
const plane = spawnVehicle("ut:helicopter", { x: 0, y: -60, z: 0 }, over);
moveVehicleY(plane, 1);
check("a helicopter climbs one block from the floor of a flat world", plane.position.y === -59, String(plane.position.y));
removeVehicle(plane);
over.blocks.clear();
const truck = spawnVehicle("ut:city_car", { x: 0, y: 64, z: 0 }, over);
over.put(0, 64, 6, "minecraft:poppy");
truck.throttle = 1;
ticks(60);
check("a flower on the way is no hill", truck.position.y === 64 && truck.position.z > 6, `${truck.position.y} ${truck.position.z}`);
over.loaded = (x, z) => z < 40;
ticks(200);
check("at the edge of what is loaded a car waits", truck.position.z > 20 && truck.position.z < 40, `${truck.position.z} ${truck.speed}`);
over.loaded = () => true;
removeVehicle(truck);
check("the car is gone without a trace", over.blocks.size === 1, picture());
over.blocks.clear();

console.log("[25] Pack 2.1.0: laying a line");
const N = (x, z, station, y = 64) => ({ x, y, z, station });
check("a leg bends once and arrives", trackLeg(N(0, 0, "a"), N(20, 30, "b")).cells.length === 50);
check("no leg leads straight back", !!trackLeg(N(0, 0), N(0, -20), 0).error && !trackLeg(N(0, 0), N(12, -20), 0).error);
check("a station lies on straight track", !!trackLeg(N(0, 0, "a"), N(3, 5)).error && !!trackLeg(N(0, 0), N(20, 3, "b"), 0).error === false && !!trackLeg(N(0, 0), N(3, 3, "b")).error);
const steep = trackLeg(N(0, 0, "a"), N(0, 40, "b", 70)), climb = steep.cells;
check("a slope climbs one block every three and is level at the stations", climb && climb.every((c, i) => i === 0 || Math.abs(c[1] - climb[i - 1][1]) <= 1) &&
  climb.slice(0, 7).every((c) => c[1] === 64) && climb.slice(-6).every((c) => c[1] === 70), JSON.stringify(climb));
check("too steep is said", !!trackLeg(N(0, 0, "a"), N(0, 25, "b", 74)).error);
check("rails bend and climb the right way", railDirection([0, 64, -1], [0, 64, 0], [0, 64, 1]) === 0 && railDirection([-1, 64, 0], [0, 64, 0], [1, 64, 0]) === 1 &&
  railDirection([0, 64, -1], [0, 64, 0], [1, 64, 0]) === 9 && railDirection([0, 64, 1], [0, 64, 0], [-1, 64, 0]) === 7 && railDirection([-1, 64, 0], [0, 64, 0], [1, 65, 0]) === 2 && railDirection([0, 65, -1], [0, 64, 0], [0, 64, 1]) === 4);
const names = ["a", "a", "b", "", "", "a"];
check("what the bed replaced is kept", JSON.stringify(unpackNames(packNames(names))) === JSON.stringify(names) && unpackNames(packNames([])).length === 0);

const me = { id: "p1", name: "P", dimension: over, location: { x: 0, y: 64, z: -3 }, said: [], teleport(at) { this.location = at; }, sendMessage(m) { this.said.push(m); }, onScreenDisplay: { setActionBar() {} } };
__players.push(me);
for (let x = -4; x <= 4; x++) for (let z = 60; z <= 66; z++) for (let y = 64; y <= 70; y++) over.put(x, y, z, "minecraft:stone"); // a hill in the way
over.chests.add("minecraft:chest");
over.put(1, 63, 20, "minecraft:chest");
for (let z = 0; z <= 10; z++) over.put(0, 63, z, "minecraft:sand");
const before = picture();
const click = (x, z, station, y = 64) => addTrackPoint(me, { x, y, z }, station);
click(0, 0, true);
click(0, 30, false);
click(0, 58, true, 64);
check("undo takes the last leg up again", undoTrackPoint(linesNow()[0]).includes("2点") && over.typeAt(0, 63, 50) === "minecraft:grass_block" && over.typeAt(0, 63, 20) === "minecraft:andesite");
click(0, 58, true, 64);
click(30, 90, false, 70);
const doneText = click(80, 90, false, 70) && finishTrack(me);
check("the line is finished at a third station", doneText.includes("駅 3"), doneText);
check("chests stay where they are", over.typeAt(1, 63, 20) === "minecraft:chest");
ticks(60);
check("there are platforms", over.typeAt(2, 64, 58) === "minecraft:yellow_concrete" && over.typeAt(4, 65, 5) === "minecraft:standing_sign", over.typeAt(4, 65, 5));
const line1 = linesNow()[0];
check("a train starts, a second one has to wait for a ring", startTrain(line1, "通勤電車（3両）").includes("置きました") && startTrain(line1, "路面電車").includes("1本"));
const seen = [], apart = [];
let torn = "", restarted = false;
const watch = (line, list) => () => {
  for (const head of trainsOn(line)) {
    const cars = trainOf(head);
    if (head.run.dwell === 60) { const name = line.nodes[head.run.stop].station; if (list[list.length - 1] !== name) list.push(name); }
    for (let k = 1; k < cars.length; k++) {
      const a = cellsOf(cars[k - 1]).filter((c) => !cars[k - 1].hidden.includes(c[5])), b = new Set(cellsOf(cars[k]).filter((c) => !cars[k].hidden.includes(c[5])).map((c) => c[0]));
      if (a.some((c) => b.has(c[0]))) torn = "two cars in one place";
    }
    for (const car of cars) for (const c of cellsOf(car)) if (!car.hidden.includes(c[5]) && over.typeAt(c[1], c[2], c[3]) !== c[4]) torn = `${car.definitionId} is not where it should be: ${c}`;
  }
};
ticks(1500, watch(line1, seen));
me.location = { x: 0, y: 64, z: 0 };
trainOf(trainsOn(line1)[0])[1].riders.p1 = 0;
ticks(600, watch(line1, seen));
check("a passenger travels along", Math.hypot(me.location.x - trainOf(trainsOn(line1)[0])[1].position.x, me.location.z - trainOf(trainsOn(line1)[0])[1].position.z) < 12, JSON.stringify(me.location));
// The world is closed and opened again in between.
restart();
check("train and line are back after a restart", trainsOn(linesNow()[0]).length === 1 && trainOf(trainsOn(linesNow()[0])[0]).length === 3);
__events.playerSpawn({ player: me, initialSpawn: true });
check("the passenger sits again", trainOf(trainsOn(linesNow()[0])[0])[1].riders.p1 === 0, JSON.stringify(trainOf(trainsOn(linesNow()[0])[0]).map((c) => c.riders)));
ticks(2500, watch(linesNow()[0], seen));
check("it calls at every station, there and back", seen.join().includes("1番駅,2番駅,3番駅,2番駅,1番駅,2番駅"), seen.join());
check("every car is drawn where it is", !torn, torn);
check("the hill still stands", over.typeAt(3, 66, 63) === "minecraft:stone" && over.typeAt(0, 65, 63) === "minecraft:stone");
removeTrack(linesNow()[0]);
ticks(40);
check("line, train and platforms go, and the ground is as before", picture() === before && linesNow().length === 0 && vehicles.size === 0, `${vehicles.size} ${JSON.stringify([...over.blocks].filter((b) => !before.includes(JSON.stringify(b))).slice(0, 5))}`);

console.log("[26] Pack 2.1.0: a ring with two trains");
over.blocks.clear();
for (const [x, z, st] of [[0, 0, true], [0, 40, false], [30, 60, false], [60, 30, true], [60, -20, false], [30, -40, false], [0, -30, false]]) { const t = click(x, z, st); if (t.startsWith("§c")) check("ring point", false, t); }
const closing = click(1, 1, false);
const ring = linesNow()[0];
check("back at the first station the line closes", ring?.ring === true && closing.includes("輪になりました"), closing);
if (ring?.ring) {
  check("the ring has no gap", trackOf(ring).cells.every((c, i, all) => { const d = all[(i + 1) % all.length]; return Math.abs(c[0] - d[0]) + Math.abs(c[2] - d[2]) === 1; }));
  check("two trains go on it", startTrain(ring, "展望特急（3両）").includes("置きました") && startTrain(ring, "路面電車").includes("置きました"));
  const stops = { a: [], b: [] };
  let near = 1e9;
  torn = "";
  ticks(6000, () => {
    const [a, b] = trainsOn(ring);
    for (const [t, list] of [[a, stops.a], [b, stops.b]]) if (t.run.dwell === 60) list.push(t.run.stop);
    for (const p of trainOf(a)) for (const q of trainOf(b)) near = Math.min(near, Math.hypot(p.position.x - q.position.x, p.position.z - q.position.z));
    watch(ring, [])();
  });
  check("both go round and round", stops.a.length > 6 && stops.b.length > 6, JSON.stringify(stops));
  check("and keep apart", near > 9, String(near));
  check("every car is drawn where it is on the ring", !torn, torn);
  over.loaded = (x) => x < 30;
  removeTrack(ring);
  ticks(40);
  check("far parts of a line wait until somebody comes", linesNow().length === 1);
  over.loaded = () => true;
  ticks(40);
  check("then everything is as before", over.blocks.size === 0 && linesNow().length === 0, picture().slice(0, 200));
}

console.log("[27] Pack 2.1.0: rides, trains without a head, items");
for (let x = -2; x <= 80; x++) for (let z = -2; z <= 2; z++) over.put(x, 63, z, "minecraft:black_concrete");
over.put(70, 63, 0, "minecraft:cyan_concrete");
const mine = spawnVehicle("ut:city_car", { x: 0, y: 64, z: 0 }, over);
mine.riders.p1 = 0;
driveTo(me, mine, { x: 70, z: 0, label: "駐車" });
ticks(60);
me.location = { ...mine.position };
const halfway = mine.position.x;
__players.length = 0;
__events.playerLeave({ playerId: "p1" });
ticks(100);
check("without its driver the car stops", halfway > 3 && mine.position.x < halfway + 12 && Math.abs(mine.speed) < 0.1, `${halfway} ${mine.position.x} ${mine.speed}`);
__players.push(me);
__events.playerSpawn({ player: me, initialSpawn: true });
check("back in the seat, the drive goes on", mine.riders.p1 === 0 && !!mine.autoDrive);
ticks(700);
check("and arrives", mine.position.x === 70 && mine.position.z === 0, JSON.stringify(mine.position));
removeVehicle(mine);
const [f1, f2, f3] = [0, 12, 24].map((z) => spawnVehicle("ut:commuter_train_car", { x: 0, y: 64, z }, over));
[f1, f2, f3].forEach((c, i) => { c.consistId = "c1"; c.consistIndex = i; saveVehicle(c); });
removeVehicle(f1);
check("a train that loses its first car has a new one", f2.consistIndex === 0 && f3.consistIndex === 1 && f2.consistId === "c1");
removeVehicle(f2);
check("the last car stands alone", f3.consistId === undefined && f3.consistIndex === 0);
removeVehicle(f3);
const named = newItem("minecraft:stone");
named.nameTag = "思い出の石";
check("only items that come back the same go into the chest", storable(newItem("minecraft:stone", 5)) && !storable(named) && !storable(newItem("minecraft:diamond_sword")));
const bag = { got: [], addItem(it) { if (it.amount > it.maxAmount) throw new Error("too many"); this.got.push(it.amount); } };
check("pearls come out in stacks of 16", giveItems(bag, "minecraft:ender_pearl", 40) === 40 && bag.got.join() === "16,16,8");

}

console.log("[28] Pack 2.1.0: tracks that cross");
{
const { trackOf, addTrackPoint, finishTrack, removeTrack, startTrain, trainsOn, trainOf, cellsOf, __dims, __players, vehicles, tick, restart, linesNow } = mod;
const over = __dims["minecraft:overworld"], me = __players.find((p) => p.id === "p1");
over.blocks.clear();
for (const l of [...linesNow()]) removeTrack(l);
for (let x = -20; x <= 20; x++) for (let z = 50; z <= 60; z++) over.put(x, 63, z, "minecraft:sand");
const picture = () => JSON.stringify([...over.blocks].filter(([, v]) => v !== undefined).sort((p, q) => (p[0] < q[0] ? -1 : 1)));
const before = picture();
const lay = (points) => { const said = []; for (const [x, z, st, y = 64] of points) said.push(addTrackPoint(me, { x, y, z }, !!st)); return said; };
const go = (n, look) => { for (let i = 0; i < n; i++) { tick(); look?.(); } };
lay([[0, 0, 1], [0, 60, 0], [0, 120, 1]]);
finishTrack(me);
const a = linesNow()[0];
go(40);
const said = lay([[-60, 55, 1]]).concat(lay([[0, 55, 0, 66]]));
check("a track at another height may not cut through", said[1].startsWith("§c") && said[1].includes("高さ"), said[1]);
const past = lay([[-20, 55, 0], [40, 55, 0], [70, 55, 1]]);
check("on the level it may cross", past.every((t) => t.startsWith("§a")), past.join());
finishTrack(me);
const b = linesNow()[1];
check("the crossing has the rail of the new track", over.typeAt(0, 64, 55) === "minecraft:rail" && over.typeAt(0, 63, 55) === "minecraft:andesite");
const beside = lay([[3, 0, 1], [3, 40, 1]]);
check("no track right beside another one", beside[1].startsWith("§c") && beside[1].includes("近すぎます"), beside[1]);
removeTrack(linesNow()[2]);
const above = lay([[20, 80, 1, 70], [-20, 80, 1, 70]]);
check("a track may pass above", above[1].startsWith("§a"), above[1]);
removeTrack(linesNow()[2]);
go(40);
check("trains go on both", startTrain(a, "通勤電車（3両）").includes("置きました") && startTrain(b, "新幹線（3両）").includes("置きました"));
let clash = "", torn = "", waited = 0;
const stops = { a: [], b: [] };
const look = (la, lb) => () => {
  const ha = trainsOn(la)[0], hb = trainsOn(lb)[0];
  for (const [h, list] of [[ha, stops.a], [hb, stops.b]]) { if (h.run.dwell === 60) list.push(h.run.stop); if (h.run.wait) waited++; }
  const own = new Set(trainOf(ha).flatMap(cellsOf).map((c) => c[0]));
  if (trainOf(hb).flatMap(cellsOf).some((c) => own.has(c[0]))) clash = `${ha.run.at} ${hb.run.at}`;
  for (const car of [...trainOf(ha), ...trainOf(hb)]) for (const c of cellsOf(car)) if (!car.hidden.includes(c[5]) && over.typeAt(c[1], c[2], c[3]) !== c[4]) torn = `${car.definitionId} ${c}`;
};
go(8000, look(a, b));
restart();
go(8000, look(linesNow()[0], linesNow()[1]));
check("two trains never meet on the crossing", !clash, clash);
check("both keep calling at their stations", stops.a.length > 12 && stops.b.length > 12, JSON.stringify([stops.a.length, stops.b.length]));
check("one of them has waited", waited > 0);
check("and both are drawn where they are", !torn, torn);
removeTrack(linesNow()[0]);
go(40);
check("when one track goes, the other one stays whole", trackOf(linesNow()[0]).cells.slice(0, -1).every(([x, y, z]) => over.typeAt(x, y - 1, z) === "minecraft:andesite" && (over.typeAt(x, y, z) === "minecraft:rail" || trainOf(trainsOn(linesNow()[0])[0]).flatMap(cellsOf).some((c) => c[0] === `${x},${y},${z}`))));
removeTrack(linesNow()[0]);
go(40);
check("and then the ground is as before, the sand too", picture() === before && linesNow().length === 0 && vehicles.size === 0, picture().slice(0, 300));

// A ring that crosses itself, with two trains.
const eight = lay([[0, 0, 1], [0, 64, 0], [30, 64, 1], [50, 64, 0], [50, 30, 0], [0, 30, 0], [-30, 30, 1], [-50, 30, 0], [-50, -30, 0], [0, -30, 0]]);
check("a figure of eight can be laid", eight.every((t) => t.startsWith("§a")), eight.join());
finishTrack(me, true);
const ring = linesNow()[0];
check("and closes", ring?.ring === true);
check("two trains go on it too", startTrain(ring, "展望特急（3両）").includes("置きました") && startTrain(ring, "路面電車").includes("置きました"));
clash = "";
const count = [0, 0];
go(16000, () => {
  const [p, q] = trainsOn(ring);
  [p, q].forEach((t, i) => { if (t.run.dwell === 60) count[i]++; });
  const own = new Set(trainOf(p).flatMap(cellsOf).map((c) => c[0]));
  if (trainOf(q).flatMap(cellsOf).some((c) => own.has(c[0]))) clash = `${p.run.at} ${q.run.at}`;
});
check("they never meet where the ring crosses itself", !clash, clash);
check("and go round and round", count[0] > 12 && count[1] > 12, count.join());
removeTrack(ring);
go(40);
check("everything is as before again", picture() === before, picture().slice(0, 300));
}

console.log("[29] Pack 2.2.0: driving with the keys");
{
  check("one looks well past the bonnet before it turns", lookSteps(0, 0) === 0 && lookSteps(50, 0) === 0 && lookSteps(-50, 0) === 0 && lookSteps(70, 0) === 3 && lookSteps(-95, 0) === 1 && lookSteps(180, 0) === 2 && lookSteps(-180, 2) === 2 && lookSteps(140, 2) === 2);
  check("the pedals", pedalsFor(1, 0, 0).throttle === 1 && pedalsFor(-1, 5, 0).brake && pedalsFor(-1, 0, 2).brake && pedalsFor(-1, 0, 9).throttle < 0 && pedalsFor(0, 5, 0).brake && pedalsFor(1, -2, 0).brake);
  const land = (x, y, z) => (y <= 63 ? "minecraft:stone" : "minecraft:air"), sea = (x, y, z) => (y <= 62 ? "minecraft:water" : "minecraft:air");
  const south = spawnSpot(land, { x: 0.5, y: 64, z: 0.5 }, 5, DEFS["ut:shinkansen_front"]), east = spawnSpot(land, { x: 0.5, y: 66, z: 0.5 }, -91, DEFS["ut:city_car"]);
  check("a vehicle comes out before the player, on the ground, heading away", south.z >= 9 && south.x === 0 && south.yawSteps === 0 && east.x >= 4 && east.z === 0 && east.y === 64 && east.yawSteps === 1, JSON.stringify([south, east]));
  check("a ferry only on water", spawnSpot(land, { x: 0, y: 64, z: 0 }, 0, DEFS["ut:ferry"]) === undefined && spawnSpot(sea, { x: 0, y: 64, z: 0 }, 0, DEFS["ut:ferry"]).y === 63);
  const over = __dims["minecraft:overworld"], sounds = [];
  over.playSound = (id) => sounds.push(id);
  const keys = { y: 0, look: 0, sneak: false, jump: false }, said = [];
  const me = { id: "d1", name: "D", dimension: over, location: { x: 500.5, y: 64, z: 500.5 }, said, teleport(at) { this.location = at; }, sendMessage(m) { said.push(m); },
    getRotation: () => ({ x: 0, y: keys.look }), onScreenDisplay: { setActionBar(t) { me.bar = t; } },
    inputInfo: { getMovementVector: () => ({ x: 0, y: keys.y }), getButtonState: (b) => (keys[b.toLowerCase()] ? "Pressed" : "Released") } };
  __players.length = 0;
  __players.push(me);
  const before = JSON.stringify([...over.blocks].sort());
  const car = spawnVehicle("ut:city_car", { x: 500, y: 64, z: 500 }, over);
  car.riders.d1 = 0;
  const go = (n) => { for (let i = 0; i < n; i++) tick(); };
  go(20);
  check("it stands until the keys are used", car.position.z === 500 && car.speed === 0);
  keys.y = 1;
  go(80);
  const far = car.position.z;
  check("forward drives it", far > 505 && /km\/h/.test(me.bar) && Math.hypot(me.location.x - 500.5, me.location.z - far) < 3, `${far} ${me.bar} ${JSON.stringify(me.location)}`);
  keys.look = -90;
  go(40);
  check("it turns to where the driver looks", car.yawSteps === 1 && car.position.x > 502, `${car.yawSteps} ${car.position.x}`);
  keys.y = 0;
  go(200);
  const x = car.position.x;
  check("letting go stops it", car.speed === 0 && car.throttle === 0);
  keys.y = -1;
  go(6);
  check("the brake holds first", car.speed === 0);
  go(100);
  check("then it backs up", car.position.x < x - 3 && car.speed >= -3.7 && me.bar.startsWith("バック"), `${x} ${car.position.x} ${car.speed} ${me.bar}`);
  keys.y = 0;
  go(100);
  const side = car.position.z;
  for (let y = 64; y <= 69; y++) for (let z = side - 9; z <= side + 9; z++) over.put(Math.floor(car.position.x) + 8, y, z, "minecraft:stone");
  const wall = Math.floor(car.position.x) + 8;
  keys.y = 1;
  go(400);
  check("a wall stops it, and it is not lifted over", car.position.y === 64 && car.position.x < wall, `${car.position.x} ${car.position.y} ${wall}`);
  keys.y = -1;
  const at = car.position.x;
  go(120);
  check("and it gets away again", car.position.x < at - 2, `${at} ${car.position.x}`);
  keys.y = 0;
  keys.sneak = true;
  go(5);
  keys.sneak = false;
  go(2);
  check("sneaking sounds the horn, once", sounds.length === 1, sounds.join());
  car.locked = true;
  go(60);
  keys.y = 1;
  const stood = car.position.x;
  me.getComponent = () => undefined;
  go(60);
  check("a locked car needs its key", car.position.x === stood);
  keys.y = 0;
  for (let y = 64; y <= 69; y++) for (let z = side - 9; z <= side + 9; z++) over.put(wall, y, z, "minecraft:air");
  removeVehicle(car);
  // Getting in and out with a tap.
  me.isSneaking = false;
  me.location = { x: 520.5, y: 64, z: 497.5 };
  const bus = spawnVehicle("ut:city_bus", { x: 520, y: 64, z: 500 }, over);
  const cell = cellsOf(bus).find((c) => !bus.hidden.includes(c[5]));
  const tap = (location, first = true, item) => { const ev = { player: me, block: { location }, isFirstEvent: first, itemStack: item && { typeId: item }, cancel: false }; __events.interact(ev); return ev.cancel; };
  const part = { x: cell[1], y: cell[2], z: cell[3] };
  check("a tap elsewhere is a tap", !tap({ x: 530, y: 63, z: 530 }) && !tap(part, true, "minecraft:stick") && bus.riders.d1 === undefined);
  check("a tap on a vehicle gets in", tap(part) && bus.riders.d1 === 0 && tap(part, false) && bus.riders.d1 === 0);
  keys.y = 1;
  go(60);
  const now = cellsOf(bus).find((c) => !bus.hidden.includes(c[5])), there = { x: now[1], y: now[2], z: now[3] };
  check("not out while it moves", bus.speed > 1 && tap(there) && bus.riders.d1 === 0 && me.bar.includes("止まって"));
  keys.y = 0;
  go(200);
  const last = cellsOf(bus).find((c) => !bus.hidden.includes(c[5]));
  check("and out when it stands, beside it", tap({ x: last[1], y: last[2], z: last[3] }) && bus.riders.d1 === undefined && over.typeAt(Math.floor(me.location.x), 64, Math.floor(me.location.z)) === "minecraft:air" &&
    Math.hypot(me.location.x - bus.position.x, me.location.z - bus.position.z) < 5, JSON.stringify([me.location, bus.position]));
  const ev = { player: me, block: { location: { x: last[1], y: last[2], z: last[3] } }, cancel: false };
  __events.breaking(ev);
  check("nobody breaks a piece out of it", ev.cancel && !((e) => (__events.breaking(e), e.cancel))({ player: me, block: { location: { x: 530, y: 63, z: 530 } }, cancel: false }));
  removeVehicle(bus);
  const heli = spawnVehicle("ut:helicopter", { x: 540, y: 64, z: 500 }, over);
  heli.riders.d1 = 0;
  keys.jump = true;
  go(60);
  check("jumping climbs", heli.position.y > 70, `${heli.position.y}`);
  keys.jump = false;
  keys.sneak = true;
  go(200);
  check("sneaking comes down, without a horn", heli.position.y < 70 && sounds.length === 1, `${heli.position.y}`);
  removeVehicle(heli);
  delete me.inputInfo;
  const old = spawnVehicle("ut:city_car", { x: 500, y: 64, z: 500 }, over);
  old.riders.d1 = 0;
  go(5);
  removeVehicle(old);
  check("the ground is as before", JSON.stringify([...over.blocks].sort()) === before);
}

console.log(failures === 0 ? "\nALL CHECKS PASSED" : `\n${failures} CHECK(S) FAILED`);
process.exit(failures === 0 ? 0 : 1);
