package dev.ut.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.ut.client.ClientInfraStore;
import dev.ut.network.InfraSyncPayload;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** Draws level crossings, with barriers, red lamps and bell, and traffic lights. */
public final class RoadsideRenderer {
    private static final int YELLOW = 0xF2C230, BLACK = 0x1B1D20, POST = 0x8F969C, RED = 0xFF3B30, DARK_RED = 0x4A1512;
    /** How far each barrier is down: 0 up, 1 down. */
    private static final Map<String, Float> DOWN = new HashMap<>();
    private static long lastNanos;

    private RoadsideRenderer() {
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(RoadsideRenderer::render);
        ClientTickEvents.END_CLIENT_TICK.register(RoadsideRenderer::ring);
    }

    /** The bell: two notes in turn, as long as a crossing near the player is closed. */
    private static void ring(Minecraft client) {
        ClientLevel level = client.level;
        if (level == null || level.dimension() != net.minecraft.world.level.Level.OVERWORLD || client.player == null || client.isPaused() || level.getGameTime() % 9 != 0) return;
        InfraSyncPayload.CrossingEntry nearest = null;
        double best = 48;
        for (InfraSyncPayload.CrossingEntry c : ClientInfraStore.INSTANCE.crossings()) {
            double d = client.player.position().distanceTo(new Vec3(c.x(), c.y(), c.z()));
            if (c.closed() && d < best) {
                best = d;
                nearest = c;
            }
        }
        if (nearest == null) return;
        level.playLocalSound(nearest.x(), nearest.y() + 3, nearest.z(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS,
                1.6f, level.getGameTime() / 9 % 2 == 0 ? 0.84f : 0.71f, false);
    }

    private static void render(LevelSubmitContext context) {
        var crossings = ClientInfraStore.INSTANCE.crossings();
        var lights = ClientInfraStore.INSTANCE.lights();
        ClientLevel level = Minecraft.getInstance().level;
        PoseStack matrices = context.poseStack();
        if (crossings.isEmpty() && lights.isEmpty() || level == null || level.dimension() != net.minecraft.world.level.Level.OVERWORLD || matrices == null) return;
        Vec3 cam = context.levelState().cameraRenderState.pos;
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0 : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        boolean left = now / 450_000_000L % 2 == 0;
        for (InfraSyncPayload.CrossingEntry c : crossings) {
            Vec3 at = new Vec3(c.x(), c.y(), c.z());
            String key = c.x() + "," + c.y() + "," + c.z();
            float down = DOWN.getOrDefault(key, c.closed() ? 1f : 0f);
            down = c.closed() ? Math.min(1, down + dt / 2.6f) : Math.max(0, down - dt / 1.8f);
            DOWN.put(key, down);
            if (cam.distanceTo(at) > 200) continue;
            int light = light(level, at);
            // Across the track, on both sides; +Z is the way the road runs.
            for (int side = 0; side < 2; side++) {
                matrices.pushPose();
                matrices.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
                matrices.rotate(Axis.YP.rotationDegrees(-c.yaw() + 90 + side * 180));
                boolean first = side == 0;
                context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.entityCutoutCull(TrackRenderer.TEXTURE), (pose, buffer) -> {
                    if (first) deck(buffer, pose, light);
                    mast(buffer, pose, light, c.closed(), left);
                });
                // The barrier turns about its foot beside the road.
                matrices.translate(3.3, 1.0, 3.4);
                matrices.rotate(Axis.ZP.rotationDegrees(-82 * (1 - down)));
                context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.entityCutoutCull(TrackRenderer.TEXTURE),
                        (pose, buffer) -> barrier(buffer, pose, light));
                matrices.popPose();
            }
        }
        if (DOWN.size() > crossings.size() + 64) DOWN.clear();
        for (InfraSyncPayload.LightEntry l : lights) {
            Vec3 at = new Vec3(l.x(), l.y(), l.z());
            if (cam.distanceTo(at) > 220) continue;
            int light = light(level, at);
            matrices.pushPose();
            matrices.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
            matrices.rotate(Axis.YP.rotationDegrees(-l.yaw()));
            context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.entityCutoutCull(TrackRenderer.TEXTURE),
                    (pose, buffer) -> trafficLight(buffer, pose, light, l.aspect()));
            matrices.popPose();
        }
    }

    private static int light(ClientLevel level, Vec3 at) {
        BlockPos pos = BlockPos.containing(at.x, at.y + 1.5, at.z);
        return level.getBrightness(LightLayer.BLOCK, pos) * 16 << 8 | level.getBrightness(LightLayer.SKY, pos) * 16;
    }

    /** Boards between and beside the rails, level with the road. */
    private static void deck(VertexConsumer b, PoseStack.Pose p, int light) {
        for (double z : new double[]{0, -1.55, 1.55}) box(b, p, 0, 0.09, z, 6.0, 0.17, z == 0 ? 1.28 : 1.5, 0x55585C, light, false);
        for (double z : new double[]{-2.42, 2.42}) box(b, p, 0, 0.12, z, 6.0, 0.06, 0.16, 0xE6E6E0, light, false);
    }

    private static void mast(VertexConsumer b, PoseStack.Pose p, int light, boolean closed, boolean left) {
        double x = 3.3, z = 3.4;
        box(b, p, x, 0.12, z, 0.5, 0.24, 0.5, 0x6B7075, light, false);
        for (int i = 0; i < 7; i++) box(b, p, x, 0.45 + i * 0.45, z, 0.16, 0.45, 0.16, i % 2 == 0 ? YELLOW : BLACK, light, false);
        // The cross at the top, in black and yellow.
        for (int s = -1; s <= 1; s += 2) {
            for (int i = -3; i <= 3; i++) {
                box(b, p, x + i * 0.17, 3.5 + s * i * 0.17, z + 0.1 + s * 0.012, 0.19, 0.19, 0.03, (i & 1) == 0 ? YELLOW : BLACK, light, false);
            }
        }
        // Two lamps that blink in turn, seen from both ways.
        box(b, p, x, 2.75, z, 1.0, 0.1, 0.1, BLACK, light, false);
        for (int s = -1; s <= 1; s += 2) {
            boolean on = closed && (s < 0) == left;
            box(b, p, x + s * 0.4, 2.75, z, 0.4, 0.4, 0.16, BLACK, light, false);
            box(b, p, x + s * 0.4, 2.75, z, 0.26, 0.26, 0.24, on ? RED : DARK_RED, light, on);
        }
        box(b, p, x, 1.0, z - 0.3, 0.42, 0.9, 0.4, 0xD9A928, light, false);
    }

    private static void barrier(VertexConsumer b, PoseStack.Pose p, int light) {
        for (int i = 0; i < 12; i++) box(b, p, -0.3 - i * 0.5, 0, 0, 0.5, 0.1, 0.07, i % 2 == 0 ? YELLOW : BLACK, light, false);
        box(b, p, 0.45, 0, 0, 0.7, 0.26, 0.22, BLACK, light, false);
    }

    /** A pole with an arm over the road and three lamps side by side: green, yellow, red. */
    private static void trafficLight(VertexConsumer b, PoseStack.Pose p, int light, int aspect) {
        box(b, p, 0, 2.7, 0, 0.18, 5.4, 0.18, POST, light, false);
        box(b, p, 0, 0.12, 0, 0.42, 0.24, 0.42, POST, light, false);
        box(b, p, 1.15, 5.25, 0, 2.4, 0.11, 0.11, POST, light, false);
        box(b, p, 1.55, 4.85, 0.02, 1.62, 0.56, 0.22, 0xDDE1E4, light, false);
        box(b, p, 1.55, 4.85, 0.12, 1.54, 0.48, 0.06, 0x23272B, light, false);
        int[] on = {0x24E6B4, 0xFFC533, 0xFF3B30}, off = {0x123A33, 0x43360F, 0x431512};
        for (int i = 0; i < 3; i++) {
            double x = 1.05 + i * 0.5;
            boolean lit = i == aspect;
            box(b, p, x, 4.85, 0.16, 0.36, 0.36, 0.05, lit ? on[i] : off[i], light, lit);
            box(b, p, x, 5.06, 0.26, 0.4, 0.04, 0.24, 0x23272B, light, false);
        }
    }

    private static void box(VertexConsumer b, PoseStack.Pose p, double x, double y, double z, double w, double h, double d,
                            int rgb, int light, boolean shines) {
        float x0 = (float) (x - w / 2), x1 = (float) (x + w / 2), y0 = (float) (y - h / 2), y1 = (float) (y + h / 2),
                z0 = (float) (z - d / 2), z1 = (float) (z + d / 2);
        face(b, p, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, rgb, shines ? 1 : 0.87f, light, shines);
        face(b, p, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, rgb, shines ? 1 : 0.87f, light, shines);
        face(b, p, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, rgb, shines ? 1 : 0.76f, light, shines);
        face(b, p, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, rgb, shines ? 1 : 0.76f, light, shines);
        face(b, p, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, rgb, 1, light, shines);
        face(b, p, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, rgb, shines ? 1 : 0.55f, light, shines);
    }

    private static void face(VertexConsumer b, PoseStack.Pose p, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, int rgb, float shade, int light, boolean shines) {
        float r = (rgb >> 16 & 255) / 255f * shade, g = (rgb >> 8 & 255) / 255f * shade, l = (rgb & 255) / 255f * shade;
        int block = shines ? 240 : light >> 8, sky = shines ? 240 : light & 255;
        float[] c = {ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz};
        for (int k = 0; k < 12; k += 3) {
            b.addVertex(p, c[k], c[k + 1], c[k + 2]).setColor(r, g, l, 1f).setUv(0.56f, 0.43f).setUv1(0, 10)
                    .setUv2(block, sky).setNormal(p, 0f, 1f, 0f);
        }
    }
}
