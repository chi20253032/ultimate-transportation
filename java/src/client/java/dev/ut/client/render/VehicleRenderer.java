package dev.ut.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ut.client.ClientVehicleStore;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.vehicle.VehicleDefinition;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Custom vehicle renderer.
 *
 * Draws vehicles directly into the world render pass from synced data —
 * no EntityRenderer, no display entities, no armor stands. Each vehicle is
 * a set of coloured boxes (model parts) transformed by a model matrix.
 * LOD: &lt;64 m all parts (incl. interior), &lt;160 m body+wheels,
 * &lt;320 m body only, beyond that the vehicle is culled.
 *
 * Session 7 (model enrichment): rail vehicles get a fully segmented body —
 * lower panels, a coloured stripe, fixed window glass with pillars, sliding
 * two-panel doors at real doorways (smoothly animated on the client),
 * bogies with wheels, a cab face with windshield / destination display /
 * head- and tail-lights, a two-arm pantograph, and a modelled interior
 * (floor, ceiling with light strips, wall liners, bench or cross seats,
 * hanging straps, and a driver cab with console and partition) that is
 * visible from the driver's seat and through the window glass.
 *
 * Interrupt session (road enrichment): road vehicles get the same treatment —
 * the city car gets a panel-built body with real door openings, raked
 * windshield / rear glass, sliding door panels with glass inserts, lamps and
 * mirrors, and a modelled cabin (dashboard, steering wheel, front seats,
 * rear bench); the city bus gets segmented side walls with two right-side
 * doorways, a full glass band with pillars, destination display, and a
 * modelled interior (floor, ceiling rails with straps, vertical poles,
 * 2+2 seat rows, rear bench, driver dashboard and steering wheel).
 *
 * Air/water enrichment session: the small plane gets a shaped fuselage
 * (stepped nose cowl and tail cone), a strut-braced high wing with nav
 * lights, tail feathers, fixed landing gear, a spinning propeller
 * (client-side animation driven by the synced speed), and a modelled
 * cockpit/cabin (instrument panel with gauges, dual yokes, throttle
 * quadrant, front and rear seats). The ferry gets a stepped hull with
 * antifouling / topside bands and portholes, a windowed bridge block with
 * mast and funnel, a deckhouse lounge, open aft deck with benches, and
 * two modelled interiors: the bridge (helm console, ship's wheel, chart
 * table) and the below-deck passenger cabin (2+2 seat rows aligned with
 * the seat definitions, ceiling lights, stair block).
 *
 * Session 4 (Team PR, photoreal pass): a per-part material system for
 * the enhanced raster path — every colour is classified (paint /
 * chrome / glass / rubber / matte) and the shading stage adds a
 * Blinn-Phong sun specular plus a fresnel sky-reflection term per
 * face, so glossy paint, mirror faces and tinted glass respond to
 * sun position, time of day and viewing angle instead of reading as
 * flat colour. On top of that, all eleven models gained procedural
 * detail: tread-banded tyres with rim lips, chrome window surrounds
 * and mirror faces, grille slats, LED light strips, panel seams and
 * gaps, bogie side frames with coil springs, gangway bellows ribs,
 * a chrome plane spinner, ferry porthole frames and a boot-top
 * stripe. Honest limit: the debug-quads layer has no UV channel, so
 * no photographic texture maps are sampled; realism here is
 * materials + proportions + detail density, within Minecraft's look.
 *
 * Session 5 (Team PR2, textured photoreal path): the ceiling above
 * is broken for the enhanced path at LOD &lt;= 1. Vehicles then draw
 * through the vanilla item-entity translucent-cull layer bound to a
 * procedurally painted per-type texture atlas (see VehicleAtlases):
 * panel seams and grain on paint, gradient + reflection streaks on
 * glass, chevron tread on tyres, brushed chrome, fluted lamp lenses,
 * plate character bars, woven interior fabric — sampled as real
 * textures and multiplied by the same session-4 shaded vertex
 * colours (the entity shader's own lighting is neutralised, so the
 * CPU shading stays authoritative). Enhanced OFF and LOD 2 keep the
 * exact legacy debug-quads output. Procedural paintings are not
 * photographs; see reports/session5-photoreal.md for honest limits.
 */
public final class VehicleRenderer {
    private static final Map<String, VehicleDefinition> DEFS = new HashMap<>();

    static {
        for (VehicleDefinition d : VehicleDefinition.builtins()) DEFS.put(d.id(), d);
    }

    /** Client-side smooth door animation state (0 = closed, 1 = open). */
    private static final Map<UUID, Float> DOOR_ANIM = new HashMap<>();
    /** Client-side propeller angle (degrees) for air vehicles. */
    private static final Map<UUID, Float> PROP_ANIM = new HashMap<>();
    private static long lastFrameNanos = 0;
    private static long lastCleanupNanos = 0;

    private VehicleRenderer() {
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(VehicleRenderer::render);
        // Session 3 (Team G): graphics settings (raster enhancement +
        // real Vulkan ray tracing controls) and the RT overlay bridge.
        GfxSettings.register();
        RtBridge.register();
        DriveHud.register();
    }

