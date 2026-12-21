import assert from "node:assert/strict";
import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { dirname, join, relative } from "node:path";
import { test } from "node:test";

import { yamlUses } from "./drift.mjs";
import { git, npx, repoWith, scratchDirectory, tagRepo } from "./fixture.mjs";

const ROOT = join(import.meta.dirname, "..");
const CONFIG = join(ROOT, ".github", "renovate.json");
const REUSABLE_WORKFLOW_REF = /^[^/]+\/[^/]+\/\.github\/workflows\/[^/@]+\.ya?ml@/;
const scratch = scratchDirectory("conventions-repo-renovate-");

function dependabotActionsEntry(repoRoot) {
  const entries = readFileSync(join(repoRoot, ".github", "dependabot.yml"), "utf8")
    .split(/^(?= *- package-ecosystem:)/m)
    .filter((entry) => /^ *- package-ecosystem: "github-actions"$/m.test(entry));
  assert.equal(
    entries.length,
    1,
    "expected one github-actions entry in .github/dependabot.yml so updates group across all directories",
  );
  return entries[0];
}

function dependabotDirectories(actionsEntry) {
  const list = actionsEntry.match(/^ *directories:\n((?: *- ".+"\n)+)/m);
  assert.ok(list, "expected a directories list of quoted paths in the github-actions Dependabot entry");
  return [...list[1].matchAll(/"(.+)"/g)].map(([, directory]) => directory);
}

function workflowAndActionFiles(repoRoot, dir = join(repoRoot, ".github")) {
  const files = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = join(dir, entry.name);
    if (entry.isDirectory()) {
      files.push(...workflowAndActionFiles(repoRoot, full));
      continue;
    }
    const rel = relative(join(repoRoot, ".github"), full);
    const isWorkflow = /^workflows\/[^/]+\.ya?ml$/.test(rel);
    const isAction = /(^|\/)action\.ya?ml$/.test(rel);
    if (isWorkflow || isAction) files.push(full);
  }
  return files.sort();
}

function collectExternalPins(repoRoot) {
  const pins = [];
  for (const file of workflowAndActionFiles(repoRoot)) {
    const rel = relative(repoRoot, file);
    const dependabotDir = rel.startsWith(".github/workflows/") ? "/" : `/${dirname(rel)}`;
    const text = readFileSync(file, "utf8");
    assert.doesNotMatch(
      text,
      /@[0-9a-f]{40}[^\n]*[ \t]#/,
      `expected no comment after SHA pin in ${rel}`,
    );
    for (const raw of yamlUses(text)) {
      if (raw.startsWith("./") || raw.startsWith("docker://") || REUSABLE_WORKFLOW_REF.test(raw)) continue;
      const match = raw.match(/^([^@\s]+)@([0-9a-f]{40})$/);
      assert.ok(match, `expected bare 40-character SHA at ${rel}, got: ${raw}`);
      const [, action, sha] = match;
      pins.push({ action, sha, rel, dependabotDir });
    }
  }
  assert.ok(pins.length > 0, "expected external action pins under .github/");
  return pins;
}

function verifyOneShaPerAction(pins) {
  const byAction = Map.groupBy(pins, (pin) => pin.action.toLowerCase());
  for (const group of byAction.values()) {
    const conflict = group.find((pin) => pin.sha !== group[0].sha);
    if (!conflict) continue;
    assert.fail(
      `expected one SHA for ${group[0].action} across .github/, got ${group[0].sha} in ${group[0].rel} and ${conflict.sha} in ${conflict.rel}`,
    );
  }
}

function verifyDependabotCoverage(repoRoot, pins) {
  const required = new Set(pins.map((pin) => pin.dependabotDir));
  const actionsEntry = dependabotActionsEntry(repoRoot);
  assert.match(
    actionsEntry,
    /^ *group-by: "dependency-name"\n *patterns:\n *- "\*"$/m,
    'expected a group in the github-actions Dependabot entry with group-by: dependency-name, followed by patterns starting with "*"',
  );
  assert.deepEqual(
    dependabotDirectories(actionsEntry).sort(),
    [...required].sort(),
    "expected .github/dependabot.yml to match every .github directory with an external action pin",
  );
}

