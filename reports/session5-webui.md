# Session 5 — Team W2 (Web UI backends) report

User directive implemented: **Rinku is the default Web UI backend again**; the
in-house JCEF engine activates **only** via an explicit command when Rinku is
absent; the **original MCEF** mod is supported as an additional backend.

## Backend resolution order (WebUi.backend())

1. **Rinku** — when Fabric reports mod `rinku` loaded, `RinkuWebBackend`
   (loaded by name via `Class.forName`, so a missing/broken Rinku can never
   break class loading elsewhere). Rinku initialises itself (its own runtime
   download flow is Rinku's, unchanged).
2. **MCEF** — when `McefWebBackend.isPresent()` (Fabric mod id `mcef`, or the
   `MCEFApi` entry class is loadable). Pure reflection; no hard dependency.
3. **Built-in JCEF** (`UtWebBackend`/`UtCefEngine`, kept from session 4) —
   **only** after the player runs `/utweb builtin` in a session where neither
   external backend is installed.
4. **Vanilla fallback** — otherwise, and on any backend failure, exactly the
   pre-existing behaviour (screens open their vanilla implementations; the
   "従来の画面で開く" escape button is unchanged).

The resolved backend *object* is cached; *availability* is re-checked on
every screen open (Rinku may still be initialising at first).

## Command spec: `/utweb` (client command, registered in WebUiClient)

| Command | Behaviour |
|---|---|
| `/utweb` / `/utweb status` | One chat line: active backend (Rinku/MCEF/内蔵/なし), availability or builtin-engine state, and the reason/hint (e.g. prompts `/utweb builtin` when nothing is installed). |
| `/utweb builtin` | If Rinku is installed: explains Rinku takes priority, starts nothing. Same for MCEF. Otherwise: clears any vanilla force, marks the builtin activated, calls `UtWebBackend.activate()` → the existing bootstrap runs with its existing chat progress messages (first-run ~150 MB download); screens use the builtin engine once READY. |
| `/utweb vanilla` | Forces the vanilla screens (`WebUi.setForceVanilla(true)`) until cleared. |
| `/utweb auto` | Clears the vanilla force; prints the new status. |

## What changed

**Recreated (new files)**
- `webui/RinkuWebBackend.java` — rebuilt against Rinku 3.0.4's real API
  (verified with javap on `java/libs/rinku_fabric_3.0.4_MC_1.21.11.jar`):
  `Rinku.isInitialized()` for availability, `Rinku.createBrowser(url, true)`.
  Rinku serves the mod's pages itself via its standard `mod://` scheme, so
  no scheme work is needed. Bridge: ONE shared `CefMessageRouter`
  (`cefQuery`/`cefQueryCancel`) added to `Rinku.getClient().getHandle()`,
  plus ONE shared display handler via `RinkuClient.addDisplayHandler`;
  both route by browser identifier to the owning screen's
  `WebActionHandler` / address listener on the client thread (same pattern
  as session 4's UtCefEngine).
- `webui/RinkuBrowserHandle.java` — `WebBrowserHandle` over `RinkuBrowser`.
  Input semantics verified against Rinku's own ExampleScreen bytecode:
  GLFW mouse buttons and key codes pass straight through
  (`sendMousePress`, `sendKeyPress(key, (long) scancode, modifiers)`,
  `sendKeyTyped(char, 0)`, `sendMouseWheel(x, y, amount, 0)`). Draw blits
  `browser.getTextureIdentifier()` with `GUI_TEXTURED_PREMULTIPLIED_ALPHA`
  (same pipeline as the built-in handle), sized by
  `RinkuRenderer.getTextureWidth/Height`, gated on `isTextureReady()`.
- `webui/McefWebBackend.java` — **zero MCEF imports**; duck-typed reflection
  against the documented montoyo MCEF API (`MCEFApi.getAPI()`,
  `API.createBrowser(String, boolean)`, `registerDisplayHandler`,
  `registerJSQueryHandler`, `IBrowser`), with the entry-point class probed
  as `net.montoyo.mcef.api.MCEFApi` then `org.mcef.api.MCEFApi`. Handler
  interfaces for the dynamic proxies are taken from the API methods' own
  parameter types, so fork package renames don't matter. Bridge gaps
  handled explicitly:
  - MCEF's JS function is `window.mcefQuery`, not `cefQuery` → the handle
    injects an idempotent alias snippet (`cefQuery` → `mcefQuery`) on every
    `pushData` and throttled in `draw`, so `html/ut.js` works unchanged.
  - `IBrowser.draw(x1,y1,x2,y2)` draws itself in GUI coordinates;
    readiness = `getTextureID() != 0`.
  - Classic IBrowser has no `reload()`/`canGoBack()`/`canGoForward()`:
    reload re-loads the current URL; can-go answers are optimistic `true`
    (only used for history-button enablement in the browser screen).
  - `API.isVirtual()` (no-op virtual browsers) is treated as unavailable —
    vanilla fallback is strictly better.
  - Mouse buttons are converted GLFW → AWT (`MouseEvent` constants, as the
    classic API documents); wheel passes amount×100 + sign rotation.

**Kept (session 4, behaviour narrowed)**
- `UtWebBackend` / `UtCefEngine` / `UtBrowserHandle`: unchanged engine, but
  `isAvailable()` and `createBrowser()` no longer start the bootstrap as a
  side effect (marked `// session5-webui`). New `activate()` is the only
  bootstrap entry point; new `stateDescription()` feeds `/utweb status`.
- `WebBrowserHandle` method signatures: **unchanged** (javadoc updated only).

**Edited (all marked `// session5-webui`)**
- `webui/WebUi.java` — rewritten: resolution order above, mode flags
  (`forceVanilla`, `builtinActivated`), `statusText()`, `activateBuiltin()`.
  `prewarm()` deleted.
- `webui/WebUiClient.java` — prewarm call removed; `/utweb` command
  registered (same `ClientCommandRegistrationCallback` pattern as
  `/utgfx`).
- `webui/WebBackend.java`, `webui/WebBrowserHandle.java` — javadoc brought
  up to date.
- `fabric.mod.json` — `"suggests": {"mcef": "*", "rinku": "*"}` restored
  (rinku) and added (mcef). JSON re-validated after the edit.

**No mixins were added**, so no refmap changes were needed.

## Compile verification

Targeted javac (JDK 21, `--release 21`) of the whole `webui` package
against the session-3 build cache classpath (`~/.utbuild-ore3`: mc-named,
fabric-api modules, **rinku-named.jar**, MC libs) plus the mod's
`META-INF/jars` (jcefmaven/JCEF API): **zero errors**; all classes produced,
including `RinkuWebBackend`, `RinkuBrowserHandle`, `McefWebBackend`,
`WebUi`, `WebUiClient`.

One unrelated blocker encountered and worked around for the check only:
`client/phone/PhoneScreen.java` (session-5 SNS team's file, mid-edit) has a
duplicate `pages` variable in `tick()` (their `// session5-sns` block).
I compiled against a throwaway copy of the tree in `/tmp` with that one
variable renamed in the copy only — **the real file was not touched**; the
SNS team/integrator still owns that fix.

## Integration notes

- `manual-build.sh` needs **no changes**: step 3b already remaps the Rinku
  jar to `rinku-named.jar` on the compile classpath, and the JCEF nested
  jars are already added (session 4). Rinku/MCEF stay external optional
  mods at runtime (suggests only, never bundled).
- No server-side changes; no payload changes.
- `docs/MANUAL.md` still describes Rinku as an optional install whose
  absence falls back to vanilla — accurate again in spirit, but its
  "Rinku 3.0.4 を別途入れる" wording and the session-4 JCEF description may
  want a refresh by whoever owns docs this session (not edited here).

## Unverified (honest list)

- **Rinku live rendering/input in-game**: cannot be verified in this VM
  (no CEF runtime can start here — same limitation as sessions 3/4).
  Compile + API-shape verification only (javap against the real 3.0.4 jar,
  including its ExampleScreen call conventions).
- **MCEF live behaviour**: no MCEF jar exists anywhere on this machine;
  the backend is written purely against the documented public API
  (montoyo/mcef DeepWiki, fetched 2026-11-22) and is reflection-based, so
  a fork whose method names differ will simply fail handler registration
  or browser creation and fall back to vanilla — it cannot crash the mod.
  Key-code space caveat: key press/release forwards the GLFW key code;
  the *classic* (1.12-era) MCEF expected LWJGL2 codes, but no classic MCEF
  exists for MC 1.21.11 — only modern forks do, and those run on GLFW.
- `/utweb` command flow in a live client (registration compiles; the
  pattern is identical to the working `/utgfx`).
- The builtin engine's post-activation behaviour is session 4's verified
  code path, unchanged.
