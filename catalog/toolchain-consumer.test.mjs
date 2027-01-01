import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { createHash } from "node:crypto";
import { cpSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { after, before, beforeEach, test } from "node:test";

const { CATALOG_FILE, CATALOG_LIBRARIES, WORK_DIRECTORY } = process.env;
const committedProject = join(import.meta.dirname, "toolchain-consumer");
const versionAbsentFromMavenLocal = "0.0.0-toolchain-consumer";
const coordinates = `com.github.dev-marzahn.conventions:catalog:${versionAbsentFromMavenLocal}`;
const servedFile = `catalog-${versionAbsentFromMavenLocal}.toml`;
const catalogPath = `com/github/dev-marzahn/conventions/catalog/${versionAbsentFromMavenLocal}/${servedFile}`;
const wrongChecksum = new RegExp(`no matching checksum for the catalog .${coordinates}.`);
const wrongSignature = new RegExp(`${servedFile} of ${coordinates} .* was changed after it was signed`);
const trustedKey = "com.github.dev-marzahn.conventions.asc";

const sharedCache = join(WORK_DIRECTORY, "shared-cache");
const cachedCatalog = join(sharedCache, ".m2.cache", catalogPath);
const project = join(WORK_DIRECTORY, "project");
const catalog = readFileSync(CATALOG_FILE);
const changedCatalog = Buffer.concat([catalog, Buffer.from("\n")]);

const keyring = mkdtempSync(join(tmpdir(), "catalog-key-"));
const gpg = (args, input) => execFileSync("gpg", ["--homedir", keyring, "--batch", "--quiet", ...args], { input });
const sha512 = (content) => createHash("sha512").update(content).digest("hex");

const served = new Map();
const server = createServer((request, response) => {
  const content = served.get(request.url.slice(1));
  response.writeHead(content === undefined ? 404 : 200).end(content);
});

function build() {
  return new Promise((resolve, reject) => {
    const kotlin = spawn("./kotlin", ["build"], {
      cwd: project,
      env: { ...process.env, KOTLIN_SHARED_CACHE_DIR: sharedCache, KOTLIN_CLI_NO_WELCOME_BANNER: "1" },
      stdio: ["ignore", "pipe", "pipe"],
    });
    let output = "";
    kotlin.stdout.on("data", (text) => (output += text));
    kotlin.stderr.on("data", (text) => (output += text));
    kotlin.on("error", reject);
    kotlin.on("close", (status) => resolve({ status, output }));
  });
}

async function assertBuilds() {
  const { status, output } = await build();
  assert.equal(status, 0, output);
}

async function assertRefused(t, message) {
  const { status, output } = await build();
  t.diagnostic(output);
  assert.notEqual(status, 0, output);
  assert.match(output, message);
}

before(async () => {
  gpg(["--passphrase", "", "--quick-generate-key", "Throwaway key of a test", "rsa3072", "sign", "never"]);
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));

  rmSync(project, { recursive: true, force: true });
  cpSync(committedProject, project, {
    recursive: true,
    filter: (source) => source !== join(committedProject, "build"),
  });
  const settings = join(project, "project.yaml");
  writeFileSync(
    settings,
    readFileSync(settings, "utf8")
      .replace(/(from: ).*/, `$1${coordinates}`)
      .replace(/(repository: ).*/, `$1http://127.0.0.1:${server.address().port}`),
  );
  writeFileSync(join(project, "trusted-keys", trustedKey), gpg(["--armor", "--export"]));
});

beforeEach(() => {
  rmSync(dirname(cachedCatalog), { recursive: true, force: true });
  served.set(catalogPath, catalog);
  served.set(`${catalogPath}.sha512`, sha512(catalog));
  served.set(`${catalogPath}.asc`, gpg(["--armor", "--detach-sign"], catalog));
});

after(() => {
  server.close();
  execFileSync("gpgconf", ["--homedir", keyring, "--kill", "all"]);
  rmSync(keyring, { recursive: true, force: true });
});

test("the project uses every library of the catalog", () => {
  const module = readFileSync(join(committedProject, "libraries/module.yaml"), "utf8");
  const libraryUse = /^ *(?:- (?:bom: )?|dependency: )\$conventions\.(\S+)$/gm;
  const used = [...module.matchAll(libraryUse)].map(([, alias]) => alias);
  assert.deepEqual(used.sort(), CATALOG_LIBRARIES.split(",").sort());
});

test("the only key the project commits is the release key of the conventions", () => {
  const trustedKeys = join(committedProject, "trusted-keys");
  const releaseKey = join(import.meta.dirname, "../keys/conventions-release.asc");
  assert.deepEqual(readdirSync(trustedKeys), [trustedKey]);
  assert.deepEqual(readFileSync(join(trustedKeys, trustedKey)), readFileSync(releaseKey));
});

test("the project builds with the signed catalog of this checkout", assertBuilds);

test("a changed catalog is refused", async (t) => {
  served.set(catalogPath, changedCatalog);
  await assertRefused(t, wrongChecksum);
});

test("a changed catalog with a matching checksum is refused", async (t) => {
  served.set(catalogPath, changedCatalog);
  served.set(`${catalogPath}.sha512`, sha512(changedCatalog));
  await assertRefused(t, wrongSignature);
});

test("a catalog changed in the cache is refused", async (t) => {
  await assertBuilds();
  writeFileSync(cachedCatalog, changedCatalog);
  writeFileSync(`${cachedCatalog}.sha512`, sha512(changedCatalog));
  await assertRefused(t, wrongSignature);
});
