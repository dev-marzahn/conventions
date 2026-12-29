import { execFileSync, spawn } from "node:child_process";
import { mkdirSync, mkdtempDisposableSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { createInterface } from "node:readline";
import { after } from "node:test";

import { RENOVATE } from "./runtime.mjs";

export function scratchDirectory(prefix) {
  const directory = mkdtempDisposableSync(join(tmpdir(), prefix));
  after(() => directory.remove());
  return directory.path;
}

export function git(...args) {
  execFileSync("git", [
    "-c", "user.name=test", "-c", "user.email=test@example.com",
    "-c", "commit.gpgSign=false", "-c", "tag.gpgSign=false", ...args,
  ]);
}

export function repoWith(root, name, files) {
  const dir = join(root, name);
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(dir, path)), { recursive: true });
    writeFileSync(join(dir, path), text);
  }
  git("init", "-q", dir);
  git("-C", dir, "add", ".");
  git("-C", dir, "commit", "-q", "--allow-empty", "-m", "fixture");
  return dir;
}

export function tagRepo(root, name, tags) {
  const dir = repoWith(root, name, {});
  for (const tag of tags) git("-C", dir, "tag", tag);
  return `file://${dir}`;
}

export async function serveMaven(versionsByPackage) {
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

export async function npx(args, { cwd, env, onLine } = {}) {
  const child = spawn("npx", ["--yes", `--package=${RENOVATE}`, ...args], {
    cwd,
    env: { ...process.env, ...env },
  });
  const exit = new Promise((resolve, reject) => {
    child.on("error", reject);
    child.on("close", (status) => resolve(status));
  });
  exit.catch(() => {});

  let stderr = "";
  child.stderr.on("data", (chunk) => {
    stderr += chunk;
  });

  const tail = [];
  const rl = createInterface({ input: child.stdout, crlfDelay: Infinity });
  try {
    for await (const line of rl) {
      onLine?.(line);
      tail.push(line);
      if (tail.length > 20) tail.shift();
    }
  } catch (error) {
    child.kill();
    throw error;
  }

  const status = await exit;
  if (status !== 0) {
    const detail = stderr.trim() || tail.join("\n");
    throw new Error(detail || `npx exited with status ${status}`);
  }
}