    private static void render(LevelSubmitContext context) {
        if (ClientVehicleStore.INSTANCE.all().isEmpty()) return;
        PoseStack matrices = context.poseStack();
        if (matrices == null) return;
        Vec3 cam = context.levelState().cameraRenderState.pos;
        if (cam == null) return;

        long now = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0.05f
                : Math.min(0.1f, (now - lastFrameNanos) / 1_000_000_000f);
        lastFrameNanos = now;

        // What lies outside the picture is not drawn. Vehicles close by always are: their doors and lamps reach out.
        var frustum = context.levelState().cameraRenderState.cullFrustum;
        final boolean rtActive = RtBridge.isActive();
        final boolean enh = GfxSettings.enhanced();

        Set<UUID> seen = null;
        if (now - lastCleanupNanos > 5_000_000_000L) {
            seen = new HashSet<>();
            lastCleanupNanos = now;
        }

        frames++;
        for (VehicleSyncPayload.Entry raw : ClientVehicleStore.INSTANCE.all()) {
            long began = System.nanoTime();
            VehicleDefinition def = DEFS.get(raw.definitionId());
            if (def == null) continue;
            if (seen != null) seen.add(raw.uuid());
            // Item 18: render the interpolated transform (one snapshot
            // interval behind, lerped by wall-clock time) instead of
            // the raw 10 Hz snapshot steps.
            VehicleSyncPayload.Entry e = ClientVehicleStore.INSTANCE.interpolated(raw);
            Vec3 pos = new Vec3(e.x(), e.y(), e.z());
            double dist = cam.distanceTo(pos);
            int[] lodD = GfxSettings.lodDistances();
            if (dist > lodD[2]) continue;
            int lod = dist < lodD[0] ? 0 : (dist < lodD[1] ? 1 : 2);
            if (dist > 30 && frustum != null) {
                double reach = def.length() / 2 + def.width() / 2 + 2;
                if (!frustum.isVisible(new net.minecraft.world.phys.AABB(pos.x - reach, pos.y - 2, pos.z - reach,
                        pos.x + reach, pos.y + def.height() + 4, pos.z + reach))) continue;
            }

            // Advance the door animation toward the synced state.
            float target = e.doorsOpen() ? 1f : 0f;
            float cur = DOOR_ANIM.getOrDefault(e.uuid(), target);
            float step = dt * 2.0f; // full travel in ~0.5 s
            cur = cur < target ? Math.min(target, cur + step) : Math.max(target, cur - step);
            DOOR_ANIM.put(e.uuid(), cur);
            final float doorOpen = cur;

            // Advance the propeller angle while the plane is moving
            // (ground roll / flight); a parked plane's prop stays put.
            float propAngle = PROP_ANIM.getOrDefault(e.uuid(), 20f);
            boolean rotor = def.id().equals("ut:helicopter");
            if ("air".equals(def.category()) && (Math.abs(e.speed()) > 0.05 || rotor && !e.riders().isEmpty())) {
                double ratio = rotor ? 1 : Math.min(1.0, Math.abs(e.speed()) / def.maxSpeed());
                propAngle = (propAngle + dt * (float) (300 + 900 * ratio)) % 360f;
                PROP_ANIM.put(e.uuid(), propAngle);
            }
            final float prop = propAngle;

            matrices.pushPose();
            matrices.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
            matrices.rotate(com.mojang.math.Axis.YP.rotationDegrees(-e.yaw()));
            // Road vehicles pitch with the terrain (session 15): the synced
            // pitch is nose-up positive and the model's front is +Z, so a
            // negative X rotation raises the nose. Trains lean into the
            // slopes of their track, aircraft into their climb.
            if (!"water".equals(def.category()) && e.pitch() != 0f) {
                matrices.rotate(com.mojang.math.Axis.XP.rotationDegrees(-e.pitch()));
            }
            // 1.21.11 rendering goes through the ordered command queue: the
            // matrix entry is captured at submission time and the geometry is
            // emitted into the layer's buffer when the command executes.
            // When the real ray-tracing layer is live it replaces this
            // raster pass entirely (the RT overlay draws the vehicles).
            if (!rtActive) {
                final String cat = def.category();
                // session5-photoreal: enhanced LOD<=1 vehicles draw
                // through the textured atlas layer; everything else
                // keeps the legacy debug-quads layer, byte-identical.
                final boolean tex = enh && lod <= 1 && VehicleAtlases.ensure(def.id());
                final int light = lightAt(pos, def);
                final float night = nightAt(light);
                if (!tex) {
                    // The ready-made shape: worked out once for every state a vehicle can be in, then only copied.
                    Mesh mesh = Mesh.of(def, e, lod, doorOpen, prop);
                    context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.entityCutoutCull(TrackRenderer.TEXTURE),
                            (entry, buffer) -> {
                                long from = System.nanoTime();
                                Mesh.draw(buffer, entry, mesh.solid, light, night);
                                spent += System.nanoTime() - from;
                            });
                    if (mesh.glass.length > 0) {
                        context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.entityTranslucentCull(TrackRenderer.TEXTURE),
                                (entry, buffer) -> Mesh.draw(buffer, entry, mesh.glass, light, night));
                    }
                    if (enh && ("road".equals(cat) || "rail".equals(cat))) {
                        context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.debugQuads(), (entry, buffer) -> {
                            CUR_TEX = false;
                            CUR_ENH = false;
                            if (GfxSettings.shadows()) drawContactShadow(buffer, entry, def);
                            if (GfxSettings.pools() && e.lightsOn() && night < 0.1f) drawLightPool(buffer, entry, def);
                        });
                    }
                } else context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.entityTranslucentCull(VehicleAtlases.atlasId(def.id())),
                        (entry, buffer) -> {
                            long from = System.nanoTime();
                            CUR_TEX = tex;
                            CUR_LIGHT = light;
                            CUR_LIT = e.lightsOn();
                            CUR_CABIN = cabinLit(def, e, doorOpen);
                            CUR_NIGHT = night;
                            CUR_SIGN = !e.sign().isEmpty();
                            paintWith(def, e.paint());
                            // Session 4 (Team PR): the material system
                            // needs the view direction (vehicle -> camera)
                            // for specular / fresnel terms.
                            double vx = cam.x - e.x(), vy = cam.y - e.y(), vz = cam.z - e.z();
                            double vl = Math.sqrt(vx * vx + vy * vy + vz * vz);
                            if (vl < 1e-6) {
                                vx = 0;
                                vy = 0.4;
                                vz = 1;
                                vl = 1;
                            }
                            beginVehicleFrame(e.yaw(), enh, vx / vl, vy / vl, vz / vl);
                            if (enh && ("road".equals(cat) || "rail".equals(cat))) {
                                if (GfxSettings.shadows()) drawContactShadow(buffer, entry, def);
                                if (GfxSettings.pools() && e.lightsOn() && night < 0.1f) drawLightPool(buffer, entry, def);
                            }
                            drawVehicle(buffer, entry, def, e, lod, doorOpen, prop);
                            paintWith(def, -1);
                            CUR_SIGN = false;
                            spent += System.nanoTime() - from;
                        });
                if (e.lightsOn() && night > 0.1f && dist < 160) {
                    context.submitNodeCollector().submitCustomGeometry(matrices, RenderTypes.lightning(), (entry, buffer) -> Beams.draw(buffer, entry, def, night));
                }
                if (dist < 72 && !e.sign().isEmpty()) DestinationSigns.draw(context, matrices, def, e.sign());
            }
            matrices.popPose();
            spent += System.nanoTime() - began;
        }
        if (seen != null) {
            DOOR_ANIM.keySet().retainAll(seen);
            PROP_ANIM.keySet().retainAll(seen);
        }
    }

    private static long spent;
    private static int frames;

    /** Milliseconds per frame that drawing the vehicles took on the processor since the last call. */
    public static double takeCost() {
        double cost = frames == 0 ? 0 : spent / 1e6 / frames;
        spent = 0;
        frames = 0;
        return cost;
    }

    private static void drawVehicle(VertexConsumer buffer, PoseStack.Pose entry,
                                    VehicleDefinition def, VehicleSyncPayload.Entry e,
                                    int lod, float doorOpen, float propAngle) {
        if (def.id().equals("ut:maglev_shinkansen")) {
            drawMaglev(buffer, entry, def, e, lod, doorOpen);
        } else if (def.id().equals("ut:tram")) {
            drawTram(buffer, entry, def, e, lod, doorOpen);
        } else if ("rail".equals(def.category())) {
            drawTrain(buffer, entry, def, e, lod, doorOpen);
        } else if ("road".equals(def.category())) {
            drawRoad(buffer, entry, def, e, lod, doorOpen);
        } else if (def.id().equals("ut:helicopter")) {
            drawHelicopter(buffer, entry, def, e, lod, propAngle, doorOpen);
        } else if ("air".equals(def.category())) {
            drawPlane(buffer, entry, def, e, lod, propAngle, doorOpen);
        } else if ("water".equals(def.category())) {
            drawFerry(buffer, entry, def, e, lod, doorOpen);
        } else {
            drawGeneric(buffer, entry, def, e, lod, doorOpen);
        }
    }

    // ------------------------------------------------------------------
    // Light, paint and ready-made shapes (2.0.0).
    // ------------------------------------------------------------------

    /** Light at the vehicle being drawn: block light * 16 in the upper byte, sky light * 16 in the lower. */
    private static int CUR_LIGHT = 240 << 8 | 240;
    /** Whether its lamps are on; lamps that are off are as dark as the rest at night. */
    private static boolean CUR_LIT = true;
    /** Whether it shows a destination in letters, which replace the amber strip. */
    private static boolean CUR_SIGN = false;
    private static int[] CUR_PAINTED = {};
    private static int CUR_PAINT = -1;
    private static Mesh.Recorder CUR_REC;

    /** True while the inside of a vehicle is drawn, and while its cabin lamps are on. */
    private static boolean CUR_INSIDE, CUR_CABIN;
    /** How dark it is around the vehicle being drawn, 0 to 1. */
    private static float CUR_NIGHT;
    private static final int CABIN_LIGHT = 13 * 16;

    private static void inside(Runnable parts) {
        CUR_INSIDE = true;
        try {
            parts.run();
        } finally {
            CUR_INSIDE = false;
        }
    }

    /** Where people ride together the lamps burn all the way; in a car only while a door is open. */
    private static boolean cabinLit(VehicleDefinition def, VehicleSyncPayload.Entry e, float door) {
        return switch (def.id()) {
            case "ut:city_car", "ut:taxi", "ut:freight_truck", "ut:helicopter" -> door > 0.05f;
            default -> e.lightsOn();
        };
    }

    /** How dark it is at a place with this light, by the hour of the day. */
    private static float nightAt(int light) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return 0;
        double hour = Math.floorMod(level.getOverworldClockTime(), 24000L);
        double night = smooth((hour - 12300) / 1300) * (1 - smooth((hour - 22300) / 1300));
        double bright = Math.max(light >> 8, (light & 255) * (1 - 0.94 * night)) / 240.0;
        return (float) smooth((0.72 - bright) / 0.5);
    }

    private static double smooth(double t) {
        double c = Math.max(0, Math.min(1, t));
        return c * c * (3 - 2 * c);
    }

    private static final java.util.Set<Integer> LAMPS = java.util.Set.of(
            0xFFF6D8, 0xFFF2B0, 0xFFD75E, 0xFFF3D6, 0xFFFFFF, 0xFF3030, 0xFF4040, 0xFF2A2A, 0x2AFF5A);

    /** Whether a colour shines by itself now. */
    private static boolean shines(int rgb) {
        return rgb == 0xFFA726 || CUR_LIT && LAMPS.contains(rgb);
    }

    private static int lightAt(Vec3 pos, VehicleDefinition def) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return 240 << 8 | 240;
        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(pos.x, pos.y + Math.min(def.height(), 4) * 0.6, pos.z);
        return level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, at) * 16 << 8
                | level.getBrightness(net.minecraft.world.level.LightLayer.SKY, at) * 16;
    }

    /** The colours of each vehicle that its paint job changes; the first is the one the others are measured by. */
    private static int[] paintedParts(String id) {
        return switch (id) {
            case "ut:commuter_train_front", "ut:commuter_train_car" -> new int[]{0x2E7FC2};
            case "ut:shinkansen_front", "ut:shinkansen_car" -> new int[]{0x2456A6};
            case "ut:express_front", "ut:express_car" -> new int[]{EXPRESS_BODY};
            case "ut:maglev_shinkansen" -> new int[]{0x20389C, 0xD6336C};
            case "ut:tram" -> new int[]{TRAM_ACCENT};
            case "ut:taxi" -> new int[]{0xDFA00C};
            case "ut:city_bus" -> new int[]{0x4E7D46};
            case "ut:freight_truck" -> new int[]{TRUCK_CAB};
            case "ut:small_plane" -> new int[]{PLANE_STRIPE};
            case "ut:helicopter" -> new int[]{HELI_BODY};
            case "ut:ferry" -> new int[]{FERRY_FOUL, FERRY_TEAL};
            default -> new int[]{0x3A6EA5};
        };
    }

    private static void paintWith(VehicleDefinition def, int paint) {
        CUR_PAINT = paint;
        CUR_PAINTED = paint < 0 ? new int[0] : paintedParts(def.id());
    }

    private static int painted(int rgb) {
        for (int part : CUR_PAINTED) if (part == rgb) return CUR_PAINT;
        return rgb;
    }

    /**
     * A vehicle's shape in one state (doors, lamps, paint …) as plain numbers. Drawing hundreds of boxes anew for
     * every vehicle and picture was what made many vehicles slow; now each state is worked out once and shared.
     */
    private static final class Mesh {
        /** Four corners, colour with the marks above it (1: shines, 2: in a lit cabin, 4: its window), alpha. */
        private static final int SIZE = 14;
        private static final float U = 0.56f, V = 0.43f; // a white spot of the texture

        private record Key(String id, int lod, int door, boolean lights, int arm, int prop, int paint, boolean sign) {
        }

        private static final java.util.LinkedHashMap<Key, Mesh> READY = new java.util.LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Key, Mesh> eldest) {
                return size() > 160;
            }
        };

        final float[] solid, glass;

        private Mesh(float[] solid, float[] glass) {
            this.solid = solid;
            this.glass = glass;
        }

        static Mesh of(VehicleDefinition def, VehicleSyncPayload.Entry e, int lod, float door, float prop) {
            boolean air = "air".equals(def.category()), blink = air && e.lightsOn() && System.currentTimeMillis() / 700 % 2 == 0;
            int turn = air ? Math.round(prop / 7.5f) % 48 * 2 + (blink ? 1 : 0) : 0;
            // What moves with the speed: the arm on the roof up to 5 m/s, the blur of a propeller above 0.5.
            int arm = (int) Math.round(Math.min(5, Math.abs(e.speed())) * 2);
            Key key = new Key(def.id(), lod, Math.round(door * 12), e.lightsOn(), arm, turn, e.paint(), !e.sign().isEmpty());
            Mesh known = READY.get(key);
            if (known != null) return known;
            VehicleSyncPayload.Entry still = e.withSpeed(arm / 2.0);
            boolean enh = CUR_ENH, tex = CUR_TEX, lit = CUR_LIT;
            CUR_ENH = false;
            CUR_TEX = false;
            CUR_LIT = e.lightsOn();
            CUR_CABIN = cabinLit(def, e, door);
            CUR_SIGN = key.sign;
            paintWith(def, e.paint());
            Recorder recorder = CUR_REC = new Recorder();
            try {
                drawVehicle(null, null, def, still, lod, key.door / 12f, turn / 2 * 7.5f);
            } finally {
                CUR_REC = null;
                paintWith(def, -1);
                CUR_ENH = enh;
                CUR_TEX = tex;
                CUR_LIT = lit;
                CUR_SIGN = false;
            }
            Mesh made = new Mesh(recorder.solid.done(), recorder.glass.done());
            READY.put(key, made);
            return made;
        }

        static final class Numbers {
            float[] data = new float[SIZE * 256];
            int n;

            float[] done() {
                return java.util.Arrays.copyOf(data, n);
            }
        }

        static final class Recorder {
            final Numbers solid = new Numbers(), glass = new Numbers();

            void box(float[][] corner, int rgb, float alpha, double cos, double sin, int mode) {
                Numbers out = alpha < 1f ? glass : solid;
                boolean shines = shines(rgb);
                int marks = (shines ? 1 : 0) | (CUR_CABIN && CUR_INSIDE ? 2 : 0) | (CUR_CABIN && rgb == GLASS ? 4 : 0);
                if (out.n + SIZE * 6 > out.data.length) out.data = java.util.Arrays.copyOf(out.data, out.data.length * 2);
                for (int face = 0; face < FACES.length; face++) {
                    int[] f = FACES[face];
                    for (int k = 0; k < 4; k++) for (int axis = 0; axis < 3; axis++) out.data[out.n++] = corner[f[k]][axis];
                    // Shaded like the game's own blocks: bright from above, darker at the sides.
                    float[] n = N_SCRATCH;
                    rotNormal(face, sin == 0 && cos == 1 ? 0 : 1, mode, cos, sin, n);
                    float shade = shines ? 1f : n[0] * n[0] * 0.76f + n[2] * n[2] * 0.87f + n[1] * n[1] * (n[1] > 0 ? 1f : 0.55f);
                    int c = (int) ((rgb >> 16 & 255) * shade) << 16 | (int) ((rgb >> 8 & 255) * shade) << 8 | (int) ((rgb & 255) * shade);
                    out.data[out.n++] = Float.intBitsToFloat(c | marks << 24);
                    out.data[out.n++] = alpha;
                }
            }
        }

        static void draw(VertexConsumer buffer, PoseStack.Pose pose, float[] d, int light, float night) {
            int block = light >> 8, sky = light & 255;
            for (int at = 0; at < d.length; at += SIZE) {
                int c = Float.floatToRawIntBits(d[at + 12]);
                float r = (c >> 16 & 255) / 255f, g = (c >> 8 & 255) / 255f, b = (c & 255) / 255f, a = d[at + 13];
                int marks = c >>> 24;
                boolean shines = (marks & 1) != 0;
                int by = marks > 1 ? Math.max(block, CABIN_LIGHT) : block;
                if ((marks & 4) != 0) {
                    // Seen from the dark, a lit window is clear and warm.
                    r += (1f - r) * 0.8f * night;
                    g += (0.90f - g) * 0.8f * night;
                    b += (0.70f - b) * 0.8f * night;
                    a *= 1f - 0.5f * night;
                }
                for (int k = 0; k < 4; k++) {
                    buffer.addVertex(pose, d[at + k * 3], d[at + k * 3 + 1], d[at + k * 3 + 2]).setColor(r, g, b, a)
                            .setUv(U, V).setUv1(0, 10).setUv2(shines ? 240 : by, shines ? 240 : sky).setNormal(pose, 0f, 1f, 0f);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Session 3 (Team G) — raster enhancement state + geometry capture.
    //
    // The enhancement is a rasterization effect pack (directional face
    // shading, contact shadows, headlight pools, glass treatment). It
    // is NOT ray tracing; the real ray-traced path lives in
    // dev.ut.client.rt and replaces this pass when active.
    //
    // The per-vehicle shading state is set inside each vehicle's own
    // render lambda (beginVehicleFrame) because the ordered command
    // queue executes the lambdas after all submissions.
    // ------------------------------------------------------------------
    private static boolean CUR_ENH = false;
    // session5-photoreal: true while the current vehicle's geometry
    // is being emitted into the textured atlas layer (enhanced mode,
    // LOD <= 1); set inside the render lambda before drawVehicle.
    private static boolean CUR_TEX = false;
    private static final float[] CUR_SUN = {0.447f, 0.844f, 0.298f};
    private static final float[] CUR_SHADE = new float[6];
    private static final float[] CUR_SHADE_A = new float[6];
    /** Face normals in FACES order: +Z, -Z, -X, +X, +Y, -Y. */
    private static final float[][] FACE_NORMALS = {
            {0, 0, 1}, {0, 0, -1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
    /** Colours that act as light sources: never darkened by shading. */
    private static final java.util.Set<Integer> EMISSIVE = java.util.Set.of(
            0xFFF6D8, 0xFFF2B0, 0xFFA726, 0xFFD75E, 0xFFF3D6, 0xFFFFFF);

    private static boolean isEmissive(int rgb) {
        return EMISSIVE.contains(rgb);
    }

    // ------------------------------------------------------------------
    // Session 4 (Team PR) — per-part material parameters.
    //
    // The raster path renders through the untextured debug-quads layer
    // (vertex colours only, no UV channel), so photographic texture
    // maps cannot be sampled here without replacing the render layer
    // itself. What CAN be done honestly in this pipeline — and what
    // this system does — is give every part class real material
    // parameters that the shading stage consumes:
    //   spec  : Blinn-Phong specular strength (sun glint)
    //   shin  : specular exponent (highlight tightness)
    //   env   : fresnel-weighted sky/environment reflection strength
    // Paint gets a clear-coat-like mid gloss, chrome / mirror faces a
    // tight bright highlight plus strong grazing reflection, glass the
    // strongest fresnel, rubber almost none. The terms are ADDITIVE
    // (a dark blue paint can still throw a white sun glint, which a
    // pure colour multiplier could never express) and are evaluated
    // per face from the rotated face normal, the per-vehicle sun and
    // the per-vehicle view direction. Active only in enhanced mode;
    // the RT capture path (CUR_ENH = false) still records the plain
    // base colours, so both paths stay consistent.
    // ------------------------------------------------------------------
    private static final int CHROME = 0xD7DDE2;
    private static final int MIRROR = 0xAFC6D4;
    private static final int REFLECT = 0xDCEBF2;
    private static final java.util.Set<Integer> CHROME_SET = java.util.Set.of(
            CHROME, MIRROR, 0xB9BDC4, 0xE8E8E8, 0x84898F, 0x9FB6C4, 0xC9A227);
    private static final java.util.Set<Integer> PAINT_SET = java.util.Set.of(
            0x3A6EA5, 0xDFA00C, 0x4E7D46, 0xC75B21, 0xE8EAEC, 0xEDEEF0,
            0xF4F5F7, 0xEFF1F3, 0xC9CDD3, 0xE9EAE7, 0xE3E6E8, 0xD5D9DC,
            0x2456A6, 0x2E7FC2, 0x20389C, 0x1F7A8C, 0x2F9E63, 0xD6336C,
            0x1F6E7A, 0x74382C, 0x7A6248);
    /** Scratch: {specular strength, shininess, env reflection}. */
    private static final float[] MAT_P = new float[3];
    /** Scratch for a rotated face normal. */
    private static final float[] N_SCRATCH = new float[3];

    private static float[] materialOf(int rgb) {
        if (rgb == 0x000000) {
            // Contact-shadow slabs: never reflect.
            MAT_P[0] = 0f;
            MAT_P[1] = 1f;
            MAT_P[2] = 0f;
        } else if (rgb == GLASS || rgb == CAB_GLASS || rgb == REFLECT) {
            MAT_P[0] = 0.85f;
            MAT_P[1] = 64f;
            MAT_P[2] = 0.75f;
        } else if (CHROME_SET.contains(rgb)) {
            MAT_P[0] = 0.80f;
            MAT_P[1] = 48f;
            MAT_P[2] = 0.60f;
        } else if (PAINT_SET.contains(rgb)) {
            MAT_P[0] = 0.45f;
            MAT_P[1] = 26f;
            MAT_P[2] = 0.30f;
        } else if (rgb == TIRE || rgb == 0x101010 || rgb == 0x0E0E0E) {
            MAT_P[0] = 0.04f;
            MAT_P[1] = 6f;
            MAT_P[2] = 0.02f;
        } else {
            // Matte default: interior fabrics, liners, dark metals.
            MAT_P[0] = 0.10f;
            MAT_P[1] = 10f;
            MAT_P[2] = 0.06f;
        }
        return MAT_P;
    }

    /** Rotated face normal (same rotation boxRot applies to the box). */
    private static void rotNormal(int face, double deg, int mode, double cos, double sin,
                                  float[] out) {
        float[] n = FACE_NORMALS[face];
        float nx = n[0], ny = n[1], nz = n[2];
        if (deg != 0) {
            if (mode == 1) {
                float x2 = (float) (nx * cos - ny * sin);
                float y2 = (float) (nx * sin + ny * cos);
                nx = x2;
                ny = y2;
            } else if (mode == 2) {
                float x2 = (float) (nx * cos + nz * sin);
                float z2 = (float) (-nx * sin + nz * cos);
                nx = x2;
                nz = z2;
            } else {
                float y2 = (float) (ny * cos - nz * sin);
                float z2 = (float) (ny * sin + nz * cos);
                ny = y2;
                nz = z2;
            }
        }
        out[0] = nx;
        out[1] = ny;
        out[2] = nz;
    }

    /** Public hook for the RT runtime's material classification. */
    public static boolean isEmissiveColor(int rgb) {
        return EMISSIVE.contains(rgb);
    }

    /** View direction (vehicle -> camera) in vehicle-local space. */
    private static final float[] CUR_VIEW = {0f, 0.35f, 1f};
    /** Blinn half-vector between sun and view, vehicle-local space. */
    private static final float[] CUR_HALF = {0f, 1f, 0f};

    private static void beginVehicleFrame(float yawDeg, boolean enh,
                                          double viewX, double viewY, double viewZ) {
        CUR_ENH = enh;
        if (!enh) return;
        double rad = Math.toRadians(yawDeg);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        // The model matrix applies R_y(-yaw), so a world direction is
        // expressed in vehicle-local space by R_y(+yaw).
        CUR_SUN[0] = (float) (RtBridge.SUN[0] * cos + RtBridge.SUN[2] * sin);
        CUR_SUN[1] = RtBridge.SUN[1];
        CUR_SUN[2] = (float) (-RtBridge.SUN[0] * sin + RtBridge.SUN[2] * cos);
        CUR_VIEW[0] = (float) (viewX * cos + viewZ * sin);
        CUR_VIEW[1] = (float) viewY;
        CUR_VIEW[2] = (float) (-viewX * sin + viewZ * cos);
        double hx = CUR_SUN[0] + CUR_VIEW[0], hy = CUR_SUN[1] + CUR_VIEW[1],
                hz = CUR_SUN[2] + CUR_VIEW[2];
        double hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hl < 1e-6) {
            CUR_HALF[0] = 0;
            CUR_HALF[1] = 1;
            CUR_HALF[2] = 0;
        } else {
            CUR_HALF[0] = (float) (hx / hl);
            CUR_HALF[1] = (float) (hy / hl);
            CUR_HALF[2] = (float) (hz / hl);
        }
        for (int f = 0; f < 6; f++) {
            float[] n = FACE_NORMALS[f];
            float dot = Math.max(0f, n[0] * CUR_SUN[0] + n[1] * CUR_SUN[1] + n[2] * CUR_SUN[2]);
            float s = 0.55f + 0.55f * dot;
            if (f == 5) s = Math.min(s, 0.5f); // underside stays darkest
            CUR_SHADE[f] = s;
            CUR_SHADE_A[f] = Math.min(1.06f, Math.max(0.62f, 0.70f + 0.55f * dot));
        }
    }

    /** The light of the lamps in the dark: on the ground ahead, and in the air. */
    private static final class Beams {
        static void draw(VertexConsumer buffer, PoseStack.Pose pose, VehicleDefinition def, float night) {
            boolean rail = "rail".equals(def.category()), road = "road".equals(def.category());
            double front = def.length() / 2, wide = def.width();
            if (def.id().endsWith("_car") && rail) return;
            if (rail || road) {
                double far = rail ? 26 : 15;
                // Softer to the sides and with the distance.
                for (int i = 0; i < 9; i++) {
                    double from = i / 9.0, to = (i + 1) / 9.0;
                    float a = strength(from) * 0.30f * night, b = strength(to) * 0.30f * night;
                    double half = wide * (0.48 + 1.05 * from), next = wide * (0.48 + 1.05 * to);
                    double z = front + 0.25 + from * far, zNext = front + 0.25 + to * far;
                    for (int side = -1; side <= 1; side += 2) quad(buffer, pose,
                            0, 0.07, z, a, side * half, 0.07, z, 0, side * next, 0.07, zNext, 0, 0, 0.07, zNext, b, 0xFFEFC4);
                }
                double x = wide * 0.34, y = rail ? 1.25 : "ut:freight_truck".equals(def.id()) || "ut:city_bus".equals(def.id()) ? 0.95 : 0.75;
                for (int side = -1; side <= 1; side += 2) cone(buffer, pose, side * x, y, front, rail ? 9 : 6, 0.09f * night);
                // The lamps behind color the ground a little.
                for (int side = -1; side <= 1; side += 2) quad(buffer, pose,
                        0, 0.06, -front - 0.1, 0.16f * night, side * wide * 0.6, 0.06, -front - 0.1, 0, side * wide * 0.8, 0.06, -front - 2.6, 0, 0, 0.06, -front - 2.6, 0, 0xFF3A20);
            } else if ("air".equals(def.category())) cone(buffer, pose, 0, 0.9, front, 12, 0.10f * night);
        }

        private static float strength(double t) {
            return (float) (Math.min(1, t * 5 + 0.35) * (1 - t) * (1 - t));
        }

        /** A cone of light: four blades around its axis, bright at the lamp and gone at the end. */
        private static void cone(VertexConsumer buffer, PoseStack.Pose pose, double x, double y, double z, double far, float a) {
            for (int blade = 0; blade < 4; blade++) {
                double turn = Math.PI * blade / 4, dx = Math.cos(turn), dy = Math.sin(turn);
                for (int side = -1; side <= 1; side += 2) quad(buffer, pose,
                        x, y, z, a, x + side * dx * 0.13, y + side * dy * 0.13, z, a * 0.4f,
                        x + side * dx * far * 0.16, y - far * 0.05 + side * dy * far * 0.13, z + far, 0, x, y - far * 0.05, z + far, 0, 0xFFF3D6);
            }
        }

        /** Both sides of a patch of light with a strength for each corner. */
        private static void quad(VertexConsumer buffer, PoseStack.Pose pose, double x1, double y1, double z1, float a1, double x2, double y2, double z2, float a2,
                                 double x3, double y3, double z3, float a3, double x4, double y4, double z4, float a4, int rgb) {
            float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
            double[][] at = {{x1, y1, z1, a1}, {x2, y2, z2, a2}, {x3, y3, z3, a3}, {x4, y4, z4, a4}};
            for (double[] c : at) buffer.addVertex(pose, (float) c[0], (float) c[1], (float) c[2]).setColor(r, g, b, (float) c[3]);
            for (int i = 3; i >= 0; i--) buffer.addVertex(pose, (float) at[i][0], (float) at[i][1], (float) at[i][2]).setColor(r, g, b, (float) at[i][3]);
        }
    }

    /** Soft ground contact shadow: three nested translucent slabs. */
    private static void drawContactShadow(VertexConsumer buffer, PoseStack.Pose entry,
                                          VehicleDefinition def) {
        double W = def.width(), L = def.length();
        boxA(buffer, entry, 0, 0.030, 0, W + 1.7, 0.012, L + 1.7, 0x000000, 0.10f);
        boxA(buffer, entry, 0, 0.045, 0, W + 0.85, 0.012, L + 0.85, 0x000000, 0.13f);
        boxA(buffer, entry, 0, 0.060, 0, W + 0.2, 0.012, L + 0.2, 0x000000, 0.18f);
    }

    /** Headlight pool ahead of the vehicle + a faint red pool behind. */
    private static void drawLightPool(VertexConsumer buffer, PoseStack.Pose entry,
                                      VehicleDefinition def) {
        double W = def.width(), L = def.length();
        boxA(buffer, entry, 0, 0.050, L / 2 + 2.6, W * 1.25, 0.012, 5.2, 0xFFEFC0, 0.15f);
        boxA(buffer, entry, 0, 0.065, L / 2 + 1.9, W * 0.95, 0.012, 3.6, 0xFFEFC0, 0.19f);
        boxA(buffer, entry, 0, 0.050, -(L / 2 + 1.1), W * 0.8, 0.012, 1.8, 0xFF2A1A, 0.10f);
    }

    // ------------------------------------------------------------------
    // Geometry capture for the ray-tracing runtime: runs the normal
    // draw path against a recording VertexConsumer and returns the
    // exact triangles (positions + per-triangle colour) the rasterizer
    // would emit at LOD 0 with doors closed. The RT runtime builds its
    // BLAS from this data, so both paths render the same models.
    // ------------------------------------------------------------------
    public record CapturedModel(float[] positions, float[] colors, int triangles) {
    }

    public static CapturedModel captureModel(String defId) {
        VehicleDefinition def = DEFS.get(defId);
        if (def == null) return null;
        boolean prevEnh = CUR_ENH;
        CUR_ENH = false; // capture the unshaded base colours
        boolean prevTex = CUR_TEX;
        CUR_TEX = false; // session5-photoreal: capture stays untextured
        RecordingConsumer rec = new RecordingConsumer();
        PoseStack ms = new PoseStack();
        VehicleSyncPayload.Entry e = new VehicleSyncPayload.Entry(
                java.util.UUID.randomUUID(), defId, 0, 0, 0, 0f, 0f, 0.0,
                false, true, 1.0, false, false,
                java.util.List.of(), java.util.List.of(), java.util.List.of(), -1, "");
        drawVehicle(rec, ms.last(), def, e, 0, 0f, 20f);
        CUR_ENH = prevEnh;
        CUR_TEX = prevTex;
        return rec.build();
    }

    /** VertexConsumer that records quads as triangle soup. */
    private static final class RecordingConsumer implements VertexConsumer {
        private final java.util.List<Float> pos = new java.util.ArrayList<>();
        private final java.util.List<Float> col = new java.util.ArrayList<>();
        private float[] pendingPos;
        private int pendingCount = 0;
        private float cr = 1, cg = 1, cb = 1, ca = 1;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (pendingCount == 0) pendingPos = new float[12];
            pendingPos[pendingCount * 3] = x;
            pendingPos[pendingCount * 3 + 1] = y;
            pendingPos[pendingCount * 3 + 2] = z;
            pendingCount++;
            if (pendingCount == 4) {
                // Quad (0,1,2,3) -> triangles (0,1,2) and (0,2,3).
                int[] order = {0, 1, 2, 0, 2, 3};
                for (int idx : order) {
                    pos.add(pendingPos[idx * 3]);
                    pos.add(pendingPos[idx * 3 + 1]);
                    pos.add(pendingPos[idx * 3 + 2]);
                }
                for (int t = 0; t < 2; t++) {
                    col.add(cr);
                    col.add(cg);
                    col.add(cb);
                    col.add(ca);
                }
                pendingCount = 0;
            }
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            cr = r / 255f;
            cg = g / 255f;
            cb = b / 255f;
            ca = a / 255f;
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            // The interface's default color(float...) delegates here
            // with a packed ARGB int (ColorHelper.fromFloats).
            ca = ((argb >> 24) & 0xFF) / 255f;
            cr = ((argb >> 16) & 0xFF) / 255f;
            cg = ((argb >> 8) & 0xFF) / 255f;
            cb = (argb & 0xFF) / 255f;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float w) {
            return this;
        }

        CapturedModel build() {
            float[] p = new float[pos.size()];
            for (int i = 0; i < p.length; i++) p[i] = pos.get(i);
            float[] c = new float[col.size()];
            for (int i = 0; i < c.length; i++) c[i] = col.get(i);
            return new CapturedModel(p, c, p.length / 9);
        }
    }

    // ------------------------------------------------------------------
    // Generic fallback — original simple model, per-type colour.
    // ------------------------------------------------------------------
    private static void drawGeneric(VertexConsumer buffer, PoseStack.Pose entry,
                                    VehicleDefinition def, VehicleSyncPayload.Entry e,
                                    int lod, float doorOpen) {
        int bodyColor = switch (def.id()) {
            case "ut:city_bus" -> 0x4E7D46;
            case "ut:small_plane" -> 0xE3E6E8;
            case "ut:ferry" -> 0xD9D9D9;
            default -> 0x3A6EA5;
        };
        box(buffer, entry, 0, def.height() * 0.45, 0,
                def.width(), def.height() * 0.8, def.length(), bodyColor);
        if (lod <= 1 && def.modelParts().contains("wheels")) {
            double[][] wheels = {{-1, 1}, {1, 1}, {-1, -1}, {1, -1}};
            for (double[] w : wheels) {
                box(buffer, entry, w[0] * (def.width() / 2 - 0.2), 0.4, w[1] * (def.length() / 2 - 1.5),
                        0.3, 0.8, 0.8, 0x222222);
            }
        }
        if (lod == 0) {
            if (def.modelParts().contains("doors_left") || def.modelParts().contains("doors_right")) {
                double slide = 0.9 * doorOpen;
                for (double side : new double[]{-1, 1}) {
                    box(buffer, entry, side * (def.width() / 2 + 0.03), def.height() * 0.45, 2.0 + slide,
                            0.06, def.height() * 0.6, 1.6, 0xD8D8D8);
                }
            }
            if (e.lightsOn() && def.modelParts().contains("lights_front")) {
                box(buffer, entry, 0, 1.0, def.length() / 2 + 0.6,
                        def.width() * 0.7, 0.5, 0.4, 0xFFF2B0);
            }
            if (def.modelParts().contains("destination_sign")) {
                box(buffer, entry, 0, def.height() * 0.82, def.length() / 2 + 0.03,
                        def.width() * 0.5, 0.3, 0.06, 0x101418);
                box(buffer, entry, 0, def.height() * 0.82, def.length() / 2 + 0.05,
                        def.width() * 0.42, 0.1, 0.06, 0xFFA726);
            }
            if (def.modelParts().contains("wings")) {
                box(buffer, entry, 0, def.height() * 0.6, 0.5,
                        def.width(), 0.15, 1.8, 0xC0C0C0);
            }
        }
    }

    // ------------------------------------------------------------------
    // Air — small propeller plane (air/water enrichment session).
    // Local axes: +z = nose, y = up from the ground the physics rests
    // on (origin y=0 is the surface). The definition width (11 m) is
    // the wingspan; the fuselage is ~1.85 m wide. Seat definitions put
    // the pilot at (+/-0.3, 0.8, 1.2), so the eye sits near y=2.42 and
    // the instrument panel top is kept below ~1.95. The cabin uses the
    // full shell height: glass band 1.76..2.40, ceiling liner at 2.50,
    // roof 2.49..2.63, wing on top at 2.70 — an earlier low roof /
    // fairing put the camera inside bodywork (verified white-out,
    // then fixed by raising the cabin top around the eye).
    // ------------------------------------------------------------------
    private static final int PLANE_BODY = 0xE8EAEC;
    private static final int PLANE_STRIPE = 0x2456A6;
    private static final int PLANE_SEAT = 0x7A6248;

    private static void drawPlane(VertexConsumer buffer, PoseStack.Pose entry,
                                  VehicleDefinition def, VehicleSyncPayload.Entry e,
                                  int lod, float propAngle, float doorOpen) {
        // --- fuselage: belly, cabin shell, roof, stripe ---
        box(buffer, entry, 0, 0.52, 0.3, 1.5, 0.24, 5.4, PLANE_BODY);
        // Lower shell stays below the cabin floor (0.80): a solid block
        // up to 1.375 used to fill the cabin and swallow the seats.
        box(buffer, entry, 0, 0.55, 0.65, 1.84, 0.5, 3.7, PLANE_BODY);
        box(buffer, entry, 0, 1.09, 2.47, 1.8, 0.58, 0.08, PLANE_BODY);
        box(buffer, entry, 0, 2.56, 0.55, 1.8, 0.14, 3.9, PLANE_BODY);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 0.945, 1.02, 0.65, 0.03, 0.22, 3.7, PLANE_STRIPE);
            double x = side * 0.92;
            // Item 7: the left wall carries the cabin door — a real
            // doorway (z -1.0..0.0) cut into the panels and the glass
            // band, closed by a sliding panel driven by the shared
            // doorOpen animation. The right wall stays solid.
            boolean doorSide = side < 0;
            if (doorSide) {
                box(buffer, entry, x, 1.09, -1.075, 0.06, 0.58, 0.15, PLANE_BODY);
                box(buffer, entry, x, 1.09, 1.175, 0.06, 0.58, 2.35, PLANE_BODY);
                box(buffer, entry, x, 1.57, -1.075, 0.06, 0.38, 0.15, PLANE_BODY);
                box(buffer, entry, x, 1.57, 1.175, 0.06, 0.38, 2.35, PLANE_BODY);
            } else {
                box(buffer, entry, x, 1.09, 0.6, 0.06, 0.58, 3.5, PLANE_BODY);
                box(buffer, entry, x, 1.57, 0.6, 0.06, 0.38, 3.5, PLANE_BODY);
            }
            if (lod <= 1) {
                if (doorSide) {
                    boxA(buffer, entry, x, 2.08, 1.125, 0.05, 0.64, 2.25, GLASS, GLASS_ALPHA);
                } else {
                    boxA(buffer, entry, x, 2.08, 0.6, 0.05, 0.64, 3.3, GLASS, GLASS_ALPHA);
                }
                for (double pz : new double[]{-1.02, 0.12, 1.26}) {
                    box(buffer, entry, x, 2.08, pz, 0.06, 0.66, 0.14, PLANE_BODY);
                }
                box(buffer, entry, x, 1.74, 0.6, 0.06, 0.1, 3.5, PLANE_BODY);
                box(buffer, entry, x, 2.42, 0.6, 0.06, 0.1, 3.5, PLANE_BODY);
                if (doorSide) {
                    // Sliding cabin door on the outer wall plane,
                    // travelling rearward as it opens, plus a step.
                    double cz = -0.5 - 1.02 * doorOpen;
                    box(buffer, entry, -0.96, 1.60, cz, 0.05, 1.60, 0.98, PLANE_BODY);
                    boxA(buffer, entry, -0.96, 2.08, cz, 0.055, 0.60, 0.80, GLASS, GLASS_ALPHA);
                    box(buffer, entry, -0.96, 1.02, cz, 0.055, 0.20, 0.98, PLANE_STRIPE);
                    box(buffer, entry, -0.99, 1.45, cz + 0.38, 0.03, 0.05, 0.18, TRIM);
                    box(buffer, entry, -1.02, 0.55, -0.5, 0.35, 0.07, 0.80, DARK_METAL);
                }
            } else {
                if (doorSide) {
                    box(buffer, entry, x, 2.08, 1.125, 0.06, 0.64, 2.25, 0x2A343C);
                    double cz = -0.5 - 1.02 * doorOpen;
                    box(buffer, entry, -0.96, 1.60, cz, 0.05, 1.60, 0.98, PLANE_BODY);
                } else {
                    box(buffer, entry, x, 2.08, 0.6, 0.06, 0.64, 3.3, 0x2A343C);
                }
            }
        }
        // Windshield: one sloped dark pane + centre post.
        if (lod <= 1) {
            boxT(buffer, entry, 0, 2.1, 2.32, 1.6, 1.0, 0.05, CAB_GLASS, CAB_GLASS_ALPHA, -40);
            box(buffer, entry, 0, 2.1, 2.36, 0.07, 1.0, 0.06, PLANE_BODY);
        }
        // --- nose cowl (stepped) + spinner + propeller ---
        box(buffer, entry, 0, 1.30, 2.85, 1.78, 1.5, 0.7, PLANE_BODY);
        box(buffer, entry, 0, 1.32, 3.55, 1.5, 1.34, 0.7, PLANE_BODY);
        box(buffer, entry, 0, 0.78, 3.55, 1.56, 0.18, 0.72, PLANE_STRIPE);
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * 0.78, 1.05, 3.3, 0.05, 0.3, 0.4, TRIM);
            }
            box(buffer, entry, -0.42, 0.95, 3.92, 0.3, 0.18, 0.05, 0xFFF6D8);
            if (e.lightsOn()) {
                boxA(buffer, entry, -0.42, 0.95, 4.15, 0.5, 0.35, 0.3, 0xFFF2B0, 0.8f);
            }
        }
        // Session 4 (Team PR): polished chrome spinner cone.
        box(buffer, entry, 0, 1.42, 4.0, 0.36, 0.36, 0.2, CHROME);
        drawPropeller(buffer, entry, e, propAngle);
        if (lod <= 1) {
            // Session 4 (Team PR): fuselage panel seams, chrome exhaust
            // tips, tread bands on the landing-gear tyres.
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * 0.955, 1.30, 0.6, 0.018, 0.03, 3.4, 0xB9BDC4);
                box(buffer, entry, side * 0.80, 0.90, 3.48, 0.05, 0.10, 0.28, CHROME);
                box(buffer, entry, side * 1.08, 0.30, 0.15, 0.26, 0.615, 0.07, 0x101013);
                box(buffer, entry, side * 1.08, 0.30, 0.45, 0.26, 0.615, 0.07, 0x101013);
            }
            box(buffer, entry, 0, 0.26, 2.67, 0.22, 0.535, 0.06, 0x101013);
            box(buffer, entry, 0, 0.26, 2.93, 0.22, 0.535, 0.06, 0x101013);
        }
        // --- wing (high, strut-braced) + nav lights ---
        box(buffer, entry, 0, 2.70, 0.55, def.width(), 0.13, 1.9, PLANE_BODY);
        // Fairing blends roof into wing; kept aft of and above the
        // pilot's eye (2.42) so the cockpit view is never inside it.
        box(buffer, entry, 0, 2.66, 0.1, 1.6, 0.1, 1.1, PLANE_BODY);
        if (lod <= 1) {
            // Session 3 enrichment: flap hinge line, pitot tube, blade
            // antenna, and a blinking tail beacon.
            box(buffer, entry, 0, 2.775, -0.28, def.width() - 0.6, 0.015, 0.05, TRIM);
            box(buffer, entry, -2.2, 2.52, 1.15, 0.04, 0.2, 0.04, DARK_METAL);
            box(buffer, entry, -2.2, 2.60, 1.32, 0.04, 0.04, 0.34, DARK_METAL);
            box(buffer, entry, 0, 2.80, -1.15, 0.035, 0.18, 0.22, 0x2A2A2E);
            boolean beaconOn = e.lightsOn() && (System.currentTimeMillis() / 700) % 2 == 0;
            box(buffer, entry, 0, 3.22, -3.85, 0.09, 0.09, 0.09, beaconOn ? 0xFF2222 : 0x7A1616);
            if (beaconOn) {
                boxA(buffer, entry, 0, 3.22, -3.85, 0.3, 0.3, 0.3, 0xFF2A2A, 0.5f);
            }
        }
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * 3.6, 2.70, -0.44, 3.4, 0.14, 0.1, TRIM);
                strut(buffer, entry, side * 0.80, 0.82, side * 2.35, 2.62, 0.95, 0.07, PLANE_BODY);
            }
        }
        int port = e.lightsOn() ? 0xFF2A2A : 0x7A1616;
        int stbd = e.lightsOn() ? 0x2AFF5A : 0x14662A;
        box(buffer, entry, def.width() / 2 - 0.04, 2.70, 0.9, 0.1, 0.1, 0.34, port);
        box(buffer, entry, -def.width() / 2 + 0.04, 2.70, 0.9, 0.1, 0.1, 0.34, stbd);
        // --- tail cone (stepped) + feathers ---
        box(buffer, entry, 0, 1.42, -1.85, 1.6, 1.5, 1.3, PLANE_BODY);
        box(buffer, entry, 0, 1.50, -2.95, 1.25, 1.25, 0.95, PLANE_BODY);
        box(buffer, entry, 0, 1.58, -3.65, 0.85, 1.0, 0.65, PLANE_BODY);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 0.815, 1.10, -1.85, 0.03, 0.2, 1.3, PLANE_STRIPE);
            box(buffer, entry, side * 0.645, 1.18, -2.95, 0.03, 0.18, 0.95, PLANE_STRIPE);
        }
        box(buffer, entry, 0, 2.02, -3.62, 3.6, 0.1, 0.95, PLANE_BODY);
        if (lod <= 1) {
            box(buffer, entry, 0, 2.02, -4.06, 3.6, 0.11, 0.1, TRIM);
        }
        box(buffer, entry, 0, 2.45, -3.72, 0.12, 0.95, 0.85, PLANE_BODY);
        box(buffer, entry, 0, 2.98, -3.80, 0.12, 0.38, 0.62, PLANE_BODY);
        box(buffer, entry, 0, 3.02, -3.80, 0.13, 0.3, 0.64, PLANE_STRIPE);
        box(buffer, entry, 0, 1.58, -4.02, 0.16, 0.12, 0.05, e.lightsOn() ? 0xFFFFFF : 0x9A9A9A);
        // --- fixed landing gear ---
        if (lod <= 1) {
            box(buffer, entry, 0, 0.40, 2.8, 0.09, 0.45, 0.09, 0x8A8F96);
            box(buffer, entry, 0, 0.26, 2.8, 0.2, 0.52, 0.52, TIRE);
            box(buffer, entry, 0, 0.26, 2.8, 0.22, 0.24, 0.24, HUB);
            for (double side : new double[]{-1, 1}) {
                strut(buffer, entry, side * 0.60, 0.66, side * 1.04, 0.36, 0.3, 0.09, 0x8A8F96);
                box(buffer, entry, side * 1.08, 0.30, 0.3, 0.24, 0.6, 0.6, TIRE);
                box(buffer, entry, side * 1.10, 0.30, 0.3, 0.26, 0.28, 0.28, HUB);
            }
        }
        if (lod == 0) {
            inside(() -> drawPlaneInterior(buffer, entry));
        }
    }

    /** Spinning two-blade propeller; a faint blur disc appears at speed. */
    private static void drawPropeller(VertexConsumer buffer, PoseStack.Pose entry,
                                      VehicleSyncPayload.Entry e, float propAngle) {
        if (Math.abs(e.speed()) > 0.5) {
            boxA(buffer, entry, 0, 1.42, 4.13, 2.45, 2.45, 0.02, 0x14161A, 0.13f);
        }
        boxZ(buffer, entry, 0, 1.42, 4.14, 0.17, 2.45, 0.05, 0x2A2A2E, 1f, propAngle);
        double rad = Math.toRadians(propAngle);
        double dx = -Math.sin(rad), dy = Math.cos(rad);
        for (double s : new double[]{-1, 1}) {
            boxZ(buffer, entry, s * dx * 1.08, 1.42 + s * dy * 1.08, 4.14,
                    0.18, 0.3, 0.055, 0xF2C230, 1f, propAngle);
        }
        box(buffer, entry, 0, 1.42, 4.15, 0.2, 0.2, 0.08, DARK_METAL);
    }

    private static void drawPlaneInterior(VertexConsumer buffer, PoseStack.Pose entry) {
        // Floor, ceiling liner, rear bulkhead, side liners.
        box(buffer, entry, 0, 0.80, 0.55, 1.66, 0.06, 3.5, 0x33353A);
        box(buffer, entry, 0, 2.50, 0.55, 1.6, 0.05, 3.4, 0xE4DFD2);
        box(buffer, entry, 0, 2.46, 0.4, 0.34, 0.03, 0.6, 0xFFF6D8);
        box(buffer, entry, 0, 1.62, -1.24, 1.7, 1.66, 0.06, 0xE6E1D4);
        for (double side : new double[]{-1, 1}) {
            if (side < 0) {
                // Doorway cut matching the outer wall (item 7): the
                // liner keeps its front segment and a header above the
                // door, so the opening is real from inside too.
                box(buffer, entry, side * 0.86, 1.95, 1.125, 0.05, 1.15, 2.25, 0xE6E1D4);
                box(buffer, entry, side * 0.86, 2.46, -0.5, 0.05, 0.13, 1.0, 0xE6E1D4);
            } else {
                box(buffer, entry, side * 0.86, 1.95, 0.6, 0.05, 1.15, 3.3, 0xE6E1D4);
            }
        }
        // Instrument panel + glareshield (top below the pilot's eye line).
        // Local +z is the nose, so the pilot (seat z=1.2) faces the
        // panel's REAR face at z=1.87. Root cause of the long-standing
        // "gauge plates never photograph" issue (2026-12-15): the sloped
        // face plate sat at z=2.17 and the gauge plates at z=2.31, i.e.
        // on the nose side of the opaque panel box (z 1.87..2.17) and
        // behind the glareshield (z 1.87..2.25, y 1.87..1.93) from the
        // pilot's eye (~y=2.42, z=1.2) — fully occluded. The earlier
        // "move plates forward z 2.15 -> 2.31" attempt moved them
        // further behind the panel. The face plate and gauges therefore
        // belong on the rear face, at z < 1.87.
        box(buffer, entry, 0, 1.62, 2.02, 1.66, 0.5, 0.3, 0x2B2F36);
        box(buffer, entry, 0, 1.90, 2.06, 1.66, 0.06, 0.38, TRIM);
        // Sloped face plate on the pilot side: top leaning toward the
        // nose (+z, pitch +12 in boxT's X-rotation) so the faces tilt
        // up toward the pilot's eye. Its top tip embeds in the panel
        // box; the visible surface stays rear of z=1.87.
        boxT(buffer, entry, 0, 1.63, 1.855, 1.58, 0.48, 0.04, 0x14161A, 1f, 12);
        // Two rows of gauges on that plate. Centres are the plate
        // centre offset along the plate's up vector (0, cos12, sin12)
        // and its rear normal (0, sin12, -cos12): main row up +0.09,
        // lower row up -0.13; bezel/face/needle step out along the
        // normal so nothing is coplanar with the plate or panel.
        // Main row top (y~1.83) stays below the glareshield (y>=1.87),
        // and the lower row clears the yokes' sightline from the eye.
        double[][] gauges = {{-0.60, 0x9FD8FF}, {-0.30, 0x9FD8FF}, {0.0, 0xE8E8E8},
                {0.30, 0x9FD8FF}, {0.60, 0xFFB300}};
        for (double[] g : gauges) {
            boxT(buffer, entry, g[0], 1.723, 1.852, 0.26, 0.26, 0.03, 0x0E1013, 1f, 12);
            boxT(buffer, entry, g[0], 1.727, 1.830, 0.21, 0.21, 0.025, (int) g[1], 1f, 12);
            boxT(buffer, entry, g[0], 1.731, 1.814, 0.03, 0.15, 0.015, 0x14161A, 1f, 12);
            boxT(buffer, entry, g[0], 1.727, 1.810, 0.06, 0.06, 0.015, 0x0E1013, 1f, 12);
        }
        double[][] lowerGauges = {{-0.60, 0x2AFF5A}, {-0.30, 0xE8E8E8}, {0.0, 0x9FD8FF},
                {0.30, 0xE8E8E8}, {0.60, 0xE53935}};
        for (double[] g : lowerGauges) {
            boxT(buffer, entry, g[0], 1.508, 1.806, 0.17, 0.17, 0.03, 0x0E1013, 1f, 12);
            boxT(buffer, entry, g[0], 1.512, 1.784, 0.13, 0.13, 0.025, (int) g[1], 1f, 12);
            boxT(buffer, entry, g[0], 1.516, 1.768, 0.02, 0.09, 0.015, 0x14161A, 1f, 12);
        }
        // Dual control yokes.
        for (double sx : new double[]{-0.3, 0.3}) {
            boxT(buffer, entry, sx, 1.26, 1.82, 0.06, 0.34, 0.06, TRIM, 1f, 24);
            boxT(buffer, entry, sx, 1.42, 1.72, 0.4, 0.3, 0.05, 0x1D2025, 1f, -14);
            box(buffer, entry, sx, 1.42, 1.745, 0.11, 0.11, 0.06, TRIM);
        }
        // Centre console with a throttle quadrant (red knob).
        box(buffer, entry, 0, 1.02, 1.3, 0.3, 0.38, 0.95, 0x24262A);
        boxT(buffer, entry, 0, 1.30, 1.52, 0.05, 0.2, 0.05, TRIM, 1f, 18);
        box(buffer, entry, 0, 1.42, 1.47, 0.09, 0.09, 0.09, 0xC22F2F);
        // Front seats (aligned with the definitions at x=+/-0.3, z=1.2)
        // and a rear pair.
        for (double sx : new double[]{-0.3, 0.3}) {
            drawPlaneSeat(buffer, entry, sx, 1.18);
        }
        for (double sx : new double[]{-0.42, 0.42}) {
            drawPlaneSeat(buffer, entry, sx, -0.35);
        }
    }

    private static void drawPlaneSeat(VertexConsumer buffer, PoseStack.Pose entry,
                                      double x, double z) {
        box(buffer, entry, x, 0.87, z, 0.4, 0.12, 0.4, TRIM);
        box(buffer, entry, x, 0.94, z, 0.54, 0.13, 0.52, PLANE_SEAT);
        boxT(buffer, entry, x, 1.26, z - 0.32, 0.54, 0.6, 0.13, PLANE_SEAT, 1f, -12);
        box(buffer, entry, x, 1.64, z - 0.40, 0.26, 0.15, 0.1, 0x63503A);
    }

    /** Diagonal strut in the XY plane at fixed z, from (x1,y1) to (x2,y2). */
    private static void strut(VertexConsumer buffer, PoseStack.Pose entry,
                              double x1, double y1, double x2, double y2,
                              double z, double thick, int rgb) {
        double dx = x2 - x1, dy = y2 - y1;
        double len = Math.hypot(dx, dy);
        double roll = Math.toDegrees(Math.atan2(-dx, dy));
        boxZ(buffer, entry, (x1 + x2) / 2, (y1 + y2) / 2, z, thick, len, thick, rgb, 1f, roll);
    }

    // ------------------------------------------------------------------
    // Water — passenger ferry (air/water enrichment session).
    // Local axes: +z = bow, y = up from the vehicle origin. The marine
    // physics rests the origin below the water surface by the draft
    // (0.35..0.75 of the 6 m definition height), so the waterline cuts
    // the hull near y=2.1 (empty) to y=2.9 (one rider). The hull is a
    // hollow shell (bottom plate + side shells + bulkheads + deck
    // plate) spanning y=0.2..3.3; the bridge driver seat is at
    // (0, 3.5, 10) and the passenger seats at (+/-2, 1.5, 0 / -4)
    // inside the below-deck cabin.
    // ------------------------------------------------------------------
    private static final int FERRY_HULL = 0x27333D;
    private static final int FERRY_FOUL = 0x74382C;
    private static final int FERRY_WHITE = 0xEDEEF0;
    private static final int FERRY_TEAL = 0x1F7A8C;
    private static final int FERRY_SEAT = 0x1F6E7A;
    private static final int FERRY_DECK = 0x8F979E;

    private static void drawFerry(VertexConsumer buffer, PoseStack.Pose entry,
                                  VehicleDefinition def, VehicleSyncPayload.Entry e, int lod,
                                  float doorOpen) {
        drawFerryHull(buffer, entry, lod);
        drawFerrySuperstructure(buffer, entry, e, lod, doorOpen);
        if (lod <= 1) {
            drawFerryDeckDetails(buffer, entry, e);
        }
        if (lod == 0) {
            inside(() -> drawFerryBridgeInterior(buffer, entry));
            inside(() -> drawFerryCabinInterior(buffer, entry));
            inside(() -> drawFerryLoungeInterior(buffer, entry));
        }
    }

    /** Stepped hollow hull: bottom plate, side shells, bulkheads, deck. */
    private static void drawFerryHull(VertexConsumer buffer, PoseStack.Pose entry, int lod) {
        // {centre z, length, width}: stern, mid-body, three bow steps.
        double[][] sections = {
                {-13.5, 3.0, 7.4}, {-2.0, 20.0, 8.0}, {9.75, 3.5, 7.3},
                {12.65, 2.3, 5.8}, {14.4, 1.2, 3.6}};
        for (double[] s : sections) {
            box(buffer, entry, 0, 0.35, s[0], s[2] - 0.1, 0.3, s[1], FERRY_FOUL);
            for (double side : new double[]{-1, 1}) {
                double x = side * (s[2] / 2 - 0.06);
                box(buffer, entry, x, 0.95, s[0], 0.12, 1.5, s[1], FERRY_FOUL);
                box(buffer, entry, x, 2.50, s[0], 0.12, 1.6, s[1], FERRY_HULL);
            }
            box(buffer, entry, 0, 3.30, s[0], s[2] - 0.15, 0.14, s[1], FERRY_DECK);
        }
        // Transverse bulkheads at the steps + transom stern.
        for (double[] b : new double[][]{{-12.0, 7.3}, {8.0, 7.9}, {11.5, 7.2}, {13.8, 5.7}}) {
            box(buffer, entry, 0, 1.75, b[0], b[1], 2.9, 0.1, FERRY_HULL);
        }
        box(buffer, entry, 0, 1.75, -14.97, 7.3, 2.9, 0.1, FERRY_HULL);
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * 4.03, 2.30, -2.0, 0.05, 0.2, 19.6, TRIM);
                // Session 4 (Team PR): boot-top stripe at the waterline.
                box(buffer, entry, side * 4.03, 2.02, -2.0, 0.04, 0.18, 19.6, 0x10151B);
                for (double pz = -9; pz <= 6; pz += 3) {
                    // Session 4 (Team PR): chrome porthole frame ring.
                    box(buffer, entry, side * 4.015, 3.02, pz, 0.03, 0.38, 0.38, CHROME);
                    box(buffer, entry, side * 4.02, 3.02, pz, 0.04, 0.28, 0.28, 0x10151B);
                }
            }
            box(buffer, entry, 0, 2.85, -15.06, 2.4, 0.5, 0.05, 0x10151B);
            box(buffer, entry, 0, 2.85, -15.095, 1.8, 0.34, 0.02, 0xEDEEF0); // name board
            box(buffer, entry, 0, 1.9, -15.04, 1.7, 1.5, 0.05, 0x14181D);
        }
    }

    /** Bridge block with window bands, mast, funnel, and the deckhouse. */
    private static void drawFerrySuperstructure(VertexConsumer buffer, PoseStack.Pose entry,
                                                VehicleSyncPayload.Entry e, int lod, float doorOpen) {
        double bf = 14.0, ba = 6.5, bw = 6.8;
        // Front face: panels around a dark window band.
        box(buffer, entry, 0, 3.86, bf - 0.05, bw, 1.0, 0.1, FERRY_WHITE);
        box(buffer, entry, 0, 5.66, bf - 0.05, bw, 0.44, 0.1, FERRY_WHITE);
        if (lod <= 1) {
            boxA(buffer, entry, 0, 4.92, bf - 0.05, bw - 0.7, 1.06, 0.08, CAB_GLASS, CAB_GLASS_ALPHA);
            // Session 4 (Team PR): sky-reflection band on the bridge glass.
            boxA(buffer, entry, 0.8, 4.98, bf + 0.002, 1.5, 0.85, 0.02, REFLECT, 0.15f);
            for (double px : new double[]{-2.25, 0, 2.25}) {
                box(buffer, entry, px, 4.92, bf - 0.04, 0.2, 1.06, 0.1, FERRY_WHITE);
            }
        } else {
            box(buffer, entry, 0, 4.92, bf - 0.05, bw - 0.7, 1.06, 0.1, 0x2A343C);
        }
        for (double side : new double[]{-1, 1}) {
            double x = side * (bw / 2 - 0.05);
            box(buffer, entry, x, 3.86, (bf + ba) / 2, 0.1, 1.0, bf - ba, FERRY_WHITE);
            box(buffer, entry, x, 5.66, (bf + ba) / 2, 0.1, 0.44, bf - ba, FERRY_WHITE);
            if (lod <= 1) {
                boxA(buffer, entry, x, 4.92, 11.0, 0.06, 1.06, 5.6, CAB_GLASS, CAB_GLASS_ALPHA);
                for (double pz : new double[]{9.4, 11.0, 12.6}) {
                    box(buffer, entry, x, 4.92, pz, 0.11, 1.06, 0.16, FERRY_WHITE);
                }
                box(buffer, entry, x, 4.92, 7.15, 0.1, 1.06, 1.3, FERRY_WHITE);
            } else {
                box(buffer, entry, x, 4.92, (bf + ba) / 2, 0.1, 1.06, bf - ba, 0x2A343C);
            }
            // Nav lights at the front corners: port (+x) red, starboard green.
            int nav = side > 0 ? (e.lightsOn() ? 0xFF2A2A : 0x7A1616)
                               : (e.lightsOn() ? 0x2AFF5A : 0x14662A);
            box(buffer, entry, side * (bw / 2 + 0.03), 4.55, bf - 0.35, 0.09, 0.16, 0.22, nav);
        }
        box(buffer, entry, 0, 4.61, ba + 0.05, bw, 2.5, 0.1, FERRY_WHITE);
        box(buffer, entry, 0.9, 4.32, ba - 0.02, 0.95, 1.9, 0.05, 0x3F444B);
        box(buffer, entry, 0, 5.95, (bf + ba) / 2, bw + 0.3, 0.18, (bf - ba) + 0.3, FERRY_WHITE);
        if (lod <= 1) {
            box(buffer, entry, 0, 6.18, 12.3, 0.3, 0.28, 0.3, 0xC9CDD3);
            // Session 3 enrichment: the radar bar now sweeps (4 s period),
            // and the bridge gains a pair of air horns.
            double radarAng = (System.currentTimeMillis() % 4000) / 4000.0 * 360.0;
            boxY(buffer, entry, 0, 6.38, 12.3, 1.7, 0.1, 0.32, FERRY_WHITE, 1f, radarAng);
            for (double hx : new double[]{-0.5, 0.5}) {
                box(buffer, entry, hx, 6.12, 13.55, 0.12, 0.12, 0.5, 0xC9CDD3);
            }
        }
        // Mast with yard and masthead light.
        box(buffer, entry, 0, 7.0, 13.2, 0.12, 1.9, 0.12, 0xC9CDD3);
        box(buffer, entry, 0, 7.45, 13.2, 1.5, 0.07, 0.07, 0xC9CDD3);
        box(buffer, entry, 0, 8.0, 13.2, 0.15, 0.15, 0.15, e.lightsOn() ? 0xFFF6D8 : 0xB9BDC4);
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 8.0, 13.2, 0.5, 0.5, 0.5, 0xFFF2B0, 0.7f);
        }
        // Funnel between the bridge block and the deckhouse.
        box(buffer, entry, 0, 4.05, 4.6, 1.8, 1.4, 2.7, FERRY_WHITE);
        box(buffer, entry, 0, 5.25, 4.6, 1.55, 1.15, 2.3, FERRY_WHITE);
        box(buffer, entry, 0, 5.32, 4.6, 1.6, 0.42, 2.35, FERRY_TEAL);
        box(buffer, entry, 0, 5.92, 4.6, 1.6, 0.22, 2.35, 0x1E1E21);
        drawFerryDeckhouse(buffer, entry, lod, doorOpen);
    }

    /** Mid-ship deckhouse with a window band and life-raft canisters. */
    private static void drawFerryDeckhouse(VertexConsumer buffer, PoseStack.Pose entry, int lod,
                                           float doorOpen) {
        double f = 2.0, a = -6.0, w = 6.2;
        for (double side : new double[]{-1, 1}) {
            double x = side * (w / 2 - 0.05);
            box(buffer, entry, x, 3.68, (f + a) / 2, 0.1, 0.64, f - a, FERRY_WHITE);
            box(buffer, entry, x, 4.85, (f + a) / 2, 0.1, 0.3, f - a, FERRY_WHITE);
            if (lod <= 1) {
                boxA(buffer, entry, x, 4.35, (f + a) / 2, 0.06, 0.68, f - a - 0.3, GLASS, GLASS_ALPHA);
                for (double pz = a + 1.3; pz < f - 0.4; pz += 1.9) {
                    box(buffer, entry, x, 4.35, pz, 0.11, 0.7, 0.14, FERRY_WHITE);
                }
            } else {
                box(buffer, entry, x, 4.35, (f + a) / 2, 0.1, 0.68, f - a, 0x2A343C);
            }
        }
        box(buffer, entry, 0, 3.68, f - 0.05, w, 0.64, 0.1, FERRY_WHITE);
        box(buffer, entry, 0, 4.85, f - 0.05, w, 0.3, 0.1, FERRY_WHITE);
        if (lod <= 1) {
            boxA(buffer, entry, 0, 4.35, f - 0.05, w - 0.8, 0.68, 0.08, GLASS, GLASS_ALPHA);
        } else {
            box(buffer, entry, 0, 4.35, f - 0.05, w - 0.8, 0.68, 0.1, 0x2A343C);
        }
        // Aft wall with a real doorway (x -1.4..-0.4) closed by a
        // sliding door panel on the outer face (item 7), driven by the
        // shared doorOpen animation like every other vehicle type.
        box(buffer, entry, -2.25, 4.18, a + 0.05, 1.7, 1.64, 0.1, FERRY_WHITE);
        box(buffer, entry, 1.35, 4.18, a + 0.05, 3.5, 1.64, 0.1, FERRY_WHITE);
        double doorX = -0.9 + 1.0 * doorOpen;
        box(buffer, entry, doorX, 4.15, a - 0.02, 0.98, 1.64, 0.05, 0x3F444B);
        box(buffer, entry, doorX + 0.32, 4.15, a - 0.055, 0.05, 0.22, 0.03, FERRY_WHITE);
        box(buffer, entry, 0, 5.06, (f + a) / 2, w + 0.3, 0.14, (f - a) + 0.3, FERRY_WHITE);
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * 2.55, 5.32, -2.0, 1.0, 0.42, 3.0, 0xE86A17);
            }
        }
    }

    /** Bulwark, aft-deck benches, life rings, anchor winch, stern light. */
    private static void drawFerryDeckDetails(VertexConsumer buffer, PoseStack.Pose entry,
                                             VehicleSyncPayload.Entry e) {
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 3.82, 3.66, -2.75, 0.09, 0.6, 18.5, FERRY_WHITE);
            box(buffer, entry, side * 3.82, 3.99, -2.75, 0.13, 0.07, 18.5, FERRY_TEAL);
        }
        box(buffer, entry, 0, 3.66, -14.8, 7.3, 0.6, 0.09, FERRY_WHITE);
        box(buffer, entry, 0, 3.99, -14.8, 7.3, 0.07, 0.13, FERRY_TEAL);
        box(buffer, entry, 0, 3.58, 14.45, 1.15, 0.4, 0.75, DARK_METAL);
        // Session 3 enrichment: stowed bow anchors beside the windlass,
        // and deck-edge lights that come on with the ship's lights.
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 1.35, 3.62, 14.35, 0.14, 0.55, 0.3, DARK_METAL);
        }
        if (e.lightsOn()) {
            for (double side : new double[]{-1, 1}) {
                for (double lz = -12; lz <= 6; lz += 3) {
                    box(buffer, entry, side * 3.82, 4.06, lz, 0.12, 0.06, 0.12, 0xFFF6D8);
                }
            }
        }
        box(buffer, entry, 0, 3.66, 14.92, 3.3, 0.55, 0.08, FERRY_WHITE);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 3.15, 3.78, -10.5, 0.55, 0.12, 6.2, 0x8A6F4D);
            box(buffer, entry, side * 3.44, 4.12, -10.5, 0.09, 0.6, 6.2, 0x8A6F4D);
            box(buffer, entry, side * 3.76, 3.85, -8.0, 0.06, 0.5, 0.5, 0xE86A17);
            box(buffer, entry, side * 3.76, 3.85, -11.0, 0.06, 0.5, 0.5, FERRY_WHITE);
        }
        box(buffer, entry, 0, 3.6, -14.95, 0.14, 0.14, 0.14, e.lightsOn() ? 0xFFF6D8 : 0xB9BDC4);
    }

    /** Bridge interior: helm console, ship's wheel, captain seat, chart table. */
    private static void drawFerryBridgeInterior(VertexConsumer buffer, PoseStack.Pose entry) {
        box(buffer, entry, 0, 3.42, 10.25, 6.5, 0.08, 7.2, 0x3A3F45);
        box(buffer, entry, 0, 5.82, 10.25, 6.5, 0.06, 7.2, 0xEAE7DE);
        box(buffer, entry, 0, 5.78, 10.5, 1.8, 0.03, 0.5, 0xFFF6D8);
        box(buffer, entry, 0, 4.08, 13.55, 6.3, 0.5, 0.55, 0x2B2F36);
        // Helm console in front of the driver seat (0, 3.5, 10).
        box(buffer, entry, 0, 3.95, 11.6, 2.6, 1.06, 0.7, 0x2B2F36);
        boxT(buffer, entry, 0, 4.44, 11.78, 2.6, 0.42, 0.08, 0x1D2025, 1f, -22);
        box(buffer, entry, -0.7, 4.52, 11.86, 0.3, 0.2, 0.03, 0x9FD8FF);
        box(buffer, entry, -0.25, 4.52, 11.86, 0.3, 0.2, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.45, 4.52, 11.86, 0.42, 0.26, 0.03, 0x7FE0A8);
        // Ship's wheel on a pedestal.
        box(buffer, entry, 0, 3.82, 11.02, 0.2, 0.75, 0.2, 0x555A60);
        boxT(buffer, entry, 0, 4.32, 10.98, 0.88, 0.88, 0.06, 0x6E4F30, 1f, -12);
        box(buffer, entry, 0, 4.32, 11.02, 0.18, 0.18, 0.1, DARK_METAL);
        // Captain seat (aligned with the driver seat definition).
        box(buffer, entry, 0, 3.52, 10.0, 0.34, 0.24, 0.34, 0x555A60);
        box(buffer, entry, 0, 3.70, 9.95, 0.62, 0.14, 0.56, 0x37414F);
        boxT(buffer, entry, 0, 4.08, 9.62, 0.62, 0.68, 0.13, 0x37414F, 1f, -10);
        // Chart table aft.
        box(buffer, entry, -1.9, 3.68, 7.6, 1.5, 0.6, 0.75, 0x2B2F36);
        box(buffer, entry, -1.9, 4.0, 7.6, 1.7, 0.07, 0.95, 0x8A6F4D);
        box(buffer, entry, -1.9, 4.06, 7.6, 1.2, 0.02, 0.7, 0xEDEEF0);
    }

    /** Below-deck passenger cabin inside the hull (z -9.5..6). */
    private static void drawFerryCabinInterior(VertexConsumer buffer, PoseStack.Pose entry) {
        box(buffer, entry, 0, 1.36, -1.75, 6.6, 0.08, 15.5, 0x2E4A5A);
        box(buffer, entry, 0, 1.415, -2.0, 1.1, 0.02, 14.0, 0x274B63);
        box(buffer, entry, 0, 3.20, -1.75, 6.6, 0.07, 15.5, 0xEAE7DE);
        for (double lx : new double[]{-1.2, 1.2}) {
            box(buffer, entry, lx, 3.155, -1.75, 0.2, 0.02, 14.5, 0xFFF6D8);
        }
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 3.32, 2.28, -1.75, 0.06, 1.78, 15.5, 0xE6E1D4);
            box(buffer, entry, side * 3.32, 2.98, -1.75, 0.06, 0.3, 15.5, FERRY_TEAL);
        }
        box(buffer, entry, 0, 2.28, 6.02, 6.6, 1.8, 0.07, 0xE6E1D4);
        box(buffer, entry, 0, 2.28, -9.52, 6.6, 1.8, 0.07, 0xE6E1D4);
        // Stair block up toward the deck hatch (forward end).
        box(buffer, entry, -2.2, 1.62, 5.6, 1.1, 0.45, 0.8, 0x555A60);
        box(buffer, entry, -2.2, 2.07, 5.15, 1.1, 0.45, 0.8, 0x555A60);
        box(buffer, entry, -2.2, 2.52, 4.7, 1.1, 0.45, 0.8, 0x555A60);
        box(buffer, entry, -2.2, 3.16, 5.15, 1.3, 0.05, 1.9, 0x14181D);
        // 2+2 seat rows; the rows at z=0 and z=-4 carry the seat definitions.
        for (double rz : new double[]{2.0, 0.0, -2.0, -4.0, -6.0, -8.0}) {
            for (double sx : new double[]{-1.95, 1.95}) {
                box(buffer, entry, sx, 1.58, rz, 1.1, 0.14, 0.55, FERRY_SEAT);
                boxT(buffer, entry, sx, 1.94, rz - 0.33, 1.1, 0.62, 0.13, FERRY_SEAT, 1f, -10);
                box(buffer, entry, sx, 2.32, rz - 0.40, 1.1, 0.12, 0.16, 0xE8E8E8);
            }
        }
    }

    /** Deckhouse lounge interior (visual only; no seat definitions here). */
    private static void drawFerryLoungeInterior(VertexConsumer buffer, PoseStack.Pose entry) {
        box(buffer, entry, 0, 3.42, -2.0, 5.9, 0.08, 7.7, 0x55534E);
        box(buffer, entry, 0, 4.94, -2.0, 5.9, 0.06, 7.7, 0xEAE7DE);
        for (double rz : new double[]{0.9, -0.5, -1.9, -3.3}) {
            for (double sx : new double[]{-1.55, 1.55}) {
                box(buffer, entry, sx, 3.62, rz, 1.05, 0.14, 0.52, FERRY_SEAT);
                boxT(buffer, entry, sx, 3.96, rz - 0.31, 1.05, 0.6, 0.13, FERRY_SEAT, 1f, -10);
            }
        }
    }

    // ------------------------------------------------------------------
    // Road vehicles — enriched exterior + interior (interrupt session).
    // Local axes match the trains: +z = front, y = up from the vehicle
    // origin (ground level). The rider-follow leaves the player's eye
    // near origin + 1.62, so dashboards are kept below that line, as
    // with the rail cab in session 7.
    // ------------------------------------------------------------------
    private static final int TIRE = 0x1B1B1E;
    private static final int HUB = 0xB9BDC4;
    private static final int TRIM = 0x24262A;
    private static final int SEAT_FABRIC = 0x46505C;
    private static final int POLE = 0xC9A227;

    private static void drawRoad(VertexConsumer buffer, PoseStack.Pose entry,
                                 VehicleDefinition def, VehicleSyncPayload.Entry e,
                                 int lod, float doorOpen) {
        if (def.id().equals("ut:city_bus")) {
            drawBus(buffer, entry, def, e, lod, doorOpen);
        } else if (def.id().equals("ut:taxi")) {
            drawTaxi(buffer, entry, def, e, lod, doorOpen);
        } else if (def.id().equals("ut:freight_truck")) {
            drawTruck(buffer, entry, def, e, lod, doorOpen);
        } else {
            drawCar(buffer, entry, def, e, lod, doorOpen);
        }
    }

    /**
     * Alloy-look wheel (session 3 enrichment): tyre, hub cap and three
     * crossed spoke bars on the outer face. The bars pitch around the
     * axle axis (X), giving a six-spoke read at screenshot distance.
     */
    private static void alloyWheel(VertexConsumer buffer, PoseStack.Pose entry,
                                   double x, double y, double z, double thick, double radius,
                                   double outerX) {
        box(buffer, entry, x, y, z, thick, radius * 2, radius * 2, TIRE);
        // Session 4 (Team PR): tread bands — two recessed groove rings
        // and a raised centre rib around the rolling faces, so the
        // tyre reads as treaded rubber instead of a plain black cube;
        // plus a sidewall ring behind the hub on the outer face.
        for (double off : new double[]{-0.30, 0.30}) {
            box(buffer, entry, x + off * thick, y, z, thick * 0.16,
                    radius * 2 + 0.028, radius * 2 + 0.028, 0x101013);
        }
        box(buffer, entry, x, y, z, thick * 0.30, radius * 2 + 0.014, radius * 2 + 0.014, 0x232327);
        double outSign = Math.signum(outerX - x);
        box(buffer, entry, outerX - outSign * 0.055, y, z, 0.03,
                radius * 1.52, radius * 1.52, 0x232327);
        box(buffer, entry, outerX, y, z, 0.05, radius * 0.52, radius * 0.52, HUB);
        for (double ang : new double[]{10, 70, 130}) {
            boxT(buffer, entry, outerX, y, z, 0.04, radius * 1.62, radius * 0.30, HUB, 1f, ang);
        }
        // Chrome rim lip: four thin strips forming a ring around the
        // hub face (a solid plate would hide the spokes).
        double lip = radius * 0.64, lx = outerX + outSign * 0.026;
        box(buffer, entry, lx, y + lip / 2, z, 0.018, 0.045, lip, CHROME);
        box(buffer, entry, lx, y - lip / 2, z, 0.018, 0.045, lip, CHROME);
        box(buffer, entry, lx, y, z + lip / 2, 0.018, lip, 0.045, CHROME);
        box(buffer, entry, lx, y, z - lip / 2, 0.018, lip, 0.045, CHROME);
    }

    /**
     * Session 4 (Team PR): shared photoreal detail pass for the sedan
     * body (city car + taxi): chrome window surrounds, reflective
     * mirror faces, grille slats, LED light strips, a full-width rear
     * light bar, plate frames, wheel-arch lips and a chrome exhaust
     * tip. Pure overlay geometry at LOD &lt;= 1; the door panels drawn
     * at LOD 0 already carry their own handles and trim.
     */
    private static void drawSedanDetails(VertexConsumer buffer, PoseStack.Pose entry,
                                         VehicleDefinition def, VehicleSyncPayload.Entry e) {
        double L = def.length(), W = def.width();
        // Grille slats over the front trim panel + LED daytime strips
        // inside the headlight lenses.
        for (double gy : new double[]{0.455, 0.52, 0.585}) {
            box(buffer, entry, 0, gy, L / 2 + 0.035, 0.92, 0.028, 0.02, CHROME);
        }
        for (double hx : new double[]{-0.58, 0.58}) {
            box(buffer, entry, hx, 0.715, L / 2 + 0.062, 0.34, 0.028, 0.015, 0xFFFFFF);
        }
        // Full-width rear light bar joining the tail lamps.
        int bar = e.lightsOn() ? 0xFF4040 : 0xA32424;
        box(buffer, entry, 0, 0.70, -L / 2 - 0.018, 1.58, 0.055, 0.025, bar);
        // Plate frames (the plates themselves are drawn by the body pass).
        box(buffer, entry, 0, 0.50, L / 2 + 0.018, 0.58, 0.21, 0.015, TRIM);
        box(buffer, entry, 0, 0.50, -L / 2 - 0.018, 0.58, 0.21, 0.015, TRIM);
        for (double side : new double[]{-1, 1}) {
            double xo = side * (W / 2 + 0.006);
            // Chrome window surrounds: top rail + waist line.
            box(buffer, entry, xo, 2.315, -0.35, 0.02, 0.032, 3.3, CHROME);
            box(buffer, entry, xo, 0.90, -0.29, 0.02, 0.03, 2.44, CHROME);
            // Reflective mirror face on the outer side of the mirror.
            box(buffer, entry, side * (W / 2 + 0.098), 1.60, 1.28, 0.014, 0.10, 0.18, MIRROR);
            // Wheel-arch lips.
            for (double sz : new double[]{-1, 1}) {
                box(buffer, entry, side * 0.80, 0.70, sz * 1.45, 0.30, 0.055, 0.86, TRIM);
            }
            // Sill chrome line.
            box(buffer, entry, xo, 0.35, -0.29, 0.018, 0.025, 2.44, CHROME);
        }
        // Windshield sky-reflection band (slanted with the glass,
        // offset a shade along its normal so it never z-fights).
        boxT(buffer, entry, -0.28, 1.70, 1.05, 0.50, 1.70, 0.015, REFLECT, 0.16f, -49);
        // Chrome exhaust tip, rear right, with a dark bore.
        box(buffer, entry, 0.55, 0.20, -L / 2 - 0.03, 0.17, 0.075, 0.09, CHROME);
        box(buffer, entry, 0.55, 0.20, -L / 2 - 0.055, 0.11, 0.04, 0.03, 0x0A0A0C);
    }

    /** Spans of [start, end] that remain after cutting out doorway spans. */
    private static java.util.List<double[]> wallSegments(double start, double end, double[][] doors) {
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        double prev = start;
        for (double[] d : doors) {
            segs.add(new double[]{prev, d[0] - d[1] / 2});
            prev = d[0] + d[1] / 2;
        }
        segs.add(new double[]{prev, end});
        return segs;
    }

    // ---------------- City car (4.4 x 1.8 x 2.38) ----------------
    // Session 2 (low-ceiling fix): the cabin was raised from the
    // original 1.5 m profile — roof panel 1.40 -> 1.70, glass band and
    // pillars +0.16, interior liner 1.345 -> 1.635 — and the seated
    // camera now uses a sitting eye height (see RiderViewSmoother),
    // so the driver's eye (seat 0.5 + 0.95 = 1.45) sits below the
    // liner (underside 1.615) and inside the glass band (0.91..1.57)
    // instead of above the roof.
    // Session 2 follow-up (third-person head clearance): in the F5
    // view the seated player MODEL still poked through that roof —
    // the vanilla riding pose puts the head top at seat + ~1.55, i.e.
    // 2.05 with the old seat 0.5, above the 1.745 roof. The cabin is
    // raised once more (roof panel 1.70 -> 2.085, liner underside
    // 2.00, glass band stretched to 0.91..1.97) AND the seats drop
    // 0.5 -> 0.4 (head top ~1.95, now under the liner), with the
    // interior floor / cushions / floor pan shifted to match. The
    // sitting eye height formula (def height 2.15 - seat 0.4 - 0.30
    // = 1.45; eye at 1.85) keeps the first-person cabin view: dash
    // below, liner 0.15 above the eye, glass band all around.
    // Second follow-up (measured): the 2.15 cabin STILL let the head
    // poke ~0.17 above the roof panel in a flat-ground F5 check
    // (screenshots/fix2-31-car-cyc1) -- the rendered head top is at
    // seat + ~1.90, not ~1.55. Cabin raised again (roof panel 2.32,
    // liner underside 2.25, glass band 0.91..2.27) and the seats drop
    // to 0.3 (head top ~2.20, clear of the liner); definition height
    // 2.38. The eye formula now clamps at the vanilla 1.62, so the
    // first-person eye sits at 0.3 + 1.62 = 1.92 with the liner
    // 0.33 above it.
    private static void drawCar(VertexConsumer buffer, PoseStack.Pose entry,
                                VehicleDefinition def, VehicleSyncPayload.Entry e,
                                int lod, float doorOpen) {
        double L = def.length(), W = def.width();
        int body = 0x3A6EA5;
        // Doorways per side: front door and rear door (centre, width).
        double[][] doors = {{0.32, 1.2}, {-0.92, 1.16}};

        // Floor pan / underbody.
        box(buffer, entry, 0, 0.26, 0, W - 0.1, 0.2, L - 0.1, UNDERFRAME);
        // Front and rear clips (nose + trunk sections, full width).
        box(buffer, entry, 0, 0.52, 1.72, W, 0.62, 0.96, body);
        box(buffer, entry, 0, 0.52, -1.87, W, 0.62, 0.66, body);
        boxT(buffer, entry, 0, 0.85, 1.70, W - 0.16, 0.09, 0.9, body, 1f, 10); // sloped hood
        // Side lower panels between the clips, segmented at the doorways,
        // plus a rocker sill under the door zone.
        for (double side : new double[]{-1, 1}) {
            double x = side * (W / 2 - 0.025);
            for (double[] s : wallSegments(0.92, 1.24, new double[][]{})) {
                box(buffer, entry, x, 0.52, (s[0] + s[1]) / 2, 0.05, 0.62, s[1] - s[0], body);
            }
            box(buffer, entry, x, 0.52, -1.51, 0.05, 0.62, 0.06, body); // rear filler
            box(buffer, entry, x, 0.52, -0.31, 0.05, 0.62, 0.06, body); // B-pillar base
            box(buffer, entry, side * (W / 2 - 0.02), 0.27, -0.29, 0.06, 0.14, 2.44, TRIM); // sill
            // Fixed side glass outside the door zone + pillars.
            boxA(buffer, entry, side * (W / 2 - 0.015), 1.59, 1.06, 0.05, 1.36, 0.28, GLASS, GLASS_ALPHA);
            boxA(buffer, entry, side * (W / 2 - 0.015), 1.59, -1.70, 0.05, 1.36, 0.40, GLASS, GLASS_ALPHA);
            box(buffer, entry, side * (W / 2 - 0.01), 1.59, -0.31, 0.06, 1.36, 0.09, body); // B-pillar
            box(buffer, entry, side * (W / 2 - 0.01), 1.59, -1.96, 0.06, 1.36, 0.14, body); // C-pillar
            box(buffer, entry, side * (W / 2 - 0.03), 2.275, -0.35, 0.08, 0.08, 3.3, body); // roof rail
        }
        // Raked windshield and rear glass, roof panel.
        boxT(buffer, entry, 0, 1.66, 1.02, W - 0.16, 1.98, 0.05, GLASS, GLASS_ALPHA, -49);
        boxT(buffer, entry, 0, 1.665, -1.78, W - 0.2, 1.54, 0.05, GLASS, GLASS_ALPHA, 37);
        box(buffer, entry, 0, 2.32, -0.5, W - 0.12, 0.09, 2.3, body);
        if (lod <= 1) {
            // Session 3 enrichment: tinted shade band at the top of the
            // windshield, wipers resting at its base, shark-fin antenna.
            boxT(buffer, entry, 0, 2.13, 0.48, W - 0.2, 0.5, 0.055, CAB_GLASS, CAB_GLASS_ALPHA, -49);
            for (double wx : new double[]{-0.42, 0.42}) {
                boxT(buffer, entry, wx, 1.13, 1.60, 0.55, 0.045, 0.03, TRIM, 1f, -49);
            }
            boxT(buffer, entry, 0, 2.44, -1.55, 0.06, 0.15, 0.32, body, 1f, -12);
        }
        // Lamps, grille, bumpers, plate.
        for (double hx : new double[]{-0.58, 0.58}) {
            box(buffer, entry, hx, 0.68, L / 2 + 0.01, 0.4, 0.14, 0.05, 0xFFF6D8);
            box(buffer, entry, hx, 0.68, L / 2 + 0.045, 0.2, 0.08, 0.02, 0xFFFFFF); // lens core
        }
        box(buffer, entry, 0, 0.50, L / 2 + 0.03, 0.5, 0.14, 0.03, 0xE8E8E8); // front plate
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * (W / 2 + 0.005), 0.95, 1.18, 0.03, 0.06, 0.18, 0xFF9F1C);
            }
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 0.68, L / 2 + 0.12, 1.5, 0.3, 0.2, 0xFFF2B0, 0.85f);
        }
        int tail = e.lightsOn() ? 0xFF3030 : 0x8E1F1F;
        for (double hx : new double[]{-0.6, 0.6}) {
            box(buffer, entry, hx, 0.70, -L / 2 - 0.01, 0.38, 0.12, 0.05, tail);
        }
        box(buffer, entry, 0, 0.52, L / 2 + 0.01, 1.05, 0.16, 0.04, TRIM);
        box(buffer, entry, 0, 0.30, L / 2 - 0.02, W - 0.1, 0.22, 0.08, TRIM);
        box(buffer, entry, 0, 0.30, -L / 2 + 0.02, W - 0.1, 0.22, 0.08, TRIM);
        box(buffer, entry, 0, 0.50, -L / 2 - 0.02, 0.5, 0.14, 0.03, 0xE8E8E8);
        // Wheels and mirrors.
        if (lod <= 1) {
            for (double sx : new double[]{-1, 1}) {
                for (double sz : new double[]{-1, 1}) {
                    alloyWheel(buffer, entry, sx * 0.8, 0.33, sz * 1.45, 0.26, 0.33, sx * 0.945);
                }
                box(buffer, entry, sx * (W / 2 + 0.07), 1.60, 1.28, 0.05, 0.13, 0.22, TRIM);
                box(buffer, entry, sx * (W / 2 + 0.02), 1.68, 1.30, 0.14, 0.04, 0.04, TRIM); // mirror arm
            }
        }
        if (lod <= 1) {
            drawSedanDetails(buffer, entry, def, e);
        }
        // Sliding door panels with glass inserts and inner trim.
        if (lod == 0) {
            for (double side : new double[]{-1, 1}) {
                double x = side * (W / 2 + 0.02);
                for (int i = 0; i < doors.length; i++) {
                    double slide = (i == 0 ? -0.82 : 0.82) * doorOpen;
                    double cz = doors[i][0] + slide, w = doors[i][1];
                    box(buffer, entry, x, 0.62, cz, 0.05, 0.68, w - 0.06, body);
                    boxA(buffer, entry, x, 1.59, cz, 0.05, 1.28, w - 0.2, GLASS, GLASS_ALPHA);
                    box(buffer, entry, side * (W / 2 + 0.055), 0.80, cz - w / 2 + 0.22, 0.03, 0.05, 0.22, TRIM);
                    box(buffer, entry, side * (W / 2 - 0.05), 0.60, cz, 0.04, 0.34, w - 0.1, 0x3F454E);
                }
            }
            inside(() -> drawCarInterior(buffer, entry));
        }
    }

    // ---------------- Taxi (4.4 x 1.8 x 2.38, city-car based) ----------------
    // Improvement session 2, team C: the city car body in taxi livery —
    // yellow paint, a black/white checker band along both flanks, and
    // the roof sign that makes it recognisable as a taxi from afar.
    // Geometry matches the city car exactly (same definition size and
    // seat layout), so the shared interior below fits unchanged.
    // Session 2 follow-up: the taxi initially kept the pre-raise 1.5 m
    // profile (and its roof sign floated above that low roof); it now
    // shares the city car's raised 2.38 m cabin, so the shared liner
    // (underside 2.25) sits below its roof panel (2.275..2.365) instead
    // of poking through it, and seated heads clear the roof in the
    // third-person view just like the city car.
    private static void drawTaxi(VertexConsumer buffer, PoseStack.Pose entry,
                                 VehicleDefinition def, VehicleSyncPayload.Entry e,
                                 int lod, float doorOpen) {
        double L = def.length(), W = def.width();
        int body = 0xDFA00C;
        double[][] doors = {{0.32, 1.2}, {-0.92, 1.16}};

        box(buffer, entry, 0, 0.26, 0, W - 0.1, 0.2, L - 0.1, UNDERFRAME);
        box(buffer, entry, 0, 0.52, 1.72, W, 0.62, 0.96, body);
        box(buffer, entry, 0, 0.52, -1.87, W, 0.62, 0.66, body);
        boxT(buffer, entry, 0, 0.85, 1.70, W - 0.16, 0.09, 0.9, body, 1f, 10);
        for (double side : new double[]{-1, 1}) {
            double x = side * (W / 2 - 0.025);
            for (double[] s : wallSegments(0.92, 1.24, new double[][]{})) {
                box(buffer, entry, x, 0.52, (s[0] + s[1]) / 2, 0.05, 0.62, s[1] - s[0], body);
            }
            box(buffer, entry, x, 0.52, -1.51, 0.05, 0.62, 0.06, body);
            box(buffer, entry, x, 0.52, -0.31, 0.05, 0.62, 0.06, body);
            box(buffer, entry, side * (W / 2 - 0.02), 0.27, -0.29, 0.06, 0.14, 2.44, TRIM);
            boxA(buffer, entry, side * (W / 2 - 0.015), 1.59, 1.06, 0.05, 1.36, 0.28, GLASS, GLASS_ALPHA);
            boxA(buffer, entry, side * (W / 2 - 0.015), 1.59, -1.70, 0.05, 1.36, 0.40, GLASS, GLASS_ALPHA);
            box(buffer, entry, side * (W / 2 - 0.01), 1.59, -0.31, 0.06, 1.36, 0.09, body);
            box(buffer, entry, side * (W / 2 - 0.01), 1.59, -1.96, 0.06, 1.36, 0.14, body);
            box(buffer, entry, side * (W / 2 - 0.03), 2.275, -0.35, 0.08, 0.08, 3.3, body);
            // Checker band along the flank.
            if (lod <= 1) {
                for (int i = 0; i < 8; i++) {
                    int c = i % 2 == 0 ? 0x14161A : 0xF2F2F2;
                    box(buffer, entry, side * (W / 2 + 0.005), 0.88, -1.55 + i * 0.4,
                            0.03, 0.15, 0.38, c);
                }
            }
        }
        boxT(buffer, entry, 0, 1.66, 1.02, W - 0.16, 1.98, 0.05, GLASS, GLASS_ALPHA, -49);
        boxT(buffer, entry, 0, 1.665, -1.78, W - 0.2, 1.54, 0.05, GLASS, GLASS_ALPHA, 37);
        box(buffer, entry, 0, 2.32, -0.5, W - 0.12, 0.09, 2.3, body);
        if (lod <= 1) {
            // Session 3 enrichment: windshield shade band + wipers.
            boxT(buffer, entry, 0, 2.13, 0.48, W - 0.2, 0.5, 0.055, CAB_GLASS, CAB_GLASS_ALPHA, -49);
            for (double wx : new double[]{-0.42, 0.42}) {
                boxT(buffer, entry, wx, 1.13, 1.60, 0.55, 0.045, 0.03, TRIM, 1f, -49);
            }
        }
        // Roof sign: dark base + the sign box, lit brighter with the lights.
        box(buffer, entry, 0, 2.405, -0.35, 0.82, 0.08, 0.38, TRIM);
        int sign = e.lightsOn() ? 0xFFD75E : 0xFFF3D6;
        box(buffer, entry, 0, 2.53, -0.35, 0.74, 0.17, 0.32, sign);
        box(buffer, entry, 0, 2.53, -0.35, 0.78, 0.10, 0.20, 0xD8402A);
        for (double hx : new double[]{-0.58, 0.58}) {
            box(buffer, entry, hx, 0.68, L / 2 + 0.01, 0.4, 0.14, 0.05, 0xFFF6D8);
            box(buffer, entry, hx, 0.68, L / 2 + 0.045, 0.2, 0.08, 0.02, 0xFFFFFF); // lens core
        }
        box(buffer, entry, 0, 0.50, L / 2 + 0.03, 0.5, 0.14, 0.03, 0xE8E8E8); // front plate
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 0.68, L / 2 + 0.12, 1.5, 0.3, 0.2, 0xFFF2B0, 0.85f);
        }
        int tail = e.lightsOn() ? 0xFF3030 : 0x8E1F1F;
        for (double hx : new double[]{-0.6, 0.6}) {
            box(buffer, entry, hx, 0.70, -L / 2 - 0.01, 0.38, 0.12, 0.05, tail);
        }
        box(buffer, entry, 0, 0.52, L / 2 + 0.01, 1.05, 0.16, 0.04, TRIM);
        box(buffer, entry, 0, 0.30, L / 2 - 0.02, W - 0.1, 0.22, 0.08, TRIM);
        box(buffer, entry, 0, 0.30, -L / 2 + 0.02, W - 0.1, 0.22, 0.08, TRIM);
        box(buffer, entry, 0, 0.50, -L / 2 - 0.02, 0.5, 0.14, 0.03, 0xE8E8E8);
        if (lod <= 1) {
            for (double sx : new double[]{-1, 1}) {
                for (double sz : new double[]{-1, 1}) {
                    alloyWheel(buffer, entry, sx * 0.8, 0.33, sz * 1.45, 0.26, 0.33, sx * 0.945);
                }
                box(buffer, entry, sx * (W / 2 + 0.07), 1.60, 1.28, 0.05, 0.13, 0.22, TRIM);
                box(buffer, entry, sx * (W / 2 + 0.02), 1.68, 1.30, 0.14, 0.04, 0.04, TRIM); // mirror arm
            }
        }
        if (lod <= 1) {
            drawSedanDetails(buffer, entry, def, e);
        }
        if (lod == 0) {
            for (double side : new double[]{-1, 1}) {
                double x = side * (W / 2 + 0.02);
                for (int i = 0; i < doors.length; i++) {
                    double slide = (i == 0 ? -0.82 : 0.82) * doorOpen;
                    double cz = doors[i][0] + slide, w = doors[i][1];
                    box(buffer, entry, x, 0.62, cz, 0.05, 0.68, w - 0.06, body);
                    boxA(buffer, entry, x, 1.59, cz, 0.05, 1.28, w - 0.2, GLASS, GLASS_ALPHA);
                    box(buffer, entry, side * (W / 2 + 0.055), 0.80, cz - w / 2 + 0.22, 0.03, 0.05, 0.22, TRIM);
                    box(buffer, entry, side * (W / 2 - 0.05), 0.60, cz, 0.04, 0.34, w - 0.1, 0x3F454E);
                }
            }
            inside(() -> drawCarInterior(buffer, entry));
        }
    }

    private static void drawCarInterior(VertexConsumer buffer, PoseStack.Pose entry) {
        // Floor and ceiling liner with a dome light. Floor top (0.25)
        // tracks the standing clamp floor (lowest seat 0.3 - 0.05);
        // liner underside at 2.25 clears the seated head (~2.20,
        // measured at seat + ~1.90 in the F5 checks).
        box(buffer, entry, 0, 0.22, -0.15, 1.64, 0.06, 3.3, 0x33353A);
        box(buffer, entry, 0, 2.27, -0.5, 1.6, 0.04, 2.2, 0xD8D4C8);
        box(buffer, entry, 0, 2.235, -0.4, 0.3, 0.03, 0.5, 0xFFF6D8);
        // Dashboard with an instrument accent, kept below the eye line.
        box(buffer, entry, 0, 0.88, 1.08, 1.64, 0.2, 0.34, 0x2B2F36);
        box(buffer, entry, 0.4, 0.99, 1.02, 0.34, 0.03, 0.2, 0x9FD8FF);
        box(buffer, entry, -0.15, 0.93, 1.24, 0.34, 0.18, 0.03, 0x101418);
        // Session 3 enrichment: rear-view mirror + sun visors.
        box(buffer, entry, 0, 2.02, 0.66, 0.36, 0.12, 0.03, TRIM);
        box(buffer, entry, 0, 2.02, 0.635, 0.30, 0.08, 0.02, 0x9FB6C4);
        box(buffer, entry, 0, 2.10, 0.72, 0.05, 0.10, 0.05, TRIM);
        for (double vx : new double[]{-0.42, 0.42}) {
            boxT(buffer, entry, vx, 2.16, 0.52, 0.5, 0.02, 0.3, 0xCFC9BA, 1f, -38);
        }
        // Steering column + wheel in front of the driver seat (x = +0.4).
        boxT(buffer, entry, 0.4, 0.90, 0.95, 0.06, 0.06, 0.32, TRIM, 1f, 28);
        boxT(buffer, entry, 0.4, 1.0, 0.82, 0.44, 0.44, 0.05, 0x1D2025, 1f, -22);
        box(buffer, entry, 0.4, 1.0, 0.845, 0.12, 0.12, 0.07, TRIM);
        // Session 4 (Team PR): chrome steering-wheel spoke, dashboard
        // gloss strip, two-tone seat cushion inserts.
        box(buffer, entry, 0.4, 1.0, 0.85, 0.30, 0.035, 0.02, 0xB9BDC4);
        box(buffer, entry, 0, 0.965, 1.16, 1.5, 0.035, 0.05, 0x9AA4AE);
        for (double sx : new double[]{-0.4, 0.4}) {
            box(buffer, entry, sx, 0.472, 0.28, 0.30, 0.015, 0.38, 0x5A6673);
        }
        box(buffer, entry, 0, 0.472, -0.82, 0.9, 0.015, 0.4, 0x5A6673);
        // Centre console with a gear lever.
        box(buffer, entry, 0, 0.60, 0.3, 0.34, 0.26, 1.0, 0x24262A);
        boxT(buffer, entry, 0, 0.79, 0.15, 0.05, 0.18, 0.05, TRIM, 1f, 15);
        // Front seats (matching the seat definitions at x = +/-0.4, z = 0.3).
        for (double sx : new double[]{-0.4, 0.4}) {
            box(buffer, entry, sx, 0.40, 0.28, 0.54, 0.13, 0.56, SEAT_FABRIC);
            boxT(buffer, entry, sx, 0.72, -0.06, 0.54, 0.6, 0.13, SEAT_FABRIC, 1f, -12);
            box(buffer, entry, sx, 1.12, -0.13, 0.26, 0.14, 0.1, 0x3A424C);
        }
        // Rear bench.
        box(buffer, entry, 0, 0.40, -0.82, 1.5, 0.13, 0.58, SEAT_FABRIC);
        boxT(buffer, entry, 0, 0.72, -1.18, 1.5, 0.6, 0.13, SEAT_FABRIC, 1f, -12);
        for (double sx : new double[]{-0.4, 0.4}) {
            box(buffer, entry, sx, 1.12, -1.25, 0.26, 0.14, 0.1, 0x3A424C);
        }
    }

    // ---------------- City bus (11 x 2.5 x 3.0) ----------------
    private static void drawBus(VertexConsumer buffer, PoseStack.Pose entry,
                                VehicleDefinition def, VehicleSyncPayload.Entry e,
                                int lod, float doorOpen) {
        double L = def.length(), W = def.width();
        int body = 0x4E7D46, cream = 0xE8E2D0, roofC = 0xCFCFC8;
        // Right-side doorways only (centre, width), per the definition.
        double[][] doorsR = {{4.85, 1.1}, {-0.7, 1.25}};
        double[][] none = {};

        box(buffer, entry, 0, 0.32, 0, W - 0.2, 0.5, L - 0.4, UNDERFRAME);
        for (double side : new double[]{-1, 1}) {
            drawBusSide(buffer, entry, side, L, W, body, cream, side > 0 ? doorsR : none);
            if (lod == 0 && side > 0) {
                drawBusDoors(buffer, entry, W, body, doorsR, doorOpen);
            }
        }
        // Roof + AC pod.
        box(buffer, entry, 0, 2.72, 0, W - 0.2, 0.24, L - 0.3, roofC);
        if (lod <= 1) {
            box(buffer, entry, 0, 2.92, -0.6, 1.4, 0.16, 4.2, 0xB9BDC4);
        }
        drawBusEnds(buffer, entry, e, L, W, body);
        if (lod <= 1) {
            drawBusDetails(buffer, entry, e, L, W);
        }
        if (lod <= 1) {
            for (double sx : new double[]{-1, 1}) {
                for (double sz : new double[]{3.9, -3.9}) {
                    alloyWheel(buffer, entry, sx * (W / 2 - 0.14), 0.48, sz, 0.28, 0.48, sx * (W / 2 + 0.01));
                }
                box(buffer, entry, sx * (W / 2 + 0.1), 2.25, 5.25, 0.06, 0.3, 0.18, TRIM);
                box(buffer, entry, sx * (W / 2 + 0.03), 2.34, 5.28, 0.18, 0.04, 0.04, TRIM); // mirror arm
                box(buffer, entry, sx * (W / 2 + 0.005), 1.05, 4.62, 0.03, 0.07, 0.2, 0xFF9F1C); // indicator
            }
        }
        if (lod == 0) {
            inside(() -> drawBusInterior(buffer, entry, L, W, doorsR));
        }
    }

    /** Bus side wall: lower panel, glass band with pillars, stripe, header. */
    private static void drawBusSide(VertexConsumer buffer, PoseStack.Pose entry,
                                    double side, double L, double W, int body, int cream,
                                    double[][] doors) {
        double x = side * (W / 2 - 0.05);
        double start = -L / 2 + 0.1, end = L / 2 - 0.1;
        for (double[] s : wallSegments(start, end, doors)) {
            double len = s[1] - s[0];
            if (len <= 0.05) continue;
            double cz = (s[0] + s[1]) / 2;
            box(buffer, entry, x, 1.02, cz, 0.1, 0.88, len, body);
            boxA(buffer, entry, x, 1.95, cz, 0.06, 0.78, len, GLASS, GLASS_ALPHA);
            for (double pz = s[0] + 0.95; pz < s[1] - 0.3; pz += 1.8) {
                box(buffer, entry, x, 1.95, pz, 0.11, 0.84, 0.12, body);
            }
        }
        box(buffer, entry, side * (W / 2 + 0.012), 1.50, 0, 0.03, 0.14, L - 0.2, cream);
        box(buffer, entry, x, 2.50, 0, 0.1, 0.3, L - 0.2, body);
        for (double[] d : doors) {
            for (double fz : new double[]{d[0] - d[1] / 2 - 0.03, d[0] + d[1] / 2 + 0.03}) {
                box(buffer, entry, side * (W / 2 + 0.005), 1.5, fz, 0.04, 1.95, 0.09, 0x84898F);
            }
            box(buffer, entry, side * (W / 2 + 0.06), 0.44, d[0], 0.24, 0.09, d[1], 0x555A60);
        }
    }

    /** Two sliding panels per bus doorway, parting with doorOpen. */
    private static void drawBusDoors(VertexConsumer buffer, PoseStack.Pose entry,
                                     double W, int body, double[][] doors, float doorOpen) {
        double x = W / 2 + 0.045;
        for (double[] d : doors) {
            double half = d[1] / 2;
            for (double s : new double[]{-1, 1}) {
                double cz = d[0] + s * half / 2 + s * (half - 0.05) * doorOpen;
                box(buffer, entry, x, 1.5, cz, 0.07, 1.95, half - 0.03, body);
                boxA(buffer, entry, x, 1.95, cz, 0.075, 0.8, half - 0.18, GLASS, GLASS_ALPHA);
            }
        }
    }

    /** Bus front and rear faces: windshield, destination display, lamps. */
    private static void drawBusEnds(VertexConsumer buffer, PoseStack.Pose entry,
                                    VehicleSyncPayload.Entry e, double L, double W, int body) {
        double fz = L / 2, rz = -L / 2;
        // Front.
        box(buffer, entry, 0, 1.0, fz - 0.05, W, 1.1, 0.1, body);
        boxA(buffer, entry, 0, 2.0, fz - 0.05, W - 0.3, 0.9, 0.08, CAB_GLASS, CAB_GLASS_ALPHA);
        box(buffer, entry, 0, 2.0, fz - 0.04, 0.08, 0.9, 0.09, body);
        box(buffer, entry, 0, 2.62, fz - 0.05, W, 0.35, 0.1, body);
        box(buffer, entry, 0, 2.62, fz + 0.03, 1.3, 0.3, 0.05, 0x0B0D0F);
        box(buffer, entry, 0, 2.62, fz + 0.06, 1.1, 0.11, 0.02, 0xFFA726);
        // Session 3 enrichment: windshield wipers + front plate.
        for (double wx : new double[]{-0.55, 0.55}) {
            boxT(buffer, entry, wx, 1.70, fz + 0.03, 0.05, 0.58, 0.03, TRIM, 1f, 14);
        }
        box(buffer, entry, 0, 0.62, fz + 0.045, 0.5, 0.14, 0.02, 0xE8E8E8);
        for (double hx : new double[]{-0.85, 0.85}) {
            box(buffer, entry, hx, 0.82, fz + 0.02, 0.44, 0.24, 0.06, 0xFFF6D8);
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 0.82, fz + 0.18, 1.9, 0.4, 0.25, 0xFFF2B0, 0.85f);
        }
        box(buffer, entry, 0, 0.62, fz + 0.01, 1.2, 0.3, 0.05, TRIM);
        box(buffer, entry, 0, 0.30, fz - 0.02, W - 0.1, 0.22, 0.1, TRIM);
        // Rear.
        box(buffer, entry, 0, 1.55, rz + 0.05, W, 2.6, 0.1, body);
        boxA(buffer, entry, 0, 2.05, rz - 0.03, 1.5, 0.7, 0.05, GLASS, GLASS_ALPHA);
        box(buffer, entry, 0, 0.8, rz - 0.02, 1.6, 0.5, 0.04, TRIM);
        int tail = e.lightsOn() ? 0xFF3030 : 0x8E1F1F;
        for (double hx : new double[]{-0.98, 0.98}) {
            box(buffer, entry, hx, 1.0, rz - 0.02, 0.22, 0.5, 0.05, tail);
        }
        box(buffer, entry, 0, 0.30, rz + 0.02, W - 0.1, 0.22, 0.1, TRIM);
    }

    /**
     * Session 4 (Team PR): bus detail pass — chrome windshield frame,
     * front grille slats, a chrome side rub strip, rear engine-grille
     * slats and plate, wheel-arch lips and reflective mirror faces.
     */
    private static void drawBusDetails(VertexConsumer buffer, PoseStack.Pose entry,
                                       VehicleSyncPayload.Entry e, double L, double W) {
        double fz = L / 2, rz = -L / 2;
        // Chrome frame around the windshield.
        box(buffer, entry, 0, 2.465, fz + 0.004, W - 0.26, 0.05, 0.025, CHROME);
        box(buffer, entry, 0, 1.535, fz + 0.004, W - 0.26, 0.05, 0.025, CHROME);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.16), 2.0, fz + 0.004, 0.05, 0.92, 0.025, CHROME);
            // Chrome rub strip along the flank, over the cream stripe.
            box(buffer, entry, side * (W / 2 + 0.03), 1.565, 0, 0.02, 0.045, L - 0.2, CHROME);
            // Reflective mirror face.
            box(buffer, entry, side * (W / 2 + 0.135), 2.25, 5.25, 0.014, 0.24, 0.13, MIRROR);
            // Wheel-arch lips.
            for (double sz : new double[]{3.9, -3.9}) {
                box(buffer, entry, side * (W / 2 - 0.14), 1.0, sz, 0.34, 0.055, 1.1, TRIM);
            }
        }
        // Grille slats on the front lower panel.
        for (double gy : new double[]{0.78, 0.95, 1.12}) {
            box(buffer, entry, 0, gy, fz + 0.008, 1.5, 0.035, 0.02, 0x14161A);
        }
        // Rear engine-grille slats + plate.
        for (double gx = -0.75; gx <= 0.76; gx += 0.25) {
            box(buffer, entry, gx, 1.7, rz - 0.012, 0.07, 1.5, 0.02, 0x2A2D31);
        }
        box(buffer, entry, 0, 0.62, rz - 0.012, 0.5, 0.14, 0.02, 0xE8E8E8);
    }

    private static void drawBusInterior(VertexConsumer buffer, PoseStack.Pose entry,
                                        double L, double W, double[][] doorsR) {
        int seat = 0x2E5E8C, priority = 0xC77B3F;
        // Floor, entry steps, ceiling with light strips.
        box(buffer, entry, 0, 0.60, 0, W - 0.24, 0.07, L - 0.4, 0x55534E);
        for (double[] d : doorsR) {
            box(buffer, entry, 1.02, 0.42, d[0], 0.36, 0.08, d[1] - 0.1, 0x6E6A63);
            box(buffer, entry, 1.16, 0.24, d[0], 0.2, 0.08, d[1] - 0.1, 0x6E6A63);
        }
        box(buffer, entry, 0, 2.60, 0, W - 0.24, 0.06, L - 0.4, 0xE8E4D8);
        for (double lx : new double[]{-0.5, 0.5}) {
            box(buffer, entry, lx, 2.56, 0, 0.18, 0.03, L - 1.6, 0xFFF6D8);
        }
        // Session 3 enrichment: stop-request button strip + driver visor.
        box(buffer, entry, -(W / 2 - 0.16), 2.28, 0, 0.04, 0.07, L - 1.2, 0xF2C230);
        boxT(buffer, entry, 0.8, 2.30, 5.22, 0.5, 0.02, 0.3, 0xCFC9BA, 1f, -20);
        // Inner liners below the windows (right side segmented at doorways).
        box(buffer, entry, -(W / 2 - 0.14), 1.05, 0, 0.05, 0.85, L - 0.5, 0xE6E1D4);
        for (double[] s : wallSegments(-L / 2 + 0.25, L / 2 - 0.25, doorsR)) {
            double len = s[1] - s[0];
            if (len <= 0.05) continue;
            box(buffer, entry, W / 2 - 0.14, 1.05, (s[0] + s[1]) / 2, 0.05, 0.85, len, 0xE6E1D4);
        }
        // Ceiling handrails with straps, and vertical poles at the doorways.
        for (double rx : new double[]{-0.55, 0.55}) {
            box(buffer, entry, rx, 2.32, -0.6, 0.05, 0.05, 8.6, POLE);
            for (double z = 3.4; z >= -4.6; z -= 1.15) {
                box(buffer, entry, rx, 2.17, z, 0.04, 0.26, 0.08, 0xD9D2C0);
                box(buffer, entry, rx, 2.02, z, 0.16, 0.05, 0.04, 0xCFC8B4);
            }
        }
        for (double[] d : doorsR) {
            for (double pz : new double[]{d[0] - d[1] / 2 - 0.18, d[0] + d[1] / 2 + 0.18}) {
                box(buffer, entry, 0.72, 1.6, pz, 0.055, 1.95, 0.055, POLE);
            }
        }
        // Wheel-arch covers inside the cabin.
        for (double sx : new double[]{-1, 1}) {
            for (double sz : new double[]{3.9, -3.9}) {
                box(buffer, entry, sx * 0.98, 0.80, sz, 0.45, 0.35, 1.15, 0x55534E);
            }
        }
        // 2+2 seat rows. The right side skips rows that would block the
        // mid doorway; the front row is coloured as priority seating.
        double[] rows = {2.9, 1.85, 0.8, -0.25, -1.3, -2.35, -3.4};
        for (double z : rows) {
            for (double sx : new double[]{-0.62, 0.62}) {
                if (sx > 0 && (z == -0.25 || z == -1.3)) continue;
                int c = z == 2.9 ? priority : seat;
                box(buffer, entry, sx, 0.98, z, 1.06, 0.15, 0.52, c);
                boxT(buffer, entry, sx, 1.32, z - 0.30, 1.06, 0.62, 0.13, c, 1f, -10);
            }
        }
        // Rear bench.
        box(buffer, entry, 0, 0.98, -4.85, 2.2, 0.15, 0.55, seat);
        boxT(buffer, entry, 0, 1.32, -5.15, 2.2, 0.62, 0.13, seat, 1f, -10);
        // Driver area: dashboard, wheel, seat, fare box. The driver seat
        // definition sits at (0.8, z = 4.6), beside the front doorway.
        box(buffer, entry, 0.3, 1.30, 5.08, 1.8, 0.28, 0.42, 0x2B2F36);
        box(buffer, entry, 0.8, 1.45, 4.98, 0.36, 0.03, 0.22, 0x9FD8FF);
        boxT(buffer, entry, 0.8, 1.18, 4.90, 0.06, 0.3, 0.06, TRIM, 1f, 30);
        boxT(buffer, entry, 0.8, 1.33, 4.80, 0.52, 0.52, 0.05, 0x1D2025, 1f, -25);
        box(buffer, entry, 0.8, 0.98, 4.55, 0.56, 0.15, 0.55, 0x37414F);
        boxT(buffer, entry, 0.8, 1.32, 4.24, 0.56, 0.62, 0.13, 0x37414F, 1f, -10);
        box(buffer, entry, 0.05, 1.02, 4.70, 0.32, 0.55, 0.3, 0x8A8F96);
        box(buffer, entry, 0.05, 1.33, 4.70, 0.34, 0.05, 0.32, 0x555A60);
    }

    // ---------------- Freight truck (7.6 x 2.5 x 3.2, session 17) ----------------
    // Cab-over layout: a flat-faced cab at the front (z 1.3..3.8) and a
    // closed box cargo body behind it (z -3.8..1.3). The driver and
    // passenger seats sit side by side in the cab at z = 2.95, so the
    // eye (~seat y + 1.62 = 2.57) looks through the windshield band
    // (1.90..2.75) over a dashboard whose top stays at 1.77.
    private static final int TRUCK_CAB = 0xC75B21;
    private static final int TRUCK_CARGO = 0xE3E6E8;
    private static final int TRUCK_CARGO_DOOR = 0xD5D9DC;

    private static void drawTruck(VertexConsumer buffer, PoseStack.Pose entry,
                                  VehicleDefinition def, VehicleSyncPayload.Entry e,
                                  int lod, float doorOpen) {
        double L = def.length(), W = def.width();
        // Doorway per cab side: one door (centre, width).
        double[][] doors = {{2.95, 1.15}};

        // Chassis, fuel tank, and the side guards under the cargo box.
        box(buffer, entry, 0, 0.48, 0, W - 0.5, 0.3, L - 0.4, UNDERFRAME);
        box(buffer, entry, 0.85, 0.55, 0.4, 0.55, 0.5, 1.4, 0x8A8F96);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.03), 0.62, -1.25, 0.06, 0.28, 4.7, 0xB9BDC4);
        }

        // --- Cargo box (z -3.8..1.3, y 1.0..3.2) ---
        box(buffer, entry, 0, 1.03, -1.25, W, 0.12, 5.1, 0x555A60); // floor
        box(buffer, entry, 0, 3.15, -1.25, W, 0.1, 5.1, TRUCK_CARGO); // roof
        box(buffer, entry, 0, 2.1, 1.26, W, 2.1, 0.08, TRUCK_CARGO); // front wall
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.04), 2.1, -1.25, 0.08, 2.1, 5.1, TRUCK_CARGO);
            box(buffer, entry, side * (W / 2 + 0.005), 1.55, -1.25, 0.03, 0.35, 5.0, TRUCK_CAB);
        }
        // Session 3 enrichment: corrugated ribs along the cargo sides.
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                for (double rz = -3.55; rz <= 1.05; rz += 0.58) {
                    box(buffer, entry, side * (W / 2 + 0.008), 2.1, rz, 0.03, 2.0, 0.09, 0xCDD2D6);
                }
            }
        }
        // Rear double doors: two panels, centre seam, lock rods.
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * W / 4, 2.1, -3.78, W / 2 - 0.06, 2.1, 0.07, TRUCK_CARGO_DOOR);
            box(buffer, entry, side * 0.55, 2.1, -3.83, 0.05, 1.9, 0.04, 0x84898F);
        }
        box(buffer, entry, 0, 2.1, -3.79, 0.06, 2.1, 0.05, TRIM);
        box(buffer, entry, 0, 0.55, -3.82, W - 0.2, 0.25, 0.08, TRIM); // rear bumper
        int tail = e.lightsOn() ? 0xFF3030 : 0x8E1F1F;
        for (double hx : new double[]{-0.95, 0.95}) {
            box(buffer, entry, hx, 0.85, -3.83, 0.4, 0.18, 0.05, tail);
        }

        // --- Cab front face (flat, cab-over) ---
        box(buffer, entry, 0, 1.22, 3.73, W, 1.24, 0.14, TRUCK_CAB);
        box(buffer, entry, 0, 0.95, 3.81, 1.3, 0.35, 0.04, TRIM); // grille
        box(buffer, entry, 0, 0.48, 3.78, W, 0.28, 0.12, TRIM); // bumper
        box(buffer, entry, 0, 0.72, 3.85, 0.5, 0.14, 0.03, 0xE8E8E8); // plate
        for (double hx : new double[]{-0.88, 0.88}) {
            box(buffer, entry, hx, 1.42, 3.81, 0.45, 0.2, 0.05, 0xFFF6D8);
            box(buffer, entry, hx, 1.16, 3.81, 0.45, 0.1, 0.05, 0xFF9F1C);
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 1.42, 3.92, 1.95, 0.35, 0.2, 0xFFF2B0, 0.85f);
        }
        // Windshield (split), header with marker lamps, sun visor, roof.
        boxA(buffer, entry, 0, 2.32, 3.70, W - 0.24, 0.85, 0.06, CAB_GLASS, CAB_GLASS_ALPHA);
        box(buffer, entry, 0, 2.32, 3.71, 0.07, 0.85, 0.05, TRUCK_CAB);
        box(buffer, entry, 0, 2.88, 3.70, W, 0.22, 0.14, TRUCK_CAB);
        for (double mx : new double[]{-0.5, 0, 0.5}) {
            box(buffer, entry, mx, 2.88, 3.79, 0.12, 0.06, 0.04, 0xFF9F1C);
        }
        box(buffer, entry, 0, 2.80, 3.88, W - 0.3, 0.05, 0.3, TRIM);
        // Session 3 enrichment: windshield wipers.
        for (double wx : new double[]{-0.55, 0.55}) {
            boxT(buffer, entry, wx, 2.02, 3.745, 0.05, 0.62, 0.03, TRIM, 1f, 12);
        }
        box(buffer, entry, 0, 3.0, 2.55, W, 0.1, 2.5, TRUCK_CAB);
        // Cab rear wall (against the cargo front wall).
        box(buffer, entry, 0, 1.95, 1.33, W, 2.0, 0.08, TRUCK_CAB);

        // --- Cab sides: lower panels and glass segmented at the doorway ---
        for (double side : new double[]{-1, 1}) {
            double x = side * (W / 2 - 0.04);
            for (double[] s : wallSegments(1.3, 3.8, doors)) {
                double len = s[1] - s[0];
                if (len <= 0.05) continue;
                double cz = (s[0] + s[1]) / 2;
                box(buffer, entry, x, 1.22, cz, 0.08, 1.24, len, TRUCK_CAB);
                if (len > 0.4) {
                    boxA(buffer, entry, x, 2.32, cz, 0.05, 0.85, len, GLASS, GLASS_ALPHA);
                }
            }
            box(buffer, entry, x, 2.88, 2.55, 0.08, 0.22, 2.5, TRUCK_CAB); // header rail
            box(buffer, entry, side * (W / 2 + 0.08), 0.52, 2.95, 0.3, 0.08, 0.9, 0x555A60); // step
            box(buffer, entry, side * (W / 2 + 0.09), 2.45, 3.62, 0.05, 0.34, 0.2, TRIM); // mirror
            box(buffer, entry, side * (W / 2 + 0.02), 2.62, 3.66, 0.16, 0.05, 0.05, TRIM);
        }

        // Wheels: front axle + rear tandem pair, plus mud flaps.
        if (lod <= 1) {
            for (double sx : new double[]{-1, 1}) {
                for (double sz : new double[]{2.8, -1.95, -3.0}) {
                    alloyWheel(buffer, entry, sx * (W / 2 - 0.16), 0.48, sz, 0.32, 0.475, sx * (W / 2 + 0.01));
                }
                box(buffer, entry, sx * (W / 2 - 0.16), 0.32, -3.62, 0.34, 0.55, 0.04, TIRE);
            }
        }

        // Session 4 (Team PR): chrome bumper + grille slats, exhaust
        // stack, fuel-tank straps, reflective mirror faces.
        if (lod <= 1) {
            box(buffer, entry, 0, 0.48, 3.85, W - 0.2, 0.20, 0.03, CHROME);
            for (double gy : new double[]{0.86, 0.95, 1.04}) {
                box(buffer, entry, 0, gy, 3.845, 1.24, 0.03, 0.02, 0x14161A);
            }
            box(buffer, entry, -(W / 2 - 0.16), 2.1, 1.12, 0.15, 2.5, 0.15, CHROME);
            box(buffer, entry, -(W / 2 - 0.16), 3.38, 1.12, 0.17, 0.10, 0.17, 0x3A3A3E);
            for (double tz : new double[]{0.05, 0.75}) {
                box(buffer, entry, 0.85, 0.55, tz, 0.58, 0.53, 0.06, TRIM);
            }
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * (W / 2 + 0.118), 2.45, 3.62, 0.014, 0.28, 0.14, MIRROR);
            }
        }

        // Sliding cab doors with glass inserts and inner trim.
        if (lod == 0) {
            for (double side : new double[]{-1, 1}) {
                double x = side * (W / 2 + 0.02);
                double cz = 2.95 - 0.95 * doorOpen;
                box(buffer, entry, x, 1.22, cz, 0.05, 1.24, 1.09, TRUCK_CAB);
                boxA(buffer, entry, x, 2.32, cz, 0.05, 0.85, 0.95, GLASS, GLASS_ALPHA);
                box(buffer, entry, side * (W / 2 + 0.055), 1.78, cz + 0.35, 0.03, 0.05, 0.22, TRIM);
                box(buffer, entry, side * (W / 2 - 0.05), 1.30, cz, 0.04, 0.9, 1.0, 0x3F454E);
            }
            inside(() -> drawTruckInterior(buffer, entry));
        }
    }

    private static void drawTruckInterior(VertexConsumer buffer, PoseStack.Pose entry) {
        // Floor and headliner with a dome light.
        box(buffer, entry, 0, 0.98, 2.55, 2.3, 0.06, 2.4, 0x33353A);
        box(buffer, entry, 0, 2.92, 2.55, 2.26, 0.05, 2.3, 0xD8D4C8);
        box(buffer, entry, 0, 2.89, 2.4, 0.3, 0.03, 0.4, 0xFFF6D8);
        // Session 3 enrichment: sun visors.
        for (double vx : new double[]{-0.55, 0.55}) {
            boxT(buffer, entry, vx, 2.76, 3.30, 0.5, 0.02, 0.28, 0xCFC9BA, 1f, -25);
        }
        // Dashboard across the cab front, top kept below the eye line.
        box(buffer, entry, 0, 1.62, 3.48, 2.3, 0.3, 0.4, 0x2B2F36);
        box(buffer, entry, 0.55, 1.79, 3.40, 0.36, 0.03, 0.22, 0x9FD8FF);
        box(buffer, entry, -0.1, 1.70, 3.66, 0.4, 0.22, 0.03, 0x101418);
        // Steering column + wheel in front of the driver seat (x = +0.55).
        boxT(buffer, entry, 0.55, 1.52, 3.32, 0.06, 0.06, 0.34, TRIM, 1f, 28);
        boxT(buffer, entry, 0.55, 1.66, 3.18, 0.46, 0.46, 0.05, 0x1D2025, 1f, -22);
        box(buffer, entry, 0.55, 1.66, 3.20, 0.12, 0.12, 0.07, TRIM);
        // Centre console with a gear lever.
        box(buffer, entry, 0, 1.12, 2.9, 0.36, 0.24, 0.9, 0x24262A);
        boxT(buffer, entry, 0, 1.32, 2.75, 0.05, 0.2, 0.05, TRIM, 1f, 15);
        // Two cab seats (matching the seat definitions at x = +/-0.55, z = 2.95).
        for (double sx : new double[]{-0.55, 0.55}) {
            box(buffer, entry, sx, 1.12, 2.93, 0.56, 0.14, 0.58, SEAT_FABRIC);
            boxT(buffer, entry, sx, 1.50, 2.58, 0.56, 0.65, 0.13, SEAT_FABRIC, 1f, -12);
            box(buffer, entry, sx, 1.98, 2.50, 0.28, 0.15, 0.1, 0x3A424C);
        }
    }

    // ------------------------------------------------------------------
    // Rail vehicles — enriched exterior + interior (session 7).
    // Local axes: +z = front (direction of the cab / driver seat),
    // y = up from the vehicle origin (rail head level is y=0 here).
    // ------------------------------------------------------------------
    private static final int GLASS = 0x7FA8BC;
    private static final float GLASS_ALPHA = 0.55f;
    private static final int CAB_GLASS = 0x232C31;
    private static final float CAB_GLASS_ALPHA = 0.8f;
    private static final int DARK_METAL = 0x1E1E21;
    private static final int UNDERFRAME = 0x2B2B30;

    private record Livery(int body, int stripe, int roof, int door, int bench, int crossSeat) {
    }

    private static Livery liveryOf(VehicleDefinition def) {
        if (def.id().equals("ut:maglev_shinkansen")) {
            // Maglev: pearl white, deep indigo stripe, indigo cross seats.
            return new Livery(0xF4F5F7, 0x20389C, 0xC9CDD4, 0xE6E9ED, 0x28418C, 0x28418C);
        }
        if (def.id().contains("express")) {
            // Sightseeing express: wine red, a cream band, warm seats.
            return new Livery(EXPRESS_BODY, 0xF2E3BE, 0x6E7078, 0xA3283A, 0x8A5A2E, 0x8A5A2E);
        }
        if (def.id().contains("shinkansen")) {
            return new Livery(0xEFF1F3, 0x2456A6, 0xC6CAD0, 0xE2E5E8, 0x44588C, 0x44588C);
        }
        // commuter: silver body, blue stripe, green long seats
        return new Livery(0xC9CDD3, 0x2E7FC2, 0x9BA1A9, 0xD6DAE0, 0x39685A, 0x44588C);
    }

    private static void drawTrain(VertexConsumer buffer, PoseStack.Pose entry,
                                  VehicleDefinition def, VehicleSyncPayload.Entry e,
                                  int lod, float doorOpen) {
        double L = def.length(), W = def.width();
        Livery liv = liveryOf(def);
        boolean head = def.trainHead() || def.modelParts().contains("cab");
        // Long-distance trains: fewer doors, seats in rows.
        boolean shinkansen = def.id().contains("shinkansen") || def.id().contains("express");

        // --- underframe & bogies (all LODs keep the silhouette) ---
        box(buffer, entry, 0, 0.30, 0, W - 0.3, 0.44, L - 0.4, UNDERFRAME);
        if (lod <= 1) {
            for (double bz : new double[]{-(L / 2 - 3.0), (L / 2 - 3.0)}) {
                box(buffer, entry, 0, 0.32, bz, W - 0.7, 0.5, 3.4, DARK_METAL);
                for (double dz : new double[]{-1.05, 1.05}) {
                    box(buffer, entry, 0, 0.29, bz + dz, 1.7, 0.12, 0.18, 0x0E0E0E);
                    for (double sx : new double[]{-0.78, 0.78}) {
                        box(buffer, entry, sx, 0.29, bz + dz, 0.16, 0.58, 0.58, 0x101010);
                        // Session 3 enrichment: axleboxes at the frame edge.
                        box(buffer, entry, sx * 1.02, 0.34, bz + dz, 0.3, 0.34, 0.5, 0x3A3A3E);
                    }
                }
                // Session 4 (Team PR): bogie side frames + coil springs.
                for (double sx : new double[]{-1, 1}) {
                    box(buffer, entry, sx * (W / 2 - 0.38), 0.34, bz, 0.10, 0.42, 3.2, 0x2A2A2E);
                    for (double dz2 : new double[]{-0.55, 0.55}) {
                        box(buffer, entry, sx * (W / 2 - 0.38), 0.52, bz + dz2, 0.16, 0.22, 0.16, 0x555A60);
                    }
                }
            }
        }

        // --- side walls with real doorway openings ---
        double[] doors = doorwayCenters(L, shinkansen);
        for (double side : new double[]{-1, 1}) {
            drawSideWall(buffer, entry, side, L, W, liv, doors);
            if (lod == 0) {
                drawDoors(buffer, entry, side, W, liv, doors, doorOpen);
            }
        }

        // --- roof band + roof ---
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.05), 3.16, 0, 0.1, 0.28, L - 0.2, liv.body());
        }
        // Session 3 enrichment: car-number plates high on both flanks.
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                for (double pz : new double[]{-(L / 2 - 1.1), (L / 2 - 1.1)}) {
                    box(buffer, entry, side * (W / 2 + 0.012), 2.86, pz, 0.02, 0.22, 0.7, 0xE8E8E8);
                }
            }
        }
        box(buffer, entry, 0, 3.41, 0, W - 0.24, 0.22, L - 0.3, liv.roof());
        // Session 4 (Team PR): roof panel seams.
        if (lod <= 1) {
            for (double az = -L / 4; az <= L / 4 + 0.1; az += L / 4) {
                box(buffer, entry, 0, 3.525, az, W - 0.3, 0.015, 0.07, 0xA8ADB4);
            }
        }
        if (lod <= 1) {
            for (double az : new double[]{-L / 5, L / 5}) {
                box(buffer, entry, 0, 3.62, az, 1.7, 0.2, 3.4, 0x878D94);
            }
        }

        // --- ends ---
        if (head && def.id().contains("express")) {
            drawPanoramaEnd(buffer, entry, e, L, W, liv);
        } else if (head) {
            drawCabEnd(buffer, entry, def, e, L, W, liv, shinkansen);
        } else {
            drawEndWall(buffer, entry, e, L / 2, L, W, liv, false);
        }
        drawEndWall(buffer, entry, e, -L / 2, L, W, liv, true);

        // --- pantograph ---
        if (lod == 0 && def.modelParts().contains("pantograph")) {
            drawPantograph(buffer, entry, -L / 4, e.speed());
        }

        // --- interior (near LOD only) ---
        if (lod == 0) {
            inside(() -> drawInterior(buffer, entry, def, L, W, liv, head, shinkansen, doors));
        }
    }

    private static double[] doorwayCenters(double L, boolean shinkansen) {
        int n = shinkansen ? Math.max(2, (int) Math.round(L / 6.5)) : Math.max(2, (int) Math.round(L / 5.0));
        double[] c = new double[n];
        for (int i = 0; i < n; i++) c[i] = -L / 2 + (i + 0.5) * (L / n);
        return c;
    }

    /** Side wall segments between doorways: lower panel, stripe, glass, header. */
    private static void drawSideWall(VertexConsumer buffer, PoseStack.Pose entry,
                                     double side, double L, double W, Livery liv, double[] doors) {
        double x = side * (W / 2 - 0.05);
        double start = -L / 2 + 0.12, end = L / 2 - 0.12;
        // Segments = [start, end] minus doorway spans (width 1.3).
        double prev = start;
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        for (double d : doors) {
            segs.add(new double[]{prev, d - 0.65});
            prev = d + 0.65;
        }
        segs.add(new double[]{prev, end});
        for (double[] s : segs) {
            double len = s[1] - s[0];
            if (len <= 0.05) continue;
            double cz = (s[0] + s[1]) / 2;
            box(buffer, entry, x, 0.80, cz, 0.1, 0.56, len, liv.body());            // lower panel
            box(buffer, entry, x, 1.29, cz, 0.1, 0.42, len, liv.body());            // below glass
            boxA(buffer, entry, x, 2.06, cz, 0.06, 1.12, len, GLASS, GLASS_ALPHA);  // window glass
            box(buffer, entry, x, 2.82, cz, 0.1, 0.40, len, liv.body());            // above glass
        }
        // Stripe (the coloured band) runs the full length, over panels and doors.
        box(buffer, entry, side * (W / 2 + 0.012), 1.21, 0, 0.03, 0.26, L - 0.2, liv.stripe());
        // Header band above the doorways.
        box(buffer, entry, x, 2.91, 0, 0.1, 0.22, L - 0.2, liv.body());
        // Door frame trims.
        for (double d : doors) {
            for (double fz : new double[]{d - 0.68, d + 0.68}) {
                box(buffer, entry, side * (W / 2 + 0.005), 1.94, fz, 0.04, 1.9, 0.09, 0x84898F);
            }
            // Step plate under each doorway.
            box(buffer, entry, side * (W / 2 + 0.06), 0.47, d, 0.22, 0.08, 1.3, 0x555A60);
        }
    }

    /** Two sliding panels per doorway; they part by doorOpen (0..1). */
    private static void drawDoors(VertexConsumer buffer, PoseStack.Pose entry,
                                  double side, double W, Livery liv, double[] doors, float doorOpen) {
        double x = side * (W / 2 + 0.045);
        for (double d : doors) {
            for (double half : new double[]{-1, 1}) {
                double cz = d + half * 0.325 + half * 0.60 * doorOpen;
                box(buffer, entry, x, 1.91, cz, 0.07, 1.78, 0.64, liv.door());
                boxA(buffer, entry, x, 2.18, cz, 0.075, 0.66, 0.42, GLASS, GLASS_ALPHA);
                box(buffer, entry, side * (W / 2 + 0.085), 1.21, cz, 0.02, 0.26, 0.64, liv.stripe());
            }
        }
    }

    /** Cab (front) end: windshield, destination display, headlights, stripe. */
    private static void drawCabEnd(VertexConsumer buffer, PoseStack.Pose entry,
                                   VehicleDefinition def, VehicleSyncPayload.Entry e,
                                   double L, double W, Livery liv, boolean shinkansen) {
        double z = L / 2;
        box(buffer, entry, 0, 1.03, z - 0.05, W, 1.06, 0.1, liv.body());          // below windshield
        box(buffer, entry, 0, 1.21, z + 0.012, W, 0.26, 0.03, liv.stripe());      // front stripe
        boxA(buffer, entry, 0, 2.12, z - 0.05, W - 0.66, 1.16, 0.08, CAB_GLASS, CAB_GLASS_ALPHA);
        // Session 4 (Team PR): diagonal sky-reflection band on the windshield.
        boxA(buffer, entry, -0.35, 2.18, z + 0.002, 0.62, 0.95, 0.02, REFLECT, 0.15f);
        // Session 3 enrichment: windshield wipers.
        for (double wx : new double[]{-0.55, 0.55}) {
            boxT(buffer, entry, wx, 1.80, z + 0.02, 0.05, 0.6, 0.03, TRIM, 1f, 16);
        }
        for (double px : new double[]{-(W / 2 - 0.17), (W / 2 - 0.17)}) {
            box(buffer, entry, px, 2.12, z - 0.05, 0.34, 1.16, 0.1, liv.body());  // pillars
        }
        box(buffer, entry, 0, 3.0, z - 0.05, W, 0.6, 0.1, liv.body());            // above windshield
        // Destination display with an amber LED-like strip.
        box(buffer, entry, 0, 2.93, z + 0.03, 1.5, 0.34, 0.06, 0x0B0D0F);
        box(buffer, entry, 0, 2.93, z + 0.065, 1.28, 0.11, 0.02, 0xFFA726);
        // Headlights: dark housing, pale lens, bright core.
        for (double hx : new double[]{-(W / 2 - 0.55), (W / 2 - 0.55)}) {
            box(buffer, entry, hx, 1.02, z + 0.012, 0.52, 0.38, 0.03, DARK_METAL);
            box(buffer, entry, hx, 1.02, z + 0.03, 0.44, 0.3, 0.07, 0xFFF6D8);
            box(buffer, entry, hx, 1.02, z + 0.075, 0.2, 0.14, 0.02, 0xFFFFFF);
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 1.02, z + 0.22, W * 0.72, 0.5, 0.3, 0xFFF2B0, 0.85f);
        }
        box(buffer, entry, 0, 0.28, z - 0.02, W - 0.4, 0.5, 0.14, UNDERFRAME);    // skirt
        if (shinkansen) {
            // Sloped nose below the windshield.
            boxT(buffer, entry, 0, 0.95, z + 0.5, W - 0.55, 1.2, 1.9, liv.body(), 1f, -16);
        }
    }

    private static final int EXPRESS_BODY = 0x9B2335;

    /** The front of the sightseeing express: one big leaning window from the belt to the roof, and a rounded nose. */
    private static void drawPanoramaEnd(VertexConsumer buffer, PoseStack.Pose entry, VehicleSyncPayload.Entry e,
                                        double L, double W, Livery liv) {
        double z = L / 2;
        box(buffer, entry, 0, 0.98, z - 0.05, W, 0.96, 0.1, liv.body());
        boxT(buffer, entry, 0, 0.86, z + 0.34, W - 0.35, 0.78, 0.8, liv.body(), 1f, -20);
        box(buffer, entry, 0, 1.36, z + 0.2, W - 0.3, 0.16, 0.6, liv.body());
        box(buffer, entry, 0, 1.21, z + 0.02, W + 0.01, 0.2, 0.06, liv.stripe());
        boxT(buffer, entry, 0, 2.36, z - 0.16, W - 0.5, 2.0, 0.07, CAB_GLASS, CAB_GLASS_ALPHA, -22);
        boxT(buffer, entry, -0.5, 2.40, z - 0.11, 0.7, 1.7, 0.02, REFLECT, 0.16f, -22);
        for (double side : new double[]{-1, 1}) {
            boxT(buffer, entry, side * (W / 2 - 0.16), 2.36, z - 0.16, 0.26, 2.05, 0.12, liv.body(), 1f, -22);
            boxT(buffer, entry, side * 0.02, 1.62, z + 0.18, 0.05, 0.6, 0.03, TRIM, 1f, -22);
            // The triangle between the leaning window and the side wall.
            box(buffer, entry, side * (W / 2 - 0.05), 2.95, z - 0.42, 0.1, 0.5, 0.5, liv.body());
            box(buffer, entry, side * (W / 2 - 0.58), 0.98, z + 0.66, 0.5, 0.2, 0.08, DARK_METAL);
            box(buffer, entry, side * (W / 2 - 0.58), 0.98, z + 0.70, 0.42, 0.13, 0.06, 0xFFF6D8);
        }
        box(buffer, entry, 0, 3.30, z - 0.55, W - 0.2, 0.2, 0.6, liv.body());
        box(buffer, entry, 0, 3.12, z - 0.36, 1.5, 0.3, 0.06, 0x0B0D0F);
        box(buffer, entry, 0, 3.12, z - 0.32, 1.28, 0.11, 0.02, 0xFFA726);
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 0.98, z + 0.86, W * 0.72, 0.4, 0.3, 0xFFF2B0, 0.85f);
        }
        box(buffer, entry, 0, 0.30, z + 0.16, W - 0.5, 0.42, 0.7, UNDERFRAME);
    }

    // ------------------------------------------------------------------
    // Helicopter: a glazed cabin for four, a tail boom, skids, and two rotors.
    // ------------------------------------------------------------------
    private static final int HELI_BODY = 0xD9482B;

    private static void drawHelicopter(VertexConsumer buffer, PoseStack.Pose entry, VehicleDefinition def,
                                       VehicleSyncPayload.Entry e, int lod, float propAngle, float doorOpen) {
        int white = 0xE8EAEC;
        // Cabin: floor, belly, nose, roof, rear wall.
        box(buffer, entry, 0, 0.72, 0.3, 1.9, 0.16, 3.6, HELI_BODY);
        box(buffer, entry, 0, 0.56, 0.1, 1.5, 0.2, 3.0, 0x3A3F46);
        boxT(buffer, entry, 0, 0.98, 2.2, 1.7, 0.5, 0.7, HELI_BODY, 1f, 24);
        box(buffer, entry, 0, 2.42, 0.0, 1.8, 0.2, 2.9, HELI_BODY);
        box(buffer, entry, 0, 1.6, -1.48, 1.9, 1.6, 0.12, HELI_BODY);
        // The glass nose, in two leaning panes.
        boxT(buffer, entry, 0, 1.78, 1.92, 1.66, 1.3, 0.06, CAB_GLASS, CAB_GLASS_ALPHA, -30);
        boxT(buffer, entry, -0.3, 1.80, 1.98, 0.5, 1.1, 0.02, REFLECT, 0.16f, -30);
        for (double side : new double[]{-1, 1}) {
            double x = side * 0.93;
            boxT(buffer, entry, side * 0.86, 1.78, 1.90, 0.1, 1.42, 0.1, HELI_BODY, 1f, -30);
            box(buffer, entry, x, 1.0, 0.1, 0.06, 0.46, 3.1, HELI_BODY);
            box(buffer, entry, x, 1.16, -0.3, 0.075, 0.1, 2.3, white);
            box(buffer, entry, x, 2.28, -0.05, 0.06, 0.12, 2.9, HELI_BODY);
            box(buffer, entry, x, 1.75, -0.35, 0.07, 1.05, 0.12, HELI_BODY);
            boxA(buffer, entry, x, 1.72, -0.93, 0.04, 0.98, 1.0, GLASS, GLASS_ALPHA);
            // The front door slides back.
            double open = doorOpen * 1.05;
            box(buffer, entry, x + side * 0.05 * doorOpen, 1.0, 0.72 - open, 0.075, 0.5, 1.0, HELI_BODY);
            boxA(buffer, entry, x + side * 0.05 * doorOpen, 1.72, 0.72 - open, 0.05, 0.98, 1.0, GLASS, GLASS_ALPHA);
            // Skids.
            box(buffer, entry, side * 1.05, 0.06, 0.2, 0.1, 0.1, 4.0, 0x2A2D31);
            boxT(buffer, entry, side * 1.05, 0.16, 2.3, 0.09, 0.09, 0.5, 0x2A2D31, 1f, -32);
            for (double z : new double[]{-0.9, 1.2}) boxZ(buffer, entry, side * 0.88, 0.32, z, 0.08, 0.6, 0.1, 0x2A2D31, 1f, side * 32);
        }
        // Engine housing, mast, tail.
        box(buffer, entry, 0, 2.68, -0.45, 1.2, 0.4, 2.2, HELI_BODY);
        box(buffer, entry, 0, 2.70, 0.68, 0.9, 0.28, 0.1, 0x202327);
        for (double side : new double[]{-1, 1}) box(buffer, entry, side * 0.5, 2.70, -1.6, 0.2, 0.2, 0.3, 0x4A4F55);
        box(buffer, entry, 0, 3.02, -0.2, 0.2, 0.5, 0.2, 0x4A4F55);
        boxT(buffer, entry, 0, 2.02, -3.4, 0.5, 0.5, 3.9, HELI_BODY, 1f, 4);
        boxT(buffer, entry, 0, 2.14, -3.4, 0.51, 0.1, 3.9, white, 1f, 4);
        boxT(buffer, entry, 0, 2.75, -5.35, 0.12, 1.5, 0.75, HELI_BODY, 1f, -26);
        box(buffer, entry, 0, 2.22, -4.75, 2.0, 0.07, 0.5, HELI_BODY);
        // Rotors: blades, and a faint disc once they turn.
        boolean turning = !e.riders().isEmpty() || Math.abs(e.speed()) > 0.5;
        for (int blade = 0; blade < 2; blade++) {
            boxY(buffer, entry, 0, 3.27, -0.2, 0.26, 0.05, 9.6, 0x23262A, 1f, propAngle + blade * 90);
        }
        if (turning) {
            boxA(buffer, entry, 0, 3.26, -0.2, 9.0, 0.01, 4.4, 0x23262A, 0.08f);
            boxA(buffer, entry, 0, 3.262, -0.2, 4.4, 0.01, 9.0, 0x23262A, 0.08f);
        }
        box(buffer, entry, 0, 3.28, -0.2, 0.34, 0.16, 0.34, 0x3A3F46);
        box(buffer, entry, 0.16, 2.86, -5.5, 0.2, 0.12, 0.12, 0x3A3F46);
        boxT(buffer, entry, 0.27, 2.86, -5.5, 0.03, 1.7, 0.14, 0x23262A, 1f, propAngle * 2 % 360);
        boxT(buffer, entry, 0.27, 2.86, -5.5, 0.03, 0.14, 1.7, 0x23262A, 1f, propAngle * 2 % 360);
        // Lamps.
        box(buffer, entry, 0, 0.62, 2.25, 0.34, 0.2, 0.16, 0xFFF6D8);
        box(buffer, entry, 0.96, 0.95, 1.4, 0.06, 0.1, 0.14, e.lightsOn() ? 0xFF2A2A : 0x7A1616);
        box(buffer, entry, -0.96, 0.95, 1.4, 0.06, 0.1, 0.14, e.lightsOn() ? 0x2AFF5A : 0x14662A);
        if (e.lightsOn() && System.currentTimeMillis() / 700 % 2 == 0) box(buffer, entry, 0, 3.55, -5.7, 0.14, 0.14, 0.14, 0xFF3030);
        if (lod > 0) return;
        // Inside: panel, sticks, four seats.
        box(buffer, entry, 0, 1.12, 1.55, 1.3, 0.5, 0.24, 0x22252A);
        for (double x : new double[]{-0.42, 0, 0.42}) box(buffer, entry, x, 1.24, 1.42, 0.3, 0.2, 0.02, 0x3E86A8);
        for (double[] seat : new double[][]{{0.42, 0.75}, {-0.42, 0.75}, {0.42, -0.75}, {-0.42, -0.75}}) {
            box(buffer, entry, seat[0], 1.0, seat[1], 0.56, 0.16, 0.56, 0x4C4438);
            boxT(buffer, entry, seat[0], 1.42, seat[1] - 0.32, 0.56, 0.75, 0.12, 0x4C4438, 1f, -8);
            if (seat[1] > 0) box(buffer, entry, seat[0], 1.08, seat[1] + 0.42, 0.05, 0.46, 0.05, 0x22252A);
        }
    }

    /** Non-cab end wall with a gangway door rectangle; tail-lights at the rear. */
    private static void drawEndWall(VertexConsumer buffer, PoseStack.Pose entry,
                                    VehicleSyncPayload.Entry e, double z, double L, double W,
                                    Livery liv, boolean rear) {
        double zz = z + (rear ? 0.05 : -0.05);
        box(buffer, entry, 0, 1.91, zz, W, 2.78, 0.1, liv.body());
        box(buffer, entry, 0, 1.58, zz + (rear ? -0.06 : 0.06), 0.95, 2.0, 0.05, 0x3F444B);
        boxA(buffer, entry, 0, 2.12, zz + (rear ? -0.065 : 0.065), 0.6, 0.5, 0.05, GLASS, GLASS_ALPHA);
        if (rear) {
            // Session 4 (Team PR): gangway bellows ribs around the end door.
            double oz = zz - 0.075;
            for (double rx : new double[]{-0.56, 0.56}) {
                box(buffer, entry, rx, 1.58, oz, 0.09, 2.05, 0.04, 0x2E3136);
            }
            box(buffer, entry, 0, 2.66, oz, 1.2, 0.09, 0.04, 0x2E3136);
            box(buffer, entry, 0, 0.52, oz, 1.2, 0.09, 0.04, 0x2E3136);
        }
        if (rear) {
            int tail = e.lightsOn() ? 0xFF3030 : 0x8E1F1F;
            for (double hx : new double[]{-(W / 2 - 0.5), (W / 2 - 0.5)}) {
                box(buffer, entry, hx, 1.12, zz - 0.06, 0.3, 0.24, 0.05, tail);
            }
        }
    }

    /** Two-arm pantograph; arm angle follows a raise factor from speed. */
    private static void drawPantograph(VertexConsumer buffer, PoseStack.Pose entry,
                                       double z, double speed) {
        double t = Math.min(1.0, Math.abs(speed) / 5.0) * 0.65 + 0.35; // 0.35 lowered .. 1 raised
        double baseY = 3.56;
        box(buffer, entry, 0, baseY + 0.04, z, 1.7, 0.08, 0.95, DARK_METAL);
        for (double ix : new double[]{-0.6, 0.6}) {
            box(buffer, entry, ix, baseY + 0.13, z, 0.14, 0.1, 0.14, 0x6E6E6E);
        }
        double armLen = 1.1;
        double ang = 62 - 34 * t; // degrees from vertical, lower arms lean outward-down
        double jointY = baseY + 0.16 + armLen * Math.cos(Math.toRadians(ang));
        double jointOff = armLen * Math.sin(Math.toRadians(ang));
        for (double ax : new double[]{-0.55, 0.55}) {
            // Lower arms: from base ends up to the centre joint (X silhouette).
            boxT(buffer, entry, ax, (baseY + 0.16 + jointY) / 2, z - jointOff / 2 + 0.0,
                    0.07, armLen, 0.07, 0x3A3A3E, 1f, -ang);
            boxT(buffer, entry, ax, (baseY + 0.16 + jointY) / 2, z + jointOff / 2,
                    0.07, armLen, 0.07, 0x3A3A3E, 1f, ang);
            // Upper arms: from the joint up to the contact strip ends.
            double upLen = 0.95;
            double ang2 = 58 - 30 * t;
            double topY = jointY + upLen * Math.cos(Math.toRadians(ang2));
            double topOff = upLen * Math.sin(Math.toRadians(ang2));
            boxT(buffer, entry, ax, (jointY + topY) / 2, z - topOff / 2,
                    0.06, upLen, 0.06, 0x3A3A3E, 1f, ang2);
            boxT(buffer, entry, ax, (jointY + topY) / 2, z + topOff / 2,
                    0.06, upLen, 0.06, 0x3A3A3E, 1f, -ang2);
            if (ax > 0) {
                box(buffer, entry, 0, topY + 0.03, z, 1.55, 0.06, 0.3, 0x2A2A2E); // contact strip
            }
        }
    }

    // ------------------------------------------------------------------
    // Interior.
    // ------------------------------------------------------------------
    private static void drawInterior(VertexConsumer buffer, PoseStack.Pose entry,
                                     VehicleDefinition def, double L, double W, Livery liv,
                                     boolean head, boolean shinkansen, double[] doors) {
        // Floor & ceiling with light strips.
        box(buffer, entry, 0, 0.52, 0, W - 0.25, 0.08, L - 0.3, 0x6E6A63);
        box(buffer, entry, 0, 3.05, 0, W - 0.25, 0.07, L - 0.3, 0xEAE7DE);
        for (double lx : new double[]{-0.5, 0.5}) {
            box(buffer, entry, lx, 3.0, 0, 0.2, 0.03, L - 1.2, 0xFFF6D8);
        }
        // Inner wall liners below / above the windows, segmented at doorways.
        double start = -L / 2 + 0.15, end = L / 2 - 0.15;
        double prev = start;
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        for (double d : doors) {
            segs.add(new double[]{prev, d - 0.65});
            prev = d + 0.65;
        }
        segs.add(new double[]{prev, end});
        for (double side : new double[]{-1, 1}) {
            double x = side * (W / 2 - 0.16);
            for (double[] s : segs) {
                double len = s[1] - s[0];
                if (len <= 0.05) continue;
                double cz = (s[0] + s[1]) / 2;
                box(buffer, entry, x, 1.03, cz, 0.05, 0.94, len, 0xE6E1D4);
                box(buffer, entry, x, 2.82, cz, 0.05, 0.4, len, 0xE6E1D4);
            }
        }

        // Session 3 enrichment: route-map panels above each doorway.
        for (double side : new double[]{-1, 1}) {
            for (double d : doors) {
                box(buffer, entry, side * (W / 2 - 0.17), 2.60, d, 0.03, 0.30, 1.15, 0xF2F2F2);
                box(buffer, entry, side * (W / 2 - 0.148), 2.60, d, 0.012, 0.06, 1.0, liv.stripe());
            }
        }

        double cabBack = head ? driverZ(def) - 1.1 : L / 2; // cabin ends at the cab partition
        if (shinkansen) {
            drawCrossSeats(buffer, entry, L, liv, cabBack);
            // Luggage racks instead of straps.
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * (W / 2 - 0.35), 2.42, (cabBack - L / 2) / 2 - 0.4,
                        0.55, 0.05, (cabBack + L / 2) - 1.6, 0xB9BDC4);
            }
        } else {
            drawBenchSeats(buffer, entry, L, W, liv, cabBack);
            drawStraps(buffer, entry, L, cabBack);
        }
        if (head) {
            drawCab(buffer, entry, def, L, W);
        }
    }

    private static double driverZ(VehicleDefinition def) {
        for (VehicleDefinition.Seat s : def.seats()) {
            if (s.name().equals("driver")) return s.z();
        }
        return def.length() / 2 - 1.4;
    }

    /** Long bench seats along both walls (commuter style). */
    private static void drawBenchSeats(VertexConsumer buffer, PoseStack.Pose entry,
                                       double L, double W, Livery liv, double cabBack) {
        double z0 = -L / 2 + 1.1, z1 = cabBack - 0.25;
        double len = z1 - z0, cz = (z0 + z1) / 2;
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * 0.97, 0.88, cz, 0.62, 0.2, len, liv.bench());
            box(buffer, entry, side * 1.24, 1.24, cz, 0.13, 0.56, len, liv.bench());
            // Priority-seat coloured end sections.
            box(buffer, entry, side * 0.97, 0.885, z0 + 0.8, 0.63, 0.21, 1.6, 0xC77B3F);
        }
    }

    /** Hanging straps from two rails along the ceiling. */
    private static void drawStraps(VertexConsumer buffer, PoseStack.Pose entry,
                                   double L, double cabBack) {
        double z0 = -L / 2 + 1.6, z1 = cabBack - 0.6;
        for (double side : new double[]{-1, 1}) {
            double x = side * 0.78;
            box(buffer, entry, x, 2.8, (z0 + z1) / 2, 0.05, 0.05, z1 - z0, 0x8A8A8A);
            for (double z = z0; z <= z1; z += 1.1) {
                box(buffer, entry, x, 2.62, z, 0.04, 0.3, 0.09, 0xD9D2C0);
                box(buffer, entry, x, 2.44, z, 0.17, 0.06, 0.05, 0xCFC8B4);
            }
        }
    }

    /** Cross (2+2) seat rows for the shinkansen. */
    private static void drawCrossSeats(VertexConsumer buffer, PoseStack.Pose entry,
                                       double L, Livery liv, double cabBack) {
        for (double z = -L / 2 + 2.6; z <= cabBack - 1.2; z += 1.55) {
            for (double side : new double[]{-1, 1}) {
                double x = side * 0.74;
                box(buffer, entry, x, 0.86, z, 1.02, 0.18, 0.55, liv.crossSeat());
                box(buffer, entry, x, 1.28, z - 0.34, 1.02, 0.72, 0.15, liv.crossSeat());
                box(buffer, entry, x, 1.68, z - 0.34, 1.02, 0.12, 0.17, 0xE8E8E8); // headrest
            }
        }
    }

    /** Driver cab: partition with a doorway, console with instruments, seat. */
    private static void drawCab(VertexConsumer buffer, PoseStack.Pose entry,
                                VehicleDefinition def, double L, double W) {
        double dz = driverZ(def);
        double pz = dz - 1.1; // partition plane
        // Partition wall segments (centre doorway left open).
        double segW = (W - 0.25 - 0.85) / 2;
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (0.425 + segW / 2), 1.8, pz, segW, 2.5, 0.08, 0xDDD8CC);
        }
        box(buffer, entry, 0, 2.72, pz, 0.85, 0.66, 0.08, 0xDDD8CC); // header above doorway
        // Console desk in front of the driver. Heights are kept below the
        // seated eye line (~1.6): the seat-follow leaves the player's feet
        // at vehicle-origin height, so a tall panel would block the view.
        double cz = L / 2 - 0.78;
        box(buffer, entry, 0, 1.02, cz, 1.6, 0.6, 0.55, 0x2B2F36);
        // Sloped instrument panel with gauge-like accents.
        boxT(buffer, entry, 0, 1.3, cz + 0.2, 1.6, 0.42, 0.1, 0x1D2025, 1f, -24);
        box(buffer, entry, -0.45, 1.35, cz + 0.28, 0.3, 0.2, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.05, 1.35, cz + 0.28, 0.3, 0.2, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.52, 1.38, cz + 0.28, 0.16, 0.11, 0.03, 0xFFB300);
        box(buffer, entry, 0.52, 1.22, cz + 0.28, 0.16, 0.11, 0.03, 0xE53935);
        // Master controller lever.
        boxT(buffer, entry, -0.62, 1.44, cz - 0.02, 0.06, 0.3, 0.06, 0x14161A, 1f, 18);
        // Driver seat.
        box(buffer, entry, 0, 0.92, dz - 0.05, 0.56, 0.14, 0.5, 0x37414F);
        box(buffer, entry, 0, 1.3, dz - 0.32, 0.56, 0.66, 0.12, 0x37414F);
    }

    // ------------------------------------------------------------------
    // Tram (session 19) — a low-floor streetcar: wide plug-style double
    // doors (3 per side), a full-height window band, a single-arm
    // pantograph, and a low interior floor with segmented bench seats,
    // vertical poles at the doorways, hanging straps and a driver cab.
    // Same local axes as the trains (+z = front / driver end).
    // ------------------------------------------------------------------
    private static final int TRAM_BODY = 0xE9EAE7;
    private static final int TRAM_ACCENT = 0x2F9E63;
    private static final int TRAM_ROOF = 0xB4B8BD;
    private static final int TRAM_DOOR = 0xD8DBDE;
    private static final int TRAM_BENCH = 0x3D5A99;
    /** Tram doorway centres (both sides), doorway width 1.5. */
    private static final double[] TRAM_DOORS = {-4.4, 0.0, 4.4};

    private static void drawTram(VertexConsumer buffer, PoseStack.Pose entry,
                                 VehicleDefinition def, VehicleSyncPayload.Entry e,
                                 int lod, float doorOpen) {
        double L = def.length(), W = def.width();

        // --- underframe, bogies, low side skirts ---
        box(buffer, entry, 0, 0.30, 0, W - 0.3, 0.42, L - 0.5, UNDERFRAME);
        if (lod <= 1) {
            for (double bz : new double[]{-(L / 2 - 2.2), (L / 2 - 2.2)}) {
                box(buffer, entry, 0, 0.30, bz, W - 0.8, 0.5, 2.6, DARK_METAL);
                for (double dz : new double[]{-0.8, 0.8}) {
                    box(buffer, entry, 0, 0.28, bz + dz, 1.5, 0.1, 0.16, 0x0E0E0E);
                    for (double sx : new double[]{-0.72, 0.72}) {
                        box(buffer, entry, sx, 0.28, bz + dz, 0.14, 0.5, 0.5, 0x101010);
                    }
                }
            }
            for (double side : new double[]{-1, 1}) {
                box(buffer, entry, side * (W / 2 - 0.06), 0.40, 0, 0.08, 0.46, 6.2, TRAM_ACCENT);
            }
        }

        // --- side walls with wide doorway openings ---
        for (double side : new double[]{-1, 1}) {
            drawTramSideWall(buffer, entry, side, L, W);
            if (lod == 0) {
                drawTramDoors(buffer, entry, side, W, doorOpen);
            }
        }

        // --- roof band, roof panel, equipment ---
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.05), 2.99, 0, 0.1, 0.24, L - 0.2, TRAM_BODY);
        }
        box(buffer, entry, 0, 3.16, 0, W - 0.3, 0.16, L - 0.4, TRAM_ROOF);
        if (lod <= 1) {
            box(buffer, entry, 0, 3.33, 2.6, 1.4, 0.18, 2.6, 0x878D94);
            box(buffer, entry, 0, 3.31, -4.8, 1.2, 0.14, 1.8, 0x878D94);
        }

        // --- ends ---
        drawTramFront(buffer, entry, def, e, L, W);
        drawTramRear(buffer, entry, e, L, W);

        // --- single-arm pantograph ---
        if (lod == 0 && def.modelParts().contains("pantograph")) {
            drawTramPantograph(buffer, entry, -1.8, e.speed());
        }

        // --- interior ---
        if (lod == 0) {
            inside(() -> drawTramInterior(buffer, entry, def, L, W));
        }
    }

    /** Tram side wall: low panel, accent stripe, tall glass band, header. */
    private static void drawTramSideWall(VertexConsumer buffer, PoseStack.Pose entry,
                                         double side, double L, double W) {
        double x = side * (W / 2 - 0.05);
        double start = -L / 2 + 0.12, end = L / 2 - 0.12;
        double prev = start;
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        for (double d : TRAM_DOORS) {
            segs.add(new double[]{prev, d - 0.75});
            prev = d + 0.75;
        }
        segs.add(new double[]{prev, end});
        for (double[] s : segs) {
            double len = s[1] - s[0];
            if (len <= 0.05) continue;
            double cz = (s[0] + s[1]) / 2;
            box(buffer, entry, x, 0.89, cz, 0.1, 0.78, len, TRAM_BODY);            // low panel
            boxA(buffer, entry, x, 1.88, cz, 0.06, 1.20, len, GLASS, GLASS_ALPHA); // window glass
            box(buffer, entry, x, 2.70, cz, 0.1, 0.44, len, TRAM_BODY);            // header
        }
        // Accent stripe runs the full length, over panels and doors.
        box(buffer, entry, side * (W / 2 + 0.012), 1.14, 0, 0.03, 0.24, L - 0.2, TRAM_ACCENT);
        // Header band above the doorways.
        box(buffer, entry, x, 2.80, 0, 0.1, 0.24, L - 0.2, TRAM_BODY);
        for (double d : TRAM_DOORS) {
            for (double fz : new double[]{d - 0.78, d + 0.78}) {
                box(buffer, entry, side * (W / 2 + 0.005), 1.44, fz, 0.04, 1.95, 0.09, 0x84898F);
            }
            // Low step plate under each doorway (low-floor boarding).
            box(buffer, entry, side * (W / 2 + 0.06), 0.40, d, 0.22, 0.07, 1.5, 0x555A60);
        }
    }

    /** Two sliding panels per wide doorway; they part by doorOpen (0..1). */
    private static void drawTramDoors(VertexConsumer buffer, PoseStack.Pose entry,
                                      double side, double W, float doorOpen) {
        double x = side * (W / 2 + 0.045);
        for (double d : TRAM_DOORS) {
            for (double half : new double[]{-1, 1}) {
                double cz = d + half * 0.365 + half * 0.62 * doorOpen;
                box(buffer, entry, x, 1.44, cz, 0.07, 1.92, 0.72, TRAM_DOOR);
                boxA(buffer, entry, x, 1.86, cz, 0.075, 0.95, 0.5, GLASS, GLASS_ALPHA);
                box(buffer, entry, side * (W / 2 + 0.085), 1.14, cz, 0.02, 0.24, 0.72, TRAM_ACCENT);
            }
        }
    }

    /** Front (driver) end: windshield, destination display, headlights. */
    private static void drawTramFront(VertexConsumer buffer, PoseStack.Pose entry,
                                      VehicleDefinition def, VehicleSyncPayload.Entry e,
                                      double L, double W) {
        double z = L / 2;
        box(buffer, entry, 0, 0.92, z - 0.05, W, 0.95, 0.1, TRAM_BODY);           // below windshield
        box(buffer, entry, 0, 1.14, z + 0.012, W, 0.24, 0.03, TRAM_ACCENT);      // front stripe
        boxT(buffer, entry, 0, 0.60, z + 0.10, W - 0.6, 0.55, 0.45, TRAM_BODY, 1f, -18); // sloped nose
        boxA(buffer, entry, 0, 1.95, z - 0.05, W - 0.5, 1.05, 0.08, CAB_GLASS, CAB_GLASS_ALPHA);
        // Session 4 (Team PR): sky-reflection band on the tram windshield.
        boxA(buffer, entry, -0.30, 2.0, z + 0.002, 0.55, 0.9, 0.02, REFLECT, 0.15f);
        // Session 3 enrichment: wipers, side mirrors on arms, indicators.
        for (double wx : new double[]{-0.5, 0.5}) {
            boxT(buffer, entry, wx, 1.62, z + 0.02, 0.05, 0.55, 0.03, TRIM, 1f, 15);
        }
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 + 0.05), 2.36, z - 0.32, 0.16, 0.04, 0.04, TRIM);
            box(buffer, entry, side * (W / 2 + 0.13), 2.28, z - 0.32, 0.05, 0.32, 0.17, TRIM);
            box(buffer, entry, side * (W / 2 + 0.16), 2.28, z - 0.32, 0.014, 0.26, 0.12, MIRROR);
            box(buffer, entry, side * (W / 2 + 0.005), 1.0, z - 0.58, 0.03, 0.07, 0.2, 0xFF9F1C);
        }
        for (double px : new double[]{-(W / 2 - 0.14), (W / 2 - 0.14)}) {
            box(buffer, entry, px, 1.95, z - 0.05, 0.28, 1.05, 0.1, TRAM_BODY);   // pillars
        }
        box(buffer, entry, 0, 2.72, z - 0.05, W, 0.46, 0.1, TRAM_BODY);          // above windshield
        // Destination display with an amber LED-like strip.
        box(buffer, entry, 0, 2.70, z + 0.03, 1.3, 0.3, 0.06, 0x0B0D0F);
        box(buffer, entry, 0, 2.70, z + 0.065, 1.1, 0.1, 0.02, 0xFFA726);
        // Headlights with bright cores.
        for (double hx : new double[]{-(W / 2 - 0.45), (W / 2 - 0.45)}) {
            box(buffer, entry, hx, 0.92, z + 0.03, 0.4, 0.26, 0.07, 0xFFF6D8);
            box(buffer, entry, hx, 0.92, z + 0.075, 0.18, 0.12, 0.02, 0xFFFFFF);
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 0.92, z + 0.22, W * 0.72, 0.45, 0.3, 0xFFF2B0, 0.85f);
        }
        box(buffer, entry, 0, 0.26, z - 0.02, W - 0.4, 0.45, 0.14, UNDERFRAME);   // skirt
    }

    /** Rear end: window band, accent stripe, tail-lights. */
    private static void drawTramRear(VertexConsumer buffer, PoseStack.Pose entry,
                                     VehicleSyncPayload.Entry e, double L, double W) {
        double zz = -L / 2 - 0.05;
        box(buffer, entry, 0, 1.68, zz, W, 2.42, 0.1, TRAM_BODY);
        boxA(buffer, entry, 0, 1.95, zz - 0.06, 1.15, 0.95, 0.05, GLASS, GLASS_ALPHA);
        box(buffer, entry, 0, 1.14, zz - 0.012, W, 0.24, 0.03, TRAM_ACCENT);
        int tail = e.lightsOn() ? 0xFF3030 : 0x8E1F1F;
        for (double hx : new double[]{-(W / 2 - 0.45), (W / 2 - 0.45)}) {
            box(buffer, entry, hx, 0.92, zz - 0.06, 0.36, 0.24, 0.05, tail);
        }
        box(buffer, entry, 0, 0.26, -L / 2 + 0.02, W - 0.4, 0.45, 0.14, UNDERFRAME);
    }

    /** Single-arm pantograph; arm angle follows a raise factor from speed. */
    private static void drawTramPantograph(VertexConsumer buffer, PoseStack.Pose entry,
                                           double z, double speed) {
        double t = Math.min(1.0, Math.abs(speed) / 5.0) * 0.65 + 0.35; // 0.35 lowered .. 1 raised
        double baseY = 3.26;
        box(buffer, entry, 0, baseY + 0.03, z, 1.3, 0.07, 0.8, DARK_METAL);
        for (double ix : new double[]{-0.45, 0.45}) {
            box(buffer, entry, ix, baseY + 0.10, z, 0.13, 0.09, 0.13, 0x6E6E6E);
        }
        // Lower arm: a single diagonal frame leaning up toward the rear.
        double armLen = 0.95;
        double ang = 58 - 30 * t; // degrees from vertical
        double jointY = baseY + 0.14 + armLen * Math.cos(Math.toRadians(ang));
        double jointOff = armLen * Math.sin(Math.toRadians(ang));
        for (double ax : new double[]{-0.4, 0.4}) {
            boxT(buffer, entry, ax, (baseY + 0.14 + jointY) / 2, z - jointOff / 2,
                    0.06, armLen, 0.06, 0x3A3A3E, 1f, -ang);
            // Upper arm folds back from the joint to the contact strip.
            double upLen = 0.8;
            double ang2 = 52 - 26 * t;
            double topY = jointY + upLen * Math.cos(Math.toRadians(ang2));
            double topOff = upLen * Math.sin(Math.toRadians(ang2));
            boxT(buffer, entry, ax, (jointY + topY) / 2, z - jointOff + topOff / 2,
                    0.05, upLen, 0.05, 0x3A3A3E, 1f, ang2);
            if (ax > 0) {
                box(buffer, entry, 0, topY + 0.03, z - jointOff + topOff, 1.35, 0.05, 0.26, 0x2A2A2E);
            }
        }
    }

    /** Tram interior: low floor, segmented benches, poles, straps, cab. */
    private static void drawTramInterior(VertexConsumer buffer, PoseStack.Pose entry,
                                         VehicleDefinition def, double L, double W) {
        // Floor & ceiling with light strips.
        box(buffer, entry, 0, 0.50, 0, W - 0.25, 0.07, L - 0.3, 0x5E5A54);
        box(buffer, entry, 0, 2.90, 0, W - 0.25, 0.06, L - 0.3, 0xEAE7DE);
        for (double lx : new double[]{-0.45, 0.45}) {
            box(buffer, entry, lx, 2.86, 0, 0.18, 0.03, L - 1.2, 0xFFF6D8);
        }
        // Inner wall liners below / above the windows, segmented at doorways.
        double start = -L / 2 + 0.15, end = L / 2 - 0.15;
        double prev = start;
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        for (double d : TRAM_DOORS) {
            segs.add(new double[]{prev, d - 0.75});
            prev = d + 0.75;
        }
        segs.add(new double[]{prev, end});
        for (double side : new double[]{-1, 1}) {
            double x = side * (W / 2 - 0.16);
            for (double[] s : segs) {
                double len = s[1] - s[0];
                if (len <= 0.05) continue;
                double cz = (s[0] + s[1]) / 2;
                box(buffer, entry, x, 0.94, cz, 0.05, 0.82, len, 0xE6E1D4);
                box(buffer, entry, x, 2.68, cz, 0.05, 0.38, len, 0xE6E1D4);
            }
            // Vertical grab poles beside each doorway.
            for (double d : TRAM_DOORS) {
                for (double pz : new double[]{d - 0.92, d + 0.92}) {
                    box(buffer, entry, side * (W / 2 - 0.32), 1.68, pz, 0.05, 2.3, 0.05, POLE);
                }
            }
        }
        // Bench seats along both walls, in the spans between doorways.
        double[][] benchSpans = {{-6.55, -5.30}, {-3.50, -0.90}, {0.90, 3.50}};
        for (double side : new double[]{-1, 1}) {
            for (double[] s : benchSpans) {
                double len = s[1] - s[0], cz = (s[0] + s[1]) / 2;
                box(buffer, entry, side * 0.86, 0.82, cz, 0.55, 0.18, len, TRAM_BENCH);
                box(buffer, entry, side * 1.10, 1.16, cz, 0.12, 0.52, len, TRAM_BENCH);
            }
        }
        // Transverse seats across the rear end.
        for (double sx : new double[]{-0.55, 0.55}) {
            box(buffer, entry, sx, 0.82, -6.15, 0.9, 0.18, 0.5, TRAM_BENCH);
            box(buffer, entry, sx, 1.16, -6.42, 0.9, 0.52, 0.12, TRAM_BENCH);
        }
        // Hanging straps from two rails along the ceiling.
        double dz = driverZ(def);
        for (double side : new double[]{-1, 1}) {
            double x = side * 0.68;
            box(buffer, entry, x, 2.62, -1.0, 0.05, 0.05, 11.4, 0x8A8A8A);
            for (double z = -6.2; z <= 4.2; z += 1.1) {
                box(buffer, entry, x, 2.45, z, 0.04, 0.28, 0.09, 0xD9D2C0);
                box(buffer, entry, x, 2.28, z, 0.16, 0.06, 0.05, 0xCFC8B4);
            }
        }
        // Driver cab: partition with a centre doorway, console, seat.
        double pz = dz - 1.1;
        double segW = (W - 0.25 - 0.85) / 2;
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (0.425 + segW / 2), 1.68, pz, segW, 2.3, 0.08, 0xDDD8CC);
        }
        box(buffer, entry, 0, 2.58, pz, 0.85, 0.58, 0.08, 0xDDD8CC); // header above doorway
        double cz = L / 2 - 0.78;
        box(buffer, entry, 0, 0.98, cz, 1.5, 0.55, 0.5, 0x2B2F36);
        boxT(buffer, entry, 0, 1.26, cz + 0.18, 1.5, 0.4, 0.1, 0x1D2025, 1f, -24);
        box(buffer, entry, -0.42, 1.31, cz + 0.26, 0.28, 0.18, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.02, 1.31, cz + 0.26, 0.28, 0.18, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.48, 1.34, cz + 0.26, 0.15, 0.1, 0.03, 0xFFB300);
        box(buffer, entry, 0.48, 1.18, cz + 0.26, 0.15, 0.1, 0.03, 0xE53935);
        boxT(buffer, entry, -0.58, 1.38, cz - 0.02, 0.06, 0.28, 0.06, 0x14161A, 1f, 18);
        box(buffer, entry, 0, 0.86, dz - 0.05, 0.56, 0.14, 0.5, 0x37414F);
        box(buffer, entry, 0, 1.22, dz - 0.32, 0.56, 0.62, 0.12, 0x37414F);
    }

    // ------------------------------------------------------------------
    // Maglev (session 20) — a linear-motor Shinkansen: a very long
    // streamlined nose ahead of the cab, no wheels and no pantograph.
    // The body wraps a guideway-style beam on deep levitation skirts.
    // Same local axes as the trains (+z = front / driver end). The cab
    // sits at the front of the passenger body (z = +6); the nose
    // fairing occupies z = +6 .. +14 of the 28 m car.
    // ------------------------------------------------------------------
    private static final int MAGLEV_BODY = 0xF4F5F7;
    private static final int MAGLEV_STRIPE = 0x20389C;
    private static final int MAGLEV_ACCENT = 0xD6336C;
    private static final int MAGLEV_SKIRT = 0x23262B;
    private static final int MAGLEV_BEAM = 0x8E9299;
    /** Maglev doorway centres (both sides), doorway width 1.3. */
    private static final double[] MAGLEV_DOORS = {-10.5, -3.0};
    /** Front wall of the passenger body / base of the nose. */
    private static final double MAGLEV_NOSE_Z = 6.0;

    private static void drawMaglev(VertexConsumer buffer, PoseStack.Pose entry,
                                   VehicleDefinition def, VehicleSyncPayload.Entry e,
                                   int lod, float doorOpen) {
        double L = def.length(), W = def.width();
        double bodyC = (MAGLEV_NOSE_Z - L / 2) / 2;   // body-zone centre (-4)
        double bodyLen = MAGLEV_NOSE_Z + L / 2;       // 20

        // --- levitation undergear: wrap-around skirts + guideway beam ---
        box(buffer, entry, 0, 0.45, bodyC, W - 0.5, 0.5, bodyLen - 0.4, UNDERFRAME);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.27), 0.36, bodyC, 0.46, 0.72, bodyLen - 0.6, MAGLEV_SKIRT);
            box(buffer, entry, side * (W / 2 - 0.30), 0.33, 9.6, 0.40, 0.60, 6.4, MAGLEV_SKIRT);
        }
        // Session 3 enrichment: panel ribs along the levitation skirts.
        if (lod <= 1) {
            for (double side : new double[]{-1, 1}) {
                for (double rz = -13.4; rz <= 5.4; rz += 1.7) {
                    box(buffer, entry, side * (W / 2 - 0.02), 0.36, rz, 0.03, 0.6, 0.1, 0x1B1E23);
                }
            }
        }
        box(buffer, entry, 0, 0.30, bodyC, 1.05, 0.60, bodyLen - 0.6, MAGLEV_BEAM);
        box(buffer, entry, 0, 0.28, 9.6, 0.95, 0.50, 6.4, MAGLEV_BEAM);

        // --- side walls with doorway openings (body zone only) ---
        for (double side : new double[]{-1, 1}) {
            drawMaglevSideWall(buffer, entry, side, L, W);
            if (lod == 0) {
                drawMaglevDoors(buffer, entry, side, W, doorOpen);
            }
        }

        // --- roof band + roof over the body zone (no pantograph) ---
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.05), 3.16, bodyC, 0.1, 0.28, bodyLen - 0.2, MAGLEV_BODY);
        }
        box(buffer, entry, 0, 3.41, bodyC, W - 0.24, 0.22, bodyLen - 0.3, 0xC9CDD4);
        if (lod <= 1) {
            box(buffer, entry, 0, 3.60, -6.0, 1.6, 0.16, 4.2, 0x878D94);
        }

        // --- cab front wall at the nose base + the long nose ---
        drawMaglevFront(buffer, entry, e, W);
        drawMaglevNose(buffer, entry, e, W);

        // --- rear end (gangway wall + tail-lights) ---
        drawEndWall(buffer, entry, e, -L / 2, L, W, liveryOf(def), true);

        // --- interior ---
        if (lod == 0) {
            inside(() -> drawMaglevInterior(buffer, entry, def, L, W));
        }
    }

    /** Maglev side wall over the body zone: panels, glass, stripes, doors. */
    private static void drawMaglevSideWall(VertexConsumer buffer, PoseStack.Pose entry,
                                           double side, double L, double W) {
        double x = side * (W / 2 - 0.05);
        double start = -L / 2 + 0.12, end = MAGLEV_NOSE_Z - 0.12;
        double mid = (start + end) / 2, span = end - start;
        double prev = start;
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        for (double d : MAGLEV_DOORS) {
            segs.add(new double[]{prev, d - 0.65});
            prev = d + 0.65;
        }
        segs.add(new double[]{prev, end});
        for (double[] s : segs) {
            double len = s[1] - s[0];
            if (len <= 0.05) continue;
            double cz = (s[0] + s[1]) / 2;
            box(buffer, entry, x, 0.80, cz, 0.1, 0.56, len, MAGLEV_BODY);            // lower panel
            box(buffer, entry, x, 1.29, cz, 0.1, 0.42, len, MAGLEV_BODY);            // below glass
            boxA(buffer, entry, x, 2.06, cz, 0.06, 1.12, len, GLASS, GLASS_ALPHA);   // window glass
            box(buffer, entry, x, 2.82, cz, 0.1, 0.40, len, MAGLEV_BODY);            // above glass
        }
        // Deep indigo band + magenta accent line run the body length.
        box(buffer, entry, side * (W / 2 + 0.012), 1.21, mid, 0.03, 0.26, span - 0.2, MAGLEV_STRIPE);
        box(buffer, entry, side * (W / 2 + 0.012), 1.02, mid, 0.03, 0.07, span - 0.2, MAGLEV_ACCENT);
        // Header band above the doorways.
        box(buffer, entry, x, 2.91, mid, 0.1, 0.22, span - 0.2, MAGLEV_BODY);
        for (double d : MAGLEV_DOORS) {
            for (double fz : new double[]{d - 0.68, d + 0.68}) {
                box(buffer, entry, side * (W / 2 + 0.005), 1.94, fz, 0.04, 1.9, 0.09, 0x84898F);
            }
            box(buffer, entry, side * (W / 2 + 0.06), 0.47, d, 0.22, 0.08, 1.3, 0x555A60);
        }
    }

    /** Two sliding panels per doorway; they part by doorOpen (0..1). */
    private static void drawMaglevDoors(VertexConsumer buffer, PoseStack.Pose entry,
                                        double side, double W, float doorOpen) {
        double x = side * (W / 2 + 0.045);
        for (double d : MAGLEV_DOORS) {
            for (double half : new double[]{-1, 1}) {
                double cz = d + half * 0.325 + half * 0.60 * doorOpen;
                box(buffer, entry, x, 1.91, cz, 0.07, 1.78, 0.64, 0xE6E9ED);
                boxA(buffer, entry, x, 2.18, cz, 0.075, 0.66, 0.42, GLASS, GLASS_ALPHA);
                box(buffer, entry, side * (W / 2 + 0.085), 1.21, cz, 0.02, 0.26, 0.64, MAGLEV_STRIPE);
            }
        }
    }

    /** Cab front wall at the nose base: windshield, display, headlights. */
    private static void drawMaglevFront(VertexConsumer buffer, PoseStack.Pose entry,
                                        VehicleSyncPayload.Entry e, double W) {
        double z = MAGLEV_NOSE_Z;
        box(buffer, entry, 0, 1.03, z - 0.05, W, 1.06, 0.1, MAGLEV_BODY);          // below windshield
        box(buffer, entry, 0, 1.21, z + 0.012, W, 0.26, 0.03, MAGLEV_STRIPE);      // front stripe
        boxA(buffer, entry, 0, 2.12, z - 0.05, W - 0.66, 1.16, 0.08, CAB_GLASS, CAB_GLASS_ALPHA);
        // Session 4 (Team PR): sky-reflection band on the maglev windshield.
        boxA(buffer, entry, -0.35, 2.18, z + 0.002, 0.62, 0.95, 0.02, REFLECT, 0.15f);
        // Session 3 enrichment: cab windshield wiper.
        boxT(buffer, entry, 0.4, 1.80, z + 0.02, 0.05, 0.6, 0.03, TRIM, 1f, 16);
        for (double px : new double[]{-(W / 2 - 0.17), (W / 2 - 0.17)}) {
            box(buffer, entry, px, 2.12, z - 0.05, 0.34, 1.16, 0.1, MAGLEV_BODY);  // pillars
        }
        box(buffer, entry, 0, 3.0, z - 0.05, W, 0.6, 0.1, MAGLEV_BODY);            // above windshield
        // Destination display with an amber LED-like strip.
        box(buffer, entry, 0, 2.93, z + 0.03, 1.5, 0.34, 0.06, 0x0B0D0F);
        box(buffer, entry, 0, 2.93, z + 0.065, 1.28, 0.11, 0.02, 0xFFA726);
        // Headlights on the cab wall (a second pair sits in the nose tip).
        for (double hx : new double[]{-(W / 2 - 0.55), (W / 2 - 0.55)}) {
            box(buffer, entry, hx, 1.02, z + 0.03, 0.44, 0.3, 0.07, 0xFFF6D8);
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 1.02, z + 0.22, W * 0.72, 0.5, 0.3, 0xFFF2B0, 0.85f);
        }
    }

    /** The long nose: stepped fairing blocks + sloped decks, tip lights. */
    private static void drawMaglevNose(VertexConsumer buffer, PoseStack.Pose entry,
                                       VehicleSyncPayload.Entry e, double W) {
        // Stepped, descending fairing from the cab wall to the tip.
        box(buffer, entry, 0, 0.88, 7.6, W - 0.06, 1.16, 3.2, MAGLEV_BODY);
        box(buffer, entry, 0, 0.73, 10.2, W - 0.40, 0.86, 2.6, MAGLEV_BODY);
        box(buffer, entry, 0, 0.58, 12.4, W - 0.85, 0.56, 2.4, MAGLEV_BODY);
        box(buffer, entry, 0, 0.50, 13.68, W - 1.35, 0.40, 0.85, MAGLEV_BODY);
        // Sloped decks smooth the steps into one streamlined profile.
        boxT(buffer, entry, 0, 1.50, 7.6, W - 0.15, 0.26, 3.4, MAGLEV_BODY, 1f, 11);
        boxT(buffer, entry, 0, 1.13, 10.6, W - 0.45, 0.22, 3.2, MAGLEV_BODY, 1f, 8);
        boxT(buffer, entry, 0, 0.83, 12.9, W - 0.90, 0.18, 2.2, MAGLEV_BODY, 1f, 6);
        // Session 3 enrichment: panel seams across the sloped decks.
        boxT(buffer, entry, 0, 1.52, 9.2, W - 0.2, 0.035, 0.07, 0xD8DBE0, 1f, 11);
        boxT(buffer, entry, 0, 1.15, 11.8, W - 0.5, 0.035, 0.07, 0xD8DBE0, 1f, 8);
        // Stripe + accent sweep along the nose sides.
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.02), 1.06, 7.6, 0.03, 0.22, 3.0, MAGLEV_STRIPE);
            box(buffer, entry, side * (W / 2 - 0.20), 0.88, 10.2, 0.03, 0.18, 2.4, MAGLEV_STRIPE);
            box(buffer, entry, side * (W / 2 - 0.02), 0.90, 7.6, 0.03, 0.06, 3.0, MAGLEV_ACCENT);
        }
        // Session 4 (Team PR): polished highlight streaks along the nose flanks.
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.018), 1.28, 7.6, 0.018, 0.045, 2.9, 0xE8F2FF);
            box(buffer, entry, side * (W / 2 - 0.191), 1.02, 10.2, 0.018, 0.04, 2.2, 0xE8F2FF);
        }
        // Headlights integrated into the nose tip.
        for (double hx : new double[]{-0.5, 0.5}) {
            box(buffer, entry, hx, 0.52, 14.12, 0.34, 0.2, 0.05, 0xFFF6D8);
        }
        if (e.lightsOn()) {
            boxA(buffer, entry, 0, 0.52, 14.32, 1.3, 0.4, 0.3, 0xFFF2B0, 0.85f);
        }
    }

    /** Maglev interior: cross seats, luggage racks, cab at the nose base. */
    private static void drawMaglevInterior(VertexConsumer buffer, PoseStack.Pose entry,
                                           VehicleDefinition def, double L, double W) {
        double bodyC = (MAGLEV_NOSE_Z - L / 2) / 2;
        double bodyLen = MAGLEV_NOSE_Z + L / 2;
        // Floor & ceiling with light strips (body zone only).
        box(buffer, entry, 0, 0.52, bodyC, W - 0.25, 0.08, bodyLen - 0.3, 0x6E6A63);
        box(buffer, entry, 0, 3.05, bodyC, W - 0.25, 0.07, bodyLen - 0.3, 0xEAE7DE);
        for (double lx : new double[]{-0.5, 0.5}) {
            box(buffer, entry, lx, 3.0, bodyC, 0.2, 0.03, bodyLen - 1.2, 0xFFF6D8);
        }
        // Inner wall liners below / above the windows, segmented at doorways.
        double start = -L / 2 + 0.15, end = MAGLEV_NOSE_Z - 0.15;
        double prev = start;
        java.util.List<double[]> segs = new java.util.ArrayList<>();
        for (double d : MAGLEV_DOORS) {
            segs.add(new double[]{prev, d - 0.65});
            prev = d + 0.65;
        }
        segs.add(new double[]{prev, end});
        for (double side : new double[]{-1, 1}) {
            double x = side * (W / 2 - 0.16);
            for (double[] s : segs) {
                double len = s[1] - s[0];
                if (len <= 0.05) continue;
                double cz = (s[0] + s[1]) / 2;
                box(buffer, entry, x, 1.03, cz, 0.05, 0.94, len, 0xE6E1D4);
                box(buffer, entry, x, 2.82, cz, 0.05, 0.4, len, 0xE6E1D4);
            }
        }
        double cabBack = driverZ(def) - 1.1;
        // Cross (2+2) seat rows + luggage racks, as on the shinkansen.
        drawCrossSeats(buffer, entry, L, liveryOf(def), cabBack);
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (W / 2 - 0.35), 2.42, (cabBack - L / 2) / 2 - 0.4,
                    0.55, 0.05, (cabBack + L / 2) - 1.6, 0xB9BDC4);
        }
        drawMaglevCab(buffer, entry, def, W);
    }

    /** Maglev cab: partition, console with instruments, driver seat. */
    private static void drawMaglevCab(VertexConsumer buffer, PoseStack.Pose entry,
                                      VehicleDefinition def, double W) {
        double dz = driverZ(def);
        double pz = dz - 1.1; // partition plane
        double segW = (W - 0.25 - 0.85) / 2;
        for (double side : new double[]{-1, 1}) {
            box(buffer, entry, side * (0.425 + segW / 2), 1.8, pz, segW, 2.5, 0.08, 0xDDD8CC);
        }
        box(buffer, entry, 0, 2.72, pz, 0.85, 0.66, 0.08, 0xDDD8CC); // header above doorway
        // Console desk ahead of the driver, kept below the eye line.
        double cz = MAGLEV_NOSE_Z - 0.38;
        box(buffer, entry, 0, 1.02, cz, 1.6, 0.6, 0.5, 0x2B2F36);
        boxT(buffer, entry, 0, 1.3, cz + 0.18, 1.6, 0.42, 0.1, 0x1D2025, 1f, -24);
        box(buffer, entry, -0.45, 1.35, cz + 0.26, 0.3, 0.2, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.05, 1.35, cz + 0.26, 0.3, 0.2, 0.03, 0x9FD8FF);
        box(buffer, entry, 0.52, 1.38, cz + 0.26, 0.16, 0.11, 0.03, 0xFFB300);
        box(buffer, entry, 0.52, 1.22, cz + 0.26, 0.16, 0.11, 0.03, 0xE53935);
        // Master controller lever.
        boxT(buffer, entry, -0.62, 1.44, cz - 0.05, 0.06, 0.3, 0.06, 0x14161A, 1f, 18);
        // Driver seat.
        box(buffer, entry, 0, 0.92, dz - 0.12, 0.56, 0.14, 0.5, 0x37414F);
        box(buffer, entry, 0, 1.3, dz - 0.39, 0.56, 0.66, 0.12, 0x37414F);
    }

    // ------------------------------------------------------------------
    // Box helpers. Faces use the same winding as the original renderer
    // (front faces outward, so interiors are seen through culled walls).
    // ------------------------------------------------------------------
    private static final int[][] FACES = {
            {4, 5, 6, 7}, {1, 0, 3, 2}, {0, 4, 7, 3}, {5, 1, 2, 6}, {7, 6, 2, 3}, {0, 1, 5, 4}};

    /** Axis-aligned box centred at (cx,cy,cz) with full size (sx,sy,sz), RGB colour. */
    private static void box(VertexConsumer buffer, PoseStack.Pose entry,
                            double cx, double cy, double cz,
                            double sx, double sy, double sz, int rgb) {
        boxT(buffer, entry, cx, cy, cz, sx, sy, sz, rgb, 1f, 0);
    }

    /** Box with an alpha channel (used for window glass). */
    private static void boxA(VertexConsumer buffer, PoseStack.Pose entry,
                             double cx, double cy, double cz,
                             double sx, double sy, double sz, int rgb, float alpha) {
        // Enhanced glass treatment: deeper, less milky tints.
        if (CUR_ENH && GfxSettings.glass()) {
            if (rgb == GLASS) rgb = 0x6E97AC;
            else if (rgb == CAB_GLASS) rgb = 0x1B252B;
        }
        boxT(buffer, entry, cx, cy, cz, sx, sy, sz, rgb, alpha, 0);
    }

    /** Box optionally pitched around the X axis (degrees) through its centre. */
    private static void boxT(VertexConsumer buffer, PoseStack.Pose entry,
                             double cx, double cy, double cz,
                             double sx, double sy, double sz, int rgb, float alpha,
                             double pitchDeg) {
        boxRot(buffer, entry, cx, cy, cz, sx, sy, sz, rgb, alpha, pitchDeg, 0);
    }

    /** Box optionally rolled around the Z axis (degrees) through its centre. */
    private static void boxZ(VertexConsumer buffer, PoseStack.Pose entry,
                             double cx, double cy, double cz,
                             double sx, double sy, double sz, int rgb, float alpha,
                             double rollDeg) {
        boxRot(buffer, entry, cx, cy, cz, sx, sy, sz, rgb, alpha, rollDeg, 1);
    }

    /** Box optionally yawed around the Y axis (degrees) through its centre. */
    private static void boxY(VertexConsumer buffer, PoseStack.Pose entry,
                             double cx, double cy, double cz,
                             double sx, double sy, double sz, int rgb, float alpha,
                             double yawDeg) {
        boxRot(buffer, entry, cx, cy, cz, sx, sy, sz, rgb, alpha, yawDeg, 2);
    }

    private static void boxRot(VertexConsumer buffer, PoseStack.Pose entry,
                               double cx, double cy, double cz,
                               double sx, double sy, double sz, int rgb, float alpha,
                               double deg, int mode) {
        if (CUR_SIGN && rgb == 0xFFA726) return;
        rgb = painted(rgb);
        double hx = sx / 2, hy = sy / 2, hz = sz / 2;
        double[][] base = {
                {-hx, -hy, -hz}, {hx, -hy, -hz}, {hx, hy, -hz}, {-hx, hy, -hz},
                {-hx, -hy, hz}, {hx, -hy, hz}, {hx, hy, hz}, {-hx, hy, hz}};
        double rad = Math.toRadians(deg);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        float[][] c = new float[8][3];
        for (int i = 0; i < 8; i++) {
            double x = base[i][0], y = base[i][1], z = base[i][2];
            double x2 = x, y2 = y, z2 = z;
            if (mode == 1) {          // roll around Z
                x2 = x * cos - y * sin;
                y2 = x * sin + y * cos;
            } else if (mode == 2) {   // yaw around Y
                x2 = x * cos + z * sin;
                z2 = -x * sin + z * cos;
            } else {                  // pitch around X
                y2 = y * cos - z * sin;
                z2 = y * sin + z * cos;
            }
            c[i][0] = (float) (cx + x2);
            c[i][1] = (float) (cy + y2);
            c[i][2] = (float) (cz + z2);
        }
        if (CUR_REC != null) {
            CUR_REC.box(c, rgb, alpha, cos, sin, mode);
            return;
        }
        CUR_GLOW = shines(rgb);
        CUR_BOX_LIGHT = CUR_CABIN && (CUR_INSIDE || rgb == GLASS) ? Math.max(CUR_LIGHT >> 8, CABIN_LIGHT) << 8 | CUR_LIGHT & 255 : CUR_LIGHT;
        float r = ((rgb >> 16) & 0xFF) / 255f, g = ((rgb >> 8) & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
        if (CUR_CABIN && rgb == GLASS) {
            r += (1f - r) * 0.8f * CUR_NIGHT;
            g += (0.90f - g) * 0.8f * CUR_NIGHT;
            b += (0.70f - b) * 0.8f * CUR_NIGHT;
            alpha *= 1f - 0.5f * CUR_NIGHT;
        }
        // session5-photoreal: textured path state for this box. The
        // region decides the atlas tile; albedo regions (tyre tread)
        // carry their own colour, so the vertex colour drops to the
        // grayscale shade factor computed below.
        final int texRegion = CUR_TEX ? VehicleAtlases.regionOf(rgb) : -1;
        if (texRegion >= 0 && VehicleAtlases.isAlbedo(texRegion)) {
            r = 1f;
            g = 1f;
            b = 1f;
        }
        for (int fi = 0; fi < FACES.length; fi++) {
            int[] f = FACES[fi];
            float fs = faceShade(fi, rgb, alpha, deg, mode, cos, sin);
            // Side faces get a vertical gradient in enhanced mode:
            // top corners lighter (sky), bottom corners darker (ground AO).
            float s0 = fs, s1 = fs, s2 = fs, s3 = fs;
            if (CUR_ENH && fi <= 3 && !isEmissive(rgb)) {
                s0 = fs * (base[f[0]][1] > 0 ? 1.05f : 0.85f);
                s1 = fs * (base[f[1]][1] > 0 ? 1.05f : 0.85f);
                s2 = fs * (base[f[2]][1] > 0 ? 1.05f : 0.85f);
                s3 = fs * (base[f[3]][1] > 0 ? 1.05f : 0.85f);
            }
            // Session 4 (Team PR): additive material response — sun
            // specular (Blinn-Phong against the per-vehicle half
            // vector) plus a fresnel sky-reflection term, tinted
            // cool for the sky part. Zero outside enhanced mode and
            // for light-source colours.
            float aR = 0f, aG = 0f, aB = 0f;
            if (CUR_ENH && !isEmissive(rgb)) {
                float[] mp = materialOf(rgb);
                rotNormal(fi, deg, mode, cos, sin, N_SCRATCH);
                // session5-photoreal: procedural surface variation on
                // the textured path — a deterministic per-box hash
                // jitters the shading normal (paint orange-peel /
                // brushed variation) and modulates the specular
                // strength (roughness variation). This stands in for
                // the normal/roughness maps the entity shader cannot
                // consume; LOD 2 and the legacy path are untouched.
                float roughVar = 1f;
                if (texRegion >= 0) {
                    float h = boxHash(cx, cy, cz, fi);
                    N_SCRATCH[0] += (h - 0.5f) * 0.14f;
                    N_SCRATCH[2] += ((h * 7.31f) % 1f - 0.5f) * 0.14f;
                    roughVar = 0.8f + 0.45f * h;
                }
                float ndh = Math.max(0f, N_SCRATCH[0] * CUR_HALF[0]
                        + N_SCRATCH[1] * CUR_HALF[1] + N_SCRATCH[2] * CUR_HALF[2]);
                float spec = mp[0] * (float) Math.pow(ndh, mp[1]) * roughVar;
                float ndv = Math.abs(N_SCRATCH[0] * CUR_VIEW[0]
                        + N_SCRATCH[1] * CUR_VIEW[1] + N_SCRATCH[2] * CUR_VIEW[2]);
                float fres = (float) Math.pow(1f - Math.min(1f, ndv), 2.0) * mp[2]
                        * (texRegion >= 0 ? 1.15f : 1f);
                float scale = alpha < 1f ? 0.8f : 1f;
                aR = (spec + fres * 0.55f) * scale;
                aG = (spec + fres * 0.68f) * scale;
                aB = (spec + fres * 0.85f) * scale;
            }
            if (texRegion >= 0) {
                quadT(buffer, entry, c[f[0]], c[f[1]], c[f[2]], c[f[3]], r, g, b, alpha,
                        s0, s1, s2, s3, aR, aG, aB, VehicleAtlases.uv(texRegion));
            } else {
                quadS(buffer, entry, c[f[0]], c[f[1]], c[f[2]], c[f[3]], r, g, b, alpha,
                        s0, s1, s2, s3, aR, aG, aB);
            }
        }
    }

    /** Deterministic 0..1 hash of a box centre + face (session5). */
    private static float boxHash(double x, double y, double z, int face) {
        double s = Math.sin(x * 12.9898 + y * 78.233 + z * 37.719 + face * 17.17) * 43758.5453;
        return (float) (s - Math.floor(s));
    }

    /**
     * Directional shade factor for one face. Unrotated boxes reuse the
     * per-vehicle cache; rotated boxes rotate their face normal by the
     * same rotation. Light-source colours are never shaded.
     */
    private static float faceShade(int face, int rgb, float alpha, double deg, int mode,
                                   double cos, double sin) {
        if (!CUR_ENH || isEmissive(rgb)) return 1f;
        if (deg == 0) return alpha < 1f ? CUR_SHADE_A[face] : CUR_SHADE[face];
        float[] n = FACE_NORMALS[face];
        float nx = n[0], ny = n[1], nz = n[2];
        if (mode == 1) {
            float x2 = (float) (nx * cos - ny * sin);
            float y2 = (float) (nx * sin + ny * cos);
            nx = x2;
            ny = y2;
        } else if (mode == 2) {
            float x2 = (float) (nx * cos + nz * sin);
            float z2 = (float) (-nx * sin + nz * cos);
            nx = x2;
            nz = z2;
        } else {
            float y2 = (float) (ny * cos - nz * sin);
            float z2 = (float) (ny * sin + nz * cos);
            ny = y2;
            nz = z2;
        }
        float dot = Math.max(0f, nx * CUR_SUN[0] + ny * CUR_SUN[1] + nz * CUR_SUN[2]);
        if (alpha < 1f) return Math.min(1.06f, Math.max(0.62f, 0.70f + 0.55f * dot));
        float s = 0.55f + 0.55f * dot;
        if (face == 5) s = Math.min(s, 0.5f);
        return s;
    }

    private static void quadS(VertexConsumer buffer, PoseStack.Pose entry,
                              float[] p1, float[] p2, float[] p3, float[] p4,
                              float r, float g, float b, float a,
                              float s1, float s2, float s3, float s4,
                              float aR, float aG, float aB) {
        buffer.addVertex(entry, p1[0], p1[1], p1[2])
                .setColor(Math.min(1f, r * s1 + aR), Math.min(1f, g * s1 + aG), Math.min(1f, b * s1 + aB), a);
        buffer.addVertex(entry, p2[0], p2[1], p2[2])
                .setColor(Math.min(1f, r * s2 + aR), Math.min(1f, g * s2 + aG), Math.min(1f, b * s2 + aB), a);
        buffer.addVertex(entry, p3[0], p3[1], p3[2])
                .setColor(Math.min(1f, r * s3 + aR), Math.min(1f, g * s3 + aG), Math.min(1f, b * s3 + aB), a);
        buffer.addVertex(entry, p4[0], p4[1], p4[2])
                .setColor(Math.min(1f, r * s4 + aR), Math.min(1f, g * s4 + aG), Math.min(1f, b * s4 + aB), a);
    }

    // ------------------------------------------------------------------
    // Session 5 (Team PR2) — textured quad emission for the vanilla
    // item-entity translucent-cull layer (vertex format POSITION_
    // COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, element order vertex /
    // color / texture / overlay / light / normal). The entity
    // shader's own lighting is neutralised so the final colour is
    // exactly texel x the vertex colour quadS would have produced:
    //  - normals point straight up: the entity two-light diffuse
    //    (directions ~(+-0.2, 1, -+0.7)) sums to >= 1.0 for an up
    //    normal and is clamped to 1.0 by the shader's mix function;
    //  - lightmap coords are full bright (240, 240);
    //  - overlay coords are the standard no-flash pair (0, 10).
    // UVs map the face onto its atlas region with v running
    // bottom -> top on the side faces (FACES corner order), so
    // glass gradients and plate frames stay upright.
    // ------------------------------------------------------------------
    /** Whether the box being drawn shines by itself. */
    private static boolean CUR_GLOW;
    private static int CUR_BOX_LIGHT = 240 << 8 | 240;

    private static void quadT(VertexConsumer buffer, PoseStack.Pose entry,
                              float[] p1, float[] p2, float[] p3, float[] p4,
                              float r, float g, float b, float a,
                              float s1, float s2, float s3, float s4,
                              float aR, float aG, float aB, float[] uv) {
        float u0 = uv[0], vT = uv[1], u1 = uv[2], vB = uv[3];
        buffer.addVertex(entry, p1[0], p1[1], p1[2])
                .setColor(Math.min(1f, r * s1 + aR), Math.min(1f, g * s1 + aG), Math.min(1f, b * s1 + aB), a)
                .setUv(u0, vB).setUv1(0, 10).setUv2(CUR_GLOW ? 240 : CUR_BOX_LIGHT >> 8, CUR_GLOW ? 240 : CUR_BOX_LIGHT & 255).setNormal(entry, 0f, 1f, 0f);
        buffer.addVertex(entry, p2[0], p2[1], p2[2])
                .setColor(Math.min(1f, r * s2 + aR), Math.min(1f, g * s2 + aG), Math.min(1f, b * s2 + aB), a)
                .setUv(u1, vB).setUv1(0, 10).setUv2(CUR_GLOW ? 240 : CUR_BOX_LIGHT >> 8, CUR_GLOW ? 240 : CUR_BOX_LIGHT & 255).setNormal(entry, 0f, 1f, 0f);
        buffer.addVertex(entry, p3[0], p3[1], p3[2])
                .setColor(Math.min(1f, r * s3 + aR), Math.min(1f, g * s3 + aG), Math.min(1f, b * s3 + aB), a)
                .setUv(u1, vT).setUv1(0, 10).setUv2(CUR_GLOW ? 240 : CUR_BOX_LIGHT >> 8, CUR_GLOW ? 240 : CUR_BOX_LIGHT & 255).setNormal(entry, 0f, 1f, 0f);
        buffer.addVertex(entry, p4[0], p4[1], p4[2])
                .setColor(Math.min(1f, r * s4 + aR), Math.min(1f, g * s4 + aG), Math.min(1f, b * s4 + aB), a)
                .setUv(u0, vT).setUv1(0, 10).setUv2(CUR_GLOW ? 240 : CUR_BOX_LIGHT >> 8, CUR_GLOW ? 240 : CUR_BOX_LIGHT & 255).setNormal(entry, 0f, 1f, 0f);
    }
}
