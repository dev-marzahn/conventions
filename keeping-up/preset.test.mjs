import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { join } from "node:path";
import { test } from "node:test";

import { npx, repoWith, scratchDirectory, serveMaven, tagRepo } from "./fixture.mjs";

const PRESET = join(import.meta.dirname, "..", "default.json");
const scratch = scratchDirectory("conventions-preset-");
const preset = JSON.parse(readFileSync(PRESET, "utf8"));
const pin = readFileSync(new URL("../gradle-version.txt", import.meta.url), "utf8");
const published = pin.trim();
const next = `${Number(published.split(".")[0]) + 1}.0.0`;
const settingsGradle = [
  'pluginManagement { resolutionStrategy { eachPlugin { useModule("com.github.dev-marzahn.conventions:plugins:100.0.0") } } }',
  'versionCatalogs { create("conventions") { from("com.github.dev-marzahn.conventions:catalog:100.0.0") } }',
].join("\n");
const staleWrapperUrl = wrapperUrl("9.0.0");
const currentWrapperUrl = wrapperUrl(published);

function wrapperUrl(version) {
  return `https\\://services.gradle.org/distributions/gradle-${version}-bin.zip`;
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

function updatesIn(lookup) {
  assert.ok(lookup, "expected packageFiles with updates in Renovate output");
  return Object.entries(lookup.config).flatMap(([manager, files]) =>
    files.flatMap((file) =>
      file.deps.flatMap((dep) => {
        const target = dep.replaceString ?? dep.depName;
        return dep.updates?.length
          ? dep.updates.map((update) => `${manager} ${file.packageFile} ${target} ${update.newValue} ${update.branchName}`)
          : [`${manager} ${file.packageFile} ${target} ${dep.skipReason ?? "no update"}`];
      }),
    ),
  );
}

async function lookupUpdates(name, files, tags) {
  const server = await servePreset();
  try {
    const consumer = repoWith(scratch, name, {
      "renovate.json": JSON.stringify({ extends: [`http://127.0.0.1:${server.address().port}/default.json`] }),
      ...files,
    });
    const globalConfig = join(scratch, `${name}-global.json`);
    writeFileSync(
      globalConfig,
      JSON.stringify({
        enabledManagers: ["github-actions", "gradle", "gradle-wrapper", "custom.regex"],
        hostRules: [{ matchHost: "github.com", token: "never-sent-the-lookups-are-local" }],
        packageRules: [
          {
            matchDepNames: ["dev-marzahn/conventions"],
            overrideDatasource: "git-tags",
            overridePackageName: tagRepo(scratch, `${name}-conventions`, tags),
          },
        ],
      }),
    );

    let lookup;
    await npx(["renovate", "--platform=local", "--dry-run=lookup", "--onboarding=false"], {
      cwd: consumer,
      env: {
        RENOVATE_CONFIG_FILE: globalConfig,
        RENOVATE_BASE_DIR: join(scratch, `${name}-renovate`),
        LOG_LEVEL: "debug",
        LOG_FORMAT: "json",
      },
      onLine: (line) => {
        if (lookup || !line.startsWith("{") || !line.includes("packageFiles with updates")) return;
        const entry = JSON.parse(line);
        if (entry.msg === "packageFiles with updates") lookup = entry;
      },
    });
    return updatesIn(lookup).sort();
  } finally {
    server.close();
  }
}

test("Renovate's validator accepts the preset", async () => {
  await npx(["renovate-config-validator", "--strict", "--no-global", PRESET]);
});

test("a consumer extending the preset gets one update for the catalog, plugins, rules, workflows and the pinned wrapper", async () => {
  const updates = await lookupUpdates(
    "consumer",
    {
      "settings.gradle.kts": settingsGradle,
      "build.gradle.kts": 'buildscript { dependencies { classpath("com.github.dev-marzahn.conventions:plugins:100.0.0") } }\n',
      "gradle/libs.versions.toml": "[libraries]\nconventions-rules = 'com.github.dev-marzahn.conventions:rules:100.0.0'\n",
      ".github/workflows/ci.yml": "on: push\njobs:\n  drift:\n    uses: dev-marzahn/conventions/.github/workflows/drift.yml@100.0.0\n",
      "gradle/wrapper/gradle-wrapper.properties": `distributionUrl=${staleWrapperUrl}\n`,
    },
    ["100.0.0", "100.1.0", "101.0.0", "canary"],
  );

  assert.deepEqual(updates, [
    "github-actions .github/workflows/ci.yml dev-marzahn/conventions/.github/workflows/drift.yml@100.0.0 101.0.0 renovate/conventions",
    "gradle build.gradle.kts com.github.dev-marzahn.conventions:plugins disabled",
    "gradle gradle/libs.versions.toml com.github.dev-marzahn.conventions:rules disabled",
    "gradle settings.gradle.kts com.github.dev-marzahn.conventions:catalog disabled",
    "gradle settings.gradle.kts com.github.dev-marzahn.conventions:plugins disabled",
    `gradle-wrapper gradle/wrapper/gradle-wrapper.properties ${staleWrapperUrl} ${published} renovate/conventions`,
    'regex build.gradle.kts "com.github.dev-marzahn.conventions:plugins:100.0.0" 101.0.0 renovate/conventions',
    "regex gradle/libs.versions.toml 'com.github.dev-marzahn.conventions:rules:100.0.0' 101.0.0 renovate/conventions",
    'regex settings.gradle.kts "com.github.dev-marzahn.conventions:catalog:100.0.0" 101.0.0 renovate/conventions',
    'regex settings.gradle.kts "com.github.dev-marzahn.conventions:plugins:100.0.0" 101.0.0 renovate/conventions',
  ]);
});

test("a nested Gradle subproject jumps to the latest patch tag and skips an already-current wrapper", async () => {
  const updates = await lookupUpdates(
    "nested-consumer",
    {
      "apps/android/settings.gradle.kts": settingsGradle,
      "apps/android/gradle/wrapper/gradle-wrapper.properties": `distributionUrl=${currentWrapperUrl}\n`,
      ".github/workflows/ci.yml": [
        "on: push",
        "jobs:",
        "  check:",
        "    uses: dev-marzahn/conventions/.github/workflows/gradle-check.yml@100.0.0",
        "  drift:",
        "    uses: dev-marzahn/conventions/.github/workflows/drift.yml@100.0.0",
      ].join("\n"),
    },
    ["100.0.0", "100.1.0", "100.1.1", "100.1.2", "canary"],
  );

  assert.deepEqual(updates, [
    "github-actions .github/workflows/ci.yml dev-marzahn/conventions/.github/workflows/drift.yml@100.0.0 100.1.2 renovate/conventions",
    "github-actions .github/workflows/ci.yml dev-marzahn/conventions/.github/workflows/gradle-check.yml@100.0.0 100.1.2 renovate/conventions",
    "gradle apps/android/settings.gradle.kts com.github.dev-marzahn.conventions:catalog disabled",
    "gradle apps/android/settings.gradle.kts com.github.dev-marzahn.conventions:plugins disabled",
    `gradle-wrapper apps/android/gradle/wrapper/gradle-wrapper.properties ${currentWrapperUrl} no update`,
    'regex apps/android/settings.gradle.kts "com.github.dev-marzahn.conventions:catalog:100.0.0" 100.1.2 renovate/conventions',
    'regex apps/android/settings.gradle.kts "com.github.dev-marzahn.conventions:plugins:100.0.0" 100.1.2 renovate/conventions',
  ]);
});

test("kotlinx-datetime moves to its newest normal version and never to a compat build, while another library's compat version is still offered", async () => {
  const maven = await serveMaven({
    "org.jetbrains.kotlinx:kotlinx-datetime": ["0.8.0", "0.8.0-0.6.x-compat", "0.9.1", "0.9.1-0.6.x-compat", "0.9.2-0.7.x-compat"],
    "com.example:library": ["1.0.0", "1.1.0-0.6.x-compat"],
  });
  try {
    const updates = await lookupUpdates(
      "datetime-consumer",
      {
        "settings.gradle.kts": `dependencyResolutionManagement { repositories { maven("http://127.0.0.1:${maven.address().port}/") } }\n`,
        "behind/build.gradle.kts":
          'dependencies {\n  implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")\n  implementation("com.example:library:1.0.0")\n}\n',
        "newest/build.gradle.kts": 'dependencies { implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.9.1") }\n',
      },
      [],
    );

    assert.deepEqual(updates, [
      "gradle behind/build.gradle.kts com.example:library 1.1.0-0.6.x-compat renovate/com.example-library-1.x",
      "gradle behind/build.gradle.kts org.jetbrains.kotlinx:kotlinx-datetime 0.9.1 renovate/org.jetbrains.kotlinx-kotlinx-datetime-0.x",
      "gradle newest/build.gradle.kts org.jetbrains.kotlinx:kotlinx-datetime no update",
    ]);
  } finally {
    maven.close();
  }
});
