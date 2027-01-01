import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, readFileSync, symlinkSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test } from "node:test";

import { drift as checkDrift, yamlUses } from "./drift.mjs";
import { scratchDirectory } from "./fixture.mjs";

const NOW = new Date("2026-03-31T12:00:00Z");

const daysAgo = (days) => new Date(NOW.getTime() - days * 24 * 60 * 60 * 1000);

const identityAt = (date) => `test <test@example.com> ${date.getTime() / 1000} +0000`;

const commitAt = (ref, date) => [`commit ${ref}`, `committer ${identityAt(date)}`, "data 0"];

const importHistory = (dir, lines) =>
  execFileSync("git", ["-C", dir, "fast-import", "--quiet"], { input: `${lines.join("\n")}\n` });

function conventionsWith(publishDates, dir = scratchDirectory("drift-conventions-")) {
  execFileSync("git", ["init", "-q", dir]);
  importHistory(dir, Object.entries(publishDates).flatMap(([tag, date]) => commitAt(`refs/tags/${tag}`, date)));
  return dir;
}

const CONVENTIONS = conventionsWith({
  "100.0.0": daysAgo(30),
  "100.9.0": daysAgo(20),
  "spike-api-level": daysAgo(15),
  "100.10.0": daysAgo(8),
  "101.0.0": daysAgo(1),
});

function consumer(files) {
  const dir = scratchDirectory("drift-consumer-");
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(dir, path)), { recursive: true });
    writeFileSync(join(dir, path), text);
  }
  execFileSync("git", ["init", "-q", dir]);
  execFileSync("git", ["-C", dir, "add", "."]);
  return dir;
}

const catalogAt = (version) => ({
  "settings.gradle.kts": `versionCatalogs { create("conventions") { from("com.github.dev-marzahn.conventions:catalog:${version}") } }\n`,
});

const workflowAt = (version) => ({
  ".github/workflows/ci.yml": `jobs:\n  drift:\n    uses: dev-marzahn/conventions/.github/workflows/drift.yml@${version}\n`,
});

const actionAt = (version) => ({
  ".github/workflows/release.yml": `jobs:\n  package:\n    steps:\n      - uses: dev-marzahn/conventions/.github/android-signing@${version}\n`,
});

const drift = (dir, conventions = CONVENTIONS) => checkDrift({ consumer: dir, conventions, now: NOW.getTime() });

test("a consumer on the newest release passes, however old that release is", () => {
  const conventions = conventionsWith({ "100.0.0": daysAgo(400), "101.0.0": daysAgo(300) });
  assert.deepEqual(drift(consumer({ ...catalogAt("101.0.0"), ...workflowAt("101.0.0") }), conventions), {
    ok: true,
    message: "settings.gradle.kts pins 101.0.0, the newest release.",
  });
});

test("a consumer five releases behind passes while the first of them is six days old", () => {
  const conventions = conventionsWith({
    "100.0.0": daysAgo(30),
    "100.0.1": daysAgo(6),
    "100.1.0": daysAgo(5),
    "101.0.0": daysAgo(4),
    "102.0.0": daysAgo(3),
    "103.0.0": daysAgo(1),
  });
  assert.deepEqual(drift(consumer(catalogAt("100.0.0")), conventions), {
    ok: true,
    message: "settings.gradle.kts pins 100.0.0, superseded for 6 of 7 allowed days; the newest release is 103.0.0.",
  });
});

test("a consumer whose next release came out eight days ago fails, also when a newer one came out today", () => {
  const conventions = conventionsWith({ "100.0.0": daysAgo(9), "100.0.1": daysAgo(8), "101.0.0": daysAgo(0) });
  assert.deepEqual(drift(consumer(catalogAt("100.0.0")), conventions), {
    ok: false,
    message: "settings.gradle.kts pins 100.0.0, superseded for 8 of 7 allowed days; the newest release is 101.0.0.",
  });
});

