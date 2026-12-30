# Session 5 — Team PR2: Full Photoreal Vehicles (Textured Rendering Path)

**Deliverable:** a real textured rendering path for all 11 vehicle types,
behind the existing enhanced toggle, with the enhanced-OFF path
byte-identical to legacy. Files changed:

- NEW `java/src/client/java/dev/ut/client/render/VehicleAtlases.java` —
  procedural per-type texture atlases + part-colour → region classifier.
- `java/src/client/java/dev/ut/client/render/VehicleRenderer.java` —
  marked edits only (`// session5-photoreal`): layer selection in the
  render loop, a `CUR_TEX` frame flag, UV-aware emission (`quadT`),
  texture-scoped material strengthening in `boxRot`, RT capture forced
  untextured. No mixins, no settings/command changes, no other files.

**Verification status:** both files pass a javac spot-check against the
build classpath (JDK 21, `~/workspace/utbuild-route` preserved build dir —
`/tmp/utbuild` was wiped by a VM restart). Full-tree compile currently
fails only in other teams' in-flight files (webui Rinku classes need
`rinku-named.jar`, absent from the preserved classpath; a duplicate
variable in `PhoneScreen.tick()`), none in `render/`. In-client visual
verification is the integrator's step (viewpoints below) — the textured
path has **not** yet been seen on screen. Atlas painting could not be
exercised headlessly: the named jar cannot initialise outside the Knot
classloader (mixed-mapping `IllegalAccessError` in `Util.<clinit>`,
same limitation as session 4's probes); the painting code is
index-guarded throughout.

---

## 1. Architecture of the textured path

Session 4's ceiling was the render layer: vehicles drew through
`RenderLayers.debugQuads()` (format `POSITION_COLOR`, no UV channel),
so no texture could ever be sampled. Session 5 breaks the ceiling
**without any custom pipeline, shader, mixin, or access widener** —
by reusing a vanilla layer whose properties were verified from the
1.21.11 bytecode (`javap -c` on `RenderPipelines` / `RenderLayers`):

**Layer:** `RenderLayers.itemEntityTranslucentCull(atlasId)` — one
memoized layer per vehicle type, bound to that type's atlas.

- Pipeline `pipeline/item_entity_translucent_cull`, dedicated shader
  `core/rendertype_item_entity_translucent_cull`, samplers Sampler0
  (the atlas) + Sampler2 (lightmap).
- Vertex format `POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL`,
  draw mode QUADS.
- Blend `TRANSLUCENT`; cull = builder default **true** (no `withCull`
  override in its construction — the "Cull" in the name is literal);
  depth write = builder default **true**. This preserves the
  renderer's core convention (front faces outward, interiors seen
  through culled walls) — the reason plain `entityTranslucent`
  (no-cull) was rejected.
- RenderSetup flags: `.texture("Sampler0", id)`, `.useLightmap()`,
  `.useOverlay()`, `.translucent()` (distance-sorted translucent
  phase, like item entities).

**Neutralising the entity shader.** That shader applies its own
lighting on top of vertex colours; left alone it would double-shade.
`quadT` therefore emits, for every vertex:

- **normal = (0, 1, 0)** (straight up): the entity two-light diffuse
  uses directions ≈ (±0.2, 1, ∓0.7); for an up normal each dot ≈ 0.81
  and the shader's mix function `min(1, (l0+l1)·0.6 + 0.4)` clamps to
  exactly 1.0 — no darkening, no brightening.
- **light = (240, 240)**: lightmap texel at full sky+block light is
  white — no tint.
- **overlay = (0, 10)**: the standard no-flash overlay coordinate.

Net effect: final colour = **texel × the exact vertex colour the
legacy `quadS` path computes**, including all session-4 CPU shading
(face shade, Blinn-Phong specular, Fresnel sky term, vertical
gradient). The texture contributes surface detail only; lighting
remains single-sourced in the CPU material system.

