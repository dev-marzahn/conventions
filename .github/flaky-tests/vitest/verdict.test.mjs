import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { once } from "node:events";
import {
  cpSync,
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  readdirSync,
  realpathSync,
  rmSync,
  symlinkSync,
  writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { text } from "node:stream/consumers";
import { after, describe, test } from "node:test";

const HERE = import.meta.dirname;
const INSTALLS = process.env.VITE_PLUS_INSTALLS;
const VITEST_OF_VITE_PLUS = { "1.3.0": "5.0.5", "1.6.0": "5.1.0", "1.11.1": "5.1.2" };
const RUN_LIB = { folder: "packages/lib" };
const RUN_APP = { folder: "packages/app" };

const SUM_TEST = "packages/lib/test/sum.test.js";
const TOTAL_TEST = "packages/app/test/total.test.js";
const CLOCK_TEST = "packages/app/test/clock.test.js";

const SUM = "packages/lib/src/sum.js";
const CLOCK = "packages/app/src/clock.js";
const CHANGED_SUM = { [SUM]: "export const sum = (a, b) => a + b;\n" };
const CHANGED_CLOCK = { [CLOCK]: "export const hour = (date) => date.getUTCHours() + 0;\n" };

const KILLS_ITS_WORKER = {
  "packages/app/test/killed.test.js":
    'import { test } from "vitest";\ntest("dies", () => process.kill(process.pid, "SIGKILL"));\n',
};
const ONLY_IN_MODE_ALL = {
  "packages/app/vite.config.js":
    'export default ({ mode }) => ({ test: { include: [mode === "all" ? "test/*.slow.js" : "test/*.test.js"] } });\n',
};
const FAILS_ON_CLOCK = `import { expect, test } from "vitest";
import { hour } from "../src/clock.js";
test("tells the wrong hour", () => expect(hour(new Date(0))).toBe(1));
`;
const LONG_FAILURE = `import { describe, test } from "vitest";
describe("outer", () => {
  test("colourful", () => { throw new Error("\\u001b[31mred\\u001b[39m"); });
  test("long", () => { throw new Error("x".repeat(3_000)); });
});
`;

const scratch = realpathSync(mkdtempSync(join(tmpdir(), "vitest-verdict-")));
after(() => rmSync(scratch, { recursive: true, force: true }));

function git(repo, ...args) {
  const identity = ["-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false"];
  execFileSync("git", ["-C", repo, ...identity, ...args], { stdio: "pipe" });
}

function write(repo, files) {
  for (const [path, content] of Object.entries(files)) {
    if (content === null) {
      rmSync(join(repo, path));
      continue;
    }
    mkdirSync(dirname(join(repo, path)), { recursive: true });
    writeFileSync(join(repo, path), content);
  }
}

function commit(repo, message) {
  git(repo, "add", ".");
  git(repo, "commit", "-q", "--allow-empty", "-m", message);
}

function repoWith(vitePlus, { base = {}, change = {} }) {
  const repo = mkdtempSync(join(scratch, "repo-"));
  cpSync(join(HERE, "fixture"), repo, { recursive: true });
  symlinkSync(join(INSTALLS, vitePlus, "node_modules"), join(repo, "node_modules"));
  mkdirSync(join(repo, "packages/app/node_modules/@fixture"), { recursive: true });
  symlinkSync("../../../lib", join(repo, "packages/app/node_modules/@fixture/lib"));
  write(repo, { ".gitignore": "node_modules\n", "docs/guide.md": "Guide\n", "root.lock": "1\n", ...base });
  git(repo, "init", "-q");
  commit(repo, "base");
  git(repo, "update-ref", "refs/remotes/origin/main", "HEAD");
  git(repo, "symbolic-ref", "refs/remotes/origin/HEAD", "refs/remotes/origin/main");
  write(repo, change);
  commit(repo, "change");
  return repo;
}

async function run(command, args, { cwd, env }) {
  const child = spawn(command, args, { cwd, env: { ...process.env, ...env } });
  const [output] = await Promise.all([text(child.stderr), child.stdout.resume(), once(child, "close")]);
  return { status: child.exitCode, output };
}

async function runTests(repo, { failing = [], commands = [RUN_LIB, RUN_APP], statusOfOtherCommands = 0 }) {
  const reporters = ["--reporter=default", `--reporter=${join(HERE, "reporter.mjs")}`];
  const runs = await Promise.all(
    commands.map(({ folder, args = [] }) =>
      run(join(repo, "node_modules/.bin/vp"), ["test", "run", ...reporters, ...args], {
        cwd: join(repo, folder),
        env: { FAILING: failing.join(), FLAKY_TESTS_RESULTS: join(repo, "results") },
      }),
    ),
  );
  return runs.find(({ status }) => status !== 0)?.status ?? statusOfOtherCommands;
}

async function judge(repo, { unreadFiles = ["**/*.md"] }, runStatus) {
  const { status, output } = await run(process.execPath, [join(HERE, "verdict.mjs")], {
    cwd: repo,
    env: {
      FLAKY_TESTS_RESULTS: join(repo, "results"),
      FLAKY_TESTS_PACKAGES: "packages/lib\npackages/app\n",
      FLAKY_TESTS_UNREAD_FILES: unreadFiles.join("\n"),
      FLAKY_TESTS_RUN_STATUS: String(runStatus),
    },
  });
  const verdictFile = join(repo, "build/flaky-tests/verdict.json");
  if (status !== 0) return { refusal: output, wroteVerdict: existsSync(verdictFile) };
  return JSON.parse(readFileSync(verdictFile, "utf8"));
}

async function verdictOn(vitePlus, scenario) {
  const repo = repoWith(vitePlus, scenario);
  const runStatus = await runTests(repo, scenario);
  scenario.afterTests?.(repo);
  return judge(repo, scenario, runStatus);
}

async function assertReachable(vitePlus, scenario, reachable) {
  const { failures, refusal } = await verdictOn(vitePlus, scenario);
  assert.ok(failures, refusal);
  assert.deepEqual(Object.fromEntries(failures.map(({ test, reachable }) => [test, reachable])), reachable);
}

async function assertRefused(vitePlus, scenario, reason) {
  const { refusal, wroteVerdict } = await verdictOn(vitePlus, scenario);
  assert.match(refusal ?? "It gave a verdict.", reason);
  assert.equal(wroteVerdict, false);
}

const everyTestFails = { failing: ["sum", "total", "clock"] };
const everyFailureIsReachable = { [SUM_TEST]: true, [TOTAL_TEST]: true, [CLOCK_TEST]: true };
const noFailureIsReachable = { [SUM_TEST]: false, [TOTAL_TEST]: false, [CLOCK_TEST]: false };

const appConfig = (config) => ({ "packages/app/vite.config.js": `export default { test: ${config} };\n` });

const verdicts = {
  "a changed file reaches the tests that import it, across packages": {
    ...everyTestFails,
    change: CHANGED_SUM,
    reachable: { [SUM_TEST]: true, [TOTAL_TEST]: true, [CLOCK_TEST]: false },
  },
  "a changed test file reaches itself alone": {
    ...everyTestFails,
    change: { [CLOCK_TEST]: readFileSync(join(HERE, "fixture", CLOCK_TEST), "utf8").replace("tells", "gives") },
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: false, [CLOCK_TEST]: true },
  },
  "a setup file reaches the tests of its package": {
    ...everyTestFails,
    base: { ...appConfig('{ setupFiles: ["./setup.js"] }'), "packages/app/setup.js": "" },
    change: { "packages/app/setup.js": "globalThis.ready = true;\n" },
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: true, [CLOCK_TEST]: true },
  },
  "a package run from the repo root, with a config of its own": {
    ...everyTestFails,
    base: {
      "packages/ci.config.js": 'export default { test: { setupFiles: ["./setup.js"] } };\n',
      "packages/app/setup.js": "",
    },
    commands: [RUN_LIB, { folder: ".", args: ["--root=packages/app", "--config=../ci.config.js"] }],
    change: { "packages/app/setup.js": "globalThis.ready = true;\n" },
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: true, [CLOCK_TEST]: true },
  },
  "a Vitest project": {
    ...everyTestFails,
    base: appConfig('{ projects: [{ extends: true, test: { name: "unit", include: ["test/*.test.js"] } }] }'),
    change: CHANGED_SUM,
    reachable: { [SUM_TEST]: true, [TOTAL_TEST]: true, [CLOCK_TEST]: false },
  },
  "a changed file that selects no test": {
    ...everyTestFails,
    change: { ...CHANGED_CLOCK, "root.lock": "2\n" },
    reachable: everyFailureIsReachable,
  },
  "a removed file": {
    ...everyTestFails,
    base: { "packages/app/src/unused.js": "export {};\n" },
    change: { ...CHANGED_CLOCK, "packages/app/src/unused.js": null },
    reachable: everyFailureIsReachable,
  },
  "a renamed file": {
    ...everyTestFails,
    change: {
      [CLOCK]: null,
      "packages/app/src/time.js": readFileSync(join(HERE, "fixture", CLOCK), "utf8"),
      [CLOCK_TEST]: readFileSync(join(HERE, "fixture", CLOCK_TEST), "utf8").replace("src/clock.js", "src/time.js"),
    },
    reachable: everyFailureIsReachable,
  },
  "a change that is empty": { ...everyTestFails, reachable: everyFailureIsReachable },
  "a change to files no test reads, hidden folders and removals included": {
    ...everyTestFails,
    base: { "docs/old.md": "Old\n" },
    change: { "docs/guide.md": "New\n", "docs/.hidden/note.md": "New\n", "docs/old.md": null },
    reachable: noFailureIsReachable,
  },
  "a file the caller names as unread next to one a test imports": {
    ...everyTestFails,
    unreadFiles: ["**/*.md", "root.lock"],
    change: { ...CHANGED_CLOCK, "root.lock": "2\n" },
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: false, [CLOCK_TEST]: true },
  },
  "files the tests wrote are no part of the change": {
    ...everyTestFails,
    change: CHANGED_CLOCK,
    afterTests: (repo) => write(repo, { "report.txt": "report\n", "root.lock": "written by a test\n" }),
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: false, [CLOCK_TEST]: true },
  },
  "a test file the change stops from compiling": {
    failing: ["sum"],
    change: { [CLOCK_TEST]: "const = ;\n" },
    reachable: { [SUM_TEST]: false, [CLOCK_TEST]: true },
  },
  "a source file the change stops from compiling": {
    failing: ["sum"],
    change: { [CLOCK]: "const = ;\n" },
    reachable: { [SUM_TEST]: false, [CLOCK_TEST]: true },
  },
  "a test file that imports a missing file, and a change elsewhere": {
    failing: ["sum"],
    base: { "packages/app/test/lost.test.js": 'import "./missing.js";\n' },
    change: CHANGED_CLOCK,
    reachable: { [SUM_TEST]: false, "packages/app/test/lost.test.js": true },
  },
  "imports that lead nowhere, however they are written, and a change elsewhere": {
    failing: ["sum"],
    base: {
      "packages/app/src/lost.js": 'import "../generated/api.js";\n',
      "packages/app/test/indirect.test.js": 'import "../src/lost.js";\n',
      "packages/app/test/package.test.js": 'import "@fixture/never-built";\n',
      "packages/app/test/root.test.js": 'import "/generated/api.js";\n',
      "packages/app/test/dynamic.test.js":
        'import { test } from "vitest";\ntest("loads", async () => { await import("../generated/api.js"); });\n',
      "packages/app/test/mocks.test.js":
        'import { vi } from "vitest";\nimport "../generated/api.js";\nvi.mock("../src/total.js", () => ({}));\n',
    },
    change: CHANGED_CLOCK,
    reachable: {
      [SUM_TEST]: false,
      "packages/app/test/indirect.test.js": true,
      "packages/app/test/package.test.js": true,
      "packages/app/test/root.test.js": true,
      "packages/app/test/dynamic.test.js": true,
      "packages/app/test/mocks.test.js": true,
    },
  },
  "a setup file that imports a missing file, and a change elsewhere": {
    failing: ["sum"],
    base: { ...appConfig('{ setupFiles: ["./setup.js"] }'), "packages/app/setup.js": 'import "./generated/api.js";\n' },
    change: CHANGED_CLOCK,
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: true, [CLOCK_TEST]: true },
  },
  "a missing setup file, and a change elsewhere": {
    failing: ["sum"],
    base: appConfig('{ setupFiles: ["./generated/setup.js"] }'),
    change: CHANGED_CLOCK,
    reachable: { [SUM_TEST]: false, [TOTAL_TEST]: true, [CLOCK_TEST]: true },
  },
  "a removed file no test should read, though one imports it": {
    failing: ["sum"],
    base: {
      "packages/app/src/a.md": "A\n",
      "packages/app/test/md.test.js":
        'import { test } from "vitest";\nimport "../src/a.md?raw";\ntest("reads", () => {});\n',
    },
    change: { ...CHANGED_CLOCK, "packages/app/src/a.md": null },
    reachable: { [SUM_TEST]: false, "packages/app/test/md.test.js": true },
  },
  "a virtual module, whose imports Vitest does not follow, and a change elsewhere": {
    failing: ["sum"],
    base: {
      "packages/app/vite.config.js": `export default { plugins: [{
  name: "virtual",
  resolveId: (id) => (id === "virtual:hours" ? "\\0virtual:hours" : undefined),
  load: (id) => (id === "\\0virtual:hours" ? "export const hours = 24;" : undefined),
}] };\n`,
      "packages/app/test/virtual.test.js":
        'import { expect, test } from "vitest";\nimport { hours } from "virtual:hours";\ntest("fails", () => expect(hours).toBe(12));\n',
    },
    change: CHANGED_CLOCK,
    reachable: { [SUM_TEST]: false, "packages/app/test/virtual.test.js": false },
  },
  "tests that only the run's mode includes": {
    base: { ...ONLY_IN_MODE_ALL, "packages/app/test/hours.slow.js": FAILS_ON_CLOCK },
    commands: [RUN_LIB, { ...RUN_APP, args: ["--mode=all"] }],
    change: CHANGED_CLOCK,
    reachable: { "packages/app/test/hours.slow.js": true },
  },
  "a test file that imports a missing file, and a change that selects no test": {
    failing: ["sum"],
    base: { "packages/app/test/lost.test.js": 'import "./missing.js";\n' },
    change: { "root.lock": "2\n" },
    reachable: { [SUM_TEST]: true, "packages/app/test/lost.test.js": true },
  },
  "a test file that never compiled, whose imports nobody can tell, and a change elsewhere": {
    failing: ["sum"],
    base: { "packages/app/test/broken.test.js": "const = ;\n" },
    change: CHANGED_CLOCK,
    reachable: { [SUM_TEST]: false, "packages/app/test/broken.test.js": true },
  },
  "a test file that never compiled, and a change that selects no test": {
    failing: ["sum"],
    base: { "packages/app/test/broken.test.js": "const = ;\n" },
    change: { "root.lock": "2\n" },
    reachable: { [SUM_TEST]: true, "packages/app/test/broken.test.js": true },
  },
  "a test file that throws before its first test": {
    base: { "packages/app/test/early.test.js": 'throw new Error("too early");\n' },
    change: CHANGED_CLOCK,
    reachable: { "packages/app/test/early.test.js": false },
  },
  "every test passed": { change: CHANGED_SUM, reachable: {} },
  "every test passed without a merge base": {
    change: CHANGED_SUM,
    afterTests: (repo) => git(repo, "update-ref", "-d", "refs/remotes/origin/main"),
    reachable: {},
  },
};

