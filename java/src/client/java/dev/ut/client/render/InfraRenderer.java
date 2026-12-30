package dev.ut.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.ut.client.ClientInfraStore;
import dev.ut.network.InfraSyncPayload;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/**
 * Custom renderer for route infrastructure: trackside block signals,
 * station departure boards and platform doors, drawn from the synced
 * infrastructure snapshot. Geometry goes through the same debug-quads
 * pipeline as the vehicles and the board text through the render queue's
 * text command — no game objects of any kind are created for signals,
 * boards or platform doors.
 *
 * Local model space: +Z is the facing direction (toward approaching trains
 * for signals, toward the platform for boards), ground level is y=0.
 * For platform doors, +Z is the direction of travel along the platform
 * and +X points from the track toward the platform.
 */
public final class InfraRenderer {
    private static final int POST = 0x2A2D31;
    private static final int HEAD = 0x14161A;
    private static final int LAMP_OFF = 0x1E2126;
    private static final int PANEL = 0x10151C;
    private static final int BAND = 0x1D4E89;
    private static final int DOOR_FRAME = 0x2A2D31;
    private static final int DOOR_PANEL = 0xB9BEC6;
    private static final int DOOR_GLASS = 0x9FC4D8;
    private static final int[] ASPECT_RGB = {0x2BFF5E, 0xFFC44D, 0xFF3B30};
    private static final int FULL_BRIGHT = 15728880;

    /** Client-side smooth platform-door animation state (0 = closed, 1 = open). */
    private static final java.util.Map<String, Float> PD_ANIM = new java.util.HashMap<>();
    private static long pdLastNanos = 0;

    private InfraRenderer() {
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(InfraRenderer::render);
    }