**Activation.** In `render()`, per vehicle:
`tex = enhanced && lod <= 1 && VehicleAtlases.ensure(def.id())`.
Textured vehicles submit through the atlas layer; everything else
(enhanced OFF, LOD 2, atlas failure, RT active) submits through
`debugQuads()` exactly as before. One submit per vehicle either way —
**draw calls do not increase**. Contact shadows and light pools flow
through the same pass (their colours classify to the PLAIN region,
pure white, so they render unchanged).

**UV mapping.** `boxRot` now classifies each box's colour via
`VehicleAtlases.regionOf(rgb)` and, on the textured path, emits
`quadT` with the face mapped across the region tile: (u0,vBottom),
(u1,vBottom), (u1,vTop), (u0,vTop) following the FACES corner order,
which runs bottom→top on all four side faces — glass gradients and
plate frames stay upright on sides; top/bottom faces get an arbitrary
but consistent orientation (fine for isotropic detail).

**Colour model — TINT vs ALBEDO.** Most regions are near-white detail
textures multiplied by the part's shaded vertex colour, so one atlas
per *type* serves every livery and instance colour (city_car blue and
taxi yellow share geometry but not type; train liveries share the
type atlas and differ by vertex colour). The tyre region is ALBEDO:
it carries its own dark rubber colour, and `boxRot` reduces the
vertex colour to the grayscale shade factor for tread-classified
parts (the raw tyre colour × dark texture would crush to black).

**Failure behaviour.** Atlas generation/registration is wrapped in
`try/catch (Throwable)` per type; any failure permanently falls back
to `debugQuads()` for that type. The textured path can degrade, never
crash. The RT capture path (`captureModel`) forces `CUR_TEX = false`
alongside `CUR_ENH = false`, so the BLAS capture is untouched.

## 2. The atlases

One **512×512** atlas per vehicle type (256×128 tiles, 8 regions),
painted procedurally in code into `NativeImage` at first sight of the
type, registered as `ultimate_transportation:vehicle_atlas/<type>`
via `NativeImageBackedTexture` (the project's existing dynamic-texture
pattern, cf. `RtBridge`). Painting is seeded per type, so each type's
grain differs. Region treatments:

| Region | Treatment |
|---|---|
| PAINT | Near-white tint base, subtle vertical gradient, soft clearcoat sheen band, 2px panel seams with highlight edge, two character lines, fine orange-peel grain; rivet rows for ferry/plane/truck/train/tram; extra-clean (low noise, no rivets) for maglev/shinkansen |
| GLASS | Sky gradient (light top → deep bottom), two diagonal reflection streaks, darker pillar shadows at both edges, soft dashboard-reflection band at the bottom |
| TREAD (albedo) | Dark rubber, chevron grooves, two circumferential grooves, sidewall band with ring line and moulded-marking bars, wear flecks |
| CHROME | Bright tint base, 1px brushed lines, gradient highlight band; gold trim tints through correctly |
| LAMP | Fluted lens: radial falloff, concentric reflector rings, vertical + horizontal flutes; red/amber/blue parts tint it (tail lamps, indicators, destination displays) |
| PLATE | White field, dark frame, blue maker band, a small top text row and two main character rows of glyph-like bars with punched notches (pseudo-text, not real registration characters) |
| MATTE | Woven checker grain for interiors, seats, dark metals, underframes |
| PLAIN | Pure white — contact shadows, light pools, exhaust bores pass through untouched |

Classifier notes: plates are keyed on their actual part colour
`0xE8E8E8` (which also catches a few 3 cm plane gauge dots — invisible
at that size); classification sets extend `materialOf`'s with the
exact part colours the model code uses (tread bands `0x101013` /
`0x232327`, headlight cores `0xFFFFFF`, livery roofs/doors/hulls).

## 3. Per-vehicle texture treatment

All 11 types get the full path (LOD ≤ 1, enhanced ON). Session-4
geometry detail is unchanged and now textured:

