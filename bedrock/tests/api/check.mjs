/**
 * Checks scripts/main.js against the game's own descriptions of its script API (@minecraft/server, -ui) and of its
 * blocks and items (@minecraft/vanilla-data), in the versions the manifest asks for. Needs the npm registry.
 *
 * Run: node bedrock/tests/api/check.mjs   (exit code 0 = all fine)
 */
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const pack = join(dirname(fileURLToPath(import.meta.url)), "..", "..", "behavior_packs", "ut_bp");
const manifest = JSON.parse(readFileSync(join(pack, "manifest.json"), "utf8"));
const modules = Object.fromEntries(manifest.dependencies.filter((d) => d.module_name).map((d) => [d.module_name, d.version]));
const dir = mkdtempSync(join(tmpdir(), "ut-api-"));
const run = (...args) => execFileSync(args[0], args.slice(1), { cwd: dir, stdio: "inherit" });

writeFileSync(join(dir, "package.json"), "{}");
run("npm", "install", "--no-audit", "--no-fund", "--loglevel=error", "--strict-peer-deps",
  ...Object.entries(modules).map(([name, version]) => `${name}@${version}`), "@minecraft/vanilla-data@1.26.70", "typescript@5");
const require = createRequire(join(dir, "x.js"));

// The two modules have to go together: the game loads neither when one asks for another generation of the other.
const wants = JSON.parse(readFileSync(join(dir, "node_modules/@minecraft/server-ui/package.json"), "utf8"));
const range = { ...wants.dependencies, ...wants.peerDependencies }["@minecraft/server"], major = modules["@minecraft/server"].split(".")[0];
if (range && !range.includes(`${major}.`)) throw new Error(`server-ui ${modules["@minecraft/server-ui"]} needs @minecraft/server ${range}, the manifest asks for ${modules["@minecraft/server"]}`);

const source = readFileSync(join(pack, "scripts", "main.js"), "utf8");
writeFileSync(join(dir, "main.js"), source);
run("node", "node_modules/typescript/bin/tsc", "--allowJs", "--checkJs", "--noEmit", "--skipLibCheck", "--target", "es2022", "--module", "es2022", "--moduleResolution", "bundler", "main.js");

const { MinecraftBlockTypes, MinecraftItemTypes } = require("@minecraft/vanilla-data");
const known = new Set([...Object.values(MinecraftBlockTypes), ...Object.values(MinecraftItemTypes), "minecraft:inventory", "minecraft:overworld", "minecraft:sign"]);
const unknown = [...new Set(source.match(/minecraft:[a-z_]+/g))].filter((id) => !known.has(id));
if (unknown.length > 0) throw new Error("no such block or item: " + unknown.join(", "));
console.log(`API, blocks and items fit ${Object.entries(modules).map((m) => m.join(" ")).join(" and ")}`);
