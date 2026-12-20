import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { join } from "node:path";
import { test } from "node:test";

import { npx, repoWith, scratchDirectory, tagRepo } from "./fixture.mjs";

const ROOT = join(import.meta.dirname, "..");
const CONFIG = join(ROOT, ".github", "renovate.json");
const scratch = scratchDirectory("conventions-repo-renovate-");

function versionIn(text, pattern, label) {
  const match = text.match(pattern);
  assert.ok(match, `expected ${label}`);
  return match[1];
}

function tomlVersion(toml, key) {
  return versionIn(toml, new RegExp(`^${key}\\s*=\\s*"([^"]+)"`, "m"), `${key} in version catalog`);
}

function releasesAbove(pins, { patchOnly = false } = {}) {
  const versions = new Set(pins);
  for (const pin of pins) {
    const match = pin.match(/^(\d+)\.(\d+)\.(\d+)(-.+)?$/);
    assert.ok(match, `unsupported version pin: ${pin}`);
    const major = Number(match[1]);
    const minor = Number(match[2]);
    const patch = Number(match[3]);
    const prerelease = Boolean(match[4]);
    if (patchOnly) {
      versions.add(prerelease ? `${major}.${minor}.${patch}` : `${major}.${minor}.${patch + 1}`);
    } else {
      versions.add(`${major}.${minor + 1}.0`);
    }
    versions.add(`${major + 1}.0.0`);
  }
  return [...versions];
}

