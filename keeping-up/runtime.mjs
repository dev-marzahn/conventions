import { execFileSync, spawnSync } from "node:child_process";

export const RENOVATE = "renovate@45.43.3";

export function requireRuntime(version = process.versions.node) {
  const prerequisite = `The keeping-up tests need Node.js supported by ${RENOVATE}, npm and npx on the PATH.`;
  if (spawnSync("npx", ["--version"]).status !== 0 || spawnSync("npm", ["--version"]).status !== 0) {
    throw new Error(prerequisite);
  }
  const range = execFileSync("npm", ["view", "--prefer-offline", RENOVATE, "engines.node"], { encoding: "utf8" }).trim();
  const check = spawnSync("npx", ["--yes", "--prefer-offline", "semver@7.7.3", "-r", range, version], { encoding: "utf8" });
  if (check.error) throw check.error;
  if (check.status !== 0) {
    throw new Error(`${prerequisite} Required ${range}; found ${version}. ${check.stderr}`);
  }
}
