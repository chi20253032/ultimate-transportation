package dev.ut.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ut.client.ClientTracks;
import dev.ut.network.TracksPayload;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the rails: ballast, sleepers, two steel rails and the overhead wire, and a viaduct where the track runs
 * above the ground. Everything comes from the synced points; no blocks and no entities. Tracks are cut into pieces
 * whose shapes are worked out once, and only pieces in view are drawn.
 */
public final class TrackRenderer {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("ultimate_transportation", "textures/entity/track.png");
    /** Points in a piece; they are about 2 m apart. */
    private static final int PIECE = 12;
    private static final double GAUGE = 0.72;
    /** Height (m) of the rails' top above the ground, where the wheels stand (see InfraManager.RAIL_M). */
    private static final double TOP = 0.25;
    private static final double WIRE = 5.05;

    // Regions of the texture: u0, v0, u1, v1.
    private static final float[] GRAVEL = {0f, 0f, 0.5f, 0.5f}, CONCRETE = {0.5f, 0f, 1f, 0.125f}, WOOD = {0.5f, 0.125f, 1f, 0.25f},
            RAIL_SIDE = {0.5f, 0.25f, 1f, 0.3125f}, RAIL_TOP = {0.5f, 0.3125f, 1f, 0.375f}, WHITE = {0.52f, 0.39f, 0.6f, 0.48f},
            STEEL = {0.64f, 0.39f, 0.98f, 0.48f}, DECK = {0f, 0.5f, 0.5f, 1f};

    /** Four corners, texture and colour of every face: 12 + 4 + 1 numbers each, from the piece's middle. */
    private static final class Faces {
        static final int SIZE = 17;
        float[] data = new float[SIZE * 64];
        int n;

        void add(double[] a, double[] b, double[] c, double[] d, float[] uv, int rgb) {
            if ((n + 1) * SIZE > data.length) data = java.util.Arrays.copyOf(data, data.length * 2);
            int at = n++ * SIZE;
            for (double[] p : new double[][]{a, b, c, d}) for (double v : p) data[at++] = (float) v;
            for (float v : uv) data[at++] = v;
            data[at] = Float.intBitsToFloat(rgb & 0xFFFFFF);
        }
    }

    private static final class Piece {
        final TracksPayload.Line line;
        final int from, to;
        final Vec3 middle;
        final AABB box;
        final boolean draft;
        final Faces ground = new Faces(), sleepers = new Faces();
        /** Wire, poles and viaduct; the latter wait until the ground below is known. */
        Faces above;
        int light;
        long lookedAt = -1000;

        Piece(TracksPayload.Line line, int from, int to) {
            this.line = line;
            this.from = from;
            this.to = to;
            draft = line.kind() == TracksPayload.DRAFT;
            double x0 = 1e9, y0 = 1e9, z0 = 1e9, x1 = -1e9, y1 = -1e9, z1 = -1e9;
            for (int i = from; i <= to; i++) {
                Vec3 p = line.at(i);
                x0 = Math.min(x0, p.x);
                y0 = Math.min(y0, p.y);
                z0 = Math.min(z0, p.z);
                x1 = Math.max(x1, p.x);
                y1 = Math.max(y1, p.y);
                z1 = Math.max(z1, p.z);
            }
            middle = new Vec3((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2);
            box = new AABB(x0 - 3, y0 - 40, z0 - 3, x1 + 3, y1 + 6, z1 + 3);
        }
    }

    private static List<Piece> pieces = List.of();
    private static int madeFor = -1;

    private TrackRenderer() {
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(TrackRenderer::render);
    }

    private static void render(LevelSubmitContext context) {
        if (madeFor != ClientTracks.version()) {
            madeFor = ClientTracks.version();
            rebuild();
        }
        ClientLevel level = Minecraft.getInstance().level;
        PoseStack matrices = context.poseStack();
        if (pieces.isEmpty() || level == null || matrices == null || !level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) return;
        var camera = context.levelState().cameraRenderState;
        Vec3 cam = camera.pos;
        double far = Math.min(384, Minecraft.getInstance().options.getEffectiveRenderDistance() * 16.0);
        RenderType solid = RenderTypes.entityCutoutCull(TEXTURE);
        for (Piece piece : pieces) {
            double distance = Math.sqrt(piece.box.distanceToSqr(cam));
            if (distance > far || camera.cullFrustum != null && !camera.cullFrustum.isVisible(piece.box)) continue;
            look(piece, level);
            matrices.pushPose();
            matrices.translate(piece.middle.x - cam.x, piece.middle.y - cam.y, piece.middle.z - cam.z);
            context.submitNodeCollector().submitCustomGeometry(matrices, solid, (pose, buffer) -> {
                draw(buffer, pose, piece.ground, piece.light);
                if (distance < 110) draw(buffer, pose, piece.sleepers, piece.light);
                if (piece.above != null && distance < 260) draw(buffer, pose, piece.above, piece.light);
            });
            matrices.popPose();
        }
    }

