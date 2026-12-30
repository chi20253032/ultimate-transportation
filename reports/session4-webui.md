# Session 4 — Team W: in-house Web UI backend (Rinku replacement)

## What was ordered

Replace the separate Rinku install with the mod's OWN Web UI backend,
bundled in the mod, so the Web UI works out of the box.

## Design (what shipped)

Raw JCEF via the maintained **jcefmaven** distribution — no Rinku code
or dependency remains in the mod's sources.

- `UtWebBackend` (new) — the `WebBackend` implementation. Imports NO
  JCEF/jcefmaven types. Owns the bootstrap state machine
  (NOT_STARTED → STARTING → READY / FAILED, retry at most once a
  minute), loads the engine class by name on a daemon thread, and
  surfaces progress/outcome as chat messages (download notice on first
  run, ready notice, failure notice — never a silent hang).
- `UtCefEngine` (new) — the only class besides `UtBrowserHandle` that
  imports JCEF/jcefmaven. `start()` builds a `CefAppBuilder`
  (install dir `<gameDir>/ultimate-transportation/jcef/`, progress
  handler wired to the backend, scheme-registering app handler,
  `--no-sandbox --disable-gpu --disable-dev-shm-usage`,
  windowless rendering, cache under the install dir), waits for the
  CEF state to reach INITIALIZED (this fork initialises async on the
  EDT; a stuck/failed init is a bootstrap failure, not a false
  "ready"), registers the `mod://` scheme factory, creates the shared
  `CefClient`, registers ONE `cefQuery` message router and ONE shared
  display handler (routed per browser id — the raw client supports a
  single display handler, so per-browser handlers would clobber),
  and kicks the self-perpetuating `doMessageLoopWork` pump.
- `UtBrowserHandle` (new) — full `WebBrowserHandle` surface
  (interface signatures UNCHANGED for Team P): navigation, history,
  `pushData` via `executeJavaScript("window.UT.onData(...)")`,
  resize, texture draw, mouse/keyboard, address listener, focus,
  close.
- `WebUi` — now resolves `UtWebBackend` unconditionally; new
  `prewarm()` starts the bootstrap at client init (one marked line
  added in `WebUiClient.onInitializeClient`, `// session4-webui`).
- `RinkuWebBackend.java` — DELETED. `fabric.mod.json` — the
  `"suggests": {"rinku": "*"}` entry removed; five nested jars added.
  Javadoc/comment references updated in WebBackend, WebBrowserHandle,
  WebActionHandler, WebScreen, and html/ut.js.
- Vanilla fallback behaviour is byte-for-byte the old contract:
  backend unavailable ⇒ `createBrowser` returns null ⇒ vanilla
  screens; a never-painting browser still gets the
  「従来の画面で開く」 button after ~2 s.

### Two non-obvious rendering/input facts (found by reading this
### JCEF build's sources, jcef-api 152.0.6)

1. Its `CefBrowserOsr` is package-private, JOGL-based, and its
   `onPaint` EARLY-RETURNS unless the browser's GL canvas has a live
   GL context — an unhosted canvas never paints. So each browser
   canvas is hosted in a tiny off-screen AWT frame (utility type,
   non-focusable, parked at -32000,-32000, created on the EDT before
   the browser goes live). Paint events are then delivered to a
   reflectively-registered paint listener (public method of the
   package-private class; unnamed module, so this is legal), frames
   are copied (BGRA → ARGB, dirty-rect aware with accumulation across
   skipped frames) into a `NativeImageBackedTexture` and drawn with
   the premultiplied-alpha GUI pipeline — the same final step the
   Rinku backend used.
2. Input: JCEF consumes AWT events on the canvas (its own listeners
   forward them natively). The handle synthesises AWT mouse/keyboard
   events from WebScreen's device-pixel/GLFW input (full GLFW→AWT VK
   mapping table, modifier conversion, wheel rotation conversion)
   and dispatches them to the canvas on the EDT — the same route a
   real Swing user's input takes.

CEF popups (native `<select>` dropdowns) are NOT composited — the
mod's own pages don't use them; general web pages' dropdowns won't
open visually. Documented limitation, same class as before.

## Engine binaries: exact coordinates

Maven Central, group `me.friwi` (jcefmaven project, Apache-2.0):

| artifact | version | size | role |
|---|---|---|---|
| jcefmaven | 152.0.6 | 30,936 B | builder API (nested jar) |
| jcef-api | jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83 | 223,438 B | org.cef API (nested jar, renamed jcef-api-152.0.6.jar) |
| jogl-all | v2.4.0 (me.friwi repack) | 5,151,864 B | CefBrowserOsr's JOGL canvas (nested jar) |
| gluegen-rt | v2.4.0 | 407,035 B | JOGL runtime (nested jar) |
| commons-compress | 1.28.0 (org.apache.commons) | 1,117,221 B | jcefmaven tar.gz extraction (nested jar) |
| jcef-natives-&lt;platform&gt; | same tag as jcef-api | linux-amd64 152,141,475 B; windows-amd64 171,200,308 B | **downloaded at runtime on first use, NOT bundled** |