const refusals = {
  "a failed test without a merge base": {
    failing: ["clock"],
    change: CHANGED_SUM,
    afterTests: (repo) => git(repo, "update-ref", "-d", "refs/remotes/origin/main"),
    refusal: /merge-base/,
  },
  "a failed test when the tests can't be listed": {
    failing: ["clock"],
    change: CHANGED_SUM,
    afterTests: (repo) => write(repo, { "packages/app/vite.config.js": 'throw new Error("broken");\n' }),
    base: appConfig("{}"),
    refusal: /which tests in .*packages\/app/,
  },
  "a failed test that the listing doesn't know": {
    failing: ["sum"],
    base: {
      ...appConfig('{ include: process.env.FAILING ? ["test/*.slow.js"] : ["test/*.test.js"] }'),
      "packages/app/test/hours.slow.js": FAILS_ON_CLOCK,
    },
    change: CHANGED_CLOCK,
    refusal: /does not list: .*packages\/app\/test\/hours\.slow\.js/,
  },
  "an unhandled error next to a flaky test": {
    failing: ["clock"],
    base: {
      "packages/app/test/leaks.test.js":
        'import { test } from "vitest";\ntest("leaks", () => { Promise.reject(new Error("nobody caught it")); });\n',
    },
    change: CHANGED_SUM,
    refusal: /nobody caught it/,
  },
  "a killed worker next to a flaky test": {
    failing: ["clock"],
    base: KILLS_ITS_WORKER,
    change: CHANGED_SUM,
    refusal: /for more than its failed tests/,
  },
  "a killed worker without a failed test": {
    base: KILLS_ITS_WORKER,
    change: CHANGED_SUM,
    refusal: /for more than its failed tests/,
  },
  "a global teardown that fails next to a flaky test": {
    failing: ["clock"],
    base: {
      ...appConfig('{ globalSetup: ["./global.js"] }'),
      "packages/app/global.js": 'export const teardown = () => { throw new Error("teardown"); };\n',
    },
    change: CHANGED_SUM,
    refusal: /for more than its failed tests/,
  },
  "a run that stops at its first failure": {
    failing: ["clock"],
    commands: [RUN_LIB, { ...RUN_APP, args: ["--bail=1"] }],
    change: CHANGED_SUM,
    refusal: /for more than its failed tests/,
  },
  "a package that has no test next to a flaky test": {
    failing: ["sum"],
    base: { [TOTAL_TEST]: null, [CLOCK_TEST]: null },
    change: { "docs/guide.md": "New\n" },
    refusal: /for more than its failed tests/,
  },
  "a package that never ran next to a flaky test": {
    failing: ["sum"],
    commands: [RUN_LIB],
    change: CHANGED_CLOCK,
    refusal: /no result for the package packages\/app/,
  },
  "a Vitest that was killed": {
    base: {
      ...appConfig('{ globalSetup: ["./global.js"] }'),
      "packages/app/global.js": 'export const setup = () => process.kill(process.pid, "SIGKILL");\n',
    },
    change: CHANGED_SUM,
    refusal: /did not finish in .*packages\/app/,
  },
  "a command that failed though every test passed": {
    change: CHANGED_SUM,
    statusOfOtherCommands: 3,
    refusal: /exited with status 3/,
  },
  "another command that failed next to a flaky test": {
    failing: ["clock"],
    change: CHANGED_SUM,
    statusOfOtherCommands: 3,
    refusal: /exited with status 3/,
  },
};

