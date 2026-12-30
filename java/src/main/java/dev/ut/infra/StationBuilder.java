package dev.ut.infra;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

/**
 * Builds real block station structures (platform, roof, benches, station
 * name sign) for a stop, and removes them again. This replaces the
 * session-9 verification scaffolding (a flat /fill slab) with an actual
 * MOD feature: the layout is a pure function of (route geometry, station,
 * anchor), computed from the same local frame as the signals and boards.
 *
 * Placement rules, chosen so building never wrecks the surroundings:
 * - The platform surface layer is always written (it is the one layer
 *   that defines the platform), one block above the previous ground
 *   surface on flat land: its top face is floor(anchor.y) + 1, which is
 *   level with the train's step plate (vehicle origin + 0.47).
 * - Everything else (skirt under the surface, roof, pillars, benches,
 *   sign) is only written into air, so existing blocks are left alone.
 * - The plan is deterministic, so building twice changes nothing the
 *   second time (idempotent), and clearing removes exactly the blocks
 *   that still match the plan — blocks a player changed are kept.
 *
 * Blocks are placed through the normal block API. No entity of any kind
 * is created; the platform doors that go with these platforms are pure
 * rendered panels (see InfraRenderer), driven by InfraManager.
 */
public final class StationBuilder {
    /** Platform half-length along the route (m). Covers a 20 m car. */
    public static final double HALF_LENGTH = 13.0;
    /** Platform lateral extent from the track centre line (m). */
    public static final double LAT_MIN = 1.65;
    public static final double LAT_MAX = 5.45;
    /** Columns closer than this to the track get the yellow safety band. */
    private static final double EDGE_BAND = 2.45;
    /** Polyline extension past the route ends, for terminus platforms. */
    private static final double EXT = HALF_LENGTH + 3.0;
    /**
     * Doorway centres along a commuter train car (L = 20 m), mirroring
     * VehicleRenderer.doorwayCenters: -L/2 + (i + 0.5) * (L / 4).
     */
    public static final double[] DOOR_OFFSETS = {-7.5, -2.5, 2.5, 7.5};
    /** Lateral position of the platform-door line (just off the train side). */
    public static final double DOOR_LATERAL = 1.58;

    private StationBuilder() {
    }

    public record Result(int placed, int cells, boolean signTextSet) {
    }

    /** One planned block: the state to write, and whether air-only. */
    private record Cell(BlockState state, boolean airOnly) {
    }

    private record Plan(Map<BlockPos, Cell> cells, BlockPos signPos) {
    }

    /** World Y of the platform top face at a stop. */
    public static double platformTopY(Vec3 anchor, Station stop) {
        return surfaceY(anchor, stop) + 1.0;
    }

    /** The block layer of the platform surface: the one the train's step plate is level with. */
    private static int surfaceY(Vec3 anchor, Station stop) {
        return (int) Math.floor(anchor.y + stop.position().y - 64.0 + 1e-6);
    }

    private static Vec3 toWorld(Vec3 anchor, double x, double z) {
        return new Vec3(anchor.x + x, 0, anchor.z + z);
    }

    // ------------------------------------------------------------------
    // Extended route geometry (local frame; arc measured from route start,
    // with the polyline extended past both ends so terminus stations get
    // a full platform under the whole car).
    // ------------------------------------------------------------------

    private static final class Geom {
        final Vec3[] pts;
        final double[] cum;
        final double length;