Chromium 152.0.7977.83. gson/commons-io/commons-lang3 come from
Minecraft's own library set at runtime (jcefmaven needs them; all
three already ship with the game — verified in the 1.21.11 library
list). Nested jars live in `src/main/resources/META-INF/jars/` and
are declared in fabric.mod.json `"jars"` (the build already copies
META-INF into the final jar, and lwjgl-vulkan is the in-project
precedent). Added JAR size: **+6,930,494 bytes (~6.9 MB)**; the CEF
natives are never in the jar.

First run: bootstrap downloads the platform natives jar from Maven
Central (jcefmaven's PackageDownloader; the builder also supports
classpath streaming), extracts it, writes `install.lock` +
`build_meta.json`; later runs skip straight to initialisation
(checker compares release tag + platform). On download/init failure:
state FAILED, chat message 「ブラウザエンジンの準備に失敗したため、
従来の画面で開きます」, all screens use the vanilla fallback, retry
at most once a minute. No crash path: every engine touch is wrapped
in `catch (Throwable)`.

## Verification (what was actually run)

1. **Full-source javac, Rinku-free classpath** — all sources compiled
   with the five JCEF jars and NO rinku jar on the classpath: the
   entire webui package (incl. Team P's WebBrowserScreen and Team N's
   WebNaviScreen against the unchanged handle interface) compiles
   clean. The only errors in the tree were 4 in Team C's storage
   files (see integration needs) — not webui files.
2. **Download/install logic against a local file** — the linux-amd64
   natives jar was fetched via curl and its SHA-1 verified against
   Maven Central's published checksum
   (3411d93947d14bf18be08ce7b0c5f90b007d06ed, 152,141,475 bytes).
   With that jar on the classpath, a standalone JVM ran the real
   CefAppBuilder: LOCATING → EXTRACTING → INSTALL → INITIALIZING all
   fired; a second run went LOCATING → INITIALIZING (install reuse
   via install.lock/build_meta.json confirmed).
3. **Class-loading isolation** — plain-JVM test in three
   configurations (engine class absent; engine class present but
   JCEF jars absent): `UtWebBackend`/`WebUi` load, `isAvailable()`
   returns false, `createBrowser` returns null, the bootstrap failure
   is logged as a warning, nothing throws. PASS in all three.
4. **Scheme asset resolution** — all seven page assets (phone.html,
   navi.html, navi-facet.html, map.html, control.html, ut.js, ut.css)
   resolve through the exact classpath path the scheme factory uses.
5. **Production engine smoke test (Xvfb)** — the real
   `UtCefEngine.start()` was driven in a standalone JVM: builder
   progress fired, and the initialisation gate converted this VM's
   dead engine into a clean bootstrap failure (see below).

## Unverified / known limits (honest list)

- **The CEF browser process cannot start in this sandbox VM at
  all**: `ContentMainRun failed with exit code 28`, CefApp state
  never leaves NEW / flips to INITIALIZATION_FAILED. This was
  reproduced with the bog-standard Swing windowed embedding (the
  library's own canonical usage), so it is an environment
  incompatibility of this VM, not of this implementation. ldd shows
  no missing system libraries and jcef_helper executes standalone.
  Consequence: live paint/input of the new backend could NOT be
  verified here — first real check is on the user's machine (where
  CEF-in-Minecraft is proven by the Rinku era). If it fails there
  too, every screen degrades to the vanilla fallback + the
  「従来の画面で開く」 button, and the chat message says why.
- macOS: AWT/CEF main-thread constraints are handled the standard
  way (all AWT hosting on the EDT; jcefmaven hops init to the EDT),
  but nothing macOS was testable here.
- HiDPI: frames are uploaded at the paint buffer's real size and
  input uses the same device-pixel space the view was sized in, so
  no scaling math depends on the OS DPI factor; still, first visual
  check on a scaled display belongs to the user-side verification.
- The first-run download needs ~150 MB of network + disk in the
  game dir; offline first runs simply stay on vanilla screens.

## Integration needs (for the solo build)

1. **manual-build.sh, step 4 (compile)**: add the five jars to the
   javac classpath — they are in
   `src/main/resources/META-INF/jars/` (`jcefmaven-152.0.6.jar`,
   `jcef-api-152.0.6.jar`, `jogl-all-2.4.0.jar`,
   `gluegen-rt-2.4.0.jar`, `commons-compress-1.28.0.jar`). Step 3b
   (Rinku remap) and `RINKU_CP` can be dropped — nothing imports
   Rinku any more (keeping them is harmless). Step 5 needs no
   change: external references pass through tiny-remapper exactly
   as the Rinku ones did, and packaging already copies
   `src/main/resources/META-INF` (with the new nested jars) into
   the final jar; fabric.mod.json already declares them.
2. **Team C compile errors currently in the tree** (not mine, seen
   during the full-tree check; may be fixed by integration time):
   `VehicleChestStore.java` uses `Inventories.readNbt/writeNbt`
   signatures that don't exist in 1.21.11 yarn;
   `VehicleChestInventory.java` uses `Inventories.split/remove`
   signatures that don't exist.
3. **Comment-only Rinku mentions left in other teams' files**
   (no code references): `WebBrowserScreen.java` javadoc (Team P),
   `NaviScreen.java` javadoc (Team N), and `docs/MANUAL.md`
   (the manual still describes Rinku as an optional install — worth
   a paragraph update when the docs are next touched).
4. Scratch/evidence from this work (experiment sources, classpath
   notes) is under `~/workspace/.scratch-webui/` (kept small; the
   152 MB natives jar and the extracted install were deleted).