test("a pin superseded for exactly seven days passes, and a second later it fails", () => {
  const dir = consumer(catalogAt("100.0.0"));
  const supersededAt = (published) => drift(dir, conventionsWith({ "100.0.0": daysAgo(30), "101.0.0": published }));
  assert.equal(supersededAt(daysAgo(7)).ok, true);

  const late = supersededAt(new Date(daysAgo(7).getTime() - 1000));
  assert.equal(late.ok, false);
  assert.match(late.message, /superseded for 7\.1 of 7 allowed days/);
});

test("the clock starts at the newer release published first, even if a lower version came out after it", () => {
  const conventions = conventionsWith({ "100.0.0": daysAgo(30), "100.0.1": daysAgo(2), "101.0.0": daysAgo(8) });
  const result = drift(consumer(catalogAt("100.0.0")), conventions);
  assert.equal(result.ok, false);
  assert.match(result.message, /superseded for 8 of 7 allowed days/);
});

test("an annotated tag counts from the day it was tagged, not from the day of its commit", () => {
  const conventions = conventionsWith({ "100.0.0": daysAgo(30) });
  importHistory(conventions, [
    ...commitAt("refs/heads/main", daysAgo(20)),
    ...["tag 101.0.0", "from refs/heads/main", `tagger ${identityAt(daysAgo(3))}`, "data 0"],
  ]);
  const result = drift(consumer(catalogAt("100.0.0")), conventions);
  assert.equal(result.ok, true);
  assert.match(result.message, /superseded for 3 of 7 allowed days/);
});

test("the job runs with the command of every published workflow and of the current one", () => {
  const current = /- run: (.+)/.exec(readFileSync(join(import.meta.dirname, "../.github/workflows/drift.yml"), "utf8"))[1];
  const pinnedSinceTheFirstRelease = "git -C .conventions tag | node .conventions/keeping-up/drift.mjs .";
  const conventions = { "100.0.0": new Date("2020-01-01"), "101.0.0": new Date("2020-01-02") };

  for (const command of [pinnedSinceTheFirstRelease, current]) {
    const run = (version) => {
      const dir = consumer(catalogAt(version));
      const checkout = conventionsWith(conventions, join(dir, ".conventions"));
      mkdirSync(join(checkout, "keeping-up"));
      copyFileSync(join(import.meta.dirname, "drift.mjs"), join(checkout, "keeping-up/drift.mjs"));
      return spawnSync("bash", ["-e", "-c", command], { cwd: dir, encoding: "utf8" });
    };

    const newest = run("101.0.0");
    assert.equal(newest.status, 0, newest.stderr);
    assert.equal(newest.stdout, "settings.gradle.kts pins 101.0.0, the newest release.\n");

    const superseded = run("100.0.0");
    assert.equal(superseded.status, 1, superseded.stderr);
    assert.match(superseded.stdout, /^settings\.gradle\.kts pins 100\.0\.0, superseded for [\d.]+ of 7 allowed days; the newest release is 101\.0\.0\.\n$/);
  }
});

test("the oldest pin decides when the pins disagree", () => {
  const result = drift(consumer({ ...catalogAt("101.0.0"), ...workflowAt("100.0.0") }));
  assert.equal(result.ok, false);
  assert.match(result.message, /ci\.yml pins 100\.0\.0/);
});

test("a pin that is no release fails", () => {
  const result = drift(consumer(catalogAt("102.0.0")));
  assert.equal(result.ok, false);
  assert.match(result.message, /pins 102\.0\.0, which is no release/);
});

test("a consumer without a pin fails", () => {
  const result = drift(consumer({ "README.md": "nothing pinned\n" }));
  assert.equal(result.ok, false);
  assert.match(result.message, /No conventions version is pinned/);
});

test("examples and comments do not count as pins", () => {
  const example = catalogAt("100.0.0")["settings.gradle.kts"];
  const dir = consumer({
    ...catalogAt("101.0.0"),
    "README.md": example,
    "build.gradle.kts": `// ${example}/*\n${example}*/`,
    ".github/workflows/test.yml": [
      "# uses: dev-marzahn/conventions/.github/workflows/test.yml@100.0.0",
      "jobs:",
      "  docs:",
      "    steps:",
      "      - run: |",
      "          cat <<'EOF'",
      "          - uses: dev-marzahn/conventions/.github/android-signing@100.9.0",
      "          uses: dev-marzahn/conventions/.github/workflows/test.yml@100.0.0",
      "          EOF",
      '      - run: "uses: dev-marzahn/conventions/.github/android-signing@100.9.0"',
      '      - { run: "uses: dev-marzahn/conventions/.github/android-signing@100.9.0" }',
      "",
    ].join("\n"),
  });
  assert.equal(drift(dir).ok, true);
});