for (const vitePlus of readdirSync(INSTALLS)) {
  describe(`Vitest ${VITEST_OF_VITE_PLUS[vitePlus]}`, { concurrency: true }, () => {
    test("is the version under test", () => {
      const manifest = join(INSTALLS, vitePlus, "node_modules/vitest/package.json");
      assert.equal(JSON.parse(readFileSync(manifest, "utf8")).version, VITEST_OF_VITE_PLUS[vitePlus]);
    });
    for (const [name, { reachable, ...scenario }] of Object.entries(verdicts)) {
      test(name, () => assertReachable(vitePlus, scenario, reachable));
    }
    for (const [name, { refusal, ...scenario }] of Object.entries(refusals)) {
      test(`refuses ${name}`, () => assertRefused(vitePlus, scenario, refusal));
    }
    test("a failed test alone leaves its command to the verdict", async () => {
      assert.equal(await runTests(repoWith(vitePlus, {}), { failing: ["clock"] }), 0);
    });
    test("a failure names its tests, without colours, in at most 2,000 characters", async () => {
      const { failures } = await verdictOn(vitePlus, {
        base: { "packages/app/test/long.test.js": LONG_FAILURE },
        change: CHANGED_SUM,
      });
      const [{ message }] = failures;
      assert.ok(message.startsWith("outer > colourful: red\nouter > long: xxx"), message.slice(0, 80));
      assert.equal(message.length, 2_000);
    });
  });
}