    private static void draw(VertexConsumer buffer, PoseStack.Pose pose, Faces faces, int light) {
        float[] d = faces.data;
        int block = light >> 8, sky = light & 255;
        for (int i = 0, at = 0; i < faces.n; i++, at += Faces.SIZE) {
            int rgb = Float.floatToRawIntBits(d[at + 16]);
            float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
            float u0 = d[at + 12], v0 = d[at + 13], u1 = d[at + 14], v1 = d[at + 15];
            for (int k = 0; k < 4; k++) {
                buffer.addVertex(pose, d[at + k * 3], d[at + k * 3 + 1], d[at + k * 3 + 2]).setColor(r, g, b, 1f)
                        .setUv(k == 0 || k == 3 ? u0 : u1, k < 2 ? v1 : v0).setUv1(0, 10).setUv2(block, sky).setNormal(pose, 0f, 1f, 0f);
            }
        }
    }

    /** Now and then: how light it is at the piece, and once its ground is loaded, whether it needs a viaduct. */
    private static void look(Piece piece, ClientLevel level) {
        long now = level.getGameTime();
        if (now - piece.lookedAt < 20 && now >= piece.lookedAt) return;
        piece.lookedAt = now;
        BlockPos at = BlockPos.containing(piece.middle.x, piece.line.at((piece.from + piece.to) / 2).y + 0.6, piece.middle.z);
        piece.light = piece.draft ? 240 << 8 | 240
                : level.getBrightness(LightLayer.BLOCK, at) * 16 << 8 | level.getBrightness(LightLayer.SKY, at) * 16;
        if (piece.above == null && level.hasChunkAt(at)) piece.above = above(piece, level);
    }

    private static void rebuild() {
        List<Piece> out = new ArrayList<>();
        for (TracksPayload.Line line : ClientTracks.lines()) {
            if (line.size() < 2) {
                Piece mark = new Piece(line, 0, 0);
                marks(mark);
                out.add(mark);
                continue;
            }
            for (int from = 0; from < line.size() - 1; from += PIECE) {
                Piece piece = new Piece(line, from, Math.min(line.size() - 1, from + PIECE));
                bed(piece);
                if (piece.draft) marks(piece);
                out.add(piece);
            }
        }
        pieces = out;
    }

    /** The way across the track at a point: a unit vector to the platform side. */
    private static double[] side(TracksPayload.Line line, int i) {
        int last = line.size() - 1;
        // Where a ring closes, its two ends have to meet without a gap.
        boolean ring = last > 2 && line.at(0).distanceToSqr(line.at(last)) < 1e-4;
        Vec3 a = line.at(i > 0 ? i - 1 : ring ? last - 1 : 0), b = line.at(i < last ? i + 1 : ring ? 1 : last);
        double dx = b.x - a.x, dz = b.z - a.z, l = Math.max(1e-6, Math.hypot(dx, dz));
        return new double[]{dz / l, -dx / l};
    }

    private static double[] at(Piece piece, Vec3 p, double[] side, double across, double up) {
        return new double[]{p.x + side[0] * across - piece.middle.x, p.y + up - piece.middle.y, p.z + side[1] * across - piece.middle.z};
    }

    private static int shade(int rgb, double by) {
        return (int) Math.min(255, (rgb >> 16 & 255) * by) << 16 | (int) Math.min(255, (rgb >> 8 & 255) * by) << 8 | (int) Math.min(255, (rgb & 255) * by);
    }

    private static final double TOP_FACE = 1.0, SIDE_FACE = 0.74, END_FACE = 0.62, UNDER = 0.5;

