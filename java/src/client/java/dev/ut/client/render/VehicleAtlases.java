package dev.ut.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

// ----------------------------------------------------------------------
// Session 5 (Team PR2) — procedural per-vehicle-type texture atlases.
//
// Session 4's photoreal pass hit a hard ceiling: the vehicle renderer
// drew through the untextured debug-quads layer (vertex colours only),
// so no texture detail could ever be sampled. This class breaks that
// ceiling without any custom pipeline work: it generates one 512x512
// texture atlas per vehicle type, entirely in code at runtime
// (painted panels, glass gradients with reflection streaks, tyre
// tread, brushed chrome, lamp lenses, number plates with character
// bars, interior fabric), registers it with the texture manager, and
// VehicleRenderer draws enhanced LOD<=1 vehicles through the vanilla
// item-entity translucent-cull layer bound to that atlas. That layer
// is culled, translucent-blended, depth-writing and uses the entity
// vertex format; VehicleRenderer neutralises the entity shader's own
// diffuse term (fixed up-normals + full-bright lightmap coords), so
// the session-4 CPU shading stays the single source of lighting and
// the texture contributes surface detail only.
//
// Colour model: most regions are TINT regions — near-white detail
// textures multiplied by the part's shaded vertex colour, so one
// atlas serves every livery/instance colour of the type. The tyre
// region is ALBEDO: it carries its own dark rubber colour and the
// vertex colour is reduced to the grayscale shade factor.
//
// Honest scope: these are procedural paintings, not photographs and
// not scanned PBR maps. They add panel seams, tread, lens fluting,
// plate characters and surface grain at texture resolution — the
// detail a flat colour cannot express — but the models remain
// stylised boxes and there are no normal/roughness maps (the entity
// shader would not consume them anyway); specular variation is done
// in VehicleRenderer's CPU shading instead.
// ----------------------------------------------------------------------
public final class VehicleAtlases {
    private VehicleAtlases() {
    }

    public static final int PAINT = 0;
    public static final int GLASS = 1;
    public static final int TREAD = 2;
    public static final int CHROME = 3;
    public static final int LAMP = 4;
    public static final int PLATE = 5;
    public static final int MATTE = 6;
    public static final int PLAIN = 7;

    private static final int SIZE = 512;
    private static final int TILE_W = 256;
    private static final int TILE_H = 128;

    /** Region index -> tile origin in pixels (x, y-down). */
    private static final int[][] TILES = {
            {0, 0},       // PAINT
            {256, 0},     // GLASS
            {0, 128},     // TREAD
            {256, 128},   // CHROME
            {0, 256},     // LAMP
            {256, 256},   // PLATE
            {0, 384},     // MATTE
            {256, 384},   // PLAIN
    };

    /** UV rect {u0, vTop, u1, vBottom} per region (v: 0 = image top). */
    private static final float[][] UV = new float[8][4];

    static {
        for (int i = 0; i < TILES.length; i++) {
            UV[i][0] = TILES[i][0] / (float) SIZE;
            UV[i][1] = TILES[i][1] / (float) SIZE;
            UV[i][2] = (TILES[i][0] + TILE_W) / (float) SIZE;
            UV[i][3] = (TILES[i][1] + TILE_H) / (float) SIZE;
        }
    }

    public static float[] uv(int region) {
        return UV[region];
    }

    public static boolean isAlbedo(int region) {
        return region == TREAD;
    }

