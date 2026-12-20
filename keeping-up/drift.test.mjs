import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { mkdirSync, symlinkSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test } from "node:test";

import { yamlUses } from "./drift.mjs";
import { scratchDirectory } from "./fixture.mjs";

const DRIFT = join(import.meta.dirname, "drift.mjs");
const TAGS = ["100.0.0", "100.9.0", "spike-api-level", "101.0.0", "100.10.0"].join("\n");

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

function drift(dir) {
  const run = spawnSync(process.execPath, [DRIFT, dir], { input: TAGS, encoding: "utf8" });
  if (run.error) throw run.error;
  assert.ok(run.status === 0 || run.status === 1, run.stderr || run.signal);
  assert.equal(run.stderr, "");
  return { passes: run.status === 0, output: run.stdout };
}

test("a consumer at the latest release passes", () => {
  assert.equal(drift(consumer({ ...catalogAt("101.0.0"), ...workflowAt("101.0.0") })).passes, true);
});

test("a consumer one release behind passes", () => {
  assert.equal(drift(consumer(catalogAt("100.10.0"))).passes, true);
});

test("a consumer two releases behind fails", () => {
  const result = drift(consumer(catalogAt("100.9.0")));
  assert.equal(result.passes, false);
  assert.match(result.output, /settings\.gradle\.kts pins 100\.9\.0, 2 of 1 allowed releases behind 101\.0\.0/);
});

test("the oldest pin decides when the pins disagree", () => {
  const result = drift(consumer({ ...catalogAt("101.0.0"), ...workflowAt("100.0.0") }));
  assert.equal(result.passes, false);
  assert.match(result.output, /ci\.yml pins 100\.0\.0/);
});

test("a pin that is no release fails", () => {
  const result = drift(consumer(catalogAt("102.0.0")));
  assert.equal(result.passes, false);
  assert.match(result.output, /pins 102\.0\.0, which is no release/);
});

test("a consumer without a pin fails", () => {
  const result = drift(consumer({ "README.md": "nothing pinned\n" }));
  assert.equal(result.passes, false);
  assert.match(result.output, /No conventions version is pinned/);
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
  assert.equal(drift(dir).passes, true);
});

test("nested comments and template text cannot expose stale pins or hide the next declaration", () => {
  const stale = catalogAt("100.0.0")["settings.gradle.kts"];
  const blockComment = (text) => `/*${text}*/`;
  const script = [
    blockComment(blockComment("inner") + stale),
    'val label = "${name ?: "fallback"}com.github.dev-marzahn.conventions:catalog:100.0.0"',
    catalogAt("101.0.0")["settings.gradle.kts"],
  ].join("\n");
  assert.equal(drift(consumer({ "settings.gradle.kts": script })).passes, true);
});

test("tracked regular files with Unicode names count but dangling links and gitlinks do not", () => {
  const dir = consumer({ "café.gradle.kts": catalogAt("101.0.0")["settings.gradle.kts"] });
  symlinkSync("absent", join(dir, "broken.gradle.kts"));
  execFileSync("git", ["-C", dir, "add", "broken.gradle.kts"]);
  mkdirSync(join(dir, "external.gradle.kts"));
  execFileSync("git", ["-C", dir, "update-index", "--add", "--cacheinfo", `160000,${"1".repeat(40)},external.gradle.kts`]);
  assert.equal(drift(dir).passes, true);
});

test("a release prefix does not make a prerelease or a branch a release", () => {
  const result = drift(consumer({ ...workflowAt("101.0.0-rc.1"), ...catalogAt("101.0.0/test") }));
  assert.equal(result.passes, false);
  assert.match(result.output, /pins 101\.0\.0-rc\.1, which is no release/);
  assert.match(result.output, /pins 101\.0\.0\/test, which is no release/);
});

test("a consumer pinning a shared action two releases behind fails", () => {
  const result = drift(consumer(actionAt("100.9.0")));
  assert.equal(result.passes, false);
  assert.match(result.output, /\.github\/workflows\/release\.yml pins 100\.9\.0, 2 of 1 allowed releases behind 101\.0\.0/);
});

test("a consumer pinning the action and workflows at the latest release passes, and the oldest pin decides", () => {
  assert.equal(drift(consumer({ ...workflowAt("101.0.0"), ...actionAt("101.0.0") })).passes, true);

  const staleAction = drift(
    consumer({
      ...workflowAt("101.0.0"),
      ".github/workflows/release.yml":
        "jobs:\n  package:\n    steps:\n      - name: Sign\n        uses: dev-marzahn/conventions/.github/android-signing@100.9.0\n",
    }),
  );
  assert.equal(staleAction.passes, false);
  assert.match(staleAction.output, /\.github\/workflows\/release\.yml pins 100\.9\.0/);

  const staleWorkflow = drift(consumer({ ...workflowAt("100.0.0"), ...actionAt("101.0.0") }));
  assert.equal(staleWorkflow.passes, false);
  assert.match(staleWorkflow.output, /\.github\/workflows\/ci\.yml pins 100\.0\.0/);
});

test("a consumer pinning a stale inline flow-mapping action alongside a current workflow fails", () => {
  const result = drift(
    consumer({
      ...workflowAt("101.0.0"),
      ".github/workflows/release.yml":
        "jobs:\n  package:\n    steps:\n      - { uses: dev-marzahn/conventions/.github/android-signing@100.9.0 }\n",
    }),
  );
  assert.equal(result.passes, false);
  assert.match(result.output, /\.github\/workflows\/release\.yml pins 100\.9\.0, 2 of 1 allowed releases behind 101\.0\.0/);

  const multiKey = drift(
    consumer({
      ...workflowAt("101.0.0"),
      ".github/workflows/release.yml":
        "jobs:\n  package:\n    steps:\n      - { name: Sign, uses: dev-marzahn/conventions/.github/android-signing@100.9.0 }\n",
    }),
  );
  assert.equal(multiKey.passes, false);
  assert.match(multiKey.output, /\.github\/workflows\/release\.yml pins 100\.9\.0/);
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
  assert.equal(drift(dir).passes, true);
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