function verifyGithubActionPins(repoRoot) {
  const pins = collectExternalPins(repoRoot);
  verifyOneShaPerAction(pins);
  verifyDependabotCoverage(repoRoot, pins);
}

function actionPinsFixture(name, { directories, grouped = true, workflowPin, extraFiles = {} }) {
  const groupLines = grouped
    ? [
        "    groups:",
        "      actions:",
        '        group-by: "dependency-name"',
        "        patterns:",
        '          - "*"',
      ]
    : [];
  return repoWith(scratch, name, {
    ".github/dependabot.yml": [
      "version: 2",
      "updates:",
      '  - package-ecosystem: "github-actions"',
      "    directories:",
      ...directories.map((dir) => `      - "${dir}"`),
      "    schedule:",
      '      interval: "weekly"',
      ...groupLines,
      "",
    ].join("\n"),
    ".github/workflows/ci.yml": [
      "on: push",
      "jobs:",
      "  check:",
      "    runs-on: ubuntu-latest",
      "    steps:",
      `      - uses: ${workflowPin}`,
      "",
    ].join("\n"),
    ...extraFiles,
  });
}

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

test("Dependabot covers every .github directory with an external action pin, groups updates by dependency-name, every pin is a bare 40-character SHA, and each action uses one SHA", () => {
  verifyGithubActionPins(ROOT);
});

test("Action pin check rejects the same external action pinned to two different SHAs", () => {
  const fixtureRoot = actionPinsFixture("mixed-sha-fixture", {
    directories: ["/", "/.github/helper"],
    workflowPin: "actions/checkout@0000000000000000000000000000000000000000",
    extraFiles: {
      ".github/helper/action.yml": [
        "runs:",
        "  using: composite",
        "  steps:",
        "    - uses: actions/checkout@1111111111111111111111111111111111111111",
        "",
      ].join("\n"),
    },
  });
  assert.throws(
    () => verifyGithubActionPins(fixtureRoot),
    /expected one SHA for actions\/checkout across \.github\//,
  );
});

test("Dependabot coverage rejects a composite action in an unlisted directory with a flow-style step", () => {
  const fixtureRoot = actionPinsFixture("dependabot-flow-fixture", {
    directories: ["/"],
    workflowPin: "actions/checkout@0000000000000000000000000000000000000000",
    extraFiles: {
      ".github/unlisted-action/action.yml": [
        "runs:",
        "  using: composite",
        "  steps: [{ uses: actions/checkout@0000000000000000000000000000000000000000 }]",
        "",
      ].join("\n"),
    },
  });
  assert.throws(() => verifyGithubActionPins(fixtureRoot), /\/\.github\/unlisted-action/);
});

test("Dependabot coverage rejects a github-actions config without group-by: dependency-name across directories", () => {
  const fixtureRoot = actionPinsFixture("dependabot-ungrouped-fixture", {
    directories: ["/", "/.github/helper"],
    grouped: false,
    workflowPin: "actions/checkout@0000000000000000000000000000000000000000",
    extraFiles: {
      ".github/helper/action.yml": [
        "runs:",
        "  using: composite",
        "  steps:",
        "    - uses: actions/checkout@0000000000000000000000000000000000000000",
        "",
      ].join("\n"),
    },
  });
  assert.throws(() => verifyGithubActionPins(fixtureRoot), /group-by: dependency-name/);
});