    private static void render(LevelSubmitContext context) {
        List<InfraSyncPayload.SignalEntry> signals = ClientInfraStore.INSTANCE.signals();
        List<InfraSyncPayload.BoardEntry> boards = ClientInfraStore.INSTANCE.boards();
        List<InfraSyncPayload.PlatformDoorEntry> doors = ClientInfraStore.INSTANCE.platformDoors();
        if (signals.isEmpty() && boards.isEmpty() && doors.isEmpty()) return;
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null || level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        PoseStack matrices = context.poseStack();
        if (matrices == null) return;
        Vec3 cam = context.levelState().cameraRenderState.pos;
        if (cam == null) return;

        for (InfraSyncPayload.SignalEntry s : signals) {
            Vec3 pos = new Vec3(s.x(), s.y(), s.z());
            if (cam.distanceTo(pos) > 320) continue;
            matrices.pushPose();
            matrices.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
            matrices.rotate(Axis.YP.rotationDegrees(-s.yaw()));
            context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.debugQuads(),
                    (entry, buffer) -> drawSignal(buffer, entry, s.aspect()));
            matrices.popPose();
        }
        for (InfraSyncPayload.BoardEntry b : boards) {
            Vec3 pos = new Vec3(b.x(), b.y(), b.z());
            if (cam.distanceTo(pos) > 320) continue;
            matrices.pushPose();
            matrices.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
            matrices.rotate(Axis.YP.rotationDegrees(-b.yaw()));
            context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.debugQuads(),
                    (entry, buffer) -> drawBoard(buffer, entry));
            drawBoardText(context, matrices, b);
            matrices.popPose();
        }

        // Platform doors: advance the slide animation (same ~0.5 s travel
        // as the train doors) and draw one unit per synced doorway.
        long now = System.nanoTime();
        float dt = pdLastNanos == 0 ? 0.05f
                : Math.min(0.1f, (now - pdLastNanos) / 1_000_000_000f);
        pdLastNanos = now;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (InfraSyncPayload.PlatformDoorEntry d : doors) {
            Vec3 pos = new Vec3(d.x(), d.y(), d.z());
            if (cam.distanceTo(pos) > 320) continue;
            String key = Math.round(d.x() * 2) + "," + Math.round(d.y() * 2)
                    + "," + Math.round(d.z() * 2);
            seen.add(key);
            float target = d.open() ? 1f : 0f;
            float cur = PD_ANIM.getOrDefault(key, target);
            float step = dt * 2.0f;
            cur = cur < target ? Math.min(target, cur + step) : Math.max(target, cur - step);
            PD_ANIM.put(key, cur);
            final float open = cur;
            matrices.pushPose();
            matrices.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
            matrices.rotate(Axis.YP.rotationDegrees(-d.yaw()));
            context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.debugQuads(),
                    (entry, buffer) -> drawPlatformDoor(buffer, entry, open));
            matrices.popPose();
        }
        PD_ANIM.keySet().retainAll(seen);
    }

    /**
     * One platform-door unit: end posts, a header beam, fixed glass
     * pockets at both ends, and two sliding panels that part into the
     * pockets as {@code open} goes 0 -> 1. Local space: X across the
     * doorway (0 = door plane, +X toward the platform), Z along the
     * platform, Y up from the platform surface.
     */
    private static void drawPlatformDoor(VertexConsumer buffer, PoseStack.Pose entry, float open) {
        // End posts and header beam.
        box(buffer, entry, 0, 1.02, -1.44, 0.14, 2.04, 0.14, DOOR_FRAME);
        box(buffer, entry, 0, 1.02, 1.44, 0.14, 2.04, 0.14, DOOR_FRAME);
        box(buffer, entry, 0, 2.06, 0, 0.16, 0.18, 3.02, DOOR_FRAME);
        // Fixed glass pockets the sliding panels disappear behind.
        boxA(buffer, entry, 0, 0.98, -1.08, 0.05, 1.84, 0.66, DOOR_GLASS, 0.45f);
        boxA(buffer, entry, 0, 0.98, 1.08, 0.05, 1.84, 0.66, DOOR_GLASS, 0.45f);
        // Sliding panels with a window inset and a blue band, echoing the
        // train doors they align with.
        for (double s : new double[]{-1, 1}) {
            double cz = s * (0.36 + 0.70 * open);
            box(buffer, entry, 0, 0.98, cz, 0.07, 1.84, 0.72, DOOR_PANEL);
            boxA(buffer, entry, 0, 1.28, cz, 0.08, 1.05, 0.5, DOOR_GLASS, 0.5f);
            box(buffer, entry, 0, 0.32, cz, 0.085, 0.26, 0.72, BAND);
        }
    }

    private static void drawSignal(VertexConsumer buffer, PoseStack.Pose entry, int aspect) {
        box(buffer, entry, 0, 0.15, 0, 0.7, 0.3, 0.7, POST);
        box(buffer, entry, 0, 1.6, 0, 0.26, 2.9, 0.26, POST);
        box(buffer, entry, 0, 3.45, 0, 0.85, 1.7, 0.42, HEAD);
        // Three lamps, top to bottom: RED, YELLOW, GREEN. Only the active
        // aspect is lit (with a translucent glow box around it).
        double[] lampY = {3.95, 3.45, 2.95};
        int[] lampAspect = {2, 1, 0};
        for (int i = 0; i < 3; i++) {
            boolean lit = lampAspect[i] == aspect;
            int rgb = lit ? ASPECT_RGB[aspect] : LAMP_OFF;
            box(buffer, entry, 0, lampY[i], 0.24, 0.52, 0.52, 0.1, rgb);
            if (lit) {
                boxA(buffer, entry, 0, lampY[i], 0.3, 0.95, 0.95, 0.08, rgb, 0.30f);
            }
        }
    }

    private static void drawBoard(VertexConsumer buffer, PoseStack.Pose entry) {
        box(buffer, entry, -1.45, 1.15, -0.12, 0.18, 2.3, 0.18, POST);
        box(buffer, entry, 1.45, 1.15, -0.12, 0.18, 2.3, 0.18, POST);
        box(buffer, entry, 0, 2.85, 0, 3.5, 2.0, 0.14, PANEL);
        box(buffer, entry, 0, 3.58, 0.08, 3.5, 0.52, 0.03, BAND);
    }

    private static void drawBoardText(LevelSubmitContext context, PoseStack matrices,
                                      InfraSyncPayload.BoardEntry b) {
        Font textRenderer = Minecraft.getInstance().font;
        if (textRenderer == null) return;
        // Station name on the header band (centred, larger).
        textLine(context, matrices, textRenderer, b.stationName(),
                3.58, 0.10, 0.030f, 0xFFFFFFFF, true);
        // Board rows (left aligned). Up to 3 rows keep the original
        // layout; combined multi-line boards (line-name headers, one
        // section per line, transfer row) switch to a compact layout
        // that fits up to 7 rows on the panel. The last row (live
        // status, or transfer guidance on combined boards) is cyan.
        List<String> lines = b.lines();
        int n = lines.size();
        float scale;
        double top;
        double step;
        if (n <= 3) {
            scale = 0.019f;
            top = 3.08;
            step = 0.36;
        } else {
            scale = 0.0165f;
            top = 3.22;
            step = Math.min(0.22, (3.22 - 2.00) / Math.max(1, n - 1));
        }
        for (int i = 0; i < n; i++) {
            boolean status = i == n - 1;
            int color = status ? 0xFF7FE7FF : 0xFFFFC44D;
            textLine(context, matrices, textRenderer, lines.get(i),
                    top - i * step, 0.10, scale, color, false);
        }
    }

    /**
     * One line of world text on the board's front face. (worldY, worldZ) is
     * the line centre in board-local metres; the text matrix flips Y because
     * text space grows downward.
     */
    private static void textLine(LevelSubmitContext context, PoseStack matrices,
                                 Font textRenderer, String line,
                                 double worldY, double worldZ, float scale,
                                 int color, boolean centred) {
        matrices.pushPose();
        matrices.translate(0, worldY, worldZ);
        matrices.scale(scale, -scale, scale);
        float x = centred ? -textRenderer.width(line) / 2.0f : -1.62f / scale;
        context.submitNodeCollector().submitText(matrices, x, -4.5f,
                Component.literal(line).getVisualOrderText(), false,
                Font.DisplayMode.NORMAL, FULL_BRIGHT, color, 0, 0);
        matrices.popPose();
    }

    // -- box helpers (same quad emission style as VehicleRenderer) --------

    private static final int[][] FACES = {
            {4, 5, 6, 7}, {1, 0, 3, 2}, {0, 4, 7, 3}, {5, 1, 2, 6}, {7, 6, 2, 3}, {0, 1, 5, 4}};

    private static void box(VertexConsumer buffer, PoseStack.Pose entry,
                            double cx, double cy, double cz,
                            double sx, double sy, double sz, int rgb) {
        boxA(buffer, entry, cx, cy, cz, sx, sy, sz, rgb, 1f);
    }

    private static void boxA(VertexConsumer buffer, PoseStack.Pose entry,
                             double cx, double cy, double cz,
                             double sx, double sy, double sz, int rgb, float alpha) {
        double hx = sx / 2, hy = sy / 2, hz = sz / 2;
        double[][] base = {
                {-hx, -hy, -hz}, {hx, -hy, -hz}, {hx, hy, -hz}, {-hx, hy, -hz},
                {-hx, -hy, hz}, {hx, -hy, hz}, {hx, hy, hz}, {-hx, hy, hz}};
        float[][] c = new float[8][3];
        for (int i = 0; i < 8; i++) {
            c[i][0] = (float) (cx + base[i][0]);
            c[i][1] = (float) (cy + base[i][1]);
            c[i][2] = (float) (cz + base[i][2]);
        }
        float r = ((rgb >> 16) & 0xFF) / 255f, g = ((rgb >> 8) & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
        for (int[] f : FACES) {
            quad(buffer, entry, c[f[0]], c[f[1]], c[f[2]], c[f[3]], r, g, b, alpha);
        }
    }

    private static void quad(VertexConsumer buffer, PoseStack.Pose entry,
                             float[] p1, float[] p2, float[] p3, float[] p4,
                             float r, float g, float b, float a) {
        buffer.addVertex(entry, p1[0], p1[1], p1[2]).setColor(r, g, b, a);
        buffer.addVertex(entry, p2[0], p2[1], p2[2]).setColor(r, g, b, a);
        buffer.addVertex(entry, p3[0], p3[1], p3[2]).setColor(r, g, b, a);
        buffer.addVertex(entry, p4[0], p4[1], p4[2]).setColor(r, g, b, a);
    }
}