        Geom(RouteNetwork route) {
            List<Vec3> base = route.points();
            int n = base.size();
            if (route.ring()) {
                // Before its beginning lies its end, and after its end its beginning.
                List<Vec3> round = new java.util.ArrayList<>();
                double len = route.length(), at = 0;
                round.add(route.positionAt(len - EXT));
                for (int i = 1; i < n; i++) if ((at += base.get(i).distanceTo(base.get(i - 1))) > len - EXT + 0.01 && i < n - 1) round.add(base.get(i));
                round.addAll(base);
                at = 0;
                for (int i = 1; i < n && (at += base.get(i).distanceTo(base.get(i - 1))) < EXT - 0.01; i++) round.add(base.get(i));
                round.add(route.positionAt(EXT));
                pts = round.toArray(Vec3[]::new);
                cum = new double[pts.length];
                for (int i = 1; i < pts.length; i++) cum[i] = cum[i - 1] + pts[i].distanceTo(pts[i - 1]);
                length = cum[cum.length - 1];
                return;
            }
            pts = new Vec3[n + 2];
            Vec3 d0 = base.get(1).subtract(base.get(0));
            Vec3 dN = base.get(n - 1).subtract(base.get(n - 2));
            double l0 = Math.hypot(d0.x, d0.z);
            double lN = Math.hypot(dN.x, dN.z);
            d0 = new Vec3(d0.x / l0, 0, d0.z / l0);
            dN = new Vec3(dN.x / lN, 0, dN.z / lN);
            pts[0] = base.get(0).subtract(d0.scale(EXT));
            for (int i = 0; i < n; i++) pts[i + 1] = base.get(i);
            pts[n + 1] = base.get(n - 1).add(dN.scale(EXT));
            cum = new double[pts.length];
            double acc = 0;
            for (int i = 1; i < pts.length; i++) {
                acc += pts[i].distanceTo(pts[i - 1]);
                cum[i] = acc;
            }
            length = acc;
        }

        private int segmentAt(double s) {
            for (int i = 0; i < cum.length - 1; i++) {
                if (s <= cum[i + 1]) return i;
            }
            return cum.length - 2;
        }

        /** Local position at extended arc s (route arc + EXT). */
        Vec3 posAt(double sExt) {
            sExt = Math.max(0, Math.min(length, sExt));
            int seg = segmentAt(sExt);
            double segLen = cum[seg + 1] - cum[seg];
            double t = segLen <= 0 ? 0 : (sExt - cum[seg]) / segLen;
            return pts[seg].lerp(pts[seg + 1], t);
        }

        /** Unit direction of travel at extended arc s. */
        Vec3 dirAt(double sExt) {
            int seg = segmentAt(Math.max(0, Math.min(length, sExt)));
            Vec3 d = pts[seg + 1].subtract(pts[seg]);
            double len = Math.hypot(d.x, d.z);
            return len <= 0 ? new Vec3(0, 0, 1) : new Vec3(d.x / len, 0, d.z / len);
        }

        /** Platform-side unit vector at extended arc s (same convention as InfraManager). */
        Vec3 sideAt(double sExt) {
            Vec3 d = dirAt(sExt);
            return new Vec3(d.z, 0, -d.x);
        }

