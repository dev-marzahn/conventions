import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";

import { reachOfChange } from "./reach.mjs";

const VERDICT = "build/flaky-tests/verdict.json";
const LONGEST_MESSAGE = 2_000;

const results = process.env.FLAKY_TESTS_RESULTS;
const packages = linesOf(process.env.FLAKY_TESTS_PACKAGES);
const unreadFiles = linesOf(process.env.FLAKY_TESTS_UNREAD_FILES);
const runStatus = process.env.FLAKY_TESTS_RUN_STATUS;

try {
  const runs = readRuns();
  failUnlessTestsAloneFailed(runs);
  const failures = await judge(runs);
  mkdirSync(dirname(VERDICT), { recursive: true });
  writeFileSync(VERDICT, JSON.stringify({ failures }));
} catch (error) {
  console.error(`No failed test can be forgiven. ${error.message}`);
  process.exitCode = 1;
}

function linesOf(text) {
  return text.split("\n").map((line) => line.trim()).filter(Boolean);
}

function readRuns() {
  if (!existsSync(results)) return [];
  return readdirSync(results).map((name) => JSON.parse(readFileSync(join(results, name), "utf8")));
}

function failUnlessTestsAloneFailed(runs) {
  const problems = [
    ...packages
      .filter((folder) => !runs.some((run) => resolve(run.root) === resolve(folder)))
      .map((folder) => `Vitest left no result for the package ${folder}.`),
    ...runs.flatMap(problemsOf),
    ...(runStatus === "0" ? [] : [`The test command exited with status ${runStatus}, which a failed Vitest test alone does not cause.`]),
  ];
  if (problems.length > 0) throw new Error(problems.join("\n"));
}

function problemsOf({ root, outcome }) {
  if (!outcome) return [`Vitest did not finish in ${root}.`];
  if (!outcome.failedBesidesTests) return [];
  return [[`Vitest failed in ${root} for more than its failed tests.`, ...outcome.unhandledErrors].join("\n")];
}

async function judge(runs) {
  const failures = runs.flatMap((run) => run.outcome.failures);
  if (failures.length === 0) return [];
  const isReached = await reachOfChange(runs, unreadFiles);
  const byFile = Map.groupBy(failures, ({ file }) => file);
  return [...byFile.keys()].sort().map((file) => ({
    test: relative(process.cwd(), file),
    reachable: isReached(file),
    message: byFile.get(file).map(({ message }) => message).join("\n").slice(0, LONGEST_MESSAGE),
  }));
}