    // ------------------------------------------------------------------
    // Region classification by part colour. Mirrors the material
    // classes of VehicleRenderer.materialOf, extended with the exact
    // part colours the model code uses (plates are 0xE8E8E8, headlight
    // cores 0xFFFFFF, tread bands 0x101013 / 0x232327, liveries and
    // roof/door greys that the session-4 paint set does not list).
    // ------------------------------------------------------------------
    private static final Set<Integer> GLASS_SET = Set.of(
            0x7FA8BC, 0x232C31, 0xDCEBF2, 0x6E97AC, 0x1B252B);
    private static final Set<Integer> TREAD_SET = Set.of(
            0x1B1B1E, 0x101013, 0x101010, 0x232327, 0x0E0E0E);
    private static final Set<Integer> LAMP_SET = Set.of(
            0xFFF6D8, 0xFFF2B0, 0xFFF3D6, 0xFFD75E, 0xFFA726, 0xFFB300,
            0xFF9F1C, 0x9FD8FF, 0xFFFFFF, 0xFF3030, 0xFF4040, 0x8E1F1F,
            0xA32424, 0xE53935);
    private static final Set<Integer> CHROME_SET = Set.of(
            0xD7DDE2, 0xAFC6D4, 0xB9BDC4, 0x84898F, 0x9FB6C4, 0xC9A227);
    private static final Set<Integer> PAINT_SET = Set.of(
            0x3A6EA5, 0xDFA00C, 0x4E7D46, 0xC75B21, 0xE8EAEC, 0xEDEEF0,
            0xF4F5F7, 0xEFF1F3, 0xC9CDD3, 0xE9EAE7, 0xE3E6E8, 0xD5D9DC,
            0x2456A6, 0x2E7FC2, 0x20389C, 0x1F7A8C, 0x2F9E63, 0xD6336C,
            0x1F6E7A, 0x74382C, 0x7A6248,
            // session5-photoreal: liveries / roofs / doors / hulls the
            // session-4 paint set does not carry.
            0xE8E2D0, 0xCFCFC8, 0xB4B8BD, 0xD8DBDE, 0x27333D, 0xC9CDD4,
            0xC6CAD0, 0x9BA1A9, 0xE6E9ED, 0xE2E5E8, 0xD6DAE0);

    public static int regionOf(int rgb) {
        if (rgb == 0x000000) return PLAIN; // contact-shadow slabs
        if (GLASS_SET.contains(rgb)) return GLASS;
        if (TREAD_SET.contains(rgb)) return TREAD;
        if (LAMP_SET.contains(rgb)) return LAMP;
        if (rgb == 0xE8E8E8) return PLATE; // plates (and tiny gauges)
        if (CHROME_SET.contains(rgb)) return CHROME;
        if (PAINT_SET.contains(rgb)) return PAINT;
        return MATTE;
    }

    // ------------------------------------------------------------------
    // Atlas lifecycle: generated lazily per vehicle type on the render
    // thread, registered once. Any failure marks the type as failed
    // and VehicleRenderer keeps using the legacy debug-quads layer
    // for it — the textured path can never break rendering.
    // ------------------------------------------------------------------
    private static final Map<String, Identifier> READY = new HashMap<>();
    private static final Set<String> FAILED = new java.util.HashSet<>();

    public static Identifier atlasId(String defId) {
        String name = defId.substring(defId.indexOf(':') + 1)
                .replaceAll("[^a-z0-9_]", "_");
        return Identifier.of("ultimate_transportation", "vehicle_atlas/" + name);
    }