- **city_car / taxi** (heroes): paint seams + sheen on the sedan body,
  glass gradient + streaks on windshield/side glass, tread on the
  alloy wheels, fluted lenses on headlights/tail bar, plated frames
  front/rear with character bars, brushed chrome trim/mirror lips.
  Taxi's yellow and the car's blue come from vertex colour over the
  same style of tint atlas (separate per-type atlases, different seeds).
- **city_bus** (hero): long side panels gain seams + character line,
  the big glass band gains gradient/streaks, destination display
  samples the LAMP region (pale-blue lens), tread + chrome hubs.
- **commuter_train_front / _car, shinkansen_front** (heroes): livery
  bodies (silver/blue/green sets) sample PAINT with rivet rows;
  cab glass gets the deep CAB_GLASS tint over the gradient; stripe
  boxes tint the paint region in livery blue.
- **maglev_shinkansen**: sleek variant — minimal grain, no rivets,
  clean sheen; pearl-white body stays near-legacy bright (tint base
  averages ≈ 0.95).
- **tram**: riveted paint, accent green tints, glass gradient.
- **freight_truck**: riveted paint on cab + cargo box, tread on the
  big wheels, chrome tanks/fittings brushed.
- **small_plane**: riveted white fuselage, glass canopy gradient,
  lamp-tinted nav lights.
- **ferry**: riveted hull (dark `0x27333D` added to the paint set),
  white superstructure, teal accents, glass bridge band.

There is **no sports car** type in the mod (checked
`common/vehicle-definitions.json`: the 11 ids above are all) — the
parent brief's "if present" case does not arise.

## 4. Lighting quality (textured path only)

Scoped strictly to `texRegion >= 0`, so LOD 2 and legacy rendering
keep session-4 values exactly:

- **Roughness variation:** a deterministic per-box/per-face hash
  (`boxHash`) modulates specular strength ×0.8–1.25 — panels no
  longer respond uniformly.
- **Procedural normal variation:** the same hash jitters the shading
  normal (±0.07 on x/z) before the specular/Fresnel terms — a
  bump-like orange-peel/brushed read in the highlights, standing in
  for normal maps (see limits).
- **Stronger environment read:** Fresnel sky term ×1.15 on textured
  parts; glass additionally gains its baked gradient + streaks.
- Emissive parts are untouched (still exempt from shading); lamp
  *lenses* now have fluted texture, and the existing additive glow
  quads / light pools are unchanged (pools sample PLAIN = pass-through).

## 5. Performance

- Draw calls: unchanged (one submit per vehicle; layer swap only).
- Textures: 11 atlases × 512×512 RGBA = **11 MB VRAM** total, generated
  once per type on first sight (~260k painted pixels, sub-frame cost
  amortised once, on the render thread).
- Vertex cost on the textured path: 36 B/vertex vs 16 B (entity
  format) — only for enhanced LOD ≤ 1 vehicles; LOD 2 unchanged.
- No per-frame allocations beyond the pre-existing ones (region UV
  arrays are static; layer instances are vanilla-memoized).

## 6. Honest limits — what "完全フォトリアル" can and cannot mean here

- **These are procedural paintings, not photographs.** No scanned
  real-world textures, no photo-sourced liveries, no real registration
  text (plate glyphs are character-like bars). Up close, surfaces read
  as *detailed stylised* rather than photographic.
- **No PBR maps.** The vanilla entity shader consumes exactly one
  texture (albedo); normal/roughness/metalness maps cannot be fed to
  it. Roughness/normal variation is therefore approximated in CPU
  shading (hash-based), not per-texel.
- **Geometry is still boxes.** Texture detail cannot fix silhouettes;
  session-4's proportions + detail density remain the other half of
  the look.
- **Whole-tile-per-face mapping.** Every box face samples its whole
  region tile, so texel density varies with box size (a door and a
  mirror get the same 256×128 tile). Seams appear once per box face,
  not at real panel boundaries.
- **Filtering.** Dynamic textures use the default sampler (nearest,
  no mipmaps): crisp at hero distance, possible shimmer at mid
  distance; LOD 2 (far) is untextured anyway.