    /** A bar along the track between two points: its cross-section is a box or, with a wider foot, a bank. */
    private static void along(Piece piece, Faces out, int i, double from, double to, double footFrom, double footTo, double low, double high,
                              float[] top, float[] sides, int rgb, boolean under) {
        Vec3 p = piece.line.at(i), q = piece.line.at(i + 1);
        double[] s = side(piece.line, i), t = side(piece.line, i + 1);
        double[] a = at(piece, p, s, from, high), b = at(piece, p, s, to, high), c = at(piece, q, t, to, high), d = at(piece, q, t, from, high);
        double[] e = at(piece, p, s, footFrom, low), f = at(piece, p, s, footTo, low), g = at(piece, q, t, footTo, low), h = at(piece, q, t, footFrom, low);
        out.add(a, d, c, b, top, shade(rgb, TOP_FACE));
        out.add(e, h, d, a, sides, shade(rgb, SIDE_FACE));
        out.add(g, f, b, c, sides, shade(rgb, SIDE_FACE));
        if (under) out.add(f, g, h, e, sides, shade(rgb, UNDER));
    }

    /** A box standing square to the track. */
    private static void block(Piece piece, Faces out, Vec3 p, double[] s, double across, double up, double wide, double high, double deep, float[] uv, int rgb) {
        double[] f = {-s[1], s[0]};
        double[][] c = new double[8][];
        for (int k = 0; k < 8; k++) {
            double w = across + ((k & 1) == 0 ? -wide : wide) / 2, y = up + ((k & 2) == 0 ? -high : high) / 2, z = ((k & 4) == 0 ? -deep : deep) / 2;
            c[k] = new double[]{p.x + s[0] * w + f[0] * z - piece.middle.x, p.y + y - piece.middle.y, p.z + s[1] * w + f[1] * z - piece.middle.z};
        }
        out.add(c[2], c[3], c[7], c[6], uv, shade(rgb, TOP_FACE));
        out.add(c[4], c[5], c[1], c[0], uv, shade(rgb, UNDER));
        out.add(c[0], c[1], c[3], c[2], uv, shade(rgb, END_FACE));
        out.add(c[5], c[4], c[6], c[7], uv, shade(rgb, END_FACE));
        out.add(c[4], c[0], c[2], c[6], uv, shade(rgb, SIDE_FACE));
        out.add(c[1], c[5], c[7], c[3], uv, shade(rgb, SIDE_FACE));
    }

    /** Ballast, rails and sleepers. */
    private static void bed(Piece piece) {
        TracksPayload.Line line = piece.line;
        int ghost = piece.draft ? 0x8FE8FF : 0xFFFFFF;
        for (int i = piece.from; i < piece.to; i++) {
            along(piece, piece.ground, i, -1.45, 1.45, -1.95, 1.95, -0.3, 0.07, GRAVEL, GRAVEL, ghost, false);
            for (double x : new double[]{-GAUGE, GAUGE}) {
                along(piece, piece.ground, i, x - 0.05, x + 0.05, x - 0.05, x + 0.05, 0.1, TOP, RAIL_TOP, RAIL_SIDE, ghost, false);
            }
            Vec3 p = line.at(i), q = line.at(i + 1);
            int n = Math.max(1, (int) Math.round(p.distanceTo(q) / 0.67));
            for (int k = 0; k < n; k++) {
                block(piece, piece.sleepers, p.lerp(q, (k + 0.5) / n), side(line, i), 0, 0.08, 2.5, 0.12, 0.26,
                        line.kind() == TracksPayload.BUILT_IN ? WOOD : CONCRETE, ghost);
            }
        }
    }

    /** The points clicked so far, and the stations among them, while a line is being laid. */
    private static void marks(Piece piece) {
        for (TracksPayload.Stop stop : piece.line.stops()) {
            if (stop.point() < piece.from || stop.point() >= piece.to && stop.point() != piece.line.size() - 1 || stop.point() > piece.to) continue;
            Vec3 p = piece.line.at(stop.point());
            double[] s = piece.line.size() < 2 ? new double[]{1, 0} : side(piece.line, stop.point());
            block(piece, piece.ground, p, s, 0, 1.5, 0.14, 3.0, 0.14, WHITE, 0xFFFFFF);
            block(piece, piece.ground, p, s, 0, 2.8, 0.9, 0.5, 0.16, WHITE, 0xFFB52E);
        }
    }

