package dev.ut.client.rt;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

/**
 * Headless self-test for the real ray-tracing runtime (session 3,
 * Team G). Runs the actual Vulkan RT pipeline outside Minecraft —
 * on any Vulkan driver that exposes VK_KHR_ray_tracing_pipeline
 * (including Mesa's Lavapipe CPU driver) — renders a small scene of
 * captured vehicle models over a ground plane, and writes a PNG.
 *
 * Usage: java -cp <classes:mc-named.jar:libs/*:lwjgl-vulkan.jar:resources>
 *        dev.ut.client.rt.RtSelfTest <out.png> [width] [height]
 */
public final class RtSelfTest {

    public static void main(String[] args) throws Exception {
        String outPath = args.length > 0 ? args[0] : "rt-selftest.png";
        int w = args.length > 1 ? Integer.parseInt(args[1]) : 640;
        int h = args.length > 2 ? Integer.parseInt(args[2]) : 400;

        RtRuntime rt = new RtRuntime();
        List<String> report = rt.detect();
        for (String line : report) System.out.println("[detect] " + line);
        if (!rt.rtDeviceFound()) {
            System.out.println("SELFTEST: no RT device — cannot render");
            rt.shutdown();
            return;
        }
        // Scene: a car, a tram and a plane parked on the ground plane,
        // camera in front of them looking slightly down the row.
        String[] ids = {"ut:city_car", "ut:tram", "ut:small_plane"};
        float[] flat = {
                0f, 64f, 0f, 20f, 0f,
                7f, 64f, -2f, -15f, 0f,
                -9f, 64f, -4f, 35f, 0f,
        };
        float[] camPos = {2f, 67.5f, 16f};
        // lookAt from camPos toward (0, 65, 0): build the quaternion for
        // the rotation matrix whose -Z is the view direction.
        float[] camQuat = lookAtQuat(camPos, new float[]{0f, 65f, 0f});
        long t0 = System.nanoTime();
        int[] px = rt.renderFrame(ids, flat, camPos, camQuat, 60f, w, h, true);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        if (px == null) {
            System.out.println("SELFTEST: renderFrame returned null (see errors above)");
            rt.shutdown();
            return;
        }
        long t1 = System.nanoTime();
        rt.renderFrame(ids, flat, camPos, camQuat, 60f, w, h, true);
        long ms2 = (System.nanoTime() - t1) / 1_000_000;
        int opaque = 0;
        for (int p : px) if ((p >>> 24) != 0) opaque++;
        System.out.println("SELFTEST: frame ok " + w + "x" + h
                + " first=" + ms + "ms second=" + ms2 + "ms"
                + " covered=" + opaque + "/" + px.length + " px");
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                int rgb;
                if ((p >>> 24) == 0) {
                    rgb = 0x87A6C9; // sky where the primary ray missed
                } else {
                    rgb = p & 0xFFFFFF;
                }
                img.setRGB(x, y, rgb);
            }
        }
        ImageIO.write(img, "png", new File(outPath));
        System.out.println("SELFTEST: wrote " + outPath);
        rt.shutdown();
    }

    /** Quaternion (x,y,z,w) for a camera at eye looking at target, up +Y. */
    private static float[] lookAtQuat(float[] eye, float[] target) {
        float fx = target[0] - eye[0], fy = target[1] - eye[1], fz = target[2] - eye[2];
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fl;
        fy /= fl;
        fz /= fl;
        // camera forward is -Z in view space: f = -(row2), right = row0, up = row1
        float rx = fz * 0 - 0 * fy; // cross(up(0,1,0), f) -> right candidate
        // right = normalize(cross(f, up))? Use standard: r = normalize(cross(up, -f))...
        // Simpler: build basis directly.
        float[] f = {fx, fy, fz};
        float[] up0 = {0, 1, 0};
        float[] r = norm(cross(up0, new float[]{-f[0], -f[1], -f[2]}));
        // Actually camera right = cross(up, backward) where backward = -f.
        float[] u = cross(new float[]{-f[0], -f[1], -f[2]}, r);
        // rotation matrix columns: right, up, backward
        double m00 = r[0], m01 = u[0], m02 = -f[0];
        double m10 = r[1], m11 = u[1], m12 = -f[1];
        double m20 = r[2], m21 = u[2], m22 = -f[2];
        double trace = m00 + m11 + m22;
        double x, y, z, w;
        if (trace > 0) {
            double s = Math.sqrt(trace + 1.0) * 2;
            w = 0.25 * s;
            x = (m21 - m12) / s;
            y = (m02 - m20) / s;
            z = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1.0 + m00 - m11 - m22) * 2;
            w = (m21 - m12) / s;
            x = 0.25 * s;
            y = (m01 + m10) / s;
            z = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1.0 + m11 - m00 - m22) * 2;
            w = (m02 - m20) / s;
            x = (m01 + m10) / s;
            y = 0.25 * s;
            z = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1.0 + m22 - m00 - m11) * 2;
            w = (m10 - m01) / s;
            x = (m02 + m20) / s;
            y = (m12 + m21) / s;
            z = 0.25 * s;
        }
        return new float[]{(float) x, (float) y, (float) z, (float) w};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] norm(float[] v) {
        float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new float[]{v[0] / l, v[1] / l, v[2] / l};
    }
}
