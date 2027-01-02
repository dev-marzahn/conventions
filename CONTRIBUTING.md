# Contributing

How to build, test and release this repo. What it publishes and how a
consumer pins it is in the [README](README.md).

## Layout

| Part | Where | Details |
| --- | --- | --- |
| Version catalog and the Gradle version | `catalog/` | [docs/catalog.md](docs/catalog.md) |
| Convention plugins: KMP library, Android app, JVM app, smoke build | `plugins/` | [docs/plugins.md](docs/plugins.md) |
| Convention plugins: detekt, test tiers, affected check, Android Lint | `plugins/` | [docs/quality.md](docs/quality.md) |
| Convention plugin: feature flags | `plugins/` | [docs/flags.md](docs/flags.md) |
| The JUnit 4 `Heavy` category the test tiers add | `testing/` | [docs/quality.md](docs/quality.md#test-tiers) |
| The time limit on fast tests, with its `@TimeLimit` | `testing/` | [docs/quality.md](docs/quality.md#the-time-limit-on-fast-tests) |
| The choice of the tests a change can reach, and the JUnit filter that runs only those, with and without Gradle | `testing/` | [docs/quality.md](docs/quality.md#which-tests-it-runs) |
| Detekt rules | `rules/` | [docs/rules.md](docs/rules.md) |
| Reusable GitHub workflows | `.github/workflows/` | [docs/workflows.md](docs/workflows.md) |
| Action that sets flaky Vitest tests aside | `.github/flaky-tests/` | [docs/workflows.md](docs/workflows.md#in-a-vitest-repo) |
| The setup that `command-check.yml` and `command-nightly.yml` share | `.github/command-setup/` | [docs/workflows.md](docs/workflows.md#a-check-without-gradle) |
| The setup with caches for a project on the Kotlin Toolchain, for `kotlin-check.yml`, `kotlin-nightly.yml`, `kotlin-android-apk.yml`, `kotlin-smoke.yml` and `kotlin-desktop-installers.yml`, and the `kotlin` script of the samples in `.github/` | `.github/kotlin-setup/` | [docs/workflows.md](docs/workflows.md#what-is-kept-between-runs) |
| The sample projects that `kotlin-check.yml` and `kotlin-nightly.yml` are tested on | `.github/kotlin-check/` | [docs/workflows.md](docs/workflows.md#testing-a-change) |
| The test of `kotlin-nightly.yml`, and its sample projects with device tests and Android Lint errors | `.github/kotlin-nightly/` | [docs/workflows.md](docs/workflows.md#testing-a-change) |
| The scripts that run the walk and judge it, for `smoke.yml` and `kotlin-smoke.yml` | `.github/smoke/` | [docs/workflows.md](docs/workflows.md#the-smoke-job) |
| The scripts that build and walk an app on the Kotlin Toolchain, for `kotlin-smoke.yml`, and its sample project | `.github/kotlin-smoke/` | [docs/workflows.md](docs/workflows.md#a-smoke-job-with-the-kotlin-toolchain) |
| The scripts that read the list of jobs and run each one, for `command-nightly.yml` | `.github/command-nightly/` | [docs/workflows.md](docs/workflows.md#the-list-of-jobs) |
| Action that names a job's failed and skipped tests | `.github/release-gating/test-report/` | [docs/workflows.md](docs/workflows.md#failed-and-skipped-tests) |
| The check of the inputs that `android-apk.yml`, `kotlin-android-apk.yml`, `desktop-installers.yml` and `kotlin-desktop-installers.yml` share | `.github/app-build/` | [docs/workflows.md](docs/workflows.md#signed-apk) |
| The scripts that check the event and the secrets, build the APK and name its files, for `android-apk.yml`; all but the last also for `kotlin-android-apk.yml` | `.github/android-apk/` | [docs/workflows.md](docs/workflows.md#signed-apk) |
| The script that checks and names the files of `kotlin-android-apk.yml`, and the test of that workflow | `.github/kotlin-android-apk/` | [docs/workflows.md](docs/workflows.md#an-apk-with-the-kotlin-toolchain) |
| The scripts that build, promote and tag images, for `docker-images.yml`, `promote-docker-images.yml` and `tag-docker-images.yml` | `.github/docker-images/` | [docs/workflows.md](docs/workflows.md#docker-images) |
| The scripts that pack and publish an npm package, for `npm-package.yml` and `npm-publish.yml` | `.github/npm/` | [docs/workflows.md](docs/workflows.md#releasing-an-npm-package) |
| The scripts that build a desktop app's installers, for `desktop-installers.yml`, and check them, also for `kotlin-desktop-installers.yml` | `.github/desktop-installers/` | [docs/workflows.md](docs/workflows.md#desktop-installers) |
| The scripts that build the dmgs of an app on the Kotlin Toolchain and the sample apps, for `kotlin-desktop-installers.yml` | `.github/kotlin-desktop-installers/` | [docs/workflows.md](docs/workflows.md#dmgs-with-the-kotlin-toolchain) |
| The list of the workflow tests, and the script that picks and runs them | `.github/workflow-tests/` | [docs/workflows.md](docs/workflows.md#testing-a-change) |
| Android signing action | `.github/android-signing/` | [docs/workflows.md](docs/workflows.md#signing) |
| Renovate preset for consumers to extend | `default.json` | [docs/keeping-up.md](docs/keeping-up.md#the-renovate-preset) |
| Dependabot for SHA-pinned GitHub Actions | `.github/dependabot.yml` | [Dependency updates](#dependency-updates) |
| Renovate for this repo | `.github/renovate.json` | [Dependency updates](#dependency-updates) |
| Drift check | `keeping-up/`, `.github/workflows/drift.yml` | [docs/keeping-up.md](docs/keeping-up.md#the-drift-check) |
| Plugins for the Kotlin Toolchain fork, with sample modules to run them on | `toolchain/` | [The project in `toolchain/`](#the-project-in-toolchain) |

Each Gradle module but `keeping-up` is one published artifact, and so is each
module in `toolchain/plugins/`. The group is JitPack's own for
a multi-module repo, `com.github.dev-marzahn.conventions`: it needs no domain
or DNS record, and JitPack builds any tag without a token. It is set in
`gradle.properties` and `toolchain/publishing.module-template.yaml`; changing it
breaks every consumer, so it needs a major release.

Every published Gradle module applies `licensed-publishing` from the included build
in `build-logic/`: it writes the GPL-3.0-only license into each POM, and its
`checkPomLicense` task, part of `check`, fails on a POM that declares any
other.

The repo builds itself with the catalog in `gradle/libs.versions.toml`. Of
that file, only the detekt version and plugin reach the published catalog
([changing the catalog](docs/catalog.md#changing-the-catalog)).

## Dependency updates

Dependabot checks weekly for updates to GitHub Actions in this repo's
workflows, in the sandbox's sample workflows and in the actions it lists under
`.github/`. It opens pull requests to update SHA pins. Pin each external action
to the full 40-character commit SHA.

Renovate skips those pins. It opens pull requests for catalog and build
dependencies, workflow tools and version tags on actions and reusable
workflows.

Only major updates to Kotlin, the Android Gradle Plugin (AGP) and Compose
Multiplatform need approval. The owner ticks the update in this repo's
**Dependency Dashboard** issue to open the pull request. Renovate never
auto-merges those updates.

## Building and checking

You need JDK 17 or newer, Node.js with `npm` and `npx` (the version is in
[the drift check's tests](docs/keeping-up.md#tests)), GnuPG (`gpg`), and an Android SDK with
platforms 36 and 37.1, named by `ANDROID_HOME` or by `sdk.dir` in the repo's
`local.properties`. On a pull request, the `toolchain` job builds, checks and
publishes [the project in `toolchain/`](#the-project-in-toolchain) to Maven
local, and the `check` job runs this command:

```sh
./gradlew build publishToMavenLocal
```

It compiles every module, runs the tests but the plugins'
[sample builds](#testing), runs detekt on the repo's own
Kotlin and publishes every artifact to Maven local the way JitPack does, as
version `dev`. Published bytecode targets Java 17.

To try a change in a consumer before it is tagged, run the check and point
the consumer at `mavenLocal()` with version `dev`.

### The project in `toolchain/`

`toolchain/` is a project of its own, built without Gradle by a
[fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain).
The two builds share these files:

| What | Where it is | Who else reads it |
| --- | --- | --- |
| The versions | `gradle/libs.versions.toml` | `toolchain/gradle/libs.versions.toml` links to it |
| The code of the `testing` artifact | `testing/src/main` | `toolchain/testing/src/main` links to it |
| The code of the copy-paste check | `toolchain/plugins/copy-paste/src/shared` | The Gradle module `plugins` compiles it |
| The detekt rules | `rules/src/main` | `toolchain/plugins/detekt-rules/src/main` links to it |
| The shared detekt configs | `plugins/src/main/resources/dev/marzahn/conventions/gradle/` | `toolchain/plugins/detekt/resources/` links to them |

A change to one of them can break both builds, so check both.

The Compose rules are not shared this way. The sample `detekt-compose` takes
them from the published catalog at the release pinned under `catalogs` in
`toolchain/project.yaml`, so a change to `compose-rules` in
`catalog/conventions.versions.toml` isn't checked there before it is released.
Renovate doesn't update this pin. After a release that changes `compose-rules`,
raise it by hand and run the checks below.

Run the project in `toolchain/` from its folder:

```sh
cd toolchain
./kotlin build
./kotlin check
```

`./kotlin` downloads the version of the fork that it names, and the Java,
Android SDK packages and libraries that the build needs. `check` runs the
tests, Android Lint and the checks of the plugins; `./kotlin check <name>` runs
one of them, and `./kotlin show checks` lists them. On Linux, the build leaves
out the iOS code.

The fork doesn't read `local.properties`. It installs the Android SDK packages
into the folder that `ANDROID_HOME` names, else `ANDROID_SDK_ROOT`, else the
system's default: `~/Library/Android/sdk` on macOS, `~/Android/Sdk` on Linux,
`%LOCALAPPDATA%\Android\Sdk` on Windows. If a package's license isn't accepted
there yet, the build asks you in the terminal to review and accept it. Without
an interactive terminal, as in CI, or if you decline, it stops and names the
license.

| What | Where |
| --- | --- |
| A plugin | `plugins/<name>/`, and its line under `plugins` in `project.yaml` |
| The modules every plugin is tried on: a JVM library, an Android app and a multiplatform library | `samples/jvm-library/`, `samples/android-app/`, `samples/kmp-library/` |
| A module only one plugin needs | `samples/<plugin name>-<what it shows>/`, since two modules can't have the same folder name |
| The docs of a plugin | `docs/toolchain/<plugin name>.md`, from the repo's root |

`project.yaml` finds the modules in `plugins/` and `samples/` by itself. A
plugin runs only on the modules that enable it, under `plugins` in their
`module.yaml`.

Each module with tests needs `//testing` under `test-dependencies`, or as a
dependency. A multiplatform module names it under `test-dependencies@jvm` and
`test-dependencies@android`, for each of the two platforms it has. Otherwise
`./kotlin do fast-check` fails and names the module.

[A release](#what-the-release-runs) publishes every module in `plugins/`. Two
files in the plugin's folder matter for that:

- `module.yaml` must have these lines, or the release fails:

  ```yaml
  apply:
    - //publishing.module-template.yaml
  ```

- `module-template.yaml`, if there is one, holds settings for the modules of an
  app that enable the plugin. It has no effect on `samples/`, which use the
  plugin from its own project.

To try a plugin in an app before it is released, publish the project to Maven
local as version `dev`:

```sh
cd toolchain
./kotlin publish mavenLocal
```

In the app, set the version `dev` and `repository: mavenLocal` in
[its `publishedPlugins`](docs/toolchain/plugins.md#naming-them-in-projectyaml).
For `testing`, add `mavenLocal` to the `repositories` of each module that uses
it. An app that [checks signatures](docs/toolchain/plugins.md#checking-their-signatures)
refuses these files, because they aren't signed: take the key out of its
`trusted-keys` while you test.

An app needs the version of the fork that built the plugins. When you change the
version in `toolchain/kotlin` and `toolchain/kotlin.bat`, add a row to
[the table of releases](docs/toolchain/plugins.md#the-version-of-the-fork).

To run the project on a fork built from source, clone the fork with its whole
history and call its `kotlin-from-sources` in place of `./kotlin`. It builds
the fork when its sources changed, and writes to `build-from-sources/` instead
of `build/`:

```sh
cd toolchain
/path/to/kotlin-toolchain/kotlin-from-sources check
```

## Testing

A pull request runs the tests that fit in 5 minutes. The nightly of this repo
runs every test on `main`:

| Tests | On a pull request | In the nightly | Locally |
| --- | --- | --- | --- |
| The Gradle build, without the sample builds | All, in the job `check` | All | `./gradlew build publishToMavenLocal` |
| [The project in `toolchain/`](#the-project-in-toolchain) | All, in the job `toolchain` | All | `./kotlin build`, `./kotlin check` and `./kotlin publish mavenLocal`, in `toolchain/` |
| The plugins' sample builds | None | All | `./gradlew :plugins:sampleBuildTest`, for one class with `--tests <class>` |
| The workflow tests | Those that [read a changed file](docs/workflows.md#testing-a-change) | All | `.github/workflow-tests/workflow-tests.py run <script>...` |

To run the nightly on a pull request, add the label `nightly-this-repo`, then
remove it. To run it on a commit:

```sh
gh workflow run nightly-this-repo.yml --repo dev-marzahn/conventions -f commit=FULL_SHA
```

How each part is tested:

| Part | How it is tested |
| --- | --- |
| Catalog | `./gradlew :catalog:check` publishes the catalog [inside the checkout](#artifacts-the-tests-use), imports it into the empty project in `catalog/consumer`, resolves every library and plugin alias there and checks that `junit-platform` is the version in JUnit's BOM and that the wrapper task takes the Gradle version in `gradle-version.txt`. It also signs the catalog with a throwaway key, builds the project in `catalog/toolchain-consumer` with it on the [Kotlin Toolchain fork](docs/catalog.md#on-the-kotlin-toolchain-fork), and checks that the build refuses a changed catalog. Run that part alone with `./gradlew :catalog:testToolchainConsumer`. |
| Plugins | Gradle TestKit tests in `plugins/src/test` build a small project with each plugin applied, from the catalog, plugins, rules and `testing` artifact published [inside the checkout](#artifacts-the-tests-use). Each of these classes is marked `@Category(SampleBuilds::class)`, and `./gradlew :plugins:sampleBuildTest` runs them. Others there build no project: for example, `ChangedFilesTest` reads a small git repository. Run those with `./gradlew :plugins:test`. The Android samples compile against the [Android SDK](#building-and-checking). |
| The `testing` artifact | Unit tests in `testing/src/test` run sample JUnit 5 and JUnit 4 classes with and without a selection file, and with and without a limit. `TestImpactTest` compiles Kotlin samples and `ChangeReachTest` checks which tests a changed file selects. The `...WithoutGradleTest` classes start JUnit's console launcher in a process of its own. Run them with `./gradlew :testing:test`. |
| Detekt rules | Unit tests in `rules/src/test`: each case a rule flags and each case it must stay silent on. Most `NewApi` tests read the small `api-versions.xml` in `rules/src/test/resources`; `NewApiAndroidPlatformTest` reads platform 36 of the [Android SDK](#building-and-checking), and `:rules:test` fails without one. Run one rule's tests with `./gradlew :rules:test --tests '*NewApi*'`. |
| Workflows and actions | The `Workflow tests` workflow, labelled self-test runs and, for the prerelease, promotion, Android APK and Docker image workflows, real canaries and releases in a sandbox repository ([testing a change](docs/workflows.md#testing-a-change)). |
| Dependency updates and drift check | `./gradlew :keeping-up:nodeTest`, part of `check`, runs the [drift tests](docs/keeping-up.md#tests), the consumer preset tests (`keeping-up/preset.test.mjs` and, for an app on the Kotlin Toolchain, `keeping-up/toolchain-preset.test.mjs`) and checks for this repo's Renovate rules, Dependabot coverage and action pins (`keeping-up/repo-renovate.test.mjs`). |

Before a release, run it against every consumer's checkout without
committing there: each still builds and passes its own check.

### Artifacts the tests use

The catalog and plugin tests that run Gradle builds publish what they need to
`build/checkout-repository` in the checkout and read it only from there, so two
checkouts can run them at the same time. They never read Maven local.

The project on the Kotlin Toolchain fork keeps its downloads, a JDK among them,
in `catalog/build/toolchain-consumer/shared-cache`. Only the fork itself is
stored outside the checkout, in its usual cache. The pin in the project's
`project.yaml` is a published release; the test builds a copy that takes the
checkout's catalog from a server on your machine. For third-party libraries, the
fork can copy a file from Maven local instead of downloading it when the file's
checksum matches the one in the library's repository.

After you rename or remove a plugin or a module, run `./gradlew clean`.
Publishing never deletes old files. A module's old artifact stays, so a test that
still uses the module's old name passes in your checkout and fails in a fresh
one. Of a plugin, the old marker files stay.

## Commits

Conventional commits, and every title names its area in the scope. The release
notes group by area, except that `build` and `docs` commits have a group each:

- `feat(gradle): ...`, `fix(gradle): ...` for the plugins
- `feat(catalog): ...` for the catalog and the Gradle version
- `feat(detekt): ...` for the rules
- `feat(workflows): ...` for the workflows
- `build(<area>): ...` for this repo's own build, for example `build(gradle): ...`
- `docs(<area>): ...` for the docs, for example `docs(workflows): ...`

For a squash merge, mark a breaking change with `!` in the PR title
(`feat(gradle)!: ...`). In the PR body, tell consumers what to change under
`## Migration`:

```md
## Migration

Replace `oldName` with `newName` in your build script.
```

Under the breaking change's bullet, readers see only the text of that
section. The release notes cut it at the next flush-left `#` through
`######` heading (followed by a space), so put any following material under
a flush-left `## ` heading such as `## Evidence`. At the end of the commit
message, only a trailing block of `Co-authored-by:`, `Signed-off-by:`,
`Reviewed-by:`, `Acked-by:`, `Tested-by:` or `Helped-by:` trailers is
removed; other trailers in the section stay in the note. Use plain sentences
with inline code, or a 4-space indented code block for a snippet to copy.
The release notes omit fenced code blocks even inside `## Migration`. Without
that section, readers see just the bullet.

## Releasing

One version covers the whole repo: every artifact and workflow ships under
one tag, and consumers pin them all to it. Versions are epoch semver,
`{EPOCH * 100 + MAJOR}.MINOR.PATCH`, so the first release is `100.0.0` and
the tag is the bare version, with no `v`.

Run the commands from the root of a checkout, with `gh` logged in to an account
that can push to the repo.

1. Choose the commit to release: one that is on `main` and whose nightly
   passed. This lists the nightlies that passed, the latest first, each with
   the commit it tested:

   ```sh
   gh run list --repo dev-marzahn/conventions --workflow nightly-this-repo.yml --branch main --status success --json displayTitle,url
   ```

   A nightly started by hand can have tested a commit that is not on `main`.
   Step 5 doesn't tag such a commit. If the commit you want is missing,
   [run the nightly on it](#testing) and wait until it passes.
2. List the commits from the latest release up to that commit:

   ```sh
   git fetch --tags origin main
   git log "$(gh release view --repo dev-marzahn/conventions --json tagName --jq .tagName)..FULL_SHA"
   ```

3. Pick the version from those commits. Renaming or removing a plugin id,
   config key, catalog alias or workflow input is a major release: `100.4.2`
   becomes `101.0.0`. A new epoch starts at the next hundred, `200.0.0`.
4. Check that [GitHub Pages is on](#github-pages).
5. Tag the commit. The tag push starts the release. If the commit is not on
   `main`, this creates no tag and exits non-zero:

   ```sh
   git merge-base --is-ancestor FULL_SHA origin/main && git tag X.Y.Z FULL_SHA && git push origin X.Y.Z
   ```

6. Find the run's id, then wait for it. The second command exits non-zero if
   the run fails:

   ```sh
   gh run list --repo dev-marzahn/conventions --workflow release-this-repo.yml --limit 5
   gh run watch RUN_ID --repo dev-marzahn/conventions --exit-status
   ```

7. Check that Pages serves the release. The build that the run requests can
   finish after the run does; until then this fails with a 404:

   ```sh
   curl --fail --head https://dev-marzahn.github.io/conventions/maven/com/github/dev-marzahn/conventions/catalog/X.Y.Z/catalog-X.Y.Z.pom
   ```

If the run fails, [read its log and re-run it](#when-a-release-fails).

### What the release runs

The `Release this repo` workflow (`.github/workflows/release-this-repo.yml`)
runs these jobs in order, each only if the one before it succeeded:

1. `require-pages` (`.github/release-this-repo/require-pages.sh`): fails the
   run, before anything is published, unless
   [GitHub Pages](#github-pages) deploys from the branch `gh-pages`, folder `/`.
2. `release` (`.github/release-this-repo/release.sh`): asks JitPack to build
   the tag and waits up to 30 minutes (`jitpack.yml` runs `./gradlew
   publishToMavenLocal -Pversion=$VERSION` with no secrets), checks that
   JitPack built the tag's commit and that `catalog`, `plugins`, `rules` and
   `testing` resolve at the tag, verifies the tag still points at that commit,
   and creates the GitHub release titled `X.Y.Z` if it does not already exist.
   Its notes are the git-cliff notes (`cliff.toml`) since the previous stable
   tag, then a JitPack section (commit built, JitPack page and build log links,
   and resolved coordinates).
3. `publish-pages` (`.github/release-this-repo/publish-pages.sh`): checks that
   the GitHub release exists, checks out the tag, builds and PGP-signs
   (`catalog`, `plugins`, `rules`, `testing`, excluding plugin marker
   publications) with `.github/release-this-repo/publish-pages.init.gradle.kts`
   and every module in `toolchain/plugins/` with
   `.github/release-this-repo/publish-toolchain.py`, writes `.nojekyll` if
   absent, and pushes the signed artifacts (`.pom`, `.module`, `.toml`/`.jar`,
   and `.asc`) to `maven/` on `gh-pages` in one commit, without `--force`. If
   one of them can't be built or signed, it pushes nothing. This step reads two repository secrets, `PGP_SIGNING_KEY`
   (armored private key) and `PGP_SIGNING_PASSWORD`, scoped only to this step.
   The matching armored public key lives at `keys/conventions-release.asc`
   ([verifying signatures](docs/catalog.md#verifying-signatures)).
   Versions on `gh-pages` are write-once: the script fails if any module's
   directory for `X.Y.Z` already exists, and refuses any commit that modifies
   or deletes existing files outside `maven-metadata.xml` and its checksums.
4. `request-pages-build` (`.github/release-this-repo/request-pages-build.sh`):
   checks Pages again and requests a build (`POST /pages/builds`). Because it
   is a separate job, you can [re-run it](#when-a-release-fails) after
   `gh-pages` is pushed without hitting the write-once check.

A failed or unfinished JitPack build fails the `release` job with a link to the
build log, creating no GitHub release and leaving `gh-pages` untouched. The
`release` and `publish-pages` jobs append their summaries to the run summary.
To see a release:

| What | Where |
| --- | --- |
| The run | `gh run view RUN_ID --repo dev-marzahn/conventions` |
| The GitHub release | `https://github.com/dev-marzahn/conventions/releases/tag/X.Y.Z` |
| The Pages Maven repository | `https://dev-marzahn.github.io/conventions/maven` |
| The JitPack build | `https://jitpack.io/#dev-marzahn/conventions/X.Y.Z` |
| The JitPack build log | `https://jitpack.io/com/github/dev-marzahn/conventions/X.Y.Z/build.log` |

To publish an already-pushed tag, for example an existing GitHub release that is
not on `gh-pages`, dispatch the workflow with its `tag` input:

```sh
gh workflow run release-this-repo.yml --repo dev-marzahn/conventions -f tag=X.Y.Z
```

If the GitHub release already exists, `release` skips creating another and
`publish-pages` publishes the signed artifacts to `gh-pages`. If `X.Y.Z` is
already on `gh-pages`, `publish-pages` fails without rewriting it.

To see the GitHub release title and notes without creating a release or pushing
`gh-pages`, run the dry run from a checkout that has the tag. It needs `curl`,
`jq` and `npx`, and waits for JitPack like the workflow:

```sh
.github/release-this-repo/release.sh dev-marzahn/conventions X.Y.Z
```

To see which files `publish-pages` would push, run it without `--publish`, as
below. It builds and signs everything, lists the files and pushes nothing. The
tag can be one that exists only in your checkout. Sign with a throwaway key, in
Bash:

```sh
export GNUPGHOME=$(mktemp -d)
export PGP_SIGNING_PASSWORD=throwaway
gpg --batch --pinentry-mode loopback --passphrase throwaway --quick-gen-key throwaway rsa3072 sign 1d
export PGP_SIGNING_KEY=$(gpg --batch --pinentry-mode loopback --passphrase throwaway --armor --export-secret-keys)
.github/release-this-repo/publish-pages.sh dev-marzahn/conventions X.Y.Z
```

### GitHub Pages

The release writes the Maven repository to `maven/` on `gh-pages`, so Pages must
deploy from that branch, folder `/`. This prints `legacy gh-pages /` when it
does, and fails with `HTTP 404` when Pages is off:

```sh
gh api repos/dev-marzahn/conventions/pages --jq '.build_type + " " + .source.branch + " " + .source.path'
```

On any other answer, turn Pages on:

```sh
.github/release-this-repo/enable-pages.sh dev-marzahn/conventions
```

The script creates `gh-pages` if it is missing and points Pages at it. You can
run it again safely. It needs `gh` logged in to an account with admin or
maintainer rights on the repo.

### When a release fails

Read the log of the failed jobs:

```sh
gh run view RUN_ID --repo dev-marzahn/conventions --log-failed
```

If `require-pages` or `request-pages-build` failed with `GitHub Pages is off for
dev-marzahn/conventions` or `does not deploy from the branch gh-pages, folder /`,
run [`enable-pages.sh`](#github-pages) first. Then re-run the failed jobs and the
jobs that depend on them, on the same tag:

```sh
gh run rerun RUN_ID --repo dev-marzahn/conventions --failed
```