test("nested comments and template text cannot expose stale pins or hide the next declaration", () => {
  const stale = catalogAt("100.0.0")["settings.gradle.kts"];
  const blockComment = (text) => `/*${text}*/`;
  const script = [
    blockComment(blockComment("inner") + stale),
    'val label = "${name ?: "fallback"}com.github.dev-marzahn.conventions:catalog:100.0.0"',
    catalogAt("101.0.0")["settings.gradle.kts"],
  ].join("\n");
  assert.equal(drift(consumer({ "settings.gradle.kts": script })).ok, true);
});

test("tracked regular files with Unicode names count but dangling links and gitlinks do not", () => {
  const dir = consumer({ "café.gradle.kts": catalogAt("101.0.0")["settings.gradle.kts"] });
  symlinkSync("absent", join(dir, "broken.gradle.kts"));
  execFileSync("git", ["-C", dir, "add", "broken.gradle.kts"]);
  mkdirSync(join(dir, "external.gradle.kts"));
  execFileSync("git", ["-C", dir, "update-index", "--add", "--cacheinfo", `160000,${"1".repeat(40)},external.gradle.kts`]);
  assert.equal(drift(dir).ok, true);
});

test("a release prefix does not make a prerelease or a branch a release", () => {
  const result = drift(consumer({ ...workflowAt("101.0.0-rc.1"), ...catalogAt("101.0.0/test") }));
  assert.equal(result.ok, false);
  assert.match(result.message, /pins 101\.0\.0-rc\.1, which is no release/);
  assert.match(result.message, /pins 101\.0\.0\/test, which is no release/);
});

test("a consumer pinning a shared action left behind for more than a week fails", () => {
  const result = drift(consumer(actionAt("100.9.0")));
  assert.equal(result.ok, false);
  assert.match(result.message, /\.github\/workflows\/release\.yml pins 100\.9\.0, superseded for 8 of 7 allowed days/);
});

test("a consumer pinning the action and workflows at the latest release passes, and the oldest pin decides", () => {
  assert.equal(drift(consumer({ ...workflowAt("101.0.0"), ...actionAt("101.0.0") })).ok, true);

  const staleAction = drift(
    consumer({
      ...workflowAt("101.0.0"),
      ".github/workflows/release.yml":
        "jobs:\n  package:\n    steps:\n      - name: Sign\n        uses: dev-marzahn/conventions/.github/android-signing@100.9.0\n",
    }),
  );
  assert.equal(staleAction.ok, false);
  assert.match(staleAction.message, /\.github\/workflows\/release\.yml pins 100\.9\.0/);

  const staleWorkflow = drift(consumer({ ...workflowAt("100.0.0"), ...actionAt("101.0.0") }));
  assert.equal(staleWorkflow.ok, false);
  assert.match(staleWorkflow.message, /\.github\/workflows\/ci\.yml pins 100\.0\.0/);
});

test("a consumer pinning a stale inline flow-mapping action alongside a current workflow fails", () => {
  const result = drift(
    consumer({
      ...workflowAt("101.0.0"),
      ".github/workflows/release.yml":
        "jobs:\n  package:\n    steps:\n      - { uses: dev-marzahn/conventions/.github/android-signing@100.9.0 }\n",
    }),
  );
  assert.equal(result.ok, false);
  assert.match(result.message, /\.github\/workflows\/release\.yml pins 100\.9\.0, superseded for 8 of 7 allowed days/);

  const multiKey = drift(
    consumer({
      ...workflowAt("101.0.0"),
      ".github/workflows/release.yml":
        "jobs:\n  package:\n    steps:\n      - { name: Sign, uses: dev-marzahn/conventions/.github/android-signing@100.9.0 }\n",
    }),
  );
  assert.equal(multiKey.ok, false);
  assert.match(multiKey.message, /\.github\/workflows\/release\.yml pins 100\.9\.0/);
});

