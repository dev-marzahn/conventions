import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { test } from "node:test";

import { requireRuntime } from "./runtime.mjs";

test("an unsupported Node version reports Renovate's required range before tests start", () => {
  assert.throws(() => requireRuntime("20.11.0"), /The keeping-up tests need Node.js .*Required .+; found 20\.11\.0/);
});

test("missing npx reports the prerequisites before starting the suite", () => {
  const run = spawnSync(process.execPath, ["check.mjs"], {
    cwd: import.meta.dirname,
    env: { ...process.env, PATH: "" },
    encoding: "utf8",
  });
  assert.equal(run.status, 1);
  assert.match(run.stderr, /The keeping-up tests need Node.js .*npx on the PATH/);
});
