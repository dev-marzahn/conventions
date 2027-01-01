import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { git, npx, repoWith, scratchDirectory, serveMaven, tagRepo } from "./fixture.mjs";
import { serveForge } from "./forge.mjs";

const TOOLCHAIN = "dev-marzahn/kotlin-toolchain";
const scratch = scratchDirectory("conventions-toolchain-preset-");

const urlOf = (server) => `http://127.0.0.1:${server.address().port}`;

const sha256 = (text) => createHash("sha256").update(text).digest("hex");

function toolchainRelease(version) {
  const archive = (system) => `kotlin-cli-${version}-${system}.tgz`;
  const checksum = (system) => sha256(archive(system));
  const pins = [
    `kotlin_cli_version=${version}`,
    `kotlin_cli_sha256=${checksum("jvm")}`,
    `kotlin_cli_release_tag=v${version}`,
    `kotlin_cli_macos_aarch64_sha256=${checksum("macos-aarch64")}`,
    `kotlin_cli_linux_x64_sha256=${checksum("linux-x64")}`,
  ];
  return {
    repo: TOOLCHAIN,
    tag: `v${version}`,
    scripts: {
      kotlin: ["#!/bin/sh", ...pins, 'echo "$kotlin_cli_version"', ""].join("\n"),
      "kotlin.bat": ["@echo off", ...pins.map((pin) => `set ${pin}`), "echo %kotlin_cli_version%", ""].join("\r\n"),
    },
    assets: {
      SHA256SUMS: ["jvm", "linux-x64", "macos-aarch64"].map((system) => `${checksum(system)}  ${archive(system)}\n`).join(""),
    },
  };
}

function presetWithRepositories({ central, google }) {
  const preset = readFileSync(join(import.meta.dirname, "..", "default.json"), "utf8");
  return JSON.parse(
    preset
      .replace("https://repo.maven.apache.org/maven2", urlOf(central))
      .replace("https://dl.google.com/android/maven2", urlOf(google)),
  );
}

async function pushedBranches(files, { releases, conventionsTags, central, google }) {
  const app = { name: "me/app", dir: join(scratch, "app") };
  const forge = await serveForge({ app, releases, preset: presetWithRepositories({ central, google }) });
  try {
    repoWith(scratch, "app", { "renovate.json": JSON.stringify({ extends: [`${urlOf(forge)}/default.json`] }), ...files });
    git("-C", app.dir, "branch", "-M", "main");
    const globalConfig = join(scratch, "global.json");
    writeFileSync(
      globalConfig,
      JSON.stringify({
        platform: "gitea",
        endpoint: urlOf(forge),
        token: "never-sent-the-forge-is-local",
        repositories: [app.name],
        onboarding: false,
        prCreation: "status-success",
        branchConcurrentLimit: 0,
        prHourlyLimit: 0,
        fetchChangeLogs: "off",
        hostRules: [{ matchHost: "github.com", token: "never-sent-the-lookups-are-local" }],
        packageRules: [
          {
            matchDepNames: ["dev-marzahn/conventions"],
            overrideDatasource: "git-tags",
            overridePackageName: tagRepo(scratch, "conventions", conventionsTags),
          },
          { matchPackageNames: [TOOLCHAIN], registryUrls: [urlOf(forge)] },
        ],
      }),
    );
    await npx(["renovate"], {
      env: { RENOVATE_CONFIG_FILE: globalConfig, RENOVATE_BASE_DIR: join(scratch, "renovate"), LOG_LEVEL: "debug", LOG_FORMAT: "json" },
    });
  } finally {
    forge.close();
  }
  const read = (...args) => execFileSync("git", ["-C", app.dir, ...args], { encoding: "utf8" });
  const branches = read("for-each-ref", "--format=%(refname:short)", "refs/heads/renovate").trim().split("\n");
  return Object.fromEntries(
    branches.map((branch) => {
      const changed = read("diff", "--name-only", `main...${branch}`).trim().split("\n");
      return [branch, Object.fromEntries(changed.map((file) => [file, read("show", `${branch}:${file}`)]))];
    }),
  );
}

