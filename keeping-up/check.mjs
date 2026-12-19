import { execFileSync } from "node:child_process";

import { requireRuntime } from "./runtime.mjs";

requireRuntime();
execFileSync(process.execPath, ["--test", "*.test.mjs"], { cwd: import.meta.dirname, stdio: "inherit" });