const projectAt = (version) => ({
  "project.yaml": [
    "modules:",
    "  - app",
    "catalogs:",
    "  conventions:",
    `    from: com.github.dev-marzahn.conventions:catalog:${version} # one release for every pin`,
    "    repository: https://dev-marzahn.github.io/conventions/maven",
    "",
  ].join("\n"),
});

test("an app on the Kotlin Toolchain is judged by the catalog it imports in project.yaml", () => {
  assert.deepEqual(drift(consumer(projectAt("101.0.0"))), {
    ok: true,
    message: "project.yaml pins 101.0.0, the newest release.",
  });
  assert.deepEqual(drift(consumer(projectAt("100.9.0"))), {
    ok: false,
    message: "project.yaml pins 100.9.0, superseded for 8 of 7 allowed days; the newest release is 101.0.0.",
  });
  assert.deepEqual(drift(consumer(projectAt("102.0.0"))), {
    ok: false,
    message: "project.yaml pins 102.0.0, which is no release.",
  });
});

test("with Gradle files beside those of the Kotlin Toolchain the oldest pin decides, whichever file holds it", () => {
  const nested = (files) => Object.fromEntries(Object.entries(files).map(([path, text]) => [`apps/desktop/${path}`, text]));
  const staleProject = drift(consumer({ ...catalogAt("101.0.0"), ...nested(projectAt("100.9.0")) }));
  assert.equal(staleProject.ok, false);
  assert.match(staleProject.message, /^apps\/desktop\/project\.yaml pins 100\.9\.0/);

  const staleGradle = drift(consumer({ ...catalogAt("100.9.0"), ...nested(projectAt("101.0.0")) }));
  assert.equal(staleGradle.ok, false);
  assert.match(staleGradle.message, /^settings\.gradle\.kts pins 100\.9\.0/);
});

test("a stale artifact counts in every form a Kotlin Toolchain file can name it", () => {
  const stale = "com.github.dev-marzahn.conventions:testing:100.9.0";
  const forms = {
    "list item": `test-dependencies:\n  - ${stale}\n`,
    "item with a scope": `dependencies:\n  - ${stale}: exported\n`,
    "item with attributes": `dependencies:\n  - ${stale}:\n      scope: compile-only\n`,
    "item with an explicit key": `dependencies:\n  - ? ${stale}\n    : exported\n`,
    "quoted item": `dependencies:\n  - "${stale}"\n`,
    "value of a key": `dependencies:\n  - bom: ${stale}\n`,
    "value on its own line": `dependencies:\n  - bom:\n      ${stale}\n`,
    "folded item": `dependencies:\n  - >-\n    ${stale}\n`,
    "folded value": `dependencies:\n  - bom: >-\n      ${stale}\n`,
    "folded item above a comment": `dependencies:\n  - >-\n      ${stale}\n    # note\n`,
    "folded value above a comment": `dependencies:\n  - bom: >-\n        ${stale}\n      # note\n`,
    "flow list": `dependencies: [ com.example:library:1.0.0, ${stale} ]\n`,
    "flow list item with a scope": `dependencies: [ ${stale}: exported ]\n`,
    "flow list item with attributes": `dependencies: [ ${stale}: { scope: compile-only } ]\n`,
    "flow list over several lines": `dependencies: [\n  com.example:library:1.0.0: exported,\n  ${stale}: exported,\n]\n`,
    "flow list value of a key": `dependencies: [ bom: ${stale} ]\n`,
    "flow list item with an explicit key": `dependencies: [ ? ${stale} : exported ]\n`,
    "quoted flow list item with a scope": `dependencies: [ "${stale}": exported ]\n`,
    "flow map key": `dependencies:\n  - { ${stale}: exported }\n`,
    "flow map value": `dependencies: [{ bom: '${stale}' }]\n`,
  };
  for (const [form, text] of Object.entries(forms)) {
    const result = drift(consumer({ ...projectAt("101.0.0"), "app/module.yaml": text }));
    assert.match(result.message, /^app\/module\.yaml pins 100\.9\.0/, form);
  }
  const template = drift(consumer({ ...projectAt("101.0.0"), "common.module-template.yaml": forms["list item"] }));
  assert.match(template.message, /^common\.module-template\.yaml pins 100\.9\.0/);

  const currentInAFlowList = forms["flow list item with attributes"].replace("100.9.0", "101.0.0");
  assert.deepEqual(drift(consumer({ "module.yaml": currentInAFlowList })), {
    ok: true,
    message: "module.yaml pins 101.0.0, the newest release.",
  });
});

