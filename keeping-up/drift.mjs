import { spawn } from "node:child_process";
import { once } from "node:events";
import { lstatSync, readFileSync } from "node:fs";
import { join } from "node:path";

const RELEASE = /^\d+\.\d+\.\d+$/;
const SOURCES = ["*.gradle.kts", "*.versions.toml", ":(glob).github/workflows/*.yml", ":(glob).github/workflows/*.yaml"];
const WORKFLOW = /^\s*uses:\s*['"]?dev-marzahn\/conventions\/\.github\/workflows\/[\w.-]+@([^\s'"]+)/gm;
const COORDINATE = /^['"]com\.github\.dev-marzahn\.conventions:[a-z-]+:([^'"\s]+)['"]$/;
const KOTLIN_CODE = /\/\/[^\n]*|\/\*|'(?:\\.|[^'\\\n])'|"""|"|[{}]/g;
const KOTLIN_COMMENT = /\/\*|\*\//g;
const KOTLIN_STRING = /\\.|\$\{|"/g;
const KOTLIN_RAW = /\$\{|"""/g;
const TOML_TOKENS = /#[^\n]*|'[^'\n]*'|"(?:\\.|[^"\\\n])*"/g;
const ALLOWED_RELEASES_BEHIND = 1;

const parts = (version) => version.split(".").map(Number);

const newestFirst = (a, b) => {
  const [x, y] = [parts(a), parts(b)];
  const differing = x.findIndex((part, i) => part !== y[i]);
  return differing === -1 ? 0 : y[differing] - x[differing];
};

async function trackedSources(dir) {
  const git = spawn("git", ["-C", dir, "ls-files", "-z", "--", ...SOURCES], { stdio: ["ignore", "pipe", "inherit"] });
  const closed = once(git, "close");
  let files = "";
  git.stdout.setEncoding("utf8").on("data", (chunk) => (files += chunk));
  const [status] = await closed;
  if (status !== 0) throw new Error("Could not list tracked consumer files.");
  return files.split("\0").filter(Boolean);
}

function kotlinStrings(text) {
  const strings = [];
  const stack = [KOTLIN_CODE];
  let offset = 0;
  let start = 0;
  while (offset < text.length) {
    const mode = stack.at(-1);
    mode.lastIndex = offset;
    const match = mode.exec(text);
    if (!match) break;
    offset = mode.lastIndex;
    const token = match[0];
    if (token === "/*") stack.push(KOTLIN_COMMENT);
    else if (token === "*/" || (token === "}" && stack.length > 1)) stack.pop();
    else if (token === "${" || (token === "{" && stack.length > 1)) {
      start = -1;
      stack.push(KOTLIN_CODE);
    } else if (token === '"' || token === '"""') {
      if (mode === KOTLIN_CODE) {
        if (stack.length === 1) start = match.index;
        stack.push(token === '"' ? KOTLIN_STRING : KOTLIN_RAW);
      } else {
        stack.pop();
        if (mode === KOTLIN_STRING && start >= 0) strings.push(text.slice(start, offset));
      }
    }
  }
  return strings;
}

function versions(file, text) {
  if (/\.ya?ml$/.test(file)) return [...text.matchAll(WORKFLOW)].map((match) => match[1]);
  const tokens = file.endsWith(".toml") ? text.match(TOML_TOKENS) ?? [] : kotlinStrings(text);
  return tokens.map((token) => COORDINATE.exec(token)?.[1]).filter(Boolean);
}

async function pinsIn(dir) {
  const files = await trackedSources(dir);
  return files.flatMap((file) => {
    const path = join(dir, file);
    if (!lstatSync(path, { throwIfNoEntry: false })?.isFile()) return [];
    return versions(file, readFileSync(path, "utf8")).map((version) => ({ file, version }));
  });
}

function drift(pins, releases) {
  if (pins.length === 0) return { ok: false, message: "No conventions version is pinned." };
  const unreleased = pins.filter((pin) => !releases.includes(pin.version));
  if (unreleased.length > 0) {
    return { ok: false, message: unreleased.map((pin) => `${pin.file} pins ${pin.version}, which is no release.`).join("\n") };
  }
  const oldest = pins.reduce((a, b) => (newestFirst(a.version, b.version) > 0 ? a : b));
  const behind = releases.indexOf(oldest.version);
  return {
    ok: behind <= ALLOWED_RELEASES_BEHIND,
    message: `${oldest.file} pins ${oldest.version}, ${behind} of ${ALLOWED_RELEASES_BEHIND} allowed releases behind ${releases[0]}.`,
  };
}

const releases = readFileSync(0, "utf8")
  .split("\n")
  .map((tag) => tag.trim())
  .filter((tag) => RELEASE.test(tag))
  .sort(newestFirst);
const result = drift(await pinsIn(process.argv[2] ?? "."), releases);
console.log(result.message);
process.exitCode = result.ok ? 0 : 1;