- **The entity-diffuse neutralisation** relies on vanilla's standard
  entity light directions and the shader's clamp, verified from the
  bytecode-level construction + the known mix-light formula — it has
  not yet been confirmed by an in-client screenshot (integrator
  step 1 below). If a vehicle renders noticeably darker/flatter than
  its BEFORE shot, this is the first suspect.
- Iris/shader packs will treat textured vehicles as item entities
  (the layer's program family) — reasonable default behaviour, not
  tuned; Sodium coexistence is expected (standard vanilla layer) but
  unverified.

## 7. Integrator: BEFORE/AFTER screenshot viewpoints

World: RouteTest (same as session 4). BEFORE = session-4 final JAR
(12,722,374 B, MD5 `91ca041241361c069ef3dd0d17115910`), AFTER =
session-5 final JAR. Unless noted: `/time set 6000` (noon),
`/utgfx on` (enhanced ON), FSR OFF, frame generation OFF, same world
seed/state. Vehicles face yaw 0 (front = +Z). Take BEFORE and AFTER
from the *identical* camera each row.

| # | Shot | Vehicle at | Camera (x, y, z) | Yaw / Pitch |
|---|---|---|---|---|
| 1 | **city_car HERO** (close ¾ front) | (6.5, 68, 55.5) | (9.3, 69.6, 59.4) | 143 / 8 |
| 2 | city_car DETAIL (front wheel + headlight + plate in frame) | (6.5, 68, 55.5) | (8.7, 68.9, 58.6) | 152 / 10 |
| 3 | **taxi HERO** (close ¾ front) | (14.5, 68, 55.5) | (17.3, 69.6, 59.4) | 143 / 8 |
| 4 | **city_bus HERO** (¾ front) | (24.5, 68, 56.5) | (29.3, 70.3, 63.3) | 146 / 6 |
| 5 | freight_truck HERO (¾ front) | (36.5, 68, 56.5) | (41.8, 70.4, 63.8) | 147 / 6 |
| 6 | **commuter_train_front HERO** | session-4 rail line/platform spawn | vehicle pos + (4.2, 2.3, 8.5) toward front-right | veh yaw + 140 / 5 |
| 7 | **maglev_shinkansen HERO** | session-4 maglev track spawn | nose vehicle pos + (5.0, 2.4, 10.5) front-right | veh yaw + 138 / 5 |
| 8 | tram HERO | session-4 tram track spawn | vehicle pos + (3.6, 2.0, 7.0) front-right | veh yaw + 142 / 6 |
| 9 | small_plane HERO | session-4 plane parking spot | vehicle pos + (6.5, 2.6, 9.5) front-right | veh yaw + 140 / 6 |
| 10 | ferry HERO | session-4 ferry water spot | vehicle pos + (8.0, 3.4, 12.0) front-right | veh yaw + 140 / 5 |
| 11 | city_car EVENING LAMPS | as #1, `/time set 12500`, lights ON | as #1 | 143 / 8 |
| 12 | IDENTITY CHECK | as #1, **enhanced OFF** on BOTH jars | as #1 | 143 / 8 |

Row 12 must be pixel-identical between jars (legacy path proof).
Row 1 vs its BEFORE is the trailer's money shot — check: paint seams
+ sheen visible, glass gradient/streaks, tread on wheels, plate
characters, and **no overall darkening** (the neutralisation check in
§6). Also confirm no exceptions in the client log on first sight of
each type (atlas generation) and that glass still blends correctly
against interiors.

## 8. Unverified items

- Textured path on screen (all of §7) — integrator.
- Entity-diffuse neutralisation in the real client (see §6).
- Glass sorting vs the legacy pass at LOD boundaries (a vehicle
  crossing LOD 1↔2 switches layers; pop is expected, artefacts are not).
- Iris/Sodium coexistence with the new layer.
- FSR/frame-generation passes over the textured layer (FSR renders
  the world pass; expected fine, unconfirmed).
- Atlas appearance under the RT path is out of scope by design (RT
  skips the raster pass; capture stays untextured).