    /** The points of other lines' tracks that come near a piece: at a fork nothing may stand in the other one's way. */
    private static List<Vec3> neighbours(Piece piece) {
        List<Vec3> out = new ArrayList<>();
        AABB box = new AABB(piece.box.minX - 3, piece.box.minY + 37, piece.box.minZ - 3, piece.box.maxX + 3, piece.box.maxY, piece.box.maxZ + 3);
        for (TracksPayload.Line line : ClientTracks.lines()) {
            if (line == piece.line || line.kind() == TracksPayload.DRAFT) continue;
            for (int i = 0; i < line.size(); i++) if (box.contains(line.at(i))) out.add(line.at(i));
        }
        return out;
    }

    /** Whether something beside the track, so far across it, would stand on none of these other tracks. */
    private static boolean clear(List<Vec3> others, Vec3 p, double[] s, double across) {
        double x = p.x + s[0] * across, z = p.z + s[1] * across;
        for (Vec3 o : others) if ((o.x - x) * (o.x - x) + (o.z - z) * (o.z - z) < 2.3 * 2.3) return false;
        return true;
    }

    private static Faces above(Piece piece, ClientLevel level) {
        Faces out = new Faces();
        TracksPayload.Line line = piece.line;
        if (piece.draft) return out;
        List<Vec3> others = neighbours(piece);
        int n = piece.to - piece.from;
        double[] free = new double[n + 1];
        for (int i = 0; i <= n; i++) {
            Vec3 p = line.at(piece.from + i);
            free[i] = p.y - level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(p.x), Mth.floor(p.z));
        }
        for (int i = piece.from; i < piece.to; i++) {
            double high = Math.max(free[i - piece.from], free[i + 1 - piece.from]);
            if (high > 0.8) {
                // A viaduct: a deck with low walls, and below it, now and then, a pier.
                along(piece, out, i, -2.15, 2.15, -1.7, 1.7, -0.95, -0.28, DECK, DECK, 0xFFFFFF, true);
                for (double x : new double[]{-2.08, 2.08}) if (clear(others, line.at(i), side(line, i), x) && clear(others, line.at(i + 1), side(line, i + 1), x)) along(piece, out, i, x - 0.09, x + 0.09, x - 0.09, x + 0.09, -0.28, 0.55, DECK, DECK, 0xF2F2F2, false);
            }
            if (i % 8 == 4 && free[i - piece.from] > 1.6) {
                double down = Math.min(60, free[i - piece.from]);
                double[] s = side(line, i);
                block(piece, out, line.at(i), s, 0, -1.2, 3.4, 0.5, 1.5, DECK, 0xF4F4F4);
                block(piece, out, line.at(i), s, 0, -1.45 - (down - 1.45) / 2, 1.7, down - 1.4, 1.1, DECK, 0xE8E8E8);
            }
            // Overhead line: a mast every 24 m on the side away from the platforms, the wire above the middle.
            wire(piece, out, i, WIRE, 0.03, 0x2E3136);
            wire(piece, out, i, WIRE + 0.75, 0.025, 0x3A3E45);
            if (i % 12 == 0) {
                double[] s = side(line, i);
                Vec3 p = line.at(i);
                // At a fork the mast changes sides, or its neighbours do without it.
                double way = clear(others, p, s, -2.55) ? 1 : clear(others, p, s, 2.55) ? -1 : 0;
                if (way == 0) continue;
                block(piece, out, p, s, -2.55 * way, (WIRE + 1.2) / 2 - 0.3, 0.2, WIRE + 1.8, 0.2, STEEL, 0xC9CED2);
                block(piece, out, p, s, -1.25 * way, WIRE + 0.75, 2.5, 0.09, 0.09, STEEL, 0xC9CED2);
                block(piece, out, p, s, -1.35 * way, WIRE + 0.3, 2.3, 0.06, 0.06, STEEL, 0xAEB4B8);
                block(piece, out, p, s, 0, WIRE + 0.4, 0.05, 0.75, 0.05, STEEL, 0x3A3E45);
                // A band in the line's colour, so that one sees whose track this is.
                block(piece, out, p, s, -2.55 * way, 1.9, 0.24, 0.35, 0.24, WHITE, line.color());
            }
        }
        return out;
    }

    private static void wire(Piece piece, Faces out, int i, double up, double thick, int rgb) {
        along(piece, out, i, -thick, thick, -thick, thick, up - thick, up + thick, WHITE, WHITE, rgb, true);
    }
}
