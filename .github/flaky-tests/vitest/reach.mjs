import { execFileSync, fork } from "node:child_process";
import { once } from "node:events";
import { join, resolve } from "node:path";

const SELECT_TESTS = join(import.meta.dirname, "select-tests.mjs");

const everyTest = () => true;

export async function reachOfChange(runs, unreadFiles) {
  const base = git("merge-base", "HEAD", "refs/remotes/origin/HEAD").trim();
  const changes = changesSince(base, []);
  if (changes.length === 0) return everyTest;

  const readByTests = changesSince(base, unreadFiles);
  if (readByTests.some(({ status }) => status === "D")) return everyTest;

  const files = changes.filter(({ status }) => status !== "D").map(({ file }) => file);
  const selections = await Promise.all(runs.map((run) => selectTests(run, files)));
  const selectsNoTest = ({ file }) => !selections.some(({ filesWithTests }) => filesWithTests.includes(file));
  if (readByTests.some(selectsNoTest)) return everyTest;

  const reachedTests = new Set(selections.flatMap(({ reached }) => reached));
  return (test) => reachedTests.has(test);
}

function changesSince(base, excludedGlobs) {
  const pathspecs = [".", ...excludedGlobs.map((glob) => `:(exclude,glob)${glob}`)];
  const fields = git("diff", "--name-status", "--no-renames", "--no-relative", "-z", base, "HEAD", "--", ...pathspecs)
    .split("\0")
    .filter(Boolean);
  return fields.flatMap((status, index) => (index % 2 === 0 ? [{ status, file: resolve(fields[index + 1]) }] : []));
}

function git(...args) {
  return execFileSync("git", args, { encoding: "utf8", maxBuffer: Infinity });
}

async function selectTests(run, files) {
  const child = fork(SELECT_TESTS, {
    cwd: run.workingDirectory,
    env: { NODE_ENV: "test", ...process.env, TEST: "true", VITEST: "true" },
  });
  let selection;
  child.once("message", (message) => {
    selection = message;
  });
  child.send({ run, files });
  const [exitCode] = await once(child, "exit");
  if (exitCode !== 0 || !selection) throw new Error(`Vitest could not say which tests in ${run.root} the change reaches.`);
  const unlisted = run.outcome.failures.map(({ file }) => file).filter((file) => !selection.testFiles.includes(file));
  if (unlisted.length > 0) throw new Error(`Vitest ran tests in ${run.root} that it does not list: ${unlisted.join(", ")}`);
  return selection;
}