test("Kotlin, AGP and Compose Multiplatform majors wait for Dependency Dashboard approval while minors, patches and workflow refs open pull requests, and action SHA pins are left to Dependabot", async () => {
  const libsToml = readFileSync(join(ROOT, "gradle", "libs.versions.toml"), "utf8");
  const catalogToml = readFileSync(join(ROOT, "catalog", "conventions.versions.toml"), "utf8");
  const pluginsBuild = readFileSync(join(ROOT, "plugins", "build.gradle.kts"), "utf8");
  const rulesBuild = readFileSync(join(ROOT, "rules", "build.gradle.kts"), "utf8");
  const checkWorkflow = readFileSync(join(ROOT, ".github", "workflows", "check.yml"), "utf8");
  const deviceTestsAction = readFileSync(join(ROOT, ".github", "release-gating", "device-tests", "action.yml"), "utf8");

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
    const checkoutRepo = tagRepo(scratch, "actions-checkout", ["v4", "v5"]);
    const sharedWorkflowRepo = tagRepo(scratch, "example-shared", ["v4", "v5"]);
    const nodeRepo = tagRepo(scratch, "node-releases", nodeReleases);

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
      ".github/release-gating/device-tests/action.yml": deviceTestsAction,
      ".github/workflows/versioned-action.yml": [
        "on: push",
        "jobs:",
        "  check:",
        "    runs-on: ubuntu-latest",
        "    steps:",
        "      - uses: actions/checkout@v4",
        "",
      ].join("\n"),
      ".github/workflows/versioned-workflow.yml": [
        "on: push",
        "jobs:",
        "  check:",
        "    uses: example/shared/.github/workflows/check.yml@v4",
        "",
      ].join("\n"),
    });
    writeFileSync(
      join(repo, ".github", "workflows", "sha-action.yml"),
      [
        "on: push",
        "jobs:",
        "  check:",
        "    runs-on: ubuntu-latest",
        "    steps:",
        "      - uses: actions/checkout@0000000000000000000000000000000000000000 # v4",
        "",
      ].join("\n"),
    );
    git("-C", repo, "add", ".github/workflows/sha-action.yml");

    const globalConfig = join(scratch, "global.json");
    writeFileSync(
      globalConfig,
      JSON.stringify({
        enabledManagers: ["gradle", "github-actions"],
        hostRules: [{ matchHost: "github.com", token: "never-sent-the-lookups-are-local" }],
        packageRules: [
          { matchDepNames: ["actions/checkout"], overrideDatasource: "git-tags", overridePackageName: checkoutRepo },
          { matchDepNames: ["example/shared"], overrideDatasource: "git-tags", overridePackageName: sharedWorkflowRepo },
          { matchDepNames: ["node"], overrideDatasource: "git-tags", overridePackageName: nodeRepo },
        ],
      }),
    );

    let loadedRepoConfig = false;
    let packageFiles;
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
        if (!packageFiles && line.includes("packageFiles with updates")) {
          const entry = JSON.parse(line);
          if (entry.msg === "packageFiles with updates") {
            packageFiles = entry.config;
            return;
          }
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
      [".github/workflows/versioned-workflow.yml", "example/shared"],
    ];

    for (const [file, dep] of openOtherMajorCases) {
      const majors = find(file, dep, "major");
      assert.equal(majors.length, 1, `expected a major update for ${dep} in ${file}`);
      assert.equal(majors[0].approval, false, `expected ${dep} major in ${file} to open without approval`);
    }

    const shaActionDeps = (packageFiles?.["github-actions"] ?? []).flatMap((file) =>
      file.deps
        .filter((dep) => dep.depType === "action" && Boolean(dep.currentDigest || dep.currentDigestShort))
        .map((dep) => ({ file: file.packageFile, depName: dep.depName, skipReason: dep.skipReason, updates: dep.updates ?? [] })),
    );
    for (const expectedFile of [
      ".github/workflows/check.yml",
      ".github/release-gating/device-tests/action.yml",
      ".github/workflows/sha-action.yml",
    ]) {
      assert.ok(
        shaActionDeps.some((dep) => dep.file === expectedFile),
        `expected Renovate to extract at least one SHA-pinned action in ${expectedFile}`,
      );
    }
    for (const dep of shaActionDeps) {
      assert.deepEqual(dep.updates, [], `expected no updates for ${dep.depName} in ${dep.file}`);
      assert.deepEqual(
        branches.filter((b) => b.packageFile === dep.file && b.depName === dep.depName),
        [],
        `expected Renovate to propose no branch for ${dep.depName} in ${dep.file}`,
      );
    }
    const commentedShaDep = shaActionDeps.find((dep) => dep.file === ".github/workflows/sha-action.yml");
    assert.equal(
      commentedShaDep.skipReason,
      "disabled",
      "expected .github/renovate.json to disable SHA-pinned GitHub Actions",
    );
  } finally {
    server.close();
  }
});