async function serveMaven(versionsByPackage) {
  const server = createServer((request, response) => {
    if (request.url?.endsWith(".pom")) {
      response.setHeader("Content-Type", "application/xml");
      response.end("<project/>");
      return;
    }
    const match = request.url?.match(/^\/+(.+)\/([^/]+)\/maven-metadata\.xml$/);
    if (!match) {
      response.statusCode = 404;
      response.end();
      return;
    }
    const coordinate = `${match[1].replaceAll("/", ".")}:${match[2]}`;
    const versions = versionsByPackage[coordinate];
    if (!versions) {
      response.statusCode = 404;
      response.end();
      return;
    }
    response.setHeader("Content-Type", "application/xml");
    const items = versions.map((v) => `<version>${v}</version>`).join("");
    response.end(`<metadata><versioning><versions>${items}</versions></versioning></metadata>`);
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return server;
}

test("Renovate's validator accepts the repo config", async () => {
  await npx(["renovate-config-validator", "--strict", "--no-global", CONFIG]);
});

test("Kotlin, AGP and Compose Multiplatform majors wait for Dependency Dashboard approval while minors, patches and other updates open pull requests", async () => {
  const libsToml = readFileSync(join(ROOT, "gradle", "libs.versions.toml"), "utf8");
  const catalogToml = readFileSync(join(ROOT, "catalog", "conventions.versions.toml"), "utf8");
  const pluginsBuild = readFileSync(join(ROOT, "plugins", "build.gradle.kts"), "utf8");
  const rulesBuild = readFileSync(join(ROOT, "rules", "build.gradle.kts"), "utf8");
  const checkWorkflow = readFileSync(join(ROOT, ".github", "workflows", "check.yml"), "utf8");

  const kotlin = releasesAbove([tomlVersion(catalogToml, "kotlin"), tomlVersion(libsToml, "kotlin")]);
  const agp = releasesAbove([tomlVersion(catalogToml, "agp")]);
  const compose = releasesAbove([tomlVersion(catalogToml, "compose-multiplatform")]);
  const composeMaterial3 = releasesAbove([tomlVersion(catalogToml, "compose-material3")], { patchOnly: true });
  const ktor = releasesAbove([tomlVersion(catalogToml, "ktor")]);
  const coroutines = releasesAbove([tomlVersion(catalogToml, "kotlinx-coroutines")]);
  const composeRules = releasesAbove([tomlVersion(catalogToml, "compose-rules")]);
  const detekt = releasesAbove([tomlVersion(libsToml, "detekt")]);
  const pmd = releasesAbove([versionIn(pluginsBuild, /net\.sourceforge\.pmd:pmd-kotlin:([^"]+)/, "pmd-kotlin in plugins/build.gradle.kts")]);
  const nodePin = versionIn(checkWorkflow, /node-version:\s*'([^']+)'/, "node-version in .github/workflows/check.yml");
  const nodeReleases = releasesAbove([nodePin]);

  const server = await serveMaven({
    "org.jetbrains.kotlin:kotlin-test": kotlin,
    "org.jetbrains.kotlin:kotlin-gradle-plugin": kotlin,
    "org.jetbrains.kotlin.plugin.compose:org.jetbrains.kotlin.plugin.compose.gradle.plugin": kotlin,
    "org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin": kotlin,
    "org.jetbrains.kotlin.multiplatform:org.jetbrains.kotlin.multiplatform.gradle.plugin": kotlin,
    "org.jetbrains.kotlin.plugin.serialization:org.jetbrains.kotlin.plugin.serialization.gradle.plugin": kotlin,
    "org.jetbrains.kotlin:kotlin-analysis-api-implementation": kotlin,
    "com.android.tools.build:gradle": agp,
    "com.android.application:com.android.application.gradle.plugin": agp,
    "com.android.kotlin.multiplatform.library:com.android.kotlin.multiplatform.library.gradle.plugin": agp,
    "org.jetbrains.compose:org.jetbrains.compose.gradle.plugin": compose,
    "org.jetbrains.compose.runtime:runtime": compose,
    "org.jetbrains.compose.foundation:foundation": compose,
    "org.jetbrains.compose.ui:ui": compose,
    "org.jetbrains.compose.components:components-resources": compose,
    "org.jetbrains.compose.ui:ui-test": compose,
    "org.jetbrains.compose.material3:material3": composeMaterial3,
    "io.ktor:ktor-client-core": ktor,
    "io.ktor:ktor-client-okhttp": ktor,
    "io.ktor:ktor-client-content-negotiation": ktor,
    "io.ktor:ktor-serialization-kotlinx-json": ktor,
    "org.jetbrains.kotlinx:kotlinx-coroutines-core": coroutines,
    "org.jetbrains.kotlinx:kotlinx-coroutines-swing": coroutines,
    "org.jetbrains.kotlinx:kotlinx-coroutines-test": coroutines,
    "io.nlopez.compose.rules:detekt": composeRules,
    "dev.detekt:dev.detekt.gradle.plugin": detekt,
    "dev.detekt:detekt-gradle-plugin": detekt,
    "dev.detekt:detekt-api": detekt,
    "dev.detekt:detekt-test": detekt,
    "dev.detekt:detekt-tooling": detekt,
    "dev.detekt:detekt-cli": detekt,
    "net.sourceforge.pmd:pmd-kotlin": pmd,
  });

  try {
    const mavenUrl = `http://127.0.0.1:${server.address().port}/`;
    const repo = repoWith(scratch, "conventions", {
      ".github/renovate.json": readFileSync(CONFIG, "utf8"),
      "default.json": readFileSync(join(ROOT, "default.json"), "utf8"),
      "settings.gradle.kts":
        `pluginManagement { repositories { maven("${mavenUrl}") } }\n` +
        `dependencyResolutionManagement { repositories { maven("${mavenUrl}") } }\n`,
      "gradle/libs.versions.toml": libsToml,
      "catalog/conventions.versions.toml": catalogToml,
      "plugins/build.gradle.kts": pluginsBuild,
      "rules/build.gradle.kts": rulesBuild,
      ".github/workflows/check.yml": checkWorkflow,
      ".github/workflows/versioned-action.yml": [
        "on: push",
        "jobs:",
        "  check:",
        "    runs-on: ubuntu-latest",
        "    steps:",
        "      - uses: actions/checkout@v4",
        "",
      ].join("\n"),
    });

    const checkoutRepo = tagRepo(scratch, "actions-checkout", ["v4", "v5"]);
    const nodeRepo = tagRepo(scratch, "node-releases", nodeReleases);
    const globalConfig = join(scratch, "global.json");
    writeFileSync(
      globalConfig,
      JSON.stringify({
        enabledManagers: ["gradle", "github-actions"],
        hostRules: [{ matchHost: "github.com", token: "never-sent-the-lookups-are-local" }],
        packageRules: [
          { matchDepNames: ["actions/checkout"], overrideDatasource: "git-tags", overridePackageName: checkoutRepo },
          { matchDepNames: ["node"], overrideDatasource: "git-tags", overridePackageName: nodeRepo },
        ],
      }),
    );

    let loadedRepoConfig = false;
    const branches = [];
    await npx(["renovate", "--platform=local", "--dry-run=lookup", "--onboarding=false"], {
      cwd: repo,
      env: {
        RENOVATE_CONFIG_FILE: globalConfig,
        RENOVATE_BASE_DIR: join(scratch, "renovate"),
        LOG_LEVEL: "trace",
        LOG_FORMAT: "json",
      },
      onLine: (line) => {
        if (!line.startsWith("{")) return;
        if (line.includes("Found .github/renovate.json config file")) {
          loadedRepoConfig = true;
          return;
        }
        if (!line.includes("filterConfig('branch')")) return;
        const { config } = JSON.parse(line);
        branches.push({
          packageFile: config.packageFile,
          packageName: config.packageName,
          depName: config.depName,
          updateType: config.updateType,
          newValue: config.newValue,
          branchName: config.branchName,
          approval: Boolean(config.dependencyDashboardApproval),
          automerge: Boolean(config.automerge),
        });
      },
    });

    assert.equal(loadedRepoConfig, true, "expected Renovate to load .github/renovate.json rather than default.json");

    const find = (packageFile, depName, updateType) =>
      branches.filter((b) => b.packageFile === packageFile && b.depName === depName && b.updateType === updateType);

    const heldMajorCases = [
      ["catalog/conventions.versions.toml", "org.jetbrains.kotlin:kotlin-test"],
      ["catalog/conventions.versions.toml", "org.jetbrains.kotlin.jvm"],
      ["catalog/conventions.versions.toml", "org.jetbrains.kotlin.multiplatform"],
      ["gradle/libs.versions.toml", "org.jetbrains.kotlin.jvm"],
      ["gradle/libs.versions.toml", "org.jetbrains.kotlin:kotlin-analysis-api-implementation"],
      ["catalog/conventions.versions.toml", "com.android.application"],
      ["catalog/conventions.versions.toml", "com.android.kotlin.multiplatform.library"],
      ["catalog/conventions.versions.toml", "org.jetbrains.compose"],
      ["catalog/conventions.versions.toml", "org.jetbrains.compose.runtime:runtime"],
      ["catalog/conventions.versions.toml", "org.jetbrains.compose.material3:material3"],
    ];

    for (const [file, dep] of heldMajorCases) {
      const majors = find(file, dep, "major");
      assert.equal(majors.length, 1, `expected a major update for ${dep} in ${file}`);
      assert.equal(majors[0].approval, true, `expected ${dep} major in ${file} to wait for approval`);
      assert.equal(majors[0].automerge, false, `expected ${dep} major in ${file} never to automerge`);
    }

    const openNonMajorCases = [
      ["catalog/conventions.versions.toml", "org.jetbrains.kotlin:kotlin-test", "minor"],
      ["gradle/libs.versions.toml", "org.jetbrains.kotlin.jvm", "minor"],
      ["catalog/conventions.versions.toml", "com.android.application", "minor"],
      ["catalog/conventions.versions.toml", "org.jetbrains.compose.runtime:runtime", "minor"],
      ["catalog/conventions.versions.toml", "org.jetbrains.compose.material3:material3", "patch"],
      [".github/workflows/check.yml", "node", "minor"],
    ];

    for (const [file, dep, type] of openNonMajorCases) {
      const found = find(file, dep, type);
      assert.equal(found.length, 1, `expected a ${type} update for ${dep} in ${file}`);
      assert.equal(found[0].approval, false, `expected ${dep} ${type} in ${file} to open without approval`);
    }

    const openOtherMajorCases = [
      ["catalog/conventions.versions.toml", "io.ktor:ktor-client-core"],
      ["catalog/conventions.versions.toml", "org.jetbrains.kotlinx:kotlinx-coroutines-core"],
      ["catalog/conventions.versions.toml", "io.nlopez.compose.rules:detekt"],
      ["gradle/libs.versions.toml", "dev.detekt"],
      ["plugins/build.gradle.kts", "net.sourceforge.pmd:pmd-kotlin"],
      [".github/workflows/versioned-action.yml", "actions/checkout"],
    ];

    for (const [file, dep] of openOtherMajorCases) {
      const majors = find(file, dep, "major");
      assert.equal(majors.length, 1, `expected a major update for ${dep} in ${file}`);
      assert.equal(majors[0].approval, false, `expected ${dep} major in ${file} to open without approval`);
    }
  } finally {
    server.close();
  }
});