    /** True when the type's atlas is registered and drawable. */
    public static boolean ensure(String defId) {
        if (READY.containsKey(defId)) return true;
        if (FAILED.contains(defId)) return false;
        try {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null || client.getTextureManager() == null) return false;
            NativeImage image = paintAtlas(defId);
            NativeImageBackedTexture tex =
                    new NativeImageBackedTexture(() -> "ut_atlas_" + defId, image);
            Identifier id = atlasId(defId);
            client.getTextureManager().registerTexture(id, tex);
            tex.upload();
            READY.put(defId, id);
            return true;
        } catch (Throwable t) {
            FAILED.add(defId);
            System.err.println("[UT] vehicle atlas failed for " + defId + ": " + t);
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Procedural painting. All colours are written with
    // NativeImage.setColorArgb (opaque alpha everywhere; transparency
    // comes from the vertex alpha, exactly like the legacy path).
    // ------------------------------------------------------------------
    private static int argb(int r, int g, int b) {
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int shade(int base, float mul) {
        int r = Math.min(255, Math.max(0, Math.round(((base >> 16) & 0xFF) * mul)));
        int g = Math.min(255, Math.max(0, Math.round(((base >> 8) & 0xFF) * mul)));
        int b = Math.min(255, Math.max(0, Math.round((base & 0xFF) * mul)));
        return argb(r, g, b);
    }

    private static void fill(NativeImage img, int region, int color) {
        int x0 = TILES[region][0], y0 = TILES[region][1];
        for (int y = 0; y < TILE_H; y++) {
            for (int x = 0; x < TILE_W; x++) {
                img.setColorArgb(x0 + x, y0 + y, color);
            }
        }
    }

    private static void set(NativeImage img, int region, int x, int y, int color) {
        if (x < 0 || y < 0 || x >= TILE_W || y >= TILE_H) return;
        img.setColorArgb(TILES[region][0] + x, TILES[region][1] + y, color);
    }

    private static int get(NativeImage img, int region, int x, int y) {
        return img.getColorArgb(TILES[region][0] + x, TILES[region][1] + y);
    }

    private static void noise(NativeImage img, int region, Random rnd, int amp) {
        int x0 = TILES[region][0], y0 = TILES[region][1];
        for (int y = 0; y < TILE_H; y++) {
            for (int x = 0; x < TILE_W; x++) {
                int d = rnd.nextInt(amp * 2 + 1) - amp;
                if (d == 0) continue;
                int c = img.getColorArgb(x0 + x, y0 + y);
                int r = Math.min(255, Math.max(0, ((c >> 16) & 0xFF) + d));
                int g = Math.min(255, Math.max(0, ((c >> 8) & 0xFF) + d));
                int b = Math.min(255, Math.max(0, (c & 0xFF) + d));
                img.setColorArgb(x0 + x, y0 + y, argb(r, g, b));
            }
        }
    }

    static NativeImage paintAtlas(String defId) {
        NativeImage img = new NativeImage(SIZE, SIZE, false);
        Random rnd = new Random(defId.hashCode() * 31L + 7L);
        boolean sleek = defId.contains("maglev") || defId.contains("shinkansen");
        boolean riveted = defId.contains("ferry") || defId.contains("plane")
                || defId.contains("truck") || defId.contains("train")
                || defId.contains("tram");

        // ---- PAINT: near-white tint base, subtle vertical gradient,
        // a soft clearcoat highlight band, 2px panel seams, two
        // character lines; rivet rows for the big riveted types,
        // extra-clean for the aero types. Session 5 quality pass:
        // painted at 256x128 so close hero shots keep the detail.
        {
            int x0 = TILES[PAINT][0], y0 = TILES[PAINT][1];
            for (int y = 0; y < TILE_H; y++) {
                float t = y / (float) (TILE_H - 1);
                int v = Math.round(248 - 12 * t);
                for (int x = 0; x < TILE_W; x++) {
                    img.setColorArgb(x0 + x, y0 + y, argb(v, v, v));
                }
            }
            // Clearcoat sheen: a gentle bright band across the upper
            // third, like a studio reflection rolling over the panel.
            for (int y = 16; y < 44; y++) {
                float m = 1f + 0.022f * (1f - Math.abs(y - 30) / 14f);
                for (int x = 0; x < TILE_W; x++) {
                    set(img, PAINT, x, y, shade(get(img, PAINT, x, y), m));
                }
            }
            int seam = argb(204, 204, 204);
            int seamHi = argb(232, 232, 232);
            for (int y = 0; y < TILE_H; y++) {
                set(img, PAINT, 85, y, seam);
                set(img, PAINT, 86, y, seamHi);
                set(img, PAINT, 170, y, seam);
                set(img, PAINT, 171, y, seamHi);
            }
            int line = argb(220, 220, 220);
            for (int x = 0; x < TILE_W; x++) {
                set(img, PAINT, x, 80, line);
                set(img, PAINT, x, 30, argb(228, 228, 228));
            }
            if (riveted) {
                int dot = argb(202, 202, 202);
                for (int x = 8; x < TILE_W; x += 16) {
                    set(img, PAINT, x, 6, dot);
                    set(img, PAINT, x + 1, 6, dot);
                    set(img, PAINT, x, TILE_H - 7, dot);
                    set(img, PAINT, x + 1, TILE_H - 7, dot);
                }
            }
            noise(img, PAINT, rnd, sleek ? 2 : 4);
            noise(img, PAINT, rnd, 2); // fine orange-peel grain
        }

        // ---- GLASS: top-light vertical gradient (sky reflection)
        // deepening downward, plus two diagonal reflection streaks.
        {
            int x0 = TILES[GLASS][0], y0 = TILES[GLASS][1];
            for (int y = 0; y < TILE_H; y++) {
                float t = y / (float) (TILE_H - 1);
                int r = Math.round(226 - 96 * t);
                int g = Math.round(238 - 84 * t);
                int b = Math.round(246 - 74 * t);
                for (int x = 0; x < TILE_W; x++) {
                    img.setColorArgb(x0 + x, y0 + y, argb(r, g, b));
                }
            }
            for (int i = 0; i < TILE_W + TILE_H; i++) {
                int x = i - 40;
                int y = Math.round((i - 40) * 0.45f);
                for (int wdt = 0; wdt < 14; wdt++) {
                    int px = x + wdt, py = y + Math.round(wdt * 0.45f);
                    if (px >= 0 && px < TILE_W && py >= 0 && py < TILE_H) {
                        set(img, GLASS, px, py, shade(get(img, GLASS, px, py), 1.10f));
                    }
                }
                int x2 = i - 104;
                int y2 = Math.round((i - 104) * 0.45f);
                for (int wdt = 0; wdt < 6; wdt++) {
                    int px = x2 + wdt, py = y2 + Math.round(wdt * 0.45f);
                    if (px >= 0 && px < TILE_W && py >= 0 && py < TILE_H) {
                        set(img, GLASS, px, py, shade(get(img, GLASS, px, py), 1.06f));
                    }
                }
            }
            // Window depth cues: darker pillar shadows at both edges
            // and a soft dashboard-reflection band along the bottom.
            for (int y = 0; y < TILE_H; y++) {
                for (int x = 0; x < 10; x++) {
                    set(img, GLASS, x, y, shade(get(img, GLASS, x, y), 0.94f));
                    set(img, GLASS, TILE_W - 1 - x, y, shade(get(img, GLASS, TILE_W - 1 - x, y), 0.94f));
                }
                if (y > TILE_H * 0.8f) {
                    for (int x = 0; x < TILE_W; x++) {
                        set(img, GLASS, x, y, shade(get(img, GLASS, x, y), 0.96f));
                    }
                }
            }
            noise(img, GLASS, rnd, 3);
        }

        // ---- TREAD (albedo): dark rubber, chevron grooves running
        // across the tile, a lighter sidewall band with a ring line.
        {
            fill(img, TREAD, argb(37, 37, 42));
            int groove = argb(16, 16, 18);
            for (int y = 0; y < TILE_H; y++) {
                for (int x = 0; x < TILE_W; x++) {
                    int ph = (y + Math.abs(x - TILE_W / 2) / 5) % 28;
                    if (ph < 5) set(img, TREAD, x, y, groove);
                }
            }
            // Two circumferential grooves flanking the centre rib.
            for (int y = 0; y < TILE_H; y++) {
                for (int dx = 0; dx < 4; dx++) {
                    set(img, TREAD, TILE_W / 2 - 26 + dx, y, groove);
                    set(img, TREAD, TILE_W / 2 + 22 + dx, y, groove);
                }
            }
            int band = argb(46, 46, 52);
            for (int y = 0; y < 12; y++) {
                for (int x = 0; x < TILE_W; x++) set(img, TREAD, x, y, band);
            }
            for (int x = 0; x < TILE_W; x++) {
                set(img, TREAD, x, 14, argb(60, 60, 66));
                set(img, TREAD, x, 15, argb(60, 60, 66));
            }
            // Sidewall lettering suggestion: a row of short light
            // bars inside the band, like moulded tyre markings.
            int mark = argb(56, 56, 62);
            for (int x = 10; x < TILE_W - 12; x += 24) {
                for (int dx = 0; dx < 10; dx++) {
                    for (int y = 4; y < 9; y++) set(img, TREAD, x + dx, y, mark);
                }
            }
            noise(img, TREAD, rnd, 6);
            // Sparse wear flecks.
            for (int i = 0; i < 260; i++) {
                set(img, TREAD, rnd.nextInt(TILE_W), rnd.nextInt(TILE_H), argb(52, 52, 58));
            }
        }

        // ---- CHROME: bright tint base with 1px brushed lines and a
        // soft vertical highlight band.
        {
            int x0 = TILES[CHROME][0], y0 = TILES[CHROME][1];
            for (int y = 0; y < TILE_H; y++) {
                int v = (y % 2 == 0) ? 233 : 226;
                for (int x = 0; x < TILE_W; x++) {
                    img.setColorArgb(x0 + x, y0 + y, argb(v, v, v + 2));
                }
            }
            for (int y = 0; y < TILE_H; y++) {
                for (int x = 68; x < 116; x++) {
                    float m = 1f + 0.07f * (1f - Math.abs(x - 92) / 24f);
                    int c = get(img, CHROME, x, y);
                    set(img, CHROME, x, y, shade(c, m));
                }
            }
            noise(img, CHROME, rnd, 3);
            noise(img, CHROME, rnd, 2);
        }

        // ---- LAMP: fluted lens — bright core falling off to the
        // edges with concentric reflector rings.
        {
            int cx = TILE_W / 2, cy = TILE_H / 2;
            for (int y = 0; y < TILE_H; y++) {
                for (int x = 0; x < TILE_W; x++) {
                    double d = Math.sqrt(Math.pow((x - cx) / (double) cx, 2)
                            + Math.pow((y - cy) / (double) cy, 2));
                    float m = (float) Math.max(0.76, 1.0 - 0.24 * d);
                    if (((int) (d * 42)) % 2 == 0) m *= 0.96f; // reflector rings
                    if (x % 12 < 2) m *= 0.965f;                 // vertical lens flutes
                    if (y % 12 < 2) m *= 0.98f;                  // horizontal flutes
                    int v = Math.round(255 * m);
                    set(img, LAMP, x, y, argb(v, v, v));
                }
            }
            noise(img, LAMP, rnd, 2);
        }

        // ---- PLATE: white field, dark frame, a maker band on the
        // left and two rows of character-like dark bars.
        {
            fill(img, PLATE, argb(250, 250, 250));
            int frame = argb(38, 41, 46);
            for (int x = 0; x < TILE_W; x++) {
                for (int wdt = 0; wdt < 6; wdt++) {
                    set(img, PLATE, x, wdt, frame);
                    set(img, PLATE, x, TILE_H - 1 - wdt, frame);
                }
            }
            for (int y = 0; y < TILE_H; y++) {
                for (int wdt = 0; wdt < 6; wdt++) {
                    set(img, PLATE, wdt, y, frame);
                    set(img, PLATE, TILE_W - 1 - wdt, y, frame);
                }
            }
            int bandC = argb(36, 86, 166);
            for (int y = 6; y < TILE_H - 6; y++) {
                for (int x = 6; x < 22; x++) set(img, PLATE, x, y, bandC);
            }
            int ink = argb(30, 32, 36);
            Random prnd = new Random(defId.hashCode() * 17L + 3L);
            // Small top row (region / classification line).
            {
                int x = 34;
                while (x < TILE_W - 30) {
                    int wdt = 6 + prnd.nextInt(8);
                    for (int y = 13; y < 21; y++) {
                        for (int dx = 0; dx < wdt; dx++) set(img, PLATE, x + dx, y, ink);
                    }
                    x += wdt + 7 + prnd.nextInt(6);
                }
            }
            // Two main character rows; bars vary in width and have
            // small notches so they read as glyphs, not stripes.
            for (int row = 0; row < 2; row++) {
                int yBase = row == 0 ? 32 : 78;
                int x = 36;
                while (x < TILE_W - 30) {
                    int wdt = 9 + prnd.nextInt(10);
                    for (int y = yBase; y < yBase + 30; y++) {
                        for (int dx = 0; dx < wdt; dx++) set(img, PLATE, x + dx, y, ink);
                    }
                    // glyph notch: punch a small light hole
                    int nx = x + 2 + prnd.nextInt(Math.max(1, wdt - 4));
                    int ny = yBase + 5 + prnd.nextInt(18);
                    for (int y = ny; y < ny + 6; y++) {
                        for (int dx = 0; dx < 4; dx++) {
                            set(img, PLATE, nx + dx, y, argb(250, 250, 250));
                        }
                    }
                    x += wdt + 9 + prnd.nextInt(8);
                }
            }
        }

        // ---- MATTE: interior fabric / dark metal tint base with a
        // woven grain.
        {
            int x0 = TILES[MATTE][0], y0 = TILES[MATTE][1];
            for (int y = 0; y < TILE_H; y++) {
                for (int x = 0; x < TILE_W; x++) {
                    int v = 236 - ((x / 2 + y / 2) % 2) * 5 - (y % 2) * 2;
                    img.setColorArgb(x0 + x, y0 + y, argb(v, v, v));
                }
            }
            noise(img, MATTE, rnd, 7);
        }

        // ---- PLAIN: pure white (contact shadows, light pools and
        // any part whose vertex colour must pass through untouched).
        fill(img, PLAIN, argb(255, 255, 255));

        return img;
    }
}
