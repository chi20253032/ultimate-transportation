#!/usr/bin/env bash
# ULTIMATE TRANSPORTATION — Java (Fabric) manual build.
#
# Why this exists: in the development VM, the Gradle daemon cannot sustain
# client communication ("Could not receive a message from the daemon";
# root cause found 2026-11-18: the client receives a corrupted byte stream —
# IllegalArgumentException "Unexpected type tag 109" — from the forked
# daemon, and daemons do not survive across exec sessions). This script
# reproduces what Fabric Loom does, with plain javac + tiny-remapper:
#
#   1. Download Minecraft 1.21.11 client jar + libraries (piston-meta),
#      yarn mappings, intermediary mappings, fabric-loader, fabric-api,
#      tiny-remapper (+ its runtime deps).
#   2. Remap the Minecraft jar official -> intermediary -> named (yarn).
#   3. Remap every fabric-api module jar intermediary -> named
#      (the published fabric-api jars are intermediary-mapped; Loom normally
#      does this step invisibly).
#   4. Compile all mod sources against the named jars (javac --release 21).
#   5. Remap the compiled classes named -> intermediary and package the
#      production mod jar (fabric.mod.json version expanded, LICENSE added).
#
# Output: java/build/libs/ultimate-transportation-<mod_version>.jar
# Requires: JDK 21, python3, curl, unzip, jar. Network access to
# piston-meta.mojang.com, maven.fabricmc.net, repo1.maven.org.
#
# NOTE: this verifies compilation and jar packaging only. Running the mod
# in a real Minecraft client/server is still required for runtime testing.
set -euo pipefail

MC_VERSION=1.21.11
YARN=1.21.11+build.1
LOADER=0.19.3
FABRIC_API=0.141.2+1.21.11
TINY_REMAPPER=0.10.3
ASM=9.6
MAPPING_IO=0.5.0

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
WORK="${UT_BUILD_WORK:-/tmp/utbuild}"
MOD_VERSION="$(grep '^mod_version=' "$PROJECT_DIR/gradle.properties" | cut -d= -f2)"
mkdir -p "$WORK/libs" "$WORK/trdeps" "$WORK/api-modules" "$WORK/api-named"
cd "$WORK"

dl() { # url path
  if [ ! -s "$2" ]; then curl -sL --fail -o "$2" "$1"; fi
}

# --- 1. downloads -----------------------------------------------------------
python3 - "$MC_VERSION" <<'PYEOF'
import json, sys, urllib.request
def get(url):
    req = urllib.request.Request(url, headers={'User-Agent': 'curl/8'})
    return urllib.request.urlopen(req, timeout=60).read()
meta = json.loads(get('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'))
v = [x for x in meta['versions'] if x['id'] == sys.argv[1]][0]
vj = json.loads(get(v['url']))
json.dump(vj, open('version.json', 'w'))
libs = []
for lib in vj['libraries']:
    rules = lib.get('rules')
    if rules:
        ok = False
        for r in rules:
            if r['action'] == 'allow' and 'os' not in r: ok = True
            if r['action'] == 'allow' and r.get('os', {}).get('name') == 'linux': ok = True
            if r['action'] == 'disallow' and r.get('os', {}).get('name') == 'linux': ok = False
        if not ok: continue
    art = lib.get('downloads', {}).get('artifact')
    if art: libs.append((art['url'], 'libs/' + art['path'].replace('/', '_')))
json.dump(libs, open('libs.json', 'w'))
print(vj['downloads']['client']['url'])
PYEOF
CLIENT_URL="$(python3 -c "import json; v=json.load(open('version.json')); print(v['downloads']['client']['url'])")"
dl "$CLIENT_URL" mc-client.jar
python3 - <<'PYEOF'
import json, os, urllib.request, concurrent.futures
def dl(job):
    url, path = job
    if os.path.exists(path) and os.path.getsize(path) > 0: return
    req = urllib.request.Request(url, headers={'User-Agent': 'curl/8'})
    data = urllib.request.urlopen(req, timeout=180).read()
    d = os.path.dirname(path)
    if d: os.makedirs(d, exist_ok=True)
    open(path, 'wb').write(data)
with concurrent.futures.ThreadPoolExecutor(8) as ex:
    list(ex.map(dl, [tuple(x) for x in json.load(open('libs.json'))]))
PYEOF
FABRIC_MAVEN=https://maven.fabricmc.net
dl "$FABRIC_MAVEN/net/fabricmc/yarn/$YARN/yarn-$YARN-v2.jar" yarn-v2.jar
dl "$FABRIC_MAVEN/net/fabricmc/intermediary/$MC_VERSION/intermediary-$MC_VERSION-v2.jar" intermediary-v2.jar
dl "$FABRIC_MAVEN/net/fabricmc/fabric-loader/$LOADER/fabric-loader-$LOADER.jar" fabric-loader.jar
dl "$FABRIC_MAVEN/net/fabricmc/fabric-api/fabric-api/$FABRIC_API/fabric-api-$FABRIC_API.jar" fabric-api.jar
dl "$FABRIC_MAVEN/net/fabricmc/tiny-remapper/$TINY_REMAPPER/tiny-remapper-$TINY_REMAPPER.jar" tiny-remapper.jar
dl "$FABRIC_MAVEN/net/fabricmc/mapping-io/$MAPPING_IO/mapping-io-$MAPPING_IO.jar" trdeps/mapping-io-$MAPPING_IO.jar
dl "$FABRIC_MAVEN/net/fabricmc/sponge-mixin/0.16.3+mixin.0.8.7/sponge-mixin-0.16.3+mixin.0.8.7.jar" sponge-mixin.jar
for a in asm asm-commons asm-tree asm-util asm-analysis; do
  dl "https://repo1.maven.org/maven2/org/ow2/asm/$a/$ASM/$a-$ASM.jar" "trdeps/$a-$ASM.jar"