const projectAt = (version) =>
  [
    "modules:",
    "  - app",
    "catalogs:",
    "  conventions:",
    `    from: com.github.dev-marzahn.conventions:catalog:${version}`,
    "    repository: https://dev-marzahn.github.io/conventions/maven",
    "",
  ].join("\n");

const workflowAt = (version) =>
  `on: push\njobs:\n  drift:\n    uses: dev-marzahn/conventions/.github/workflows/drift.yml@${version}\n`;

const moduleWith = ({ conventions = "100.0.0", central = "1.0.0", google = "1.0.0", datetime = "0.8.0", ktor = "3.0.0" } = {}) =>
  [
    "product: jvm/app",
    "dependencies:",
    `  - com.github.dev-marzahn.conventions:testing:${conventions}: exported`,
    `  - com.example:central:${central}`,
    `  - com.example:google-only:${google}: exported`,
    `  - { org.jetbrains.kotlinx:kotlinx-datetime:${datetime}: compile-only }`,
    "  - $conventions.okio",
    "settings:",
    "  kotlin:",
    "    version: $conventions.versions.kotlin",
    "  ktor:",
    `    version: ${ktor}`,
    "",
  ].join("\n");

const catalogWith = (version) => `[libraries]\ntoml = "com.example:google-only-toml:${version}"\n`;

test("Renovate pushes working updates to an app on the Kotlin Toolchain fork that has no Gradle file", async () => {
  const [pinned, newest] = ["100.0.0", "101.0.0"].map(toolchainRelease);
  const central = await serveMaven({
    "com.example:central": ["1.0.0", "1.1.0"],
    "io.ktor:ktor-bom": ["3.0.0", "3.1.0"],
    "org.jetbrains.kotlinx:kotlinx-datetime": ["0.8.0", "0.9.1", "0.9.2-0.6.x-compat"],
  });
  const google = await serveMaven({
    "com.example:google-only": ["1.0.0", "1.2.0"],
    "com.example:google-only-toml": ["1.0.0", "1.3.0"],
  });
  try {
    const branches = await pushedBranches(
      {
        ...pinned.scripts,
        ".gitattributes": "*.bat -text\n",
        "jetbrains/kotlin": "#!/bin/sh\nkotlin_cli_version=0.15.0\n",
        "project.yaml": projectAt("100.0.0"),
        ".github/workflows/ci.yml": workflowAt("100.0.0"),
        "app/module.yaml": moduleWith(),
        "libs.versions.toml": catalogWith("1.0.0"),
      },
      { releases: [pinned, newest], conventionsTags: ["100.0.0", "100.1.0", "101.0.0", "canary"], central, google },
    );

    assert.deepEqual(branches, {
      "renovate/conventions": {
        ".github/workflows/ci.yml": workflowAt("101.0.0"),
        "app/module.yaml": moduleWith({ conventions: "101.0.0" }),
        "project.yaml": projectAt("101.0.0"),
      },
      "renovate/kotlin-toolchain": newest.scripts,
      "renovate/com.example-central-1.x": { "app/module.yaml": moduleWith({ central: "1.1.0" }) },
      "renovate/com.example-google-only-1.x": { "app/module.yaml": moduleWith({ google: "1.2.0" }) },
      "renovate/com.example-google-only-toml-1.x": { "libs.versions.toml": catalogWith("1.3.0") },
      "renovate/io.ktor-ktor-bom-3.x": { "app/module.yaml": moduleWith({ ktor: "3.1.0" }) },
      "renovate/org.jetbrains.kotlinx-kotlinx-datetime-0.x": { "app/module.yaml": moduleWith({ datetime: "0.9.1" }) },
    });
  } finally {
    central.close();
    google.close();
  }
});
