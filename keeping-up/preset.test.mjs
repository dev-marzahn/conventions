import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { dirname, join } from "node:path";
import { test } from "node:test";

import { scratchDirectory } from "./fixture.mjs";
import { RENOVATE } from "./runtime.mjs";
const PRESET = join(import.meta.dirname, "..", "default.json");
const scratch = scratchDirectory("conventions-preset-");
const preset = JSON.parse(readFileSync(PRESET, "utf8"));
const pin = readFileSync(new URL("../gradle-version.txt", import.meta.url), "utf8");
const published = pin.trim();
const next = `${Number(published.split(".")[0]) + 1}.0.0`;

function git(...args) {
  execFileSync("git", [
    "-c", "user.name=test", "-c", "user.email=test@example.com",
    "-c", "commit.gpgSign=false", "-c", "tag.gpgSign=false", ...args,
  ]);
}

function repoWith(name, files) {
  const dir = join(scratch, name);
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(dir, path)), { recursive: true });
    writeFileSync(join(dir, path), text);
  }
  git("init", "-q", dir);
  git("-C", dir, "add", ".");
  git("-C", dir, "commit", "-q", "--allow-empty", "-m", "fixture");
  return dir;
}

function tagRepo(name, tags) {
  const dir = repoWith(name, {});
  for (const tag of tags) git("-C", dir, "tag", tag);
  return `file://${dir}`;
}

function npx(args, { cwd, env } = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn("npx", ["--yes", `--package=${RENOVATE}`, ...args], { cwd, env: { ...process.env, ...env } });
    let output = "";
    child.stdout.on("data", (chunk) => (output += chunk));
    child.stderr.on("data", (chunk) => (output += chunk));
    child.on("error", reject);
    child.on("close", (status) => (status === 0 ? resolve(output) : reject(new Error(output))));
  });
}

async function servePreset() {
  const main = structuredClone(preset);
  const datasource = main.customDatasources["conventions-gradle"];
  const { pathname } = new URL(datasource.defaultRegistryUrlTemplate);
  const server = createServer((request, response) => {
    if (request.url === "/default.json") {
      response.setHeader("Content-Type", "application/json");
      response.end(JSON.stringify(main));
    } else {
      response.setHeader("Content-Type", "text/plain");
      response.end(request.url === "/gh/dev-marzahn/conventions@latest/gradle-version.txt" ? pin : next);
    }
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  datasource.defaultRegistryUrlTemplate = `http://127.0.0.1:${server.address().port}${pathname}`;
  return server;
}

function updatesIn(log) {
  const lookup = log
    .split("\n")
    .filter((line) => line.startsWith("{"))
    .map((line) => JSON.parse(line))
    .find((entry) => entry.msg === "packageFiles with updates");
  return Object.entries(lookup.config).flatMap(([manager, files]) =>
    files.flatMap((file) =>
      file.deps.flatMap((dep) =>
        dep.updates?.length
          ? dep.updates.map((update) => `${manager} ${file.packageFile} ${update.newValue} ${update.branchName}`)
          : [`${manager} ${file.packageFile} ${dep.skipReason ?? "no update"}`],
      ),
    ),
  );
}

test("Renovate's validator accepts the preset", async () => {
  await npx(["renovate-config-validator", "--strict", "--no-global", PRESET]);
});

test("a consumer extending the preset gets one update for the catalog, plugins, rules, workflows and the pinned wrapper", async () => {
  const server = await servePreset();
  try {
    const consumer = repoWith("consumer", {
      "renovate.json": JSON.stringify({ extends: [`http://127.0.0.1:${server.address().port}/default.json`] }),
      "settings.gradle.kts": 'versionCatalogs { create("conventions") { from("com.github.dev-marzahn.conventions:catalog:100.0.0") } }\n',
      "build.gradle.kts": 'buildscript { dependencies { classpath("com.github.dev-marzahn.conventions:plugins:100.0.0") } }\n',
      "gradle/libs.versions.toml": "[libraries]\nconventions-rules = 'com.github.dev-marzahn.conventions:rules:100.0.0'\n",
      ".github/workflows/ci.yml": "on: push\njobs:\n  drift:\n    uses: dev-marzahn/conventions/.github/workflows/drift.yml@100.0.0\n",
      "gradle/wrapper/gradle-wrapper.properties":
        "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.0.0-bin.zip\n",
    });
    const offline = (packageName) => ({ overrideDatasource: "git-tags", overridePackageName: packageName });
    const globalConfig = join(scratch, "global.json");
    writeFileSync(
      globalConfig,
      JSON.stringify({
        enabledManagers: ["github-actions", "gradle", "gradle-wrapper", "custom.regex"],
        hostRules: [{ matchHost: "github.com", token: "never-sent-the-lookups-are-local" }],
        packageRules: [
          { matchDepNames: ["dev-marzahn/conventions"], ...offline(tagRepo("conventions", ["100.0.0", "100.1.0", "101.0.0"])) },
        ],
      }),
    );

    const log = await npx(["renovate", "--platform=local", "--dry-run=lookup", "--onboarding=false"], {
      cwd: consumer,
      env: {
        RENOVATE_CONFIG_FILE: globalConfig,
        RENOVATE_BASE_DIR: join(scratch, "renovate"),
        LOG_LEVEL: "debug",
        LOG_FORMAT: "json",
      },
    });

    assert.deepEqual(updatesIn(log).sort(), [
      "github-actions .github/workflows/ci.yml 101.0.0 renovate/conventions",
      "gradle build.gradle.kts disabled",
      "gradle gradle/libs.versions.toml disabled",
      "gradle settings.gradle.kts disabled",
      `gradle-wrapper gradle/wrapper/gradle-wrapper.properties ${published} renovate/conventions`,
      "regex build.gradle.kts 101.0.0 renovate/conventions",
      "regex gradle/libs.versions.toml 101.0.0 renovate/conventions",
      "regex settings.gradle.kts 101.0.0 renovate/conventions",
    ]);
  } finally {
    server.close();
  }
});