done
# Improvement session 3, team G: LWJGL Vulkan bindings for the real
# ray-tracing module (dev.ut.client.rt). Minecraft's own LWJGL set has
# no lwjgl-vulkan, so the bindings join the compile classpath here and
# ship inside the production jar as a nested jar (META-INF/jars in
# resources, declared in fabric.mod.json "jars").
dl "https://repo1.maven.org/maven2/org/lwjgl/lwjgl-vulkan/3.3.3/lwjgl-vulkan-3.3.3.jar" "libs/org_lwjgl_lwjgl-vulkan_3.3.3_lwjgl-vulkan-3.3.3.jar"

# --- 2. remap Minecraft official -> intermediary -> named -------------------
unzip -o -q yarn-v2.jar mappings/mappings.tiny -d yarnx
unzip -o -q intermediary-v2.jar mappings/mappings.tiny -d interx
TRCP="tiny-remapper.jar:trdeps/*"
remap() { java -Xmx2G -cp "$TRCP" net.fabricmc.tinyremapper.Main "$@"; }
[ -s mc-intermediary.jar ] || remap mc-client.jar mc-intermediary.jar interx/mappings/mappings.tiny official intermediary
[ -s mc-named.jar ] || remap mc-intermediary.jar mc-named.jar yarnx/mappings/mappings.tiny intermediary named libs/*.jar

# --- 3. remap fabric-api modules intermediary -> named ----------------------
if [ ! -d api-modules/META-INF ]; then (cd api-modules && unzip -o -q ../fabric-api.jar "*.jar"); fi
for j in api-modules/META-INF/jars/*.jar; do
  b="$(basename "$j")"
  [ -s "api-named/$b" ] || remap "$j" "api-named/$b" yarnx/mappings/mappings.tiny intermediary named mc-named.jar
done

# --- 3b. optional Rinku library: remap intermediary -> named ----------------
# Improvement session 3, team N: the Web UI compiles against Rinku's
# public API. The published Rinku jar is intermediary-mapped, like
# fabric-api, so it gets the same remap treatment. Rinku stays an
# EXTERNAL optional runtime dependency (fabric.mod.json "suggests");
# it is never bundled into the production jar.
RINKU_JAR="$(ls "$PROJECT_DIR"/libs/rinku*.jar 2>/dev/null | head -n 1 || true)"
RINKU_CP=""
if [ -n "$RINKU_JAR" ]; then
  [ -s rinku-named.jar ] || remap "$RINKU_JAR" rinku-named.jar yarnx/mappings/mappings.tiny intermediary named mc-named.jar libs/*.jar
  RINKU_CP="rinku-named.jar:"
fi

# --- 4. compile -------------------------------------------------------------
# Session 4, team W: the in-house Web UI backend compiles against the
# bundled JCEF distribution jars (plain Java libraries, no remapping);
# they ship as nested jars via src/main/resources/META-INF/jars.
JCEF_CP="$(ls "$PROJECT_DIR"/src/main/resources/META-INF/jars/*.jar 2>/dev/null | tr '\n' ':')"
CP="${JCEF_CP}${RINKU_CP}mc-named.jar:fabric-loader.jar:sponge-mixin.jar:$(ls libs/*.jar | tr '\n' ':')$(ls api-named/*.jar | tr '\n' ':' | sed 's/:$//')"
find "$PROJECT_DIR/src/main/java" "$PROJECT_DIR/src/client/java" -name '*.java' > sources.txt
rm -rf classes-named && mkdir -p classes-named
javac --release 21 -nowarn -proc:none -cp "$CP" -d classes-named @sources.txt
echo "javac OK: $(find classes-named -name '*.class' | wc -l) classes"

# --- 5. package production jar (named -> intermediary) ----------------------
jar --create --file mod-named.jar -C classes-named .
remap mod-named.jar mod-intermediary.jar yarnx/mappings/mappings.tiny named intermediary mc-named.jar libs/*.jar
rm -rf jarfinal && mkdir jarfinal
(cd jarfinal && unzip -o -q ../mod-intermediary.jar \
  && sed "s/\${version}/$MOD_VERSION/" "$PROJECT_DIR/src/main/resources/fabric.mod.json" > fabric.mod.json \
  && cp "$PROJECT_DIR/LICENSE" LICENSE_ultimate-transportation \
  && { [ -f "$PROJECT_DIR/src/main/resources/ultimate_transportation.mixins.json" ] && cp "$PROJECT_DIR/src/main/resources/ultimate_transportation.mixins.json" . || true; } \
  && { [ -f "$PROJECT_DIR/src/main/resources/ultimate_transportation.refmap.json" ] && cp "$PROJECT_DIR/src/main/resources/ultimate_transportation.refmap.json" . || true; } \
  && { [ -d "$PROJECT_DIR/src/main/resources/META-INF" ] && cp -r "$PROJECT_DIR/src/main/resources/META-INF" . || true; } \
  && { [ -d "$PROJECT_DIR/src/main/resources/assets" ] && cp -r "$PROJECT_DIR/src/main/resources/assets" . || true; } \
  && jar --create --file "../ultimate-transportation-$MOD_VERSION.jar" -C . .)
mkdir -p "$PROJECT_DIR/build/libs"
cp "ultimate-transportation-$MOD_VERSION.jar" "$PROJECT_DIR/build/libs/"
echo "Built: $PROJECT_DIR/build/libs/ultimate-transportation-$MOD_VERSION.jar"