        /**
         * Project a local (x, z) onto the extended polyline.
         * Returns {extended arc, signed lateral} where positive lateral
         * is the platform side.
         */
        double[] project(double lx, double lz) {
            double bestS = 0;
            double bestLat = 0;
            double bestDistSq = Double.MAX_VALUE;
            for (int i = 0; i < pts.length - 1; i++) {
                Vec3 a = pts[i], b = pts[i + 1];
                double abx = b.x - a.x, abz = b.z - a.z;
                double lenSq = abx * abx + abz * abz;
                double t = lenSq <= 0 ? 0 : Math.max(0, Math.min(1,
                        ((lx - a.x) * abx + (lz - a.z) * abz) / lenSq));
                double px = a.x + abx * t, pz = a.z + abz * t;
                double dx = lx - px, dz = lz - pz;
                double distSq = dx * dx + dz * dz;
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestS = cum[i] + Math.sqrt(lenSq) * t;
                    double segLen = Math.sqrt(lenSq);
                    double sx = segLen <= 0 ? 0 : abz / segLen;
                    double sz = segLen <= 0 ? 0 : -abx / segLen;
                    bestLat = dx * sx + dz * sz;
                }
            }
            return new double[]{bestS, bestLat};
        }
    }

    /** World spot of one platform door: position (base at platform top) + facing yaw. */
    public record DoorSpot(Vec3 pos, float yaw) {
    }

    /**
     * Platform-door spot for a doorway at route arc {@code arc} (may lie
     * past a terminus; the extended geometry covers it). The yaw makes
     * the renderer's local +Z the direction of travel and +X the
     * platform side, like the signals and boards.
     */
    public static DoorSpot doorSpot(Vec3 anchor, RouteNetwork route, Station stop, double arc) {
        Geom g = new Geom(route);
        double sExt = arc + EXT;
        Vec3 centre = g.posAt(sExt);
        Vec3 side = g.sideAt(sExt);
        Vec3 local = centre.add(side.scale(DOOR_LATERAL));
        Vec3 world = toWorld(anchor, local.x, local.z);
        Vec3 dir = g.dirAt(sExt);
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        return new DoorSpot(new Vec3(world.x, platformTopY(anchor, stop), world.z), yaw);
    }

    // ------------------------------------------------------------------
    // Plan
    // ------------------------------------------------------------------

    private static Plan plan(Vec3 anchor, RouteNetwork route, Station stop) {
        Geom g = new Geom(route);
        double sSt = stop.arcM() + EXT;
        int surfY = surfaceY(anchor, stop);
        Map<BlockPos, Cell> cells = new LinkedHashMap<>();

        // Bounding box (world block columns) of the platform rectangle.
        double minWx = Double.MAX_VALUE, maxWx = -Double.MAX_VALUE;
        double minWz = Double.MAX_VALUE, maxWz = -Double.MAX_VALUE;
        for (double ds : new double[]{-HALF_LENGTH - 1, HALF_LENGTH + 1}) {
            for (double lat : new double[]{LAT_MIN - 1, LAT_MAX + 1}) {
                Vec3 c = g.posAt(sSt + ds).add(g.sideAt(sSt + ds).scale(lat));
                Vec3 w = toWorld(anchor, c.x, c.z);
                minWx = Math.min(minWx, w.x);
                maxWx = Math.max(maxWx, w.x);
                minWz = Math.min(minWz, w.z);
                maxWz = Math.max(maxWz, w.z);
            }
        }
        int bx0 = (int) Math.floor(minWx) - 1, bx1 = (int) Math.floor(maxWx) + 1;
        int bz0 = (int) Math.floor(minWz) - 1, bz1 = (int) Math.floor(maxWz) + 1;

        BlockState surfaceEdge = Blocks.CONCRETE.yellow().defaultBlockState();
        BlockState surfaceMain = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState roofSlab = Blocks.STONE_BRICK_SLAB.defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.BOTTOM);

        for (int bx = bx0; bx <= bx1; bx++) {
            for (int bz = bz0; bz <= bz1; bz++) {
                double lx = bx + 0.5 - anchor.x;
                double lz = bz + 0.5 - anchor.z;
                double[] pr = g.project(lx, lz);
                double s = sSt + route.apart(sSt, pr[0]), lat = pr[1];
                if (s < sSt - HALF_LENGTH || s > sSt + HALF_LENGTH) continue;
                if (lat < LAT_MIN || lat > LAT_MAX) continue;
                // Platform surface (the defining layer: always written).
                cells.put(new BlockPos(bx, surfY, bz),
                        new Cell(lat < EDGE_BAND ? surfaceEdge : surfaceMain, false));
                // Skirt below the surface so the platform never floats.
                for (int dy = 1; dy <= 2; dy++) {
                    cells.put(new BlockPos(bx, surfY - dy, bz),
                            new Cell(surfaceMain, true));
                }
                // Roof slab.
                if (lat >= 1.85 && lat <= 5.35 && Math.abs(s - sSt) <= 12.0) {
                    cells.put(new BlockPos(bx, surfY + 4, bz), new Cell(roofSlab, true));
                }
                // Roof pillars near the back edge.
                if (lat >= 4.7) {
                    for (double off : new double[]{-11, 0, 11}) {
                        if (Math.abs(s - (sSt + off)) <= 0.85) {
                            for (int dy = 1; dy <= 3; dy++) {
                                cells.put(new BlockPos(bx, surfY + dy, bz),
                                        new Cell(surfaceMain, true));
                            }
                        }
                    }
                }
            }
        }

        // Benches: two oak-stair seats facing the track.
        for (double off : new double[]{-6, 6}) {
            for (double along : new double[]{-0.55, 0.55}) {
                double s = sSt + off + along;
                Vec3 c = g.posAt(s).add(g.sideAt(s).scale(4.3));
                Vec3 w = toWorld(anchor, c.x, c.z);
                BlockPos pos = new BlockPos(
                        (int) Math.floor(w.x), surfY + 1, (int) Math.floor(w.z));
                cells.put(pos, new Cell(Blocks.OAK_STAIRS.defaultBlockState()
                        .setValue(StairBlock.FACING, facingTowardTrack(g.sideAt(s))), true));
            }
        }

        // Station name sign near the departure board (board is at +7 m).
        double sSign = sSt + 8.0;
        Vec3 sc = g.posAt(sSign).add(g.sideAt(sSign).scale(3.1));
        Vec3 sw = toWorld(anchor, sc.x, sc.z);
        BlockPos signPos = new BlockPos(
                (int) Math.floor(sw.x), surfY + 1, (int) Math.floor(sw.z));
        Vec3 f = g.sideAt(sSign).scale(-1); // front faces the track
        double yawDeg = Math.toDegrees(Math.atan2(-f.x, f.z));
        int rotation = ((int) Math.round(yawDeg / 22.5)) & 15;
        cells.put(signPos, new Cell(Blocks.OAK_SIGN.defaultBlockState()
                .setValue(StandingSignBlock.ROTATION, rotation), true));

        return new Plan(cells, signPos);
    }

    /** Horizontal direction pointing from the platform toward the track. */
    private static Direction facingTowardTrack(Vec3 side) {
        double tx = -side.x, tz = -side.z;
        if (Math.abs(tx) > Math.abs(tz)) {
            return tx > 0 ? Direction.EAST : Direction.WEST;
        }
        return tz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    // ------------------------------------------------------------------
    // Build / clear
    // ------------------------------------------------------------------

    public static Result build(ServerLevel world, Vec3 anchor,
                               RouteNetwork route, Station stop) {
        return build(world, anchor, route, stop, pos -> false);
    }

    /** @param tracks where trains of other tracks come by: the platform leaves those places free */
    public static Result build(ServerLevel world, Vec3 anchor,
                               RouteNetwork route, Station stop, java.util.function.Predicate<BlockPos> tracks) {
        Plan plan = plan(anchor, route, stop);
        int placed = 0;
        for (Map.Entry<BlockPos, Cell> e : plan.cells().entrySet()) {
            if (tracks.test(e.getKey())) continue;
            BlockState cur = world.getBlockState(e.getKey());
            if (cur.equals(e.getValue().state())) continue;
            if (e.getValue().airOnly() && !cur.isAir()) continue;
            world.setBlock(e.getKey(), e.getValue().state(), Block.UPDATE_ALL);
            placed++;
        }
        boolean signOk = setSignText(world, plan.signPos(), stop);
        return new Result(placed, plan.cells().size(), signOk);
    }

    /** Write the station name onto the built sign, if it is in place. */
    private static boolean setSignText(ServerLevel world, BlockPos pos, Station stop) {
        if (!world.getBlockState(pos).is(Blocks.OAK_SIGN)) return false;
        if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) return false;
        String shortName = stop.name().replace(" Station", "");
        boolean japanese = !stop.name().endsWith(" Station");
        sign.updateText(text -> text.asMutable()
                .setLine(japanese ? 1 : 0, Component.literal(shortName))
                .setLine(japanese ? 0 : 1, Component.literal(japanese ? "" : "Station"))
                .asImmutable(), SignTextSlot.FRONT);
        sign.setChanged();
        world.getChunkSource().blockChanged(pos);
        return true;
    }

    public static int clear(ServerLevel world, Vec3 anchor,
                            RouteNetwork route, Station stop) {
        return clear(world, anchor, route, stop, pos -> true);
    }

    /** Takes away what was built at some of the places of a station. */
    public static int clear(ServerLevel world, Vec3 anchor,
                            RouteNetwork route, Station stop, java.util.function.Predicate<BlockPos> where) {
        Plan plan = plan(anchor, route, stop);
        int removed = 0;
        BlockState air = Blocks.AIR.defaultBlockState();
        // From the top down: a sign whose platform goes first falls off as an item.
        List<Map.Entry<BlockPos, Cell>> cells = new java.util.ArrayList<>(plan.cells().entrySet());
        cells.sort(java.util.Comparator.comparingInt(e -> -e.getKey().getY()));
        for (Map.Entry<BlockPos, Cell> e : cells) {
            if (where.test(e.getKey()) && world.getBlockState(e.getKey()).equals(e.getValue().state())) {
                world.setBlock(e.getKey(), air, Block.UPDATE_ALL);
                removed++;
            }
        }
        return removed;
    }
}