test("comments, longer text and other files of a Kotlin Toolchain project do not count as pins", () => {
  const stale = "com.github.dev-marzahn.conventions:catalog:100.0.0";
  const dir = consumer({
    ...projectAt("101.0.0"),
    "app/module.yaml": [
      `# from: ${stale}`,
      "product: jvm/app",
      `description: pinned to ${stale} before`,
      "dependencies:",
      `  - com.example:library:1.0.0 # not ${stale}`,
      `  # - ${stale}`,
      `  - com.example.${stale}`,
      "notes: |",
      "  The pin before this one:",
      `  ${stale}`,
      "",
    ].join("\n"),
    "app/resources/other.yaml": `from: ${stale}\n`,
    "app/resources/my-module.yaml": `from: ${stale}\n`,
  });
  assert.deepEqual(drift(dir), { ok: true, message: "project.yaml pins 101.0.0, the newest release." });
});

test("another owner's .github/ path and local ./.github/ actions are ignored", () => {
  const dir = consumer({
    ...workflowAt("101.0.0"),
    ".github/workflows/release.yml": [
      "jobs:",
      "  package:",
      "    steps:",
      "      - uses: other-owner/conventions/.github/android-signing@100.0.0",
      "      - uses: other-owner/repo/.github/workflows/ci.yml@100.0.0",
      "      - uses: ./.github/android-signing",
      "      - uses: ./.github/workflows/local.yml",
      "",
    ].join("\n"),
  });
  assert.equal(drift(dir).ok, true);
});

test("yamlUses extracts uses values across block, flow, quoted and scalar YAML shapes", () => {
  const pin = "dev-marzahn/conventions/.github/android-signing@100.9.0";
  const cases = [
    ["double-quoted value", `uses: "${pin}"\n`, [pin]],
    ["single-quoted value", `uses: '${pin}'\n`, [pin]],
    ["quoted key", `"uses": ${pin}\n`, [pin]],
    ["inline comment after value", `uses: ${pin} # keep pinned\n`, [pin]],
    ["document separator before job", `---\njobs:\n  a:\n    uses: ${pin}\n`, [pin]],
    [
      "folded block scalar hides fake uses while sibling counts",
      `steps:\n  - run: >-\n      uses: ${pin}\n    uses: ${pin}\n`,
      [pin],
    ],
    [
      "block scalar with an indentation indicator hides fake uses below its deeper first line",
      `steps:\n  - run: |2\n          echo a\n      # text\n      uses: fake/action@1.0.0\n    uses: ${pin}\n`,
      [pin],
    ],
    [
      "multi-line plain scalar hides indented fake uses while sibling counts",
      `steps:\n  - run: echo a\n      uses: fake/action@1.0.0\n    uses: ${pin}\n`,
      [pin],
    ],
    [
      "multi-line quoted scalar hides fake uses",
      `steps:\n  - run: "echo a\n      uses: fake/action@1.0.0"\n  - uses: ${pin}\n`,
      [pin],
    ],
    [
      "multi-line flow mapping with comments and quoted key/value",
      `steps: [\n  {\n    name: Sign, # inline\n    "uses":\n      '${pin}'\n  }\n]\n`,
      [pin],
    ],
  ];
  for (const [label, yaml, expected] of cases) {
    assert.deepEqual(yamlUses(yaml), expected, label);
  }
});
