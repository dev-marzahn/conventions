# Reusable workflows

The check, pull request size, Android APK, canary, nightly, smoke, desktop installer, retry, Docker image, promotion,
npm and release workflows: their files and the inputs a consumer passes, and two actions, for
[flaky tests in a Vitest repo](#in-a-vitest-repo) and for [Android signing](#signing). Call each one at the release tag
the consumer pins ([pinning a release](../README.md#pinning-a-release)).

No workflow takes a secret, except three:

- `android-apk.yml` and `kotlin-android-apk.yml` take [the signing key and up to two secrets of your own](#the-apks-secrets).
- `docker-images.yml` takes one, `build-secret`, for [the build of an image](#a-build-secret). It must be a long random
  token, never a password.

The signing action reads the secrets its job passes it. Grant the calling job the permissions in the table.
`gradle-check.yml`, `command-check.yml` and `kotlin-check.yml` run with whatever the caller grants
([the check's permissions](#the-checks-permissions)); the jobs of the other workflows ask for the least they need.

| File | Runs | Caller grants |
| --- | --- | --- |
| `gradle-check.yml` | `./gradlew fastCheck`, then sets [flaky tests](#flaky-tests) aside | `contents: read`, `issues: write` |
| `command-check.yml` | The check command of [a repo without Gradle](#a-check-without-gradle), then sets [flaky tests](#flaky-tests) aside | `contents: read`, `issues: write` |
| `kotlin-check.yml` | `./kotlin do fast-check`, or [`pull-request-check`](#detekt-on-the-changed-files-only), in [a project on the Kotlin Toolchain](#a-check-with-the-kotlin-toolchain), then sets [flaky tests](#flaky-tests) aside | `contents: read`, `issues: write` |
| `pr-size.yml` | Counts a pull request's changed lines of code against a limit | `contents: read` |
| `android-apk.yml` | Builds an Android app's [signed release APK](#signed-apk) for a canary, a nightly or a release | `contents: read` |
| `kotlin-android-apk.yml` | Builds the signed release APK of [an app on the Kotlin Toolchain](#an-apk-with-the-kotlin-toolchain) for a canary, a nightly or a release | `contents: read` |
| `prerelease-version.yml` | Works out the prerelease version | `contents: read` |
| `publish-prerelease.yml` | Moves the `canary` or `nightly` tag and replaces its prerelease | `contents: write` |
| `nightly.yml` | Tests the commit before a nightly publish | `actions: read`, `contents: read` |
| `command-nightly.yml` | The check command and heavy suites of [a repo without Gradle](#a-nightly-without-gradle) before a nightly publish | `actions: read`, `contents: read` |
| `kotlin-nightly.yml` | The fast check, the heavy tests, Android Lint and the device tests of [a project on the Kotlin Toolchain](#a-nightly-with-the-kotlin-toolchain) before a nightly publish | `actions: read`, `contents: read` |
| `smoke.yml` | Walks an app's shrunk build on an emulator before a canary or nightly publish | `contents: read` |
| `kotlin-smoke.yml` | Does the same for [an app on the Kotlin Toolchain](#a-smoke-job-with-the-kotlin-toolchain) | `contents: read` |
| `desktop-installers.yml` | Builds a desktop app's [installers](#desktop-installers) on macOS, Windows and Linux, checks the classes of the app in each and starts it | `contents: read` |
| `kotlin-desktop-installers.yml` | Builds the two dmgs of [a desktop app on the Kotlin Toolchain](#dmgs-with-the-kotlin-toolchain), checks the classes of the app in each and starts it | `contents: read` |
| `retry-unacquired-jobs.yml` | Reruns a canary, nightly or promotion whose job never got a runner | `actions: write`, `checks: read` |
| `docker-images.yml` | Builds the [Docker images](#docker-images) of a canary or nightly, checks them and pushes them without a tag | `contents: read`, `packages: write` |
| `promote-docker-images.yml` | Puts the release's version on [the nightly's images](#promoting-an-image) | `actions: read`, `contents: read`, `packages: write` |
| `tag-docker-images.yml` | Moves the images' tags once the prerelease or release is public | `contents: read`, `packages: write` |
| `promote-nightly.yml` | Checks that a [nightly may become a release](#promoting-a-nightly) | `actions: read`, `contents: read` |
| `publish-promotion.yml` | Waits for [a review](#the-review-before-a-release), then [attests](#checking-a-releases-files) the release's files, tags the promoted nightly's commit and publishes the GitHub release | `contents: write`, `id-token: write`, `attestations: write` |
| `npm-package.yml` | Builds and packs [an npm package](#releasing-an-npm-package) | `contents: read` |
| `npm-publish.yml` | Publishes a nightly's packed npm package and stages a release's | `contents: read`, `id-token: write` |
| `release.yml` | Checks a [tag pushed by hand](#pushing-a-tag-by-hand), waits for [a review](#the-review-before-a-release) and publishes the GitHub release | `actions: read`, `contents: write` |

## Check

`gradle-check.yml` runs the consumer's `fastCheck` task on Temurin with Gradle's own cache. A project that builds with
the Kotlin Toolchain calls [`kotlin-check.yml`](#a-check-with-the-kotlin-toolchain) instead, and any other repo without
Gradle calls [`command-check.yml`](#a-check-without-gradle).

End-to-end tests and other heavy suites never run on a pull request. They run in the nightly: see
[nightly tests](#nightly-tests) for a Gradle build,
[a nightly with the Kotlin Toolchain](#a-nightly-with-the-kotlin-toolchain) for a project that calls `kotlin-check.yml`
and [a nightly without Gradle](#a-nightly-without-gradle) for a repo that calls `command-check.yml`.

| Input | Default | Meaning |
| --- | --- | --- |
| `java-version` | `25` | The JDK the build runs on |
| `working-directory` | `.` | The directory holding the Gradle build, for a repo whose build is not at its root |

The `merge_group` trigger is for [a merge queue](#merge-queue).

```yaml
name: Check
on:
  pull_request:
  merge_group:
  push:
    branches: [main]
concurrency:
  group: check-${{ github.ref }}
  cancel-in-progress: true
jobs:
  check:
    permissions:
      contents: read
      issues: write
    uses: dev-marzahn/conventions/.github/workflows/gradle-check.yml@X.Y.Z
```

### The check's permissions

Set exactly `contents: read` and `issues: write` on the job that calls `gradle-check.yml`, `command-check.yml` or
`kotlin-check.yml`, as in their examples. None of them limits the token itself: a caller that names no permissions passes
on its repository's default, which can include write access to the code, to a job that runs the pull request's code.

- `contents: read` checks out the code.
- `issues: write` opens the issues for [flaky tests](#flaky-tests) and comments on them. Without it, any failed test
  fails the check.

### A check with the Kotlin Toolchain

`kotlin-check.yml` checks a project that builds with
[this fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). In one job on GitHub's
`ubuntu-latest`, with a limit of 45 minutes, it runs `./kotlin do fast-check`, unless you
[choose another command](#detekt-on-the-changed-files-only), and then decides which failed tests count:

1. It compiles every module and its tests, and builds the debug APK of an Android app. It stops at the first module that
   fails and names the file and line of each error. Code for Apple platforms is left out.
2. It runs every fast test on the JVM and for Android, without a device, and names each test that failed. Tests
   [marked heavy](quality.md#marking-a-test-heavy) are left out.
3. It runs the checks of the project's plugins, also after a failed test:
   [detekt](toolchain/detekt.md) on whole modules or [on the changed files only](#detekt-on-the-changed-files-only), which
   names the file and line of each finding, and the [copy-paste check](toolchain/copy-paste.md), which names the places of
   each copied block. Each checks only the modules that enable it.
4. If nothing but tests failed, it sets [flaky tests](#flaky-tests) aside and fails if another failed test is left.

**The project needs the plugin [`test-tiers`](toolchain/test-tiers.md#adding-it)**, which has the command `fast-check`,
and `testing` in the test dependencies of each module with tests. Without the plugin, the check fails.

```yaml
name: Check
on:
  pull_request:
  merge_group:
  push:
    branches: [main]
concurrency:
  group: check-${{ github.ref }}
  cancel-in-progress: true
jobs:
  check:
    permissions:
      contents: read
      issues: write
    uses: dev-marzahn/conventions/.github/workflows/kotlin-check.yml@X.Y.Z
```

| Input | Default | Meaning |
| --- | --- | --- |
| `working-directory` | `.` | The folder that holds the `kotlin` script, for a project that isn't at the repository's root |
| `detekt-on-changed-files` | `false` | Whether detekt reads [only the changed files](#detekt-on-the-changed-files-only), not whole modules |

Require the status check `check / Run fastCheck` in your `main` ruleset, the same name as for a Gradle build. GitHub
builds it from the calling job, so call that job `check` and give it no `name:`.

[What each channel checks](#what-each-channel-checks) lists what the check leaves out.

#### Detekt on the changed files only

If detekt on whole modules makes the check too slow, let it read only the Kotlin files that the pull request changes:

```yaml
    uses: dev-marzahn/conventions/.github/workflows/kotlin-check.yml@X.Y.Z
    with:
      detekt-on-changed-files: true
```

The workflow then runs `./kotlin do pull-request-check` in place of `fast-check`. The fast tests, the copy-paste check and
[flaky tests](#flaky-tests) work the same. The plugins `test-tiers` and `detekt` must be at the release that the workflow
is pinned to.

Such a pull request can pass with a finding that detekt on whole modules reports:

- **A finding in a file it doesn't change**, even if the pull request causes it.
- **Code that detekt can't resolve**, since [`UnresolvedCode`](rules.md#conventions--unresolvedcode) is off.
- **Everything after a change to only the detekt config or a baseline**, as no Kotlin file changed.
- [A few findings in the changed files](quality.md#detekt-on-the-changed-files) that depend on an unchanged file.

On a push to the default branch no file counts as changed, so detekt doesn't run there.
[The nightly](#a-nightly-with-the-kotlin-toolchain) runs detekt on whole modules and fails on these findings. To look for
them before you merge, run `./kotlin check detekt` on your machine.

#### Moving from the check of 110.0.0

The `kotlin-check.yml` of release 110.0.0 runs `./kotlin build` and `./kotlin test`, and needs no plugin. In an app that
calls it, make these changes in the pull request that raises the pin:

1. [Add `test-tiers`](toolchain/test-tiers.md#adding-it), with `testing` in the test dependencies of each module that has
   tests. A module with tests but without `testing` fails the check, which names the module.
2. Add `issues: write` to the `permissions` of the job that calls the workflow, beside `contents: read`. Without it, any
   failed test fails the check.
3. [Mark](quality.md#marking-a-test-heavy) each test heavy that is too slow for every pull request.
   [The nightly](#a-nightly-with-the-kotlin-toolchain) runs the heavy tests.
4. To have detekt and the copy-paste check run too, turn on [`detekt`](toolchain/detekt.md#turning-it-on) and
   [`copy-paste`](toolchain/copy-paste.md#turning-it-on) in the modules they should check. Each has a command that
   accepts the existing findings.

The required status check keeps its name.

#### What is kept between runs

A job that builds in `kotlin-check.yml`, [`kotlin-nightly.yml`](#a-nightly-with-the-kotlin-toolchain),
[`kotlin-android-apk.yml`](#an-apk-with-the-kotlin-toolchain),
[`kotlin-smoke.yml`](#a-smoke-job-with-the-kotlin-toolchain) or
[`kotlin-desktop-installers.yml`](#dmgs-with-the-kotlin-toolchain) saves three caches when it succeeds. Each belongs to
the exact `kotlin` script of the project, so a new version of the toolchain starts with none of them. Each also belongs
to the machine's system and processor: Linux, a Mac with Apple silicon and an Intel Mac share none. On the same kind of
machine, the jobs share the toolchain and the downloads. The nightly's fast check also shares the build results of
`kotlin-check.yml`, its device tests share theirs across the API levels, and every other job keeps build results of its
own.

| Cache | A run starts from |
| --- | --- |
| The toolchain itself | The same version |
| Its downloads, such as libraries and compilers | Those for the same module, template, project and `libs.versions.toml` files in the repository, or else the latest ones |
| The build results in `build/` | Those of the same files in the whole repository, on the same version of GitHub's machine image, or else the latest ones |

The toolchain compiles a module again when a file that it read has another time than in the last run. A checkout gives
every file the current time, and GitHub's machines differ in the times of the same Android SDK. The workflows therefore
set the time of each file in the repository from its content, and that of the SDK's platforms and build tools from their
revision. A symbolic link to a file gets the time of that file. Only changed files then count as changed, with two
exceptions that are compiled in every run:

- A module with a symbolic link to a folder among its sources or resources: the link keeps the time of the checkout.
- An Android module that compiles against an SDK platform GitHub's machine lacks: the toolchain installs the platform
  during the build, and its files get the time of the installation.

GitHub keeps the caches of pull requests apart. A pull request starts from its own or those of its base branch and
`main`, and what it saves reaches neither `main` nor another pull request
([GitHub's rules](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching#restrictions-for-accessing-a-cache)).
Keep `push` on `main` in the check's triggers: without it, no run fills the caches that a new pull request starts from.

### A check without Gradle

`command-check.yml` sets up Bun and Node.js, installs the repo's Ubuntu packages and dependencies, and runs the repo's
own commands in one job with a limit of 45 minutes. For a repo with Vitest tests and a Biome lint:

```yaml
name: Check
on:
  pull_request:
  merge_group:
  push:
    branches: [main]
concurrency:
  group: check-${{ github.ref }}
  cancel-in-progress: true
jobs:
  check:
    permissions:
      contents: read
      issues: write
    uses: dev-marzahn/conventions/.github/workflows/command-check.yml@X.Y.Z
    with:
      bun-version: '1.5.0'
      node-version: '26.15.1'
      system-packages: ffmpeg
      run: bunx vitest run --reporter=default --reporter="$FLAKY_TESTS_REPORTER"
      packages: .
      run-after: bunx biome ci .
```

Require the status check `check / Run fastCheck` in your `main` ruleset. It is the same name as in a Gradle repo.
GitHub builds it from the calling job, so call that job `check` and give it no `name:`.

| Input | Default | Meaning |
| --- | --- | --- |
| `run` | required | The command that checks the repo. Pass Vitest [the two reporters](#in-a-vitest-repo), or its failed tests are not judged as flaky. Any other command that fails, `bun test` included, fails the check. |
| `bun-version` | required | The version of Bun |
| `node-version` | required | The version of Node.js, 22 or later |
| `system-packages` | empty | The names of the Ubuntu packages to install, separated by spaces or lines. A name that is no Ubuntu package fails the job. |
| `install` | `bun install --frozen-lockfile` | The command that installs the dependencies. An empty string installs none. |
| `packages` | empty | The folders Vitest has to leave a result for, one per line, from the repository root: `.` for the root itself. A listed folder without a result fails the check. Leave it empty only in a repo without Vitest. |
| `unread-files` | `**/*.md` | Globs of [files no test reads](#files-no-test-reads), one per line |
| `run-after` | empty | Commands for a step of their own after `run`, also when `run` failed, such as a lint or a coverage limit. If one fails, the check fails, but flaky tests are still set aside. |

It has no outputs. Bash runs each command from the repository root and stops at the first line that fails. The checkout
has the whole history, and the runner's own Java stays in place. What a command writes to `GITHUB_ENV` or
`GITHUB_PATH` reaches no later step.

`run` and `run-after` get `BASE_SHA`, the commit to compare the change with:

| The run | `BASE_SHA` |
| --- | --- |
| A pull request | The commit of the base branch that GitHub merged the pull request into for this run |
| A merge queue | The commit the queued change is built on |
| A push | The commit the branch was on before |
| The first push of a branch, a push that rewrote it, or any other event | The commit where the branch left the default branch; on the default branch itself, the parent commit |

#### Reading a pull request's labels

The commands find the pull request's labels in the event file, whose path is in `GITHUB_EVENT_PATH`. To let a label
waive a rule, add the label events to the example's `pull_request` trigger:

```yaml
  pull_request:
    types: [opened, synchronize, reopened, labeled, unlabeled]
```

Then read the label before the rule runs, here in place of the example's `run-after`:

```yaml
      run-after: |
        if [ "$GITHUB_EVENT_NAME" = pull_request ] &&
          ! jq -e 'any(.pull_request.labels[]; .name == "coverage-exempt")' "$GITHUB_EVENT_PATH" >/dev/null; then
          bun run coverage-limit
        fi
```

- The run that the label starts sees it. Rerunning an older run doesn't help: it reuses the event it first ran for.
- The event of a merge queue or a push has no labels. The example therefore applies the rule only on a pull request.

#### Moving your own check job

If your repo uses the [`flaky-tests` action](#in-a-vitest-repo) in a job of its own, move to the workflow when that job
only sets up Bun and Node.js, installs packages and runs commands. Keep your own job as long as it needs something the
workflow doesn't have: a cache between runs, an uploaded artifact, a secret, a service container, a runner other than
`ubuntu-latest`, more than 45 minutes, or a commit other than the run's own.

1. Bring [every pin of this repo](../README.md#pinning-a-release) to one release that has `command-check.yml`.
2. In your check workflow, replace the whole job with the `check` job of [the example](#a-check-without-gradle). Keep
   the file's other jobs and its triggers, and add `merge_group:` if it is missing. If the old job had another id than
   `check`, change that id to `check` in the `needs` of the jobs you keep, and in expressions such as
   `needs.test.result`: GitHub rejects a file whose `needs` names a job that doesn't exist.
3. Carry over what the old job's steps did, and leave the steps out:

   | In the old job | In the `check` job |
   | --- | --- |
   | `actions/checkout` | Nothing: the workflow checks out the whole history |
   | `oven-sh/setup-bun`, `actions/setup-node` | `bun-version` and `node-version` |
   | A step that installs Ubuntu packages | `system-packages` |
   | `bun install --frozen-lockfile` | Nothing. Set `install` for any other command. |
   | The `flaky-tests` action | Its `run`, `packages` and `unread-files`, under the same names. If it had no `packages`, set `packages: .`, the action's default. |
   | A step between the installation and the action | The first lines of `run` |
   | Steps after the action | `run-after` |
   | `working-directory` on a step or under `defaults.run` | A `cd` at the start of each command that needs it, in `install`, `run` and `run-after`: each starts at the repository root. For the default installation in `apps/web`, set `install: cd apps/web && bun install --frozen-lockfile`. The folders in `packages` stay relative to the repository root. |
   | `env` of the job or the workflow | `export` lines in `run` and `run-after`: a called workflow doesn't get the caller's `env` |

4. Open the pull request. When `check / Run fastCheck` has passed on it, replace the old job's name with that one in the
   required status checks of your `main` ruleset, then merge. Any other open pull request reports the check after its
   next push.

## Flaky tests

On a pull request, in a merge queue and on a push to `main`, a failed test doesn't always fail the check
[in a Gradle build](#in-a-gradle-build) with `conventions.affected-check`,
[in a project on the Kotlin Toolchain](#in-a-project-on-the-kotlin-toolchain) that calls `kotlin-check.yml`, or
[in a Vitest repo](#in-a-vitest-repo) that runs its tests through `command-check.yml` or the `flaky-tests` action. It
depends on whether the test has an open issue
and whether the change can reach it:

| The failed test | The check |
| --- | --- |
| Has an open `flaky-test` issue | Passes, and adds the failure to the issue as a comment |
| Has none, and the change can reach it | Fails |
| Has none, and the change can't reach it | Takes the test for flaky: passes, and opens an issue for it |

The job summary lists the failed tests under the same three outcomes.

The issue has the label `flaky-test` and the title `Flaky test: <test>`. The test is a test class in a Gradle build
and on the Kotlin Toolchain, and a test file's path from the repository root in a Vitest repo. While the issue is open,
that class or file is quarantined: it still runs, but no failure in it fails the check, on any pull request or on
`main`, even if the change can reach it. On your machine it still fails, since only CI reads the issues. The check finds
the issue by its label and exact title, so leave both as they are.

**In a nightly, and in a release from [a tag pushed by hand](#pushing-a-tag-by-hand), every failed test counts**, one
with an open issue included. A nightly with a failed test publishes nothing, and a commit without a green nightly
[can't be promoted](#when-a-promotion-is-refused). With `command-nightly.yml`, the nightly runs the fast tests only if
[its list has the check command](#the-check-command-in-the-nightly). Neither the nightly nor the release opens an issue
or comments on one.

If a flaky test fails a nightly, run the nightly again or fix the test. To test the same commit again, open the run and
choose **Re-run failed jobs**.

**To bring the test back, close the issue** once the test is fixed. From the next run on, its failures count again in
the check: one the change can reach fails it, and one the change can't reach opens a new issue. If two runs reported the
test at the same moment, it can have two issues: close both.

Read the failure in the issue before you call the test flaky. The change may have broken it in a way the check can't
see, in [a Gradle build or a project on the Kotlin Toolchain](quality.md#what-it-cant-see) or
[a Vitest repo](#limits-in-a-vitest-repo).

A push to `main` changes nothing compared with the default branch, so there every failed test without an open issue
fails the check.

**If CI can't tell what the change reaches, any failed test fails the check**, a quarantined one included, and no issue
is opened. This happens when git finds no merge base with the default branch, when the failed test's Gradle module has
no result on what its tests use, or when Vitest can't list the tests. If all tests pass, the check doesn't need to know
and passes.

**Without `issues: write`, any failed test fails the check** too. That is also the case for a pull request from a fork
whose token GitHub limits to reading, and in a repository with issues turned off.

### In a Gradle build

`gradle-check.yml` sets flaky tests aside in a build with
[`conventions.affected-check`](quality.md#adding-affectedcheck), which works out
[the tests a change can reach](quality.md#which-tests-it-runs). Without the plugin, every failed test fails the check.
With it, each run of the check runs every fast test and takes no result from Gradle's cache.

Anything else that fails `fastCheck` fails the check: a compile error, a detekt finding, a copied block, or a test
process that crashed or timed out.

### In a project on the Kotlin Toolchain

[`kotlin-check.yml`](#a-check-with-the-kotlin-toolchain) sets flaky tests aside with the plugin
[`test-tiers`](toolchain/test-tiers.md), which works out [the tests a change can reach](quality.md#which-tests-it-runs).
Each run of the check runs every fast test. A class that runs on the JVM and for Android has one issue for both, and the
change can reach it if it can on either.

If the plugin knows what changed but can't tell whether that reaches a failed test, the test counts as one the change can
reach.

Anything else that fails the command fails the check: a compile error, a detekt finding, a copied block, or a test
process that stopped early.

### In a Vitest repo

The action `dev-marzahn/conventions/.github/flaky-tests` runs the tests and decides whether the job passes. Vitest
itself says which tests a changed file reaches. [`command-check.yml`](#a-check-without-gradle) runs your `run` command
through the action, with the same `packages` and `unread-files`: what this section says about them holds there too.

Use the action in a job of your own only if that job needs
[something the workflow doesn't have](#moving-your-own-check-job). The action needs Node.js 22 or later on the `PATH`.

1. If the repo already pins this repo, bring [every pin](../README.md#pinning-a-release) to one release that has the
   action.
2. In the job that tests pull requests, replace the line that runs Vitest. In this example it was
   `- run: bun run test`:

   ```yaml
         - uses: dev-marzahn/conventions/.github/flaky-tests@X.Y.Z
           with:
             run: bun run test --reporter=default --reporter="$FLAKY_TESTS_REPORTER"
   ```

   Keep your command's own options and add the two reporters. The action sets `FLAKY_TESTS_REPORTER`; the `default`
   reporter keeps Vitest's output in the log.

   - Drop a `|| true` or `continue-on-error` from the old step, and delete a later step that fails the job on Vitest's
     report: the action does that.
   - With npm, put `--` before the reporters: `npm run test -- --reporter=default ...`.
   - The reporters reach only the last command of a script that chains several with `&&`, so Vitest has to be that one.
     If it isn't, or the script passes no arguments on, write the script's commands
     [on separate lines](#other-commands-in-the-step) of `run`. Put `bunx` or `npx` in front of each tool that is
     installed in `node_modules`, as in `bunx vitest run`: only a package script finds those tools by name.
3. If Vitest's root is not the repository's, or [Vitest runs once per package](#one-run-per-package), set `packages`.
4. Give the job's checkout the whole history:

   ```yaml
         - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1
           with:
             fetch-depth: 0
             persist-credentials: false
   ```

   Without `fetch-depth: 0`, a pull request's job fails before it runs a test, because the checkout lacks the default
   branch. Without `persist-credentials: false`, the tests can read the job's token, which the checkout stores on disk.
5. Add these to the job's own `permissions`, not to the workflow's, which would give every job the write access:

   ```yaml
       permissions:
         contents: read
         issues: write
   ```

   A job's `permissions` replace the workflow's, so also list any other permission the job's steps need. Without
   `contents: read`, the checkout fails in a private repository. Without `issues: write`,
   [any failed test fails the check](#flaky-tests).

| Input | Default | Meaning |
| --- | --- | --- |
| `run` | required | The test command. Bash runs it from the repository root and stops at the first line that fails. |
| `packages` | `.` | The root folder of each Vitest run, one per line, from the repository root |
| `unread-files` | `**/*.md` | Globs of [files no test reads](#files-no-test-reads), one per line |

#### One run per package

If the command starts Vitest once in each package, list every package that has tests:

```yaml
      - uses: dev-marzahn/conventions/.github/flaky-tests@X.Y.Z
        with:
          run: bunx vp run -r test --reporter=default --reporter="$FLAKY_TESTS_REPORTER"
          packages: |
            apps/web
            packages/parser
```

Each package's `test` script has to pass the reporters on to Vitest. A listed package that leaves no result fails the
check. One that isn't listed is judged when it runs, but nothing tells you when it doesn't, so add each new package.

#### Other commands in the step

Only a failed Vitest test can be forgiven. A failure of any other command in `run`, or of another runner such as
`bun test`, fails the check, and no failed Vitest test is forgiven in that run. Put Vitest first: a failed test doesn't
stop the lines after it, while another command that fails stops Vitest from running. For a repo whose Vitest tests are
in `reference/` and whose Bun tests are in `test/`:

```yaml
      - uses: dev-marzahn/conventions/.github/flaky-tests@X.Y.Z
        with:
          run: |
            bunx vp test run --root reference --reporter=default --reporter="$FLAKY_TESTS_REPORTER"
            bun test ./test
          packages: reference
```

Without a folder, `bun test` also runs the Vitest test files, and a flaky one that fails there fails the check. Name the
folder with its `./`, or set it as `root` under `[test]` in `bunfig.toml`.

What `run` writes to `GITHUB_ENV` or `GITHUB_PATH` doesn't reach later steps. In a job of your own, set variables and
paths they need in a step of its own.

#### When failures count

**Every failed test without an open issue fails the check** when the change:

- has a file that selects no test, such as a lockfile or a file that tests read without importing it
- removes or renames a file
- is empty

**Nothing is forgiven, not even a quarantined test,** when:

- Vitest fails for more than its failed tests: an unhandled error, a killed worker, a missed coverage limit or a run
  that `--bail` cut short, but not [slow imports](#limits-in-a-vitest-repo)
- a package in `packages` leaves no result
- another command in `run` fails
- a test failed and [CI can't tell what the change reaches, or can't write issues](#flaky-tests)
- a test failed and the run is on a tag

In the first three cases the job fails even if every test passed. Except when it can't write issues or runs on a tag,
the action logs the cause after `No failed test can be forgiven.`

#### Files no test reads

A changed, removed or renamed file that matches `unread-files` doesn't make every failure count. Your list replaces
the default, so keep `**/*.md` in it:

```yaml
          unread-files: |
            **/*.md
            docs/**
```

A glob matches the path from the repository root, and `*` stops at a `/`: `*.txt` matches only at the root, `**/*.txt`
in every folder. Leave out a file that any test reads, even without importing it. Otherwise a test broken by a change to
that file can pass as flaky.

#### Limits in a Vitest repo

- **A test can count as unreachable although the change broke it.** This happens when it gets a changed file only
  through a plugin's virtual module, or reads the file without importing it, while another test imports that file.
- **A test with an import that leads nowhere always counts as reachable,** whatever the change, also when the import is
  in a file it loads. An optional `import()` of a file that doesn't exist is enough.
- **A coverage limit belongs in a step of its own,** after the action, or in `run-after` of `command-check.yml`. With a
  failed test, Vitest skips its coverage limits unless `coverage.reportOnFailure` is on, so a forgiven test hides a
  missed limit. With the option on, a missed limit fails the check and nothing is forgiven. Turn it on without limits in
  Vitest, and let the later step check the report.
- **A limit on import times belongs in a step of its own,** too. With `experimental.importDurations.failOnDanger` on,
  slow imports fail the check only if every test passes: a forgiven test hides them. In the later step, run
  `bunx vitest run -t '^$'`, which loads the test files and runs no test, so a flaky one can't fail it.
- **Use the reporter only through the action.** It makes a Vitest run exit 0 when only tests failed, and leaves it to
  the action to fail the job. Anywhere else, failed tests would pass.

## Pull request size

`pr-size.yml` fails a pull request with more changed lines of code than its limit, unless the pull request has the
`oversize` label. Its job summary gives the count and lists each counted file, biggest first.

| Input | Default | Meaning |
| --- | --- | --- |
| `limit` | `1500` | The most changed lines of code that pass without the label, a whole number |
| `exclude` | empty | More globs to leave out, one per line, from the repository root; a glob without a `/` matches in every directory |

Call it from a workflow of its own, not from the check: adding or removing the label then reruns only the count.
It needs the `labeled` and `unlabeled` events, since rerunning a job reuses the event it first ran for, and
`merge_group` for [a merge queue](#merge-queue).

```yaml
name: Size
on:
  pull_request:
    types: [opened, synchronize, reopened, labeled, unlabeled]
  merge_group:
concurrency:
  group: size-${{ github.ref }}
  cancel-in-progress: true
jobs:
  pr-size:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/pr-size.yml@X.Y.Z
```

A changed line is one added or deleted between the merge base and the head of the pull request. A renamed file counts
only the lines its rename changed, and a binary file counts none. These are left out, in every directory:

- tests: `test/`, `tests/`, any directory whose name contains `Test` (such as `commonTest/`), `__tests__/`, and files
  named `*.test.*`, `*_test.*` or `*.spec.*`
- docs: Markdown files (`*.md`), and every file under a `docs/` directory, code included
- generated code: `generated/`, and any file the head's `.gitattributes` marks `linguist-generated`
- lockfiles: `*.lock`, `*.lockfile`, `*.lockb`, `package-lock.json`, `pnpm-lock.yaml`, `go.sum`
- goldens and snapshots: `golden/`, `goldens/`, `*.golden`, `__snapshots__/`, `snapshots/`, `*.snap`

The `oversize` label is for a mechanical change only, such as a rename, a move or a generated migration, with a line
in the pull request's description saying why. Anything else is split into pull requests under the limit.

## Merge queue

GitHub tests a queued pull request on a commit the queue makes, and starts only workflows with the `merge_group`
trigger for it. A required check whose workflow lacks the trigger never reports there, so the queue can't merge
the pull request. Add the trigger before you turn the queue on; without a queue it does nothing.

1. List the required checks of `main`, in a checkout of the app's repository:

   ```sh
   gh api 'repos/{owner}/{repo}/rules/branches/main' \
     --jq '.[] | select(.type == "required_status_checks") | .parameters.required_status_checks[].context'
   ```

2. In each workflow that reports one of them, and in your check and size workflows, add `merge_group:` under `on:`,
   beside `pull_request:`. Leave the other triggers as they are:

   ```yaml
   on:
     pull_request:
       branches: [main]
     merge_group:
   ```

`gradle-check.yml`, `command-check.yml` and `kotlin-check.yml` run on the queue's commit. `pr-size.yml` skips its count
there, since each pull request was counted before it was queued, and GitHub counts a skipped job as passed.

## Canary and nightly

Trigger a canary on pushes to the default branch and a nightly on a schedule. Serialize publishes per channel
so two runs never move the same tag at once. In the examples, a newer push replaces the waiting run and never cancels
the running one, so the next canary builds the newest commit. Don't set `queue: max`: it builds every push in turn,
and a busy `main` then gets ever further ahead of its canary.
Keep a `cliff.toml` at the root of the calling repository. You can publish before your first stable release.

A canary or nightly publishes nothing, leaves the channel as it is and still ends green when:

- [a workflow change overtakes it](#when-a-workflow-change-overtakes-a-run)
- [the channel is on a newer commit](#when-the-channel-is-on-a-newer-commit) and the run has no job after `publish` that
  fails then: [`npm`](#the-nightly-of-a-package) can, and so can [`image-tags`](#when-an-image-run-fails)
- [a signing secret of its APK is missing](#the-apks-secrets)

To publish [Docker images](#docker-images) on either channel, see [a canary](#a-canary-with-images) and
[a nightly with images](#a-nightly-with-images). To attach [desktop installers](#desktop-installers), see
[installers in a canary or nightly](#installers-in-a-canary-or-nightly).

Keep GitHub's immutable releases off in a repository that publishes `canary` or `nightly`. Each publish replaces the
release under one tag and moves that tag. GitHub locks the tag of an immutable release, so the next publish fails.
Turning the setting off afterwards does not free the channel: a tag name that an immutable release used can't be used
again, even after you delete the release
([GitHub's docs](https://docs.github.com/en/code-security/concepts/supply-chain-security/immutable-releases)).
In a checkout of the repository, this prints `false` when the setting is off:

```sh
gh api 'repos/{owner}/{repo}/immutable-releases' --jq .enabled
```

The job `apk` builds the app's [signed APK](#signed-apk), here for an app named `example` in the module `androidApp`. It
needs the environment [`signing`](#the-environments). In a repo without an Android app, leave out `apk`, its name in
`needs`, and the `if`, `assets-artifact` and `required-assets` of `publish`.

The `env` at the top of each example passes the channel to jobs of your own that run Gradle, which turns on that
channel's [feature flags](flags.md). Without [a smoke build](plugins.md#the-smoke-build), leave out
[the `smoke` job](#the-smoke-job) and its name in `needs`.

```yaml
name: Canary
on:
  push:
    branches: [main]
concurrency:
  group: canary
  cancel-in-progress: false
env:
  ORG_GRADLE_PROJECT_conventionsChannel: canary
jobs:
  version:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  apk:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/android-apk.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.version.outputs.version }}
      channel: canary
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
  smoke:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/smoke.yml@X.Y.Z
    with:
      channel: canary
      application-id: com.example.app
      smoke-task: ':smoke-test:connectedSmokeAndroidTest'
  publish:
    needs: [version, apk, smoke]
    if: needs.apk.outputs.built == 'true'
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      built-version: ${{ needs.version.outputs.version }}
      assets-artifact: android-apk
      required-assets: example-canary.apk
```

### Nightly tests

A scheduled nightly skips the suite only if your nightly workflow has a successful run on the same commit.
Failed, cancelled and unfinished runs don't count. If the run history lookup returns HTTP 404, the nightly
runs the suite without a warning. Other API errors trigger a warning and the suite still runs.

The example skips publication when the gate skips the suite (`tested: 'false'`). A manual run
(`workflow_dispatch`) always runs the suite (`tested: 'true'`) and publishes again on success, even on the
same commit. Keep the normal job success check so a failed test stops publication.

`nightly.yml` runs the fast check on no channel, as [the pull request's check](#check) does, and the rest of the suite on
the `nightly` channel. It needs no input for either. Which feature flags are then on
[depends on the module that owns them](flags.md#which-flags-tests-see). The example's `env` is for your own jobs, not
for [the reusable workflows you call](flags.md#reusable-workflows-that-run-gradle).

```yaml
name: Nightly
on:
  schedule:
    - cron: '15 2 * * *'
  workflow_dispatch:
concurrency:
  group: nightly
  cancel-in-progress: false
env:
  ORG_GRADLE_PROJECT_conventionsChannel: nightly
jobs:
  tests:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/nightly.yml@X.Y.Z
    with:
      device-test-task: connectedDebugAndroidTest
      device-api-levels: '[26, "37.0"]'
  version:
    needs: tests
    if: needs.tests.outputs.tested == 'true'
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  apk:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/android-apk.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.version.outputs.version }}
      channel: nightly
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
  smoke:
    needs: tests
    if: needs.tests.outputs.tested == 'true'
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/smoke.yml@X.Y.Z
    with:
      channel: nightly
      application-id: com.example.app
      smoke-task: ':smoke-test:connectedSmokeAndroidTest'
      monkey-events: 500
  publish:
    needs: [version, apk, smoke]
    if: needs.apk.outputs.built == 'true'
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
      assets-artifact: android-apk
      required-assets: example-nightly.apk
```

#### A nightly with the Kotlin Toolchain

`kotlin-nightly.yml` tests a project that builds with
[this fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). It runs these jobs side by side on
GitHub's `ubuntu-latest`, without Gradle. A failed job doesn't stop the others, but it stops publication:

| Job | Command | Channel | Limit |
| --- | --- | --- | --- |
| `Run the fast check` | `./kotlin do fast-check`, [as in the pull request's check](#a-check-with-the-kotlin-toolchain), with detekt always on whole modules | none | 45 minutes |
| `Run the heavy tests` | `./kotlin do heavy-tests`, under a virtual display | `nightly` | 6 hours |
| `Run Android Lint` | `./kotlin check lint -v debug`, then `./kotlin check lint -v release` | `nightly` | 45 minutes |
| `Run the device tests on API <level>`, one for each level | `./kotlin test -m <module> -v <variant>` on an emulator | `nightly` | 30 minutes |

Every failed test counts, also one with [an open `flaky-test` issue](#flaky-tests). A heavy or device test run in which
no test ran fails, and so does a device test run that
[reaches its time limit](#the-time-limit-of-a-device-test-run). The workflow skips its tests on the same terms as
[`nightly.yml`](#nightly-tests) and has the same output `tested`.

This is a whole nightly of an app named `example` in the module `android-app`:

```yaml
name: Nightly
on:
  schedule:
    - cron: '15 2 * * *'
  workflow_dispatch:
concurrency:
  group: nightly
  cancel-in-progress: false
jobs:
  tests:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-nightly.yml@X.Y.Z
    with:
      device-test-module: device-tests
      device-api-levels: '[26, "37.0"]'
  version:
    needs: tests
    if: needs.tests.outputs.tested == 'true'
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  apk:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-android-apk.yml@X.Y.Z
    with:
      app-name: example
      module: android-app
      version: ${{ needs.version.outputs.version }}
      channel: nightly
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
  smoke:
    needs: tests
    if: needs.tests.outputs.tested == 'true'
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-smoke.yml@X.Y.Z
    with:
      channel: nightly
      application-id: com.example.app
      module: android-app
      walk-module: smoke-test
      monkey-events: 500
  publish:
    needs: [version, apk, smoke]
    if: needs.apk.outputs.built == 'true'
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
      assets-artifact: android-apk
      required-assets: example-nightly.apk
```

The project needs the plugin [`test-tiers`](toolchain/test-tiers.md#adding-it), as for the check. The job `apk` needs
what [an APK with the Kotlin Toolchain](#an-apk-with-the-kotlin-toolchain) lists, and `smoke` needs
[a walk](#a-smoke-job-with-the-kotlin-toolchain). To release such a nightly,
[promote it](#promoting-an-app-on-the-kotlin-toolchain).

| Input | Default | Meaning |
| --- | --- | --- |
| `heavy-tests` | `true` | Whether to run the heavy tests. Set it to `false` in a project without any, since the job fails if no test ran. |
| `lint` | `true` | Whether to run Android Lint on the `debug` and the `release` variant. Set it to `false` in a project without an Android module, which has no check `lint`. |
| `device-test-module` | empty | The name of the module with [the device tests](#device-tests-with-the-kotlin-toolchain), as `./kotlin show modules` prints it. Empty starts no emulator. |
| `device-test-variant` | `debug` | The variant of the app that the device tests open |
| `device-api-levels` | empty | Required with `device-test-module`: the API levels as a JSON array in a string, [as the SDK names them](#shared-test-inputs) |
| `working-directory` | `.` | The folder that holds the `kotlin` script, for a project that isn't at the repository's root |

Android Lint checks the `debug` and the `release` variant of every Android module. It checks `release` also after an
error in `debug`, and the job's log names the errors of both, with file and line. It leaves out test code and the
variants that your app adds. In each variant it also leaves out the modules that only other variants of the app use.

If your nightly has a job of its own that runs `./kotlin check lint -v release`, for all modules or with `-m` for one,
you can remove it. Take it out of the `needs` of your other jobs too.

#### Device tests with the Kotlin Toolchain

Device tests are in a module of their own with the product `android/test`. It drives the app from outside, calls a
library or, from version `100.4.0` of the fork,
[runs its tests inside the app](https://github.com/dev-marzahn/kotlin-toolchain/blob/v100.4.0/docs/src/user-guide/product-types/android-test.md#testing-inside-the-application).
Tests in the app's own module run without a device.

This `device-tests/module.yaml` tests an app in the folder `android-app`, in a project that
[imports the catalog](catalog.md#on-the-kotlin-toolchain-fork). The tests are in `device-tests/src`:

```yaml
product: android/test
testedApp: ../android-app

dependencies:
  - $conventions.androidx.test.ext.junit
  - $conventions.androidx.test.runner
  - $conventions.androidx.test.uiautomator

settings:
  android:
    namespace: com.example.app.devicetests
```

To test a library, leave out `testedApp` and name the library under `dependencies`. The nightly runs one such module.

### A canary without Gradle

A canary that attaches only [files from the repository](#attaching-files) is one job:

```yaml
name: Canary
on:
  push:
    branches: [main]
concurrency:
  group: canary
  cancel-in-progress: false
jobs:
  publish:
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      repo-files: |
        compose.yml
        compose.vpn.yml
        compose.vpn.merged.yml
        .env.example
```

If you have a canary already, add only `repo-files` to the `with:` of its `publish` job. To attach a file that a job
builds as well, see [files that a build makes](#files-that-a-build-makes).

### A nightly without Gradle

`command-nightly.yml` runs the suites you list, each in a job of its own, side by side: the repo's heavy suites and
[its check command](#the-check-command-in-the-nightly). It sets each job up like
[`command-check.yml`](#a-check-without-gradle) and skips the suites on the same terms as
[`nightly.yml`](#nightly-tests). A failed suite doesn't stop the others, but it stops publication. To release such a
nightly, [promote it](#promoting-a-nightly).

```yaml
name: Nightly
on:
  schedule:
    - cron: '15 2 * * *'
  workflow_dispatch:
concurrency:
  group: nightly
  cancel-in-progress: false
jobs:
  tests:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/command-nightly.yml@X.Y.Z
    with:
      bun-version: '1.5.0'
      node-version: '26.15.1'
      jobs: |
        [
          {
            "name": "Check",
            "run": "bunx vitest run --exclude 'e2e/**' --exclude 'heavy/**' --reporter=default --reporter=junit --outputFile.junit=junit.xml\nbunx biome ci .",
            "system-packages": ["ffmpeg"],
            "junit": ["junit.xml"]
          },
          {
            "name": "Heavy tests",
            "run": "bun test ./heavy --reporter=junit --reporter-outfile=junit.xml",
            "system-packages": ["ffmpeg"],
            "junit": ["junit.xml"]
          },
          {
            "name": "End-to-end tests",
            "run": "bunx playwright install --with-deps chromium\nbunx playwright test e2e --reporter=list,junit",
            "env": {"PLAYWRIGHT_JUNIT_OUTPUT_FILE": "junit.xml"},
            "timeout-minutes": 90,
            "junit": ["junit.xml"],
            "failure-artifacts": ["test-results"]
          }
        ]
  version:
    needs: tests
    if: needs.tests.outputs.tested == 'true'
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  publish:
    needs: version
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
      repo-files: |
        compose.yml
        compose.vpn.yml
        compose.vpn.merged.yml
        .env.example
```

`repo-files` attaches [files from the repository](#attaching-files). Leave it out if the nightly has none.

If the repo also has Vitest tests, leave the nightly's folders out of the `bunx vitest run` in
[the check](#a-check-without-gradle) with `--exclude 'e2e/**' --exclude 'heavy/**'`. By default Vitest runs every
`*.test.*` and `*.spec.*` file in the repo, so the check would run the heavy suites' files on each pull request.

| Input | Default | Meaning |
| --- | --- | --- |
| `jobs` | empty | The suites as [a JSON list](#the-list-of-jobs). Set either this or `jobs-command`. |
| `jobs-command` | empty | A command of the repo that [prints the list](#a-list-that-a-command-prints). Set either this or `jobs`. |
| `bun-version` | required | The version of Bun |
| `node-version` | required | The version of Node.js |
| `system-packages` | empty | The names of the Ubuntu packages to install in every job, separated by spaces or lines |
| `install` | `bun install --frozen-lockfile` | The command that installs the dependencies in every job. An empty string installs none. |

| Output | Meaning |
| --- | --- |
| `tested` | `true` when this run tested the commit, `false` when it skipped a commit that a nightly has already passed on |

#### The check command in the nightly

Add your check command to the list as an entry of its own, like `Check` in the example, and keep your other entries.
Every failed test counts there, also one with [an open `flaky-test` issue](#flaky-tests). **Without the entry, a failing
fast test doesn't stop the nightly**, and the commit can be promoted.

Put the commands from `run` and `run-after` of [your check workflow](#a-check-without-gradle) in the entry's `run`, one
per line, and the packages it installs in `system-packages`. A `cd` also applies to the lines after it.

Two variables of the check aren't set in the nightly:

- `FLAKY_TESTS_REPORTER`: leave out `--reporter="$FLAKY_TESTS_REPORTER"`. With the `junit` reporter in its place, as in
  the example, [the summary](#failed-and-skipped-tests) names the failed tests.
- `BASE_SHA`: leave out a command that compares the change with that commit.

#### The list of jobs

| Key | Default | Meaning |
| --- | --- | --- |
| `name` | required | The job's name, on one line without any of `" : < > \| * ? \ /`. It is also the heading in the job summary and the name of the artifact with the job's files, so use each name once in the whole run, also if you call the workflow twice. |
| `run` | required | The suite's command. Bash runs it from the repository root and stops at the first line that fails. |
| `system-packages` | none | A list of Ubuntu packages for this job, on top of the input's |
| `env` | none | An object of environment variables for `run`, with texts as values: `"1"`, not `1` |
| `timeout-minutes` | `45` | The limit for `run`, a whole number up to `300` |
| `junit` | none | A list of globs of [the JUnit files](#writing-the-junit-file) the command writes, from the repository root |
| `failure-artifacts` | none | A list of paths to keep in an artifact when the job fails, from the repository root, hidden files included |

A mistake in the list, such as an unknown key, fails the job `Read the list of jobs` before any suite starts. Its log
names each mistake.

In each suite's job, the setup before `run` has a limit of its own: 30 minutes for Bun, Node.js, the Ubuntu packages and
the dependencies together. No input changes it.

The checkout has the whole history and the tags. What the command writes to `GITHUB_ENV`, `GITHUB_PATH` or
`GITHUB_STEP_SUMMARY` is dropped.

#### A list that a command prints

To get one job per scenario without listing them in the workflow, let a script of your repo print the list. In the
example above, replace the `tests` job and keep the others:

```yaml
  tests:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/command-nightly.yml@X.Y.Z
    with:
      bun-version: '1.5.0'
      node-version: '26.15.1'
      jobs-command: node e2e/list-jobs.mjs
```

This `e2e/list-jobs.mjs` prints [the check command](#the-check-command-in-the-nightly), the heavy tests and one job for
each Playwright file in `e2e/`:

```js
import { readdirSync } from "node:fs";

const check = {
  name: "Check",
  run: "bunx vitest run --exclude 'e2e/**' --exclude 'heavy/**' --reporter=default --reporter=junit --outputFile.junit=junit.xml\nbunx biome ci .",
  "system-packages": ["ffmpeg"],
  junit: ["junit.xml"],
};

const heavy = {
  name: "Heavy tests",
  run: "bun test ./heavy --reporter=junit --reporter-outfile=junit.xml",
  "system-packages": ["ffmpeg"],
  junit: ["junit.xml"],
};

const endToEnd = readdirSync("e2e")
  .filter((file) => file.endsWith(".spec.js"))
  .map((file) => ({
    name: `End-to-end ${file.replace(".spec.js", "")}`,
    run: `bunx playwright install --with-deps chromium\nbunx playwright test e2e/${file} --reporter=list,junit`,
    env: { PLAYWRIGHT_JUNIT_OUTPUT_FILE: "junit.xml" },
    junit: ["junit.xml"],
    "failure-artifacts": ["test-results"],
  }));

console.log(JSON.stringify([check, heavy, ...endToEnd]));
```

The command runs after the same setup as the suites and must print nothing but the list to its standard output. Send any
other output to standard error. The setup and the command together have 30 minutes, which no input changes. If the
command fails or runs out of time, no suite starts and nothing is published.

### Failed and skipped tests

The job summary of a nightly names its failed and skipped tests, and the job's log has the same text. `release.yml`
does the same when it runs the tests itself. In a Gradle build and on the Kotlin Toolchain, the headings are
`Fast tests`, `Heavy tests` and, for each API level, one such as `Device tests on API 26`. In `command-nightly.yml`,
each job's `name` is its heading. A failed test comes with its exception type and source line, if the report has them:

```markdown
## End-to-end tests

### Failed tests (2)

- ` e2e/total.spec.js#total › of an empty cart › is zero `: ` expect.toBe ` at ` total.spec.js:4 `
- ` e2e/total.spec.js#total › throws a type error `: ` TypeError ` at ` total.spec.js:7 `

### Skipped tests (1)

- ` e2e/total.spec.js#total › of an empty cart › has no currency `
```

The summary is on the run's page. To read the text in a terminal, search the log for the heading once the run has ended.
Use `--log`, which has the text of every job:

```sh
gh run view RUN_ID --log
```

`--log-failed` leaves out the jobs that passed, and with them their skipped tests. It is enough for a failed job of
`nightly.yml` or `release.yml`, device tests included: there, the tests and this text are one step of the job. It is also
enough for the device tests of `kotlin-nightly.yml`. In the other jobs of `kotlin-nightly.yml` and in
`command-nightly.yml`, the text has a step of its own, which doesn't fail with the tests. The step that does fail in
`kotlin-nightly.yml` has the output of `./kotlin`, which names each failed test too.

Writing the list fails a job only in two cases:

- The reports of the device tests [don't show that tests ran and passed](#when-the-reports-fail-a-device-test-job).
- The reports of the heavy tests in `kotlin-nightly.yml` don't show it either. If they hold no test or only skipped
  ones, the error is `No test ran: the test reports hold none, or only skipped ones.`: in a project without heavy tests,
  [set `heavy-tests: false`](#a-nightly-with-the-kotlin-toolchain).

**The summary leaves out failure messages and test output.** They can contain the data a test worked with, and anyone
can open the runs of a public repository. The job's log still has them, as far as the test command prints them, so keep
secrets and personal data out of your tests.

A job of `command-nightly.yml` gets a summary if it has `junit` or fails. When it fails without a report, the summary
says that the command failed and that no test report was found.

#### When the reports fail a device test job

Gradle can pass although no device test ran, for example when the app crashes as it starts and the
[AndroidX Test Orchestrator](https://developer.android.com/training/testing/instrumented-tests/androidx-test-libraries/runner#use-android)
runs the tests. A device test job therefore reads every
`build/outputs/androidTest-results/**/TEST-*.xml` under `working-directory` and fails with one or more of these errors.
They are in the log, and in the summary under a heading such as `Device tests on API 26`:

| Error | Cause | What to do |
| --- | --- | --- |
| `A test report holds no test, so nothing shows that the tests ran.` | The app's process ended before its tests were listed, the module's device test sources hold no test, or a filter left all of them out. | Find the module in the path under `Reports without a test`. Look for a crash in [the device's last test lines](#the-devices-last-test-lines). If there is none, check whether the module has a test to run. If it has one, look at what runs as the app starts: a process that was killed, for example, logs no crash. If it has none, give it a test or leave its task out of `device-test-task`. |
| `The test command passed, but its reports hold a failed test.` | The run was cut off between two tests, or a test's process ended before the test started. | Look under `Failed tests`. If a test of yours is there, look at what runs before it, such as the app's start and `@BeforeClass`. `android-test#testRunFailed` stands for the run: the device's last test lines show which test ran last. |
| `No test report of this run was found, so nothing shows that the tests ran.` | The build or the emulator failed before the tests, the run was ended, or no module that `device-test-task` runs has device tests. | Fix the first error above it in the log. If Gradle passed, check `device-test-task` and `working-directory`. |
| `A test report could not be read, so nothing shows that its tests ran.` | A file is damaged or is not a JUnit report. | Find the file under `Reports that could not be read`, and look further up in the log for what ended the run or wrote the file. |

A module without device test sources writes no report. It fails nothing as long as another module writes one.

On the Kotlin Toolchain, the job reads `build/reports/*/android/TEST-*.xml` under `working-directory` and fails with the
same errors. `./kotlin test` itself fails too if no test ran, and says whether the module has none or all were skipped.
Where the table names `device-test-task`, check `device-test-module`.

A run that takes too long ends with [an error of its own](#the-time-limit-of-a-device-test-run).

#### Writing the JUnit file

A Gradle build writes its reports itself. In `command-nightly.yml`, let the test command write one and name it in the
job's `junit`:

| Test runner | Command |
| --- | --- |
| Vitest | `bunx vitest run --reporter=default --reporter=junit --outputFile.junit=junit.xml` |
| `bun test` | `bun test --reporter=junit --reporter-outfile=junit.xml` |
| Playwright | `PLAYWRIGHT_JUNIT_OUTPUT_FILE=junit.xml bunx playwright test --reporter=list,junit` |

Each also keeps its normal output in the log. The globs in `junit` start at the repository root, so a command that first
changes to `apps/web` needs `apps/web/junit.xml` there. If a job runs several test commands, give each its own file.

### What each channel checks

With the examples on this page, these run on a pull request, and a channel publishes only after its own passed. In a
Gradle build:

| Check | Pull request | Canary | Nightly | Release |
| --- | --- | --- | --- | --- |
| [`fastCheck`](#check) | yes, with [flaky tests](#flaky-tests) set aside | no | yes, and every failed test counts | yes, unless a nightly passed on the commit, and every failed test counts |
| [Changed lines](#pull-request-size) | yes | no | no | no |
| The release variant builds: R8, Lint on the app module, signing | no | [yes](#signed-apk) | [yes](#signed-apk) | [yes](#signed-apk) |
| [`detektNonDebug`](quality.md#which-tasks-run-where) | no | no | yes | yes, unless a nightly passed on the commit |
| `lint` in every module | no | no | yes | yes, unless a nightly passed on the commit |
| Heavy tests, device tests | no | no | yes | yes, unless a nightly passed on the commit |
| [The walk](#the-smoke-job) on the shrunk app | no | yes | yes, then random events | only as part of a nightly that passed on the commit |
| [The desktop installers](#desktop-installers) build, and [the classes, the first screen and the macOS signature of the app in each are checked](#what-is-checked-in-each-installer) | no | yes | yes | yes |

In a repo that calls `command-check.yml`:

| Check | Pull request | Canary | Nightly | Release |
| --- | --- | --- | --- | --- |
| [The check command](#a-check-without-gradle) | yes, with [flaky tests](#flaky-tests) set aside | no | yes, as [an entry of your list](#the-check-command-in-the-nightly), and every failed test counts | only for a tag pushed by hand, in [the release's own `check` job](#without-gradle), and every failed test counts |
| [Changed lines](#pull-request-size) | yes | no | no | no |
| [End-to-end tests and other heavy suites](#a-nightly-without-gradle) | no | no | yes | no: [promote a nightly](#promoting-a-nightly), or tag a commit whose nightly passed |
| [Images build and answer their health address](#docker-images) | no | yes | yes | no: the release has the nightly's images |

In a project on the Kotlin Toolchain that calls `kotlin-check.yml`, where a release is
[a promoted nightly](#promoting-an-app-on-the-kotlin-toolchain):

| Check | Pull request | Canary | Nightly | Release | On your machine |
| --- | --- | --- | --- | --- | --- |
| [Compiling every module, and every fast test](#a-check-with-the-kotlin-toolchain) | yes, with [flaky tests](#flaky-tests) set aside | no | yes, and every failed test counts | only as part of the nightly | `./kotlin do fast-check` |
| [Detekt](toolchain/detekt.md#what-it-analyses) on every variant, `release` included, and the [copy-paste check](toolchain/copy-paste.md) | yes, in the modules that enable them; detekt only on the changed files [if you choose so](#detekt-on-the-changed-files-only) | no | yes, in the modules that enable them | only as part of the nightly | `./kotlin do fast-check` |
| [Changed lines](#pull-request-size) | yes | no | no | no | no command |
| The release variant of an Android app builds: R8, signing | no | [yes](#an-apk-with-the-kotlin-toolchain) | [yes](#an-apk-with-the-kotlin-toolchain) | [yes](#an-apk-with-the-kotlin-toolchain) | `./kotlin build -v release` |
| [Android Lint](#a-nightly-with-the-kotlin-toolchain) on the `debug` and the `release` variant of every module | no | no | yes | only as part of the nightly | `./kotlin check lint -v debug` and `./kotlin check lint -v release` |
| [Heavy tests](toolchain/test-tiers.md) | no | no | yes | only as part of the nightly | `./kotlin do heavy-tests` |
| [Device tests](#device-tests-with-the-kotlin-toolchain) | compiled, not run | no | yes, those of the module you name | only as part of the nightly | `./kotlin test -m <module>` |
| [The walk](#a-smoke-job-with-the-kotlin-toolchain) on the shrunk app | compiled, not run | yes | yes, then random events | only as part of the nightly | `./kotlin test -m <walk-module> -v smoke` |
| [The checks you name for the dmgs](#checks-before-the-dmg) | no | yes | yes | yes | `./kotlin check <name>` |
| [The dmgs](#dmgs-with-the-kotlin-toolchain) build, and [the classes, the first screen and the signature of the app in each are checked](#what-is-checked-in-each-installer) | no | yes | yes | yes | `./kotlin package -m <module> --format=dmg`, which only builds one |

`fastCheck`, `fast-check` and the check command also run on pushes to `main`, but no channel waits for that run. If you
chose [detekt on the changed files only](#detekt-on-the-changed-files-only), `pull-request-check` runs there in place of
`fast-check`, without detekt.

A [promotion](#promoting-a-nightly) runs none of the tests again, nor `fastCheck` or the check command. It relies on the
nightly that passed on its commit. For an image it builds no release variant either.

In a Gradle build, to build the release variant with its Lint and to run `detektNonDebug` before you merge, run both on
your machine:

```sh
./gradlew assembleRelease detektNonDebug --continue
```

#### Removing the release build from pull requests

If a workflow of your app calls `release-build.yml`, delete that job before you pin a release that doesn't have the
file, or in the same pull request. GitHub can't start a workflow that calls a missing file.

1. Check that your canary and nightly publish an APK from [`android-apk.yml`](#signed-apk), and that the job that calls
   [`nightly.yml`](#nightly-tests) doesn't set `detekt-task: ''`. Together they build the release
   variant and run `detektNonDebug`, as the job did, but they don't check which key signed the APK.
2. In your `main` ruleset, take `release / Build the release variant` out of the required status checks. Do this before
   you delete the job: a required check that no job reports blocks every pull request, the one that deletes it
   included. [Merge queue](#merge-queue) has the command that lists the required checks.
3. Delete the job `release` that calls `release-build.yml`. If it is the only job in
   `.github/workflows/release-build.yml`, delete that file. If the file has other jobs, keep them and take `release` out
   of their `needs`. If your job is in another file or has another name, this finds it:

   ```sh
   grep -rnF '/release-build.yml@' .github/workflows
   ```

   The required check of step 2 starts with the job's name, so it differs too if the job isn't called `release`.
4. Correct any doc in your repo that says a pull request builds the release variant, or runs its Lint or
   `detektNonDebug`.

These findings of the job then show after the merge, and the run that finds one publishes nothing:

| Finding | Where it shows |
| --- | --- |
| An R8 error, or a Lint warning or error in the app module | The `apk` job of the next canary |
| An unsigned APK, or a build that fails without a variable that `android-apk.yml` doesn't set | The `apk` job of the next canary |
| A typed detekt finding in code [that `check` leaves out](quality.md#which-tasks-run-where), such as `src/release` | The job `Run the fast check, the heavy tests, Android Lint and non-debug detekt` of the next nightly |

No shared workflow catches an APK signed with another key than the one in your secrets, for example because the app sets
its own `signingConfig` on the `release` build type. The canary, the nightly and the release publish that APK. After a
change to the app's signing, [check which key signed the APKs](#checking-which-key-signed-the-apks).

### The smoke job

`smoke.yml` runs the walk of the app's [smoke build](plugins.md#the-smoke-build) on an emulator. It fails if the walk
fails, or if the app crashes or stops responding (ANR), even when the walk itself passes.

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `canary` or `nightly`: whose [feature flags](flags.md) the build gets and whose tag marks the last published build. The `env` at the top of the examples does not reach this workflow. |
| `application-id` | required | The smoke build's application id, any suffix included |
| `smoke-task` | required | The full path of the walk module's `connectedSmokeAndroidTest` |
| `api-level` | `37.0` | The emulator's API level, [as the SDK names it](#shared-test-inputs). For several levels, run the job in a `matrix`. |
| `monkey-events` | `0` | How many random events (`adb shell monkey`) the app gets after the walk; the job fails if they take over 20 minutes |
| `monkey-seed` | `1` | The seed of those events: the same seed sends the same ones |
| `java-version` | `25` | Temurin JDK for the build |
| `working-directory` | `.` | Gradle build directory relative to the repository root |

Keep `smoke` in the `needs` of `publish`: nothing else stops a build that crashes. If `publish` has an `if:`, keep
`always()` and `!cancelled()` out of it, since they let it run after a failed job.

If your canary or nightly also has a `pull_request` trigger, give `smoke` the condition
`if: github.event_name != 'pull_request'`. Nothing should be published from a pull request, and the job would start an
emulator there. `publish` is then skipped on pull requests too, because it needs `smoke`. If `smoke` already has an
`if:`, as in the nightly example, keep that condition, in parentheses if it has an `||`, and add this one with `&&`:

```yaml
if: needs.tests.outputs.tested == 'true' && github.event_name != 'pull_request'
```

#### A smoke job with the Kotlin Toolchain

`kotlin-smoke.yml` does the same for an app that builds with
[this fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain), from version `100.1.0`. In one job
on GitHub's `ubuntu-latest`, without Gradle, it runs the project's own script twice:

1. `./kotlin build -m <module> -m <walk-module> -v <variant>` builds the app and its walk, before the emulator starts. An
   app that R8 didn't shrink fails the job.
2. `./kotlin test -m <walk-module> -v <variant>` installs both on the emulator and runs the walk. A walk in which no
   test ran fails the job.

To add it to an app:

1. In the app's `module.yaml`, add a variant that is shrunk like the release and signed with the debug key:

   ```yaml
   variants:
     smoke:
       basedOn: release
       signing: debug
   ```

   To give it fake data, put the code in
   [folders or dependencies of that variant](https://github.com/dev-marzahn/kotlin-toolchain/blob/v100.1.0/docs/src/user-guide/product-types/android-app.md#variants).
2. Create the walk's module and list its folder under `modules` in `project.yaml`. This `smoke-test/module.yaml` is for
   an app in the folder `app`, in a project that
   [imports the catalog](catalog.md#on-the-kotlin-toolchain-fork):

   ```yaml
   product: android/test
   testedApp: ../app

   dependencies:
     - $conventions.androidx.test.ext.junit
     - $conventions.androidx.test.runner
     - $conventions.androidx.test.uiautomator

   settings:
     android:
       namespace: com.example.app.walk
   ```

3. Write the walk as [for a Gradle build](plugins.md#the-smoke-build), in `smoke-test/src/AppWalk.kt`. Open the
   app only as shown there. With the calls that section rules out, a walk on API 26 whose app crashes at start hangs
   until the walk's time limit.
4. Start an emulator and run `./kotlin test -m smoke-test -v smoke`.
5. Add the job to the canary workflow, and to the nightly workflow with `channel: nightly`. Name it in the `needs` of
   `publish`:

   ```yaml
   smoke:
     permissions:
       contents: read
     uses: dev-marzahn/conventions/.github/workflows/kotlin-smoke.yml@X.Y.Z
     with:
       channel: canary
       application-id: com.example.app
       module: app
       walk-module: smoke-test
   ```

What [the section above](#the-smoke-job) says about `needs`, `if:` and pull requests holds here too, and so do its
inputs `api-level`, `monkey-events` and `monkey-seed`. The others are:

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `canary` or `nightly`: the build gets it as `CONVENTIONS_CHANNEL`, for its [feature flags](toolchain/feature-flags.md), and its tag marks the last published build |
| `application-id` | required | The application id of the variant to walk: the `applicationId` in the `module.yaml` of the app module, with the variant's `applicationIdSuffix` if it has one |
| `module` | required | The name of the app module, as `./kotlin show modules` prints it |
| `walk-module` | required | The name of the walk's module |
| `variant` | `smoke` | The app's variant to walk |
| `working-directory` | `.` | The folder that holds the `kotlin` script, for a project that isn't at the repository's root |

The build may take 30 minutes and the walk 20. No input changes these limits. The job uses
[the same kinds of caches as the check](#what-is-kept-between-runs) and saves them when it succeeds.

### When the smoke job fails

Nothing is published, and the channel's release and tag stay as they are. The job's summary, repeated in the log
of its step `Judge the walk`, says what failed, with the stack trace of a crash. R8 renamed the app's code there.
Translate it with `retrace` from the Android SDK's command-line tools, here for a canary of the module `app` in a Gradle
build:

```sh
gh run download RUN_ID --name smoke-canary-api-37.0 --dir smoke-report
retrace smoke-report/app/build/outputs/mapping/smoke/mapping.txt smoke-report/report.md
```

With `kotlin-smoke.yml`, the artifact's name has the walk's module too, and the mapping file is in another folder. For the
modules `app` and `smoke-test`:

```sh
gh run download RUN_ID --name smoke-canary-smoke-test-api-37.0 --dir smoke-report
retrace smoke-report/build/tasks/_app_codeAndroidSmoke/mapping.txt smoke-report/report.md
```

The artifact also has the device's log (`logcat.txt`) and the walk's (`walk.log`): the output of Gradle or of `./kotlin
test`. With `kotlin-smoke.yml`, these failures need a closer look:

- **`The walk failed: it ran out of time`**: the walk took over 20 minutes. Below `Its last test lines on the device:`
  is where it stopped. After `started: opensHome(...)`, it hung in the test `opensHome`, or that test takes too long.
- **`The walk failed: <application-id> never started`**: the output of `./kotlin test` below it has the cause. `No test
  ran` means that the walk's module has no test, or that all of them were skipped. Without an error there, check
  `application-id`.
- **The step `Build the app and its walk` failed**: no emulator started, so there is no summary and no artifact. The
  step's log has the cause.

Under `Suspect commits`, the summary lists every commit since the channel's last published build, those whose own canary
was replaced included. If that build passed the walk, one of them broke the app or the walk. `None` means that build has
the same commits: look for a cause outside the code. If the channel has no tag, as before its first publish, the summary
names only the tested commit.

### Shared test inputs

`kotlin-nightly.yml` has [inputs of its own](#a-nightly-with-the-kotlin-toolchain). What this section says about API
levels, the time limit and the device's last test lines holds for it too.

`nightly.yml` takes these inputs, and so does `release.yml`, in a repo that releases from
[a tag pushed by hand](#pushing-a-tag-by-hand). Pass the same ones to both. The release checks the nightly's
result, not which checks you enabled. If you have no device tests, drop `device-test-task` and `device-api-levels` from both
examples. For a JVM-only build, set `lint-task: ''` under `with:`. If your build has no `heavyTest` task,
set `heavy-test-task` to the name of the Gradle task that runs your heavy tests. If no module applies
`conventions.detekt`, set `detekt-task: ''`: without the plugin there is no `detektNonDebug` task and the job fails.
If no module applies `conventions.test-tiers`, there is no `fastCheck` task and the job fails too: set `fast-check-task`
to the Gradle task that runs your fast tests, or to `''`. Every other repo keeps the default.

| Input | Default | Meaning |
| --- | --- | --- |
| `fast-check-task` | `fastCheck` | Gradle task for the check that pull requests run. Every failed test counts, also one with [an open `flaky-test` issue](#flaky-tests). An empty string skips it, and a failing fast test then stops neither the nightly nor the release. `release.yml` also skips it when `heavy-test-task` and `lint-task` are both empty. |
| `heavy-test-task` | `heavyTest` | Gradle task for the heavy tests. An empty string skips them. |
| `lint-task` | `lint` | Android Lint task. An empty string skips Lint. |
| `detekt-task` | `detektNonDebug` | Gradle task for typed detekt on [the variants `check` leaves out](quality.md#which-tasks-run-where). An empty string skips detekt. `release.yml` also skips it when `heavy-test-task` and `lint-task` are both empty. |
| `device-test-task` | empty | Gradle task for instrumented tests. Leave empty to start no emulator. |
| `device-api-levels` | empty | Required with `device-test-task`. Pass a JSON array as a string, using the SDK's API level names. |
| `java-version` | `25` | Temurin JDK for the build |
| `working-directory` | `.` | Gradle build directory relative to the repository root |

Use `connectedDebugAndroidTest` for an Android app's debug variant. To test both the app and a KMP library,
register a task in your root build that depends on the app and library device test tasks by their full project
paths. Pass its name as `device-test-task`: the workflow passes one argument to Gradle,
so a space-separated list won't work.

Run `android sdk list --all --platform=linux_x86_64`. For each of `minSdk` and `compileSdk`, find the matching
`system-images/android-<level>/google_apis/x86_64`. For a whole number, use the bare level if listed (26 or
36), otherwise use the listed `.0` image (37.0 for 37). For a minor version, use its exact image if listed,
otherwise the `.0` image of the same major version (37.0 for 37.1).
Copy `<level>` into the JSON array, quoting dotted levels to preserve the minor version: `[26, "37.0"]`.

Each API level runs in a separate job with a 30-minute limit. The emulator cold-boots even on a cache hit.

#### The time limit of a device test run

A device test run that is still going 27 minutes after its job started is ended, and the job fails with
`The device tests were ended at their time limit.` The setup, the emulator's boot and the build count towards the 27
minutes. No input changes the limit. The other 3 minutes are for the list of failed tests and the device's last test
lines. A run that was ended may have left no report, so
[`No test report of this run was found`](#when-the-reports-fail-a-device-test-job) can stand below the error. The time
limit is then its cause.

Compare the time of [the device's last test line](#the-devices-last-test-lines) with the time of the error:

- **Tests were still starting and finishing**: the job has more tests than fit in its time.
- **Minutes lie between them**: the run probably hung after that line. After `started`, it can also be one long test.
  After `run finished`, Gradle may have been building the next module: look at its output above the error.
- **There is no test line**: the setup, the boot or the build probably used up the time. The times in the log show
  which of them took long.

The 27 minutes count from the time at which the runner created the file with the run's event. If the runner's disk
doesn't record that time, the job fails before the emulator starts, with
`The runner's disk gives no creation time for the event file, so the start of the job is unknown.` The errors about
missing reports and `None were read.` then only follow from it. Your build is not the cause, and no input changes this.
Choose **Re-run failed jobs** to get another runner. If the error comes back, the runner image doesn't record the time,
and `.github/release-gating/device-tests/action.yml` in this repository needs another way to read the job's start.

#### The device's last test lines

When the device tests fail, for whatever reason, the job's log shows up to 60 lines from the device under
`The device's last test lines:`. This is a run in which the process of `secondTest` ended before the test started, here
without the times and process ids:

```text
The device's last test lines:
AndroidTestOrchestrator: AndroidTestOrchestrator has connected to the orchestration service
TestRunner: run started: 2 tests
TestRunner: started: firstTest(com.example.CartTest)
TestRunner: finished: firstTest(com.example.CartTest)
TestRunner: started: secondTest(com.example.CartTest)
TestRunner: finished: secondTest(com.example.CartTest)
TestRunner: run finished: 2 tests, 0 failed, 0 ignored
TestRunner: run started: 1 tests
TestRunner: started: firstTest(com.example.CartTest)
TestRunner: finished: firstTest(com.example.CartTest)
TestRunner: run finished: 1 tests, 0 failed, 0 ignored
TestRunner: run started: 1 tests
```

- **The first run is only a list** when the orchestrator runs the tests. It logs `started` and `finished` for every
  test, but none of them runs. Each test then has a run of its own, `run started: 1 tests`.
- **The last line shows where the run stopped:**
  - `run started: 1 tests`: before the test, for example in `@BeforeClass`.
  - `started`: in that test.
  - `finished`: after that test, for example in `@AfterClass`.
  - `run finished`: between two tests, or after all of them.
  - A line of a crash: at that crash. The line before the crash shows where that was, as in this list. If no
    `run started` stands before it, the app crashed as it started.
- **The last crash is kept** even if many tests ran after it: `FATAL EXCEPTION` with the exception types and the first
  lines of each stack trace, or `Fatal signal` for native code. The messages of exceptions are left out.
- **`None were read.`** means that the job read no such line from the device. Either the run stopped before the emulator
  was up or before a test run started, or `adb` could not read the device's log. If `adb` printed errors, the first few
  stand below.

### Prerelease version and publication

`prerelease-version.yml` takes no inputs. Its `version` output is `<base>+<commit count>.<short sha>`.

- The base is the highest stable tag (`X.Y.Z` or `vX.Y.Z`) reachable from the build commit, without the `v`.
  Five commits after `v102.11.0`, for example, you get `102.11.0+5.abc1234`.
- Without a reachable stable tag, the base is `100.0.0` and the count includes every commit from the start
  through the build commit. For a history of three commits, you get `100.0.0+3.abc1234`.

`android-apk.yml` builds [the APK](#signed-apk) with this output, `desktop-installers.yml`
[the desktop installers](#desktop-installers) and `docker-images.yml` [the Docker images](#docker-images). To ship other
binaries, add a build job that embeds it and uploads artifacts, then add the job to the `needs` of `publish`. Files that
are in the repository [need no job](#attaching-files).

`publish-prerelease.yml` has no outputs. It moves the channel tag to `github.sha` and replaces that channel's GitHub
prerelease. The title is only the channel and the version without the commit: `Canary 102.11.0+5`,
`Nightly 102.11.0+5`. The notes link to the build and list the changes since the previous publish on that channel
and since the last stable tag. Without a reachable stable tag, git-cliff reads the entire history through the build
commit for the second section. The caller's git-cliff configuration controls which commits appear in each section.

The workflow leaves the channel as it is when [a workflow change overtakes the
run](#when-a-workflow-change-overtakes-a-run), when [the channel is on a newer
commit](#when-the-channel-is-on-a-newer-commit), and when a file in `required-assets` is missing. Of the three, only a
missing required file fails the `publish` job, with `Required file missing:` and the name, once for each file. When the
channel is on a newer commit, a nightly's [`npm` job](#the-nightly-of-a-package) or the
[`image-tags` job](#when-an-image-run-fails) can still fail the run.

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `canary` or `nightly` |
| `built-version` | empty | Refuse to publish if the computed version does not match the build |
| `assets-artifact` | empty | A pattern of artifact names from this run. Every file is attached, with [their checksums](#checksums-and-file-names). `#` in a path, control characters in a filename or [one name with different content](#checksums-and-file-names) stop publication. Use stable file names such as `Example-canary.zip` so download links survive updates. Each asset's label carries the full commit SHA. |
| `required-assets` | empty | The file names the prerelease must have, one per line, whether the files come from `assets-artifact` or `repo-files`. A name here attaches nothing by itself, and files from those two inputs are attached without one too. Write each name [as it is attached](#checksums-and-file-names): `env.example` for `.env.example` from `repo-files`, `My.App.dmg` for `My App.dmg`. |
| `repo-files` | empty | Paths of files in the run's commit to attach, from the repository root, one per line ([the rules](#attaching-files)) |
| `extra-notes` | empty | The path of a Markdown file relative to its artifact root, appended to the notes and attached. Needs `assets-artifact`: the file must come from an artifact, even if it is committed. |
| `app-name` | empty | Ignored. It is accepted so that a call written for `release-workflows` runs. |

### When the channel is on a newer commit

While the default branch has the channel's commit, the channel doesn't move back to an older one. If you rerun an old
canary or nightly after a newer one was published, the run publishes nothing and ends green, unless it has
[an `npm` job](#the-nightly-of-a-package) or [an `image-tags` job](#when-an-image-run-fails), which can fail. The
`publish` job passes either way and says so in a notice and in the run's summary:

```
No canary published from <commit>: the canary channel stays on the newer commit <commit>.
```

Publishing the channel's own commit again works. So does an older commit if the default branch doesn't have the
channel's commit, for example after a force push.

### When a workflow change overtakes a run

If the files under `.github/workflows` on the default branch change while a canary or nightly runs, that run publishes
nothing and leaves the channel as it is, except possibly after
[a change in the last seconds](#a-workflow-change-in-the-last-seconds). Other commits on the default branch don't stop
a run, unless [the channel is already on one of them](#when-the-channel-is-on-a-newer-commit).

The run still ends green, its `publish` job included, so green alone doesn't mean published. A run that was overtaken
says so in a notice that starts with `No canary published from` or `No nightly published from` and names its own commit
and the newer one. The notice also says that the channel's release is unchanged, or that the channel has no release. You
find it in:

- the annotations on the run's page
- the run's summary, below the release notes
- the log of the `publish` job, in the step `Move the canary tag and replace its prerelease` (`nightly` for a nightly)

The reason is a limit of GitHub's: the run's `GITHUB_TOKEN` can't create a release of a commit that adds or modifies a
file under `.github/workflows` relative to the default branch
([GitHub's docs](https://docs.github.com/en/rest/releases/releases#create-a-release)). The `publish` job is stricter: it
stops on any difference in that directory, even if the default branch only gained a file.

Rerunning the run doesn't help: it compares the same commit again and publishes nothing. The newer commit's run
publishes instead. For a canary, the push that changed the workflows starts it. For a nightly, it is the next scheduled
run, or one you start by hand.

#### A workflow change in the last seconds

The `publish` job compares the workflow files before it creates the release and again after it uploads the files. Then
it takes down the channel's old release and tag and publishes the new release. If the workflows change in those seconds,
GitHub can refuse the new release, and the run fails. The job then tries to restore the old release and tag, which
GitHub may refuse too. In that case the channel has no release and no tag, and the log says
`the canary channel lost its release; the next canary run publishes a new one` (`nightly` for a nightly).

The old release stays as a draft. Nobody needs to delete it: the next publish on the channel does.

The channel's next run tries the restore again. If GitHub refuses it because of the workflow files, the run goes on
without it and publishes its own build, unless a workflow change overtakes this run too. The notes still list the
changes since the lost release. The refused restore is expected in the log of a green run: the step
`Recover and read the previous canary release` shows the failed call, then a line that starts with
`The canary channel has no release: GitHub refuses to restore the release of`.

If the last step, making the uploaded release public, fails, the job tries the restore once more. When GitHub accepts it
this time, the run still fails, but the channel has its old release and tag again, and nobody needs to do anything. The
log says
`nothing published, but the canary channel has its lost release of <commit> back; the next canary run replaces it`.

If the restore fails for any other reason, such as a rate limit or a server error, the run fails and its log names the
call.

### When GitHub has no runner

When GitHub finds no runner for a build job, it cancels the job with the message
`The job was not acquired by Runner of type hosted even after multiple attempts`, and `publish` is skipped.
`retry-unacquired-jobs.yml` reruns such a run's failed jobs and the jobs that depend on them. It takes no inputs.

GitHub gives up on a job after about 15 minutes. The retry starts it again right away, up to 48 attempts in all, so a
job waits about 12 hours for a runner. GitHub itself allows
[50 reruns of a run](https://docs.github.com/en/actions/reference/limits).

A run can't rerun its own jobs before it ends, so call it from a workflow of its own. Add this as a new file on the
default branch, for example `.github/workflows/retry.yml`, beside your canary, nightly and promotion workflows. GitHub
starts a `workflow_run` workflow only from the default branch.

```yaml
name: Retry unacquired jobs
on:
  workflow_run:
    workflows: [Canary, Nightly, Promote a nightly]
    types: [completed]
permissions: {}
jobs:
  retry:
    permissions:
      actions: write
      checks: read
    uses: dev-marzahn/conventions/.github/workflows/retry-unacquired-jobs.yml@X.Y.Z
```

The names under `workflows:` must match the `name:` of your canary, nightly and promotion workflows exactly. A run of a
workflow with any other name does not start the retry.

It reruns a finished run only when every job that failed or was cancelled never got a runner. It leaves the run
alone when:

- another job failed in its own steps, such as a build or signing error
- a person or a newer push cancelled a job
- the 48 attempts are used up, counting any you started by hand
- someone has already started the failed jobs again
- a newer run of the same workflow exists on the same branch, whatever its state

The retry job's log and summary say whether it reran the run, or why not. If a GitHub API call fails, the retry job
fails without rerunning anything, and its log names the call.

## Attaching files

To attach files that are committed in the repository to a canary, a nightly or a release, list them in `repo-files`. It is
an input of `publish-prerelease.yml`, `publish-promotion.yml` and `release.yml`, and needs no job or artifact:

```yaml
      repo-files: |
        compose.yml
        compose.vpn.yml
        compose.vpn.merged.yml
        .env.example
```

Write one path per line, from the repository root. Folders and patterns such as `*.yml` don't work. The files come from
the commit that is published, exactly as committed:

| Workflow | Takes the files from |
| --- | --- |
| `publish-prerelease.yml` | The commit the canary or nightly runs on |
| `publish-promotion.yml` | The nightly's commit, [not the default branch](#promoting-files-from-the-repository) |
| `release.yml` | The tagged commit |

Each file keeps its name without the folders and without a leading dot: `.env.example` is attached as `env.example`.
A name that has a space or another special character, or that still starts or ends with a dot, is changed to
[the one GitHub keeps](#checksums-and-file-names). The release's `SHA256SUMS` lists these files too.

Nothing is published when:

- a path is not a regular file in that commit, such as a missing file, a folder or a symbolic link. The error names every
  such path.
- two files would have [the same name and different content](#checksums-and-file-names), whether they are listed or come
  from an artifact. `.env.example` and `env.example` count as the same name.
- a file name has a `#` or a control character. For a file from an artifact, a `#` in the artifact's name or in a folder
  inside it counts too.

A canary or nightly then keeps its last release, and a promotion creates no tag. A tag you pushed by hand stays, without
a release.

### Files that a build makes

A file that is not in the repository needs a job that builds it and uploads it as an artifact: `android-apk.yml` for
[an APK](#signed-apk), `desktop-installers.yml` for [desktop installers](#desktop-installers), a job of your own for
anything else. If the build of your installers makes the file too, such as the source archive of a bundled library, name
it in [`extra-files`](#extra-files-with-the-installers) instead of adding a job.

Name the artifact in `assets-artifact`. One call can take both kinds of file: this `publish` job of
[the canary](#canary-and-nightly) attaches the listed files beside the APK from the job `apk`.

```yaml
  publish:
    needs: [version, apk, smoke]
    if: needs.apk.outputs.built == 'true'
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      built-version: ${{ needs.version.outputs.version }}
      assets-artifact: android-apk
      required-assets: example-canary.apk
      repo-files: |
        compose.yml
        compose.vpn.yml
        compose.vpn.merged.yml
        .env.example
```

If your workflow has a `publish` job already, add only the lines it lacks, and keep the other jobs in its `needs`.

### Replacing your own upload job

If a job of yours uploads committed files so that a publish can attach them:

1. Bring [every pin of this repo](../README.md#pinning-a-release) to one release that has `repo-files`.
2. List the files in `repo-files` of the job that publishes, except a file that `extra-notes` names.
3. Go through the steps of the upload job. If `extra-notes` names a committed file, keep the steps that copy and upload
   that file, and take only the other committed files out of them:

   | Step | What to do |
   | --- | --- |
   | Copies committed files into a folder, or renames `.env.example` to `env.example` | Delete it |
   | Checks that the files exist | Delete it: the publish stops on a missing file |
   | Uploads committed files | Delete it. If it also uploads built files, take only the committed ones out of its `path`. |
   | Uploads the file that `extra-notes` names | Keep it, and keep `assets-artifact`. With fewer paths in the upload, the artifact can get another root folder: `extra-notes` must be the file's path from that root. |
   | Builds a file, changes a committed one or gives it another name, and uploads the result | Keep it, and leave that file out of `repo-files` |
   | Runs the repo's check before a release | Move it to [`command-check.yml`](#without-gradle) |
   | Checks out the repository or sets up tools | Delete it if no step that is left needs it |

4. If no step is left, delete the job and take it out of every `needs`. Delete `assets-artifact` too if no other job
   uploads an artifact for it: a pattern that finds no files stops the publish.

## Docker images

An app publishes its Docker images with three workflows:

1. `docker-images.yml` builds the images of a canary or nightly for linux/amd64 and linux/arm64, checks them and pushes
   them to GitHub's registry as `ghcr.io/<owner>/<name>`, without a tag.
2. `promote-docker-images.yml` puts a release's version on the images of [the nightly it promotes](#promoting-an-image).
   It builds nothing.
3. `tag-docker-images.yml` moves the tags, once the prerelease or the release is public.

| Channel | Tags |
| --- | --- |
| Canary | `canary` |
| Nightly | `nightly` |
| Release `102.12.0` | `102.12.0`, and `102.12`, `102` and `latest` where no higher release has them |

### What an image has to do

**Read its version and channel when it runs**, from two environment variables with the same names in every app:

| | `APP_VERSION` | `APP_CHANNEL` |
| --- | --- | --- |
| Canary | `102.11.0+5.abc1234` | `canary` |
| Nightly | `102.11.0+5.abc1234` | `nightly` |
| Release | `102.12.0` | `release` |

The workflows set them on the finished image, over any value from the Dockerfile or the base image. The build itself
can't read them. A version or a feature flag that the build compiles in stays the nightly's in the release, so decide
both at run time. An image that you build yourself has neither variable: give the app a default.

**Build from a clean checkout, with nothing outside its Dockerfile.** The workflow checks out the run's commit, without
its history, tags or submodules, and builds the Dockerfile. You can't run a step before that. If the image needs a
compiled app or package, compile it in a stage of the Dockerfile.

**Answer its health address on its own**, if [the images list](#the-images-list) gives it one. The workflow starts the
image on both platforms with no variables, volumes or other containers, and waits up to 90 seconds for a 2xx status. A
redirect doesn't count. If the image can't start alone, for example without a database, leave out `port` and
`health-path` and check it in [a test of your own](#testing-the-images-before-the-publish).

### A canary with images

This canary publishes two images. `example-web` has a health address and takes a build secret, and `example-worker` has
neither. The example starts by hand only: take `on` from [a canary without Gradle](#a-canary-without-gradle).

```yaml
name: Canary
run-name: Canary of ${{ github.sha }}
on:
  workflow_dispatch:
concurrency:
  group: canary
  cancel-in-progress: false
permissions: {}
jobs:
  version:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  images:
    needs: version
    permissions:
      contents: read
      packages: write
    uses: dev-marzahn/conventions/.github/workflows/docker-images.yml@X.Y.Z
    with:
      version: ${{ needs.version.outputs.version }}
      channel: canary
      images: |
        [
          {
            "name": "example-web",
            "dockerfile": "docker/web/Dockerfile",
            "port": 8080,
            "health-path": "/health",
            "build-secret-id": "catalog_token"
          },
          {
            "name": "example-worker",
            "dockerfile": "docker/worker/Dockerfile"
          }
        ]
    secrets:
      build-secret: ${{ secrets.CATALOG_TOKEN }}
  publish:
    needs: [version, images]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      built-version: ${{ needs.version.outputs.version }}
  image-tags:
    needs: publish
    permissions:
      contents: read
      packages: write
    uses: dev-marzahn/conventions/.github/workflows/tag-docker-images.yml@X.Y.Z
    with:
      channel: canary
```

If you have a canary already:

1. Add the job `version` if the canary has none. [A canary without Gradle](#a-canary-without-gradle) has none.
2. Add the jobs `images` and `image-tags`.
3. Add `version` and `images` to the `needs` of `publish`, and `built-version` to its `with:`, as above.

If no image takes a secret, leave out `secrets` and `build-secret-id`.

### A nightly with images

The nightly has one more job, `test-images`, which [tests the images](#testing-the-images-before-the-publish) before
they are published. It fits images with a command `report-version` that prints `$APP_VERSION $APP_CHANNEL`. The example
starts by hand and runs no other tests: take `on`, the `tests` job and the `version` job from
[a nightly without Gradle](#a-nightly-without-gradle).

```yaml
name: Nightly
run-name: Nightly of ${{ github.sha }}
on:
  workflow_dispatch:
concurrency:
  group: nightly
  cancel-in-progress: false
permissions: {}
jobs:
  version:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  images:
    needs: version
    permissions:
      contents: read
      packages: write
    uses: dev-marzahn/conventions/.github/workflows/docker-images.yml@X.Y.Z
    with:
      version: ${{ needs.version.outputs.version }}
      channel: nightly
      images: |
        [
          {
            "name": "example-web",
            "dockerfile": "docker/web/Dockerfile",
            "port": 8080,
            "health-path": "/health",
            "build-secret-id": "catalog_token"
          },
          {
            "name": "example-worker",
            "dockerfile": "docker/worker/Dockerfile"
          }
        ]
    secrets:
      build-secret: ${{ secrets.CATALOG_TOKEN }}
  test-images:
    needs: [version, images]
    runs-on: ubuntu-latest
    timeout-minutes: 5
    permissions:
      packages: read
    env:
      IMAGES: ${{ needs.images.outputs.images }}
      EXPECTED: ${{ needs.version.outputs.version }} nightly
    steps:
      - name: Log in to GHCR
        env:
          GH_TOKEN: ${{ github.token }}
        run: docker login ghcr.io --username "$GITHUB_ACTOR" --password-stdin <<<"$GH_TOKEN"
      - name: Check the version each image reports
        run: |
          jq --raw-output '.[] | "\(.image)@\(.digest)"' <<<"$IMAGES" >"$RUNNER_TEMP/images"
          while read -r image; do
            reported=$(docker run --rm "$image" report-version)
            echo "$image reports: $reported"
            [ "$reported" = "$EXPECTED" ] || { echo "::error::$image must report '$EXPECTED'"; exit 1; }
          done <"$RUNNER_TEMP/images"
  publish:
    needs: [version, test-images]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
  image-tags:
    needs: publish
    permissions:
      contents: read
      packages: write
    uses: dev-marzahn/conventions/.github/workflows/tag-docker-images.yml@X.Y.Z
    with:
      channel: nightly
```

To release such a nightly, [promote it](#promoting-an-image).

### Testing the images before the publish

A test that needs the images, such as an upgrade test of the whole stack, goes between the build and the publish. Give
its job `needs: images`, and add the job to the `needs` of `publish`, as `test-images` in the nightly above. If it
fails, nothing is published and no tag moves.

The images have no tag yet, so take their digests from the output `images`, which has the image, tag suffix and digest
of each:

```json
[{"image": "ghcr.io/example/example-web", "tag-suffix": "", "digest": "sha256:<digest>"}]
```

The job needs `packages: read` and a login to pull them. A promotion needs no such job, because the nightly tested the
same images.

### Inputs and outputs

`docker-images.yml`:

| Input | Default | Meaning |
| --- | --- | --- |
| `images` | required | The images to build, as [a JSON list](#the-images-list) |
| `version` | required | The `version` output of `prerelease-version.yml` |
| `channel` | required | `canary` or `nightly` |

| Secret | Default | Meaning |
| --- | --- | --- |
| `build-secret` | none | [A long random token](#a-build-secret) for the build of each image that names a `build-secret-id` |

`promote-docker-images.yml` takes no secret:

| Input | Default | Meaning |
| --- | --- | --- |
| `nightly-run-id` | required | The `nightly-run-id` output of `promote-nightly.yml` |
| `commit` | required | The `commit` output of `promote-nightly.yml` |
| `version` | required | The `version` output of `promote-nightly.yml` |

Both have the output `images`, a JSON list with the `image`, `tag-suffix` and `digest` of each image. They also keep it
in the run's artifact `docker-images`, where the promotion and the tagging read it. Build all images in one call: a
second call in the same run replaces that artifact.

`tag-docker-images.yml` takes no secret and has no outputs:

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `canary`, `nightly` or `release` |
| `version` | empty | For a release, and only there: the `version` output of `promote-nightly.yml` |
| `commit` | empty | For a release, and only there: the `commit` output of `promote-nightly.yml` |

#### The images list

| Key | Default | Meaning |
| --- | --- | --- |
| `name` | required | The package's name on GHCR: `example-web` becomes `ghcr.io/<owner>/example-web`. Lowercase letters and digits, with dots, underscores or dashes between them. |
| `context` | `.` | The directory the build reads its files from, from the repository root |
| `dockerfile` | `Dockerfile` in `context` | The Dockerfile's path, from the repository root |
| `target` | the last stage | The Dockerfile's stage to build |
| `build-args` | none | An object of build arguments, with texts as values: `"1"`, not `1` |
| `port` | none | The port of the health address. Set it together with `health-path`. |
| `health-path` | none | The path that must answer with a 2xx status, such as `/health` |
| `tag-suffix` | none | A dash and up to 60 letters, digits, dots, underscores or dashes, added to each tag: `-runtime` makes `nightly-runtime`, `102.12.0-runtime` and `latest-runtime`. Two images can share a `name` if their suffixes differ. |
| `build-secret-id` | none | The id under which the Dockerfile mounts [the build secret](#a-build-secret) |

### A build secret

The images of a run can take one secret between them. Pass it as `build-secret` and name its id in the
`build-secret-id` of each image that needs it. Other images don't get it. In the Dockerfile, mount it in the step that
uses it, here a script `build.sh` that reads `CATALOG_TOKEN`:

```dockerfile
RUN --mount=type=secret,id=catalog_token,required=true \
    CATALOG_TOKEN="$(cat /run/secrets/catalog_token)" ./build.sh
```

- **It must be a long random token, never a password.** The build log and the name of the layer cache show part of an
  unsalted hash of it. Someone who guesses a password can check the guess against that.
- **A secret that the build writes into a file of the image is public** to everyone who can pull the image. The mount
  alone leaves nothing behind.
- **It must be a secret of the repository or the organization.** The workflow names no environment, so it can't read an
  environment's secrets.
- **Without the secret, the build goes on** with a warning. With `required=true`, as above, it fails instead.

### Who can pull an image

A package that a workflow creates
[takes the visibility of its repository](https://docs.github.com/en/packages/managing-github-packages-using-github-actions-workflows/publishing-and-installing-a-package-with-github-actions).
In a public repository, everyone can pull the images from the first push.

In a private repository, the package starts private. To make it public, an admin of the package opens its settings and
picks **Change visibility** under **Danger Zone**. That can't be undone:
[a public package can't be made private again](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility).

### When an image run fails

Until `image-tags` runs, every tag stays where it is. **Re-run failed jobs** on the run's page keeps the jobs that
passed. It uses the commit and the workflow file that the run started with, so after a fix in either, start a new run.

| What failed | What it leaves | What to do |
| --- | --- | --- |
| The job `Check the images list` | Nothing is built | The log names each mistake. Correct the list and start a new run. |
| A build or a health check | No prerelease and no moved tag. Other images may be in the registry without a tag. | The log of a failed health check has the container's own log. Correct the image and start a new run, or rerun the failed jobs if the cause was outside the image. |
| Your own test of the images | The same, with all images in the registry | The same |
| `publish` of a canary or nightly | The same, but if the job fails after it moved the prerelease, the prerelease is public | It depends on [the message](#when-the-publish-of-images-fails) |
| `image-tags` | The prerelease or release is public. The tags that had moved are put back. | Rerun the failed jobs, unless the log has [one of these messages](#when-the-image-tags-dont-move) |

For a promotion that stops, see [when a promotion is refused](#when-a-promotion-is-refused).

**Don't delete untagged images from the package** with a cleanup job. A nightly's images lose their tag to the next
nightly, and a promotion needs them. Every image also consists of one untagged image for each platform.

#### When the publish of images fails

- **`Stable version changed since the build`**: a release came out after the run worked out its version, and the images
  carry the old one. Rerunning the failed jobs fails again. Start a new run, or choose **Re-run all jobs** to build the
  same commit again. Both build the images with the right version.
- **A message about the files to attach**, such as `Required file missing:`: correct the files or the inputs and start a
  new run.
- **[The channel lost its release](#a-workflow-change-in-the-last-seconds)**: start a new run on the default branch.
- **`published channel does not match the build`**: the job moved the prerelease to this build, but GitHub's API didn't
  show it in time. Rerun the failed jobs. Until then the image tags stay where they were, and the channel's old release
  can remain as a draft. The rerun moves the tags and deletes the draft.
- **An outage of GitHub**: rerun the failed jobs.

#### When the image tags don't move

A tag that can't be put back is named in the log with `could not be put back`. That includes a tag that didn't exist
before, since there is nothing to put it back to. The rerun moves all of them to the right image.

**A nightly whose `image-tags` failed can't be promoted until its rerun is green**, although its prerelease is public.
The promotion takes only green runs and stops with [`No nightly passed on`](#when-a-promotion-is-refused).

If [a workflow change overtook the run](#when-a-workflow-change-overtakes-a-run), `image-tags` moves no tag and ends
green with a notice.

With these messages the job fails, no tag moves, and rerunning it alone doesn't help:

| Message | What to do |
| --- | --- |
| `The Git tag canary is on` (`nightly` for a nightly) | [The channel is on a newer commit](#when-the-channel-is-on-a-newer-commit), whose own run moves the tags. Nothing to do; to release, promote the newer nightly. The job fails this way unless the default branch now has other workflow files: then it ends green with a notice. |
| `is not in the registry` | Someone deleted the image after the build. Start a new run. |
| `The images of this run are`, `version must be X.Y.Z`, `commit must be a full SHA`, `version and commit belong to a release` or `channel must be` | `image-tags` got a wrong input, or another channel, version or commit than the job that made the images. Correct your workflow and start a new run. |
| `has no published GitHub release`, or `The release` with `is on` and another commit | Someone deleted the release or moved its tag, or `image-tags` ran too early because `release` isn't in its `needs`. Once the release is public and its tag is on the commit that the run released, rerun the failed jobs. If `release` is missing from the `needs`, add it for later runs. |
| `and is never moved to` | The release's full version, such as `102.12.0`, is already the tag of another image that something else pushed. If nobody needs that image, delete it from the package and rerun the failed jobs. |

If the release is already public, a new run of the promotion needs a higher version.

### The first callers

To publish images this way, Omnarr, Regent and convex-release each have to:

- add the jobs above to their canary and nightly, or for convex-release only to a nightly
- release through [the promotion](#promoting-an-image), which takes no version with a suffix
- delete their own jobs that build, publish and tag images

**Omnarr**, with `omnarr-backend`, `omnarr-worker` and `omnarr-web`:

- The web and worker images read `APP_VERSION`, and the web image `APP_CHANNEL`. The backend image takes its version from
  the build argument `OMNARR_VERSION`. Move it to convex-release 100.3.0, the first version that reads `APP_VERSION`
  when the image starts.
- Give `omnarr-backend` the `build-secret-id` `tmdb_token` and pass `TMDB_TOKEN` as `build-secret`.
- Name a version tag such as `:100` in the compose files. The release writes each image's digest into them, and a
  promotion commits nothing. `scripts/check-ports.ts` refuses an image without a digest, so change that check too.

**Regent**, with the image `regent`, port `20128` and health path `/api/health`:

- Read `APP_VERSION` and `APP_CHANNEL` when the app runs, in place of `REGENT_RELEASE_VERSION` and `REGENT_CHANNEL`.
  `next.config.mjs` compiles `APP_VERSION` into the app: take it out of `env` there.
- Build the nightly's image with `docker-images.yml`, in place of the layer that the nightly adds to the canary's image.
  Release it with `promote-docker-images.yml`, in place of the layer that the release adds to the nightly's.
- Set `FORKED_FROM_VERSION` in the image's `build-args` to the `forkedFrom.version` of `package.json`, and change both
  together. Or drop the label `dev.regent.forked-from` from the Dockerfile. Regent's `docker-image.yml` reads the
  version in a step before the build, which `docker-images.yml` can't do. Without the argument, the label says
  `decolua/9router@unknown`.
- Delete `docker-image.yml` and `docker-publish.yml`, which builds a released version's image again.

**convex-release**, with `convex-release` and `convex-release-oneshot`, each also with the `tag-suffix` `-runtime`:

- Build the package in a stage of `images/Dockerfile`. The Dockerfile copies `packages/convex-release/dist`, which the
  release workflow builds before it.
- Set the label `org.opencontainers.image.licenses` in the Dockerfile. The release workflow passes it to the build.
- Tell users that the tag `runtime` becomes `latest-runtime`.
- Change the check in `convex-release bundle` that the app and its base image have the same convex-release version. It
  reads the image's copy of `package.json`, which has the version from the repository, not the release's. The release's
  is in `CONVEX_RELEASE_IMAGE_VERSION`, which the image sets from its `APP_VERSION` when an app builds on it.
- Add a nightly. The repository has neither a canary nor a nightly, and
  [its npm package](#moving-a-library-from-its-own-release) needs a nightly too. It needs no canary.

## Release

A repo that publishes nightlies releases by [promoting one](#promoting-a-nightly): the nightly that testers ran becomes
the release, with no second test run and no commit in between. Pushing [a tag by hand](#pushing-a-tag-by-hand) is for
repos that don't promote nightlies. A repo uses one of the two.

Either way, the release [waits for a review](#the-review-before-a-release) before it is published. Set up
[the environment `release`](#setting-up-release) before the first one, or GitHub publishes it without a review.

Both ways need a `cliff.toml` at the repository root for git-cliff. If the repo publishes a canary or nightly, the file
must also set `tag_pattern`, so that only release tags match. Add this line under its `[git]`:

```toml
[git]
tag_pattern = '^v[0-9]+\.[0-9]+\.[0-9]+$'
```

Without it, git-cliff also takes the `nightly` and `canary` tags for releases: it splits the release notes at those tags
and heads the parts with their names. If the repo has release tags without a `v`, write `^v?` instead of `^v`.

### The review before a release

`publish-promotion.yml` and `release.yml` publish from the job `Publish the release`, which runs in the environment
`release`. GitHub holds that job until a [required reviewer](#setting-up-release) of the environment approves it. Before
the approval there is no GitHub release, no attestation, no image tag and nothing on npm. A promotion hasn't created its
tag either. The release's images are already in the registry, but only under their digests.

When GitHub asks for the review of `Publish the release`, these have passed:

- **In a promotion**, the check of the version and the nightly, and every job that `release` needs, such as the build of
  the APK, the images or the npm package.
- **For a pushed tag**, the check of its version and that it is on the default branch, the nightly or the tests that
  stand in for it, and every job that `release` needs.
- **In both**, the job `Prepare the release`, which checks the release's files and writes its notes. The release gets
  exactly these files and notes.

To review a release, open its run, which GitHub shows as waiting:

1. Read the notes in the run's summary, under `Prepare the release`. If a warning above them says that they list no
   commit, see [what to do](#when-the-notes-list-no-commit). The files are among the run's artifacts.
2. Choose **Review deployments** and select `release`.
3. Choose **Approve and deploy** to publish the release, or **Reject** to stop it.

A promotion asks for one review. Two cases ask for another:

- A release from a pushed tag [with a signed APK](#with-gradle) asks before it signs and again before it publishes. At
  the review before signing, `release.yml` hasn't started: check yourself that the version is `100.0.0` or higher and
  that the tag is on the default branch.
- A rerun of `Publish the release` asks again, even if you approved the job before.

While a promotion waits, the `concurrency` in the examples holds back the next one. Approve or reject the first to let
the next one start.

#### When the notes list no commit

For a promotion and for a pushed tag, the summary can show this above the notes:

> **Warning:** the release notes list no commit. If this release changes something users notice, approve it, then add the
> change to the notes of the GitHub release.

It means that `cliff.toml` skips every commit since the last release: a setting under its `[git]` or its template leaves
them all out. A skipped commit can still change something users notice, such as a commit squashed as `ci:` with a
`feat:` in its body when `cliff.toml` skips the type `ci`.

Look through the commits since the last release:

- **If users won't notice a change**, approve the release.
- **If they will**, approve it too. Once it is published, edit the GitHub release and add the change to its notes.
  [GitHub allows that](https://docs.github.com/en/code-security/concepts/supply-chain-security/immutable-releases) for
  an immutable release too.

Rejecting the release doesn't help. The notes come from its commits, so releasing the same commit again gives the same
notes.

#### When a release is rejected or expires

A rejected review fails the run with `The deployment was rejected or didn't satisfy other protection rules.` A review
that nobody answers [expires after 30 days](https://docs.github.com/en/actions/reference/limits). Either way nothing is
published, and the jobs that need `release`, such as `image-tags` and `npm`, don't run.

To publish the same release after a rejection, open the run and choose **Re-run failed jobs**. GitHub asks for a new
review. It allows this only
[for 30 days after the run started](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs),
so after an expired review, or to release something else, start again:

- **A promotion**: [start a new one](#promoting-a-nightly). The version is still free. To release the same nightly, name
  its commit, since an empty `nightly` takes the current one.
- **A pushed tag**: the tag is still there. Delete it even if you choose another version next: the notes of a later
  release start at the last tag, so no release would list the commits before it. Then tag the commit to release:

  ```sh
  git push origin :refs/tags/v102.12.0
  git tag --force v102.12.0 <commit>
  git push origin v102.12.0
  ```

### Promoting a nightly

**To release a nightly**, open the repo's **Actions** tab, pick the promotion workflow and choose **Run workflow**. Leave
the branch on the default branch and fill in:

- **The version**, such as `102.12.0`. It must be `100.0.0` or higher, since releases are numbered
  `{EPOCH * 100 + MAJOR}.MINOR.PATCH`: major version 2 in epoch 1 is `102`. An app's first release is `100.0.0`. Each
  later one must be higher than the last stable release in the nightly's history.
- **The nightly**, as its commit SHA, in full or at least its first 7 digits. The notes of the nightly's prerelease start
  with it. Empty takes the current nightly, which may be newer than the one your testers ran.

Or start it from a checkout, here for a workflow file named `promote.yml`:

```sh
gh workflow run promote.yml -f version=102.12.0 -f nightly=<commit>
```

You can promote a nightly that tests with `nightly.yml`, with
[`kotlin-nightly.yml`](#a-nightly-with-the-kotlin-toolchain) or with
[`command-nightly.yml`](#a-nightly-without-gradle). Each must publish through `publish-prerelease.yml`: the promotion
looks for that job in a green run of your nightly workflow, and refuses a commit without one.

An older nightly works too. This lists the commits of the 20 newest green nightly runs on the default branch (replace
`main` if yours has another name). For older ones, add `--limit` with a higher number:

```sh
gh run list --workflow nightly.yml --branch main --status success --json createdAt,headSha \
  --jq '.[] | "\(.createdAt) \(.headSha)"'
```

The promotion then does this, while the default branch keeps merging:

1. `promote-nightly.yml` checks the version and that a nightly passed on the commit. It publishes nothing.
2. `promote-docker-images.yml` makes [the release's images](#promoting-an-image) from the nightly's, `android-apk.yml`
   or `kotlin-android-apk.yml` builds [its APK](#promoting-a-signed-app), `desktop-installers.yml` builds
   [its installers](#installers-in-a-release), `npm-package.yml` packs [its npm package](#the-release-of-a-package), or
   a job of your own builds other files. Files that are in the repository
   [need no such job](#promoting-files-from-the-repository).
3. `publish-promotion.yml` checks the files and writes the notes, which list the commits between the last stable tag and
   the nightly, except those that `cliff.toml` skips. If it skips them all, the run's summary
   [shows a warning](#when-the-notes-list-no-commit). Then the workflow
   [waits for a review](#the-review-before-a-release). Once approved, it [attests the files](#checking-a-releases-files),
   tags the nightly's commit `v102.12.0` and publishes the GitHub release, titled `102.12.0`.
4. For images, `tag-docker-images.yml` moves [their tags](#docker-images). For an npm package, `npm-publish.yml` stages it
   on npm, where [a maintainer approves it](#approving-a-release-on-npm).

The version comes from the tag, so no bump commit goes in before a release, and the promotion commits nothing. If the
repo keeps a version in `package.json` or a `CHANGELOG.md`, update it in an ordinary pull request after the release.

#### Promotion inputs and outputs

`promote-nightly.yml`:

| Input | Default | Meaning |
| --- | --- | --- |
| `version` | required | The version of the release, `X.Y.Z`. A leading `v` is accepted. |
| `nightly` | empty | The commit of the nightly, 7 to 40 lowercase hex digits. Empty takes the commit of the current nightly prerelease. |
| `nightly-workflow` | `nightly.yml` | The file name of your nightly workflow. It must have a green run on the commit, scheduled or started by hand, whose `publish-prerelease.yml` job passed. |

| Output | Meaning |
| --- | --- |
| `commit` | The full SHA of the commit to release |
| `version` | The version, without a `v` |
| `tag` | The release's tag, `vX.Y.Z` |
| `nightly-run-id` | The id of the nightly run that passed on the commit |

`publish-promotion.yml` has no outputs:

| Input | Default | Meaning |
| --- | --- | --- |
| `commit` | required | The `commit` output of `promote-nightly.yml` |
| `version` | required | The `version` output of `promote-nightly.yml` |
| `assets-artifact` | empty | A pattern of artifact names from this run. The release attaches every file in them and [their checksums](#checksums-and-file-names), each with an [attestation](#checking-a-releases-files). No files, [one name with different content](#checksums-and-file-names), `#` in a path or control characters in a filename stop the release before the review. Empty takes no artifact. |
| `repo-files` | empty | Paths of files in the nightly's commit to attach, from the repository root, one per line ([the rules](#attaching-files)). Each gets a checksum and an attestation too. |
| `dry-run` | `false` | Set to `true` to write the notes and check the files without a review, an attestation, a tag or a release |

Grant the job that calls `publish-promotion.yml` all three permissions, even if it attaches no files:

- `contents: write` creates the tag and the release.
- `id-token: write` and `attestations: write` sign and store the attestations.

If any of the three is missing, GitHub doesn't start the run.

GitHub marks the release as the latest only if no published stable release has a higher version.

#### Promoting files from the repository

A release whose files are all in the repository needs no job of your own:

```yaml
name: Promote a nightly
run-name: Release ${{ inputs.version }}
on:
  workflow_dispatch:
    inputs:
      version:
        description: The version of the release, X.Y.Z
        type: string
        required: true
      nightly:
        description: The commit of the nightly; empty takes the current nightly
        type: string
        default: ''
concurrency:
  group: promote
  cancel-in-progress: false
permissions: {}
jobs:
  check:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/promote-nightly.yml@X.Y.Z
    with:
      version: ${{ inputs.version }}
      nightly: ${{ inputs.nightly }}
  release:
    needs: check
    permissions:
      contents: write
      id-token: write
      attestations: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
      repo-files: |
        compose.yml
        compose.vpn.yml
        compose.vpn.merged.yml
        .env.example
```

If you promote [an image](#promoting-an-image), [a signed app](#promoting-a-signed-app),
[desktop installers](#installers-in-a-release) or [an npm package](#the-release-of-a-package) too, start from that
example and add only `repo-files` to the `with:` of its `release` job.

The release gets the files as they were in the nightly's commit, even if the default branch has changed or deleted them
since. The list of paths comes from the promotion workflow on the default branch. If it names a file that the nightly's
commit doesn't have, the promotion stops before the review.

#### Promoting an image

The release is the nightly's own images, with the same layers and the release's version and channel set on them. Nothing
is built again, so the app has to [read both when it runs](#what-an-image-has-to-do). The nightly must have built the
images with [`docker-images.yml`](#a-nightly-with-images).

```yaml
name: Promote a nightly
run-name: Release ${{ inputs.version }}
on:
  workflow_dispatch:
    inputs:
      version:
        description: The version of the release, X.Y.Z
        type: string
        required: true
      nightly:
        description: The commit of the nightly; empty takes the current nightly
        type: string
        default: ''
concurrency:
  group: promote
  cancel-in-progress: false
permissions: {}
jobs:
  check:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/promote-nightly.yml@X.Y.Z
    with:
      version: ${{ inputs.version }}
      nightly: ${{ inputs.nightly }}
  images:
    needs: check
    permissions:
      actions: read
      contents: read
      packages: write
    uses: dev-marzahn/conventions/.github/workflows/promote-docker-images.yml@X.Y.Z
    with:
      nightly-run-id: ${{ needs.check.outputs.nightly-run-id }}
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
  release:
    needs: [check, images]
    permissions:
      contents: write
      id-token: write
      attestations: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
  image-tags:
    needs: [check, release]
    permissions:
      contents: read
      packages: write
    uses: dev-marzahn/conventions/.github/workflows/tag-docker-images.yml@X.Y.Z
    with:
      channel: release
      version: ${{ needs.check.outputs.version }}
      commit: ${{ needs.check.outputs.commit }}
```

The promotion takes every image of the nightly's run, so it needs no list of them. `image-tags` moves
[the release's tags](#docker-images) after the release is out, so they never point to a version that isn't released.

A version with a suffix, such as `102.12.0-rc.1`, can't be released this way: the nightly is the prerelease.

`images` finds the nightly's images through the artifact `docker-images` of its run. GitHub deletes artifacts after
[90 days, unless the repository sets another time](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/enabling-features-for-your-repository/managing-github-actions-settings-for-a-repository#configuring-the-retention-period-for-checks-workflow-runs-commit-statuses-artifacts-and-logs-in-your-repository).
After that you can't promote the nightly.

#### Promoting a signed app

A signed app is built again, from the nightly's commit. Its version and its [feature flags](flags.md) are compiled in, and
the signature covers both. The nightly's own file would still call itself a nightly and have the nightly's flags on.

The promotion runs no test on the new build. If a JVM module or KMP library owns feature flags, the nightly's heavy and
device tests [ran with the nightly's flags](#with-gradle), not release's.

```yaml
name: Promote a nightly
run-name: Release ${{ inputs.version }}
on:
  workflow_dispatch:
    inputs:
      version:
        description: The version of the release, X.Y.Z
        type: string
        required: true
      nightly:
        description: The commit of the nightly; empty takes the current nightly
        type: string
        default: ''
concurrency:
  group: promote
  cancel-in-progress: false
permissions: {}
jobs:
  check:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/promote-nightly.yml@X.Y.Z
    with:
      version: ${{ inputs.version }}
      nightly: ${{ inputs.nightly }}
  apk:
    needs: check
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/android-apk.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.check.outputs.version }}
      channel: release
      commit: ${{ needs.check.outputs.commit }}
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
  release:
    needs: [check, apk]
    permissions:
      contents: write
      id-token: write
      attestations: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
      assets-artifact: android-apk
```

Pass the same [inputs](#signed-apk) and secrets to `android-apk.yml` as in your nightly, apart from `version`, `channel`
and `commit`.

The APK is signed in [the environment `signing`](#the-environments), which has no reviewer, so the release asks for one
review, before it is published. `signing` must hold [the key](#storing-the-key) that your releases are signed with.

#### Promoting an app on the Kotlin Toolchain

An app that tests with [`kotlin-nightly.yml`](#a-nightly-with-the-kotlin-toolchain) is released as
[any signed app](#promoting-a-signed-app), and `kotlin-android-apk.yml` builds the APK. The nightly ran the fast check on
release's [feature flags](toolchain/feature-flags.md), and the heavy tests, Android Lint and the device tests on the
nightly's. The whole promotion:

```yaml
name: Promote a nightly
run-name: Release ${{ inputs.version }}
on:
  workflow_dispatch:
    inputs:
      version:
        description: The version of the release, X.Y.Z
        type: string
        required: true
      nightly:
        description: The commit of the nightly; empty takes the current nightly
        type: string
        default: ''
concurrency:
  group: promote
  cancel-in-progress: false
permissions: {}
jobs:
  check:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/promote-nightly.yml@X.Y.Z
    with:
      version: ${{ inputs.version }}
      nightly: ${{ inputs.nightly }}
  apk:
    needs: check
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-android-apk.yml@X.Y.Z
    with:
      app-name: example
      module: android-app
      version: ${{ needs.check.outputs.version }}
      channel: release
      commit: ${{ needs.check.outputs.commit }}
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
  release:
    needs: [check, apk]
    permissions:
      contents: write
      id-token: write
      attestations: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
      assets-artifact: android-apk
```

#### Checking a release's files

`publish-promotion.yml` signs a GitHub attestation for each file it attaches, including
[`SHA256SUMS`](#checksums-and-file-names). Put this command in your app's README, with your repo filled in, so that users
can check a download with the [GitHub CLI](https://cli.github.com):

```sh
gh attestation verify <file> --repo <owner>/<repo> --signer-repo dev-marzahn/conventions
```

Tell users to run `gh auth login` first. Without a login, `gh` refuses the command, even for a public repo.

`--signer-repo` is needed because the workflow that signs is in `dev-marzahn/conventions`, not in your repo. With `--repo`
alone, `gh` expects a signer from your repo and refuses the file.

The attestation shows which repository, workflow and run released the file. With `--format json`, `gh` prints them. The
commit in it is the one the promotion was started from, the tip of the default branch at that moment, and not the
nightly's. The release's tag points to the nightly's commit.

Only files that a promotion attaches have an attestation. Canaries, nightlies, images and the files of a release from
[a tag pushed by hand](#pushing-a-tag-by-hand) (`release.yml`) have none. An
[npm package](#releasing-an-npm-package) has npm's provenance instead. A private repo can attest files only on GitHub
Enterprise Cloud. On another plan, a promotion with files fails before it creates the tag.

#### Moving an app to promotion

Do steps 2 to 5 in one pull request.

1. Bring [every pin of this repo](../README.md#pinning-a-release) to one release that has `promote-nightly.yml`, for an
   Android app also `android-apk.yml` or `kotlin-android-apk.yml`, for desktop installers also `desktop-installers.yml`,
   and for images also `promote-docker-images.yml`. For a signed app, [set up `signing`](#setting-up-signing-and-publishing) and
   [store the key](#storing-the-key) in it first, since its canaries and nightlies are signed there too. If the app's
   secrets are in `canary` or `release`, [move them](#moving-an-apps-secrets-to-signing).
2. Set [`tag_pattern`](#release) in `cliff.toml`.
3. Let the version come from outside the code. An image reads it [when it runs](#what-an-image-has-to-do), and the nightly
   builds the image [with `docker-images.yml`](#a-nightly-with-images). An Android app gets it from
   [`conventions.android-app`](plugins.md#the-apps-version) or, on the Kotlin Toolchain, from
   [the variable of its APK job](#an-apk-with-the-kotlin-toolchain), and a desktop app reads it from
   [Gradle properties](#the-version-in-the-app).
4. Add the promotion workflow, and remove the check that compares the release tag with the version in the repo, such as
   the one in `package.json`, `gradle.properties` or the version catalog. Without a bump commit, that version is still an
   earlier release's.
5. Remove the workflow that releases on a tag push, in the same change as the check. Sometimes you have to
   [create the tag yourself](#when-github-refuses-the-tag), and that starts the tag-push workflow of the tagged commit.
   It can't tell your tag from one that asks for a release, so without the check it would publish the version a second
   time. Your own step that attests the files, such as `actions/attest-build-provenance`, goes with the workflow. Don't
   copy it to the promotion workflow: `publish-promotion.yml` attests them.
6. After the merge and before the first promotion, change the environments:
   - [Open `release` to the default branch](#moving-release-to-promotion) and delete its tag rules. If the repo has no
     `release` yet, [set it up](#setting-up-release). Then [check it](#checking-release).
   - For a signed app, make sure that `signing` holds the key of your releases, since the promotion signs there. If
     `signing` has another key, [store the release's key](#storing-the-key) in it. Android installs an update only if it
     has the same key as the installed app, so testers then uninstall the old canary or nightly once.
   - If the build reads [secrets of its own](#secrets-your-build-reads), store the release's value of each in `signing`.
     The promotion reads them there too: it fails if one is missing, and builds the release with a test key if `signing`
     holds one.
7. Wait for the first nightly after the merge and promote that one or a later one. The promotion takes `cliff.toml` and
   the app from the nightly's commit, and an earlier nightly has none of these changes.
8. For a signed app, delete the signing secrets and the build's own secrets from `release` after the first promotion,
   with [the commands for `release`](#moving-an-apps-secrets-to-signing).
9. If your README tells users to run `gh attestation verify`, add
   [`--signer-repo dev-marzahn/conventions`](#checking-a-releases-files) to the command after the first promotion. Files
   that your own workflow attested pass only without it.

#### When a promotion is refused

You can run a promotion that stopped halfway again: open the run and choose **Re-run failed jobs**. The jobs that passed
keep their results. Don't rerun all jobs with an empty `nightly`, since the current nightly may be another one by then.
If someone rejected the review or let it expire, see
[when a release is rejected or expires](#when-a-release-is-rejected-or-expires).

A rerun uses the workflow file the run started with. After a change to that file, start a new run and name the same
commit. A new run also works when the tag exists but the release doesn't.

The `check` job refuses before anything is made:

| Message | What to do |
| --- | --- |
| `The version must be X.Y.Z` | Type three numbers without leading zeros and without a suffix such as `-rc.1`. |
| `The version must be 100.0.0 or higher, not ...: releases are numbered {EPOCH * 100 + MAJOR}.MINOR.PATCH, starting at 100.0.0.` | Start a new run with [a version from `100.0.0` up](#promoting-a-nightly). |
| `There is no nightly prerelease` | Name a commit that a nightly passed on, or run the nightly first. |
| `The nightly must be a commit SHA of 7 to 40 lowercase hex digits` | Type the commit, not a tag or a branch. |
| `is not a commit on the default branch` | Name a commit of the default branch that a nightly passed on. |
| `No nightly passed on` | No green nightly run on the commit got as far as its publish job. Name another nightly's commit, or run the nightly and promote the commit it passes on. If your nightly workflow isn't `nightly.yml`, set `nightly-workflow`. |
| `The tag ... already exists on` | Another commit has that version. Choose a higher one. |
| `is not higher than` | The nightly's history already has a release with a higher version. Choose one above it. |
| `is already released` | Choose a higher version. If only `image-tags` failed after the release, rerun that job in its own run instead of starting a new one. |

The `images` job of [an image's promotion](#promoting-an-image) stops before anything is public. Its messages end with
`No image is promoted.`:

| Message | What to do |
| --- | --- |
| `left no digest record` | That nightly didn't build its images with `docker-images.yml`. Run the nightly again on the default branch and promote the commit it passes on. |
| `The digest record of run ... expired` | GitHub deleted the nightly's artifact. Run the nightly again on the default branch and promote the commit it passes on. |
| `could not be read for` | The registry may no longer have the nightly's image. Rerun the failed job in case it was an outage. If it fails again, run the nightly again on the default branch and promote the commit it passes on. |
| `was built from` | The nightly's image is from another commit than its record says. Run the nightly again on the default branch and promote the commit it passes on. |
| `has the layers` | The release's image doesn't have the nightly's layers. Rerun the failed job. |
| `not a nightly of`, `nightly-run-id must be`, `commit must be` or `version must be` | The job didn't get all three inputs from the same `promote-nightly.yml` job. Pass its outputs as in [the example](#promoting-an-image) and start a new run. |

The `release` job stops before the review if its files are wrong:

| Message | What to do |
| --- | --- |
| `No files downloaded for assets-artifact` or `Unsupported asset path` | Correct the files your job uploads, the `assets-artifact` pattern or the paths in `repo-files`, then start a new run. |
| `Duplicate asset:` | Two files have [the same name and different content](#checksums-and-file-names). Rename one, leave one out or make their content the same, then start a new run. If the fix is in the repository's build or in a file that `repo-files` names, name a nightly whose commit has it. |
| `repo-files takes paths of regular files in` | The nightly's commit doesn't have the files named at the end of the message. Correct the paths in `repo-files`, or name a nightly whose commit has the files, then start a new run. |

It can also stop when it is about to publish:

| Message | What to do |
| --- | --- |
| `Branch "main" is not allowed to deploy to release` | [Open `release` to the default branch](#moving-release-to-promotion), then rerun the failed job. |
| `GitHub does not let this run create the tag` | [Run the printed command](#when-github-refuses-the-tag), then rerun the failed job. |
| `The tag ... could not be created on` | GitHub refused for another reason, such as a tag ruleset or an outage. Its error is in the log. Fix the cause, then run the promotion again. |
| `A tag is never moved` | Someone put the tag on another commit after the check. Choose a higher version. |
| `but its release could not be published` | The tag exists and the release doesn't. Rerun the failed job. To promote another version instead, delete the tag first. Otherwise no release lists the commits before it. |
| `is already released, and that release stays as it is` | Someone released the version after the check. Choose a higher one. |

If the job `image-tags` fails, see [when an image run fails](#when-an-image-run-fails). If the job `apk` fails, see
[what fails](#what-fails) in signing. If npm refuses the job `npm`, see
[the package's settings on npm](#the-packages-settings-on-npm). If GitHub cancels a build job of `installers`, see
[installers in a release](#installers-in-a-release). If a check of an installer fails there, see
[when an installer fails a check](#when-an-installer-fails-a-check). If a run fails with none of these messages, a build
of your app, one of your own jobs or a call to GitHub failed. The log names it.

#### When GitHub refuses the tag

GitHub doesn't let a run's token create a tag on a commit when the default branch has changed or removed a workflow file
since that commit. The `release` job then stops with no tag, no release and no image tag, names the files and prints one
command:

```sh
gh api repos/OWNER/REPO/git/refs -f ref=refs/tags/v102.12.0 -f sha=<commit>
```

Whoever runs the release runs the printed command as it is, then reruns the failed job. It asks for
[the review](#the-review-before-a-release) again and then publishes the release:

```sh
gh run rerun RUN_ID --failed
```

The repo needs no extra key or secret for this. The command works with a `gh` login that can push to the repo and has the
scopes `repo` and `workflow`. It is untested without `workflow`. `gh auth status` lists your scopes, and
`gh auth refresh -s workflow` adds that one.

If the nightly's commit still has a workflow that runs on a tag push, your tag starts it. It may end red in its version
check, which is expected. If it gets further, cancel it.

### Releasing an npm package

A library goes to npm from its nightly and from its [promotion](#promoting-a-nightly), with provenance and without an
npm token. Two workflows do it: `npm-package.yml` builds and packs the package before the GitHub release, so a package
that doesn't build stops the run before anything is public. `npm-publish.yml` sends the packed file to npm once the
GitHub release is out.

| Channel | Version on npm | Dist-tag | Goes live |
| --- | --- | --- | --- |
| Nightly | `100.2.2-nightly.5` | `next` | at once |
| Release | `100.2.2` | `latest`, or `release-100.2` if npm has a higher stable version | when a maintainer approves it on npmjs.com |

A canary publishes nothing to npm, where nobody can replace a version once it is out.

npm ignores what follows a `+` in a version, so the nightly `100.2.1+5.abc1234` can't keep its name there. It becomes
`100.2.2-nightly.5`: the next patch after the last release, and the number of commits since. In a repo without a stable
tag it is `100.0.0-nightly.N`, where `N` counts every commit. `npm install <package>@next` installs the newest nightly.

#### What the repository needs

- The repository is public. npm takes no provenance from a private one.
- The package's `package.json` isn't `private` and has the `repository.url` `git+https://github.com/OWNER/REPO.git`.
- The root has a `bun.lock`, and its `package.json` names Bun's version in `packageManager` or
  `devEngines.packageManager`. You can pass `bun-version` instead.
- `cliff.toml` sets [`tag_pattern`](#release).
- The environment [`publishing`](#setting-up-signing-and-publishing) exists, for the `npm` job of the nightly and of the
  release. It needs no secrets.
- The environment [`release`](#setting-up-release) exists, for the review of the release. It needs no secrets either.

The version in `package.json` stays as it is in the repository. `npm-package.yml` writes the new one before it runs the
build, so a build that compiles its version in gets the right one.

#### The nightly of a package

This is `.github/workflows/nightly.yml`. The example runs no tests. Take `on`, the `tests` job and the `version`
job from [a nightly without Gradle](#a-nightly-without-gradle), so that nothing reaches npm when a test fails.

```yaml
name: Nightly
run-name: Nightly of ${{ github.sha }}
on:
  workflow_dispatch:
concurrency:
  group: nightly
  cancel-in-progress: false
permissions: {}
jobs:
  version:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  package:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/npm-package.yml@X.Y.Z
    with:
      package: packages/library
      version: ${{ needs.version.outputs.version }}
  publish:
    needs: [version, package]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
  npm:
    needs: [package, publish]
    permissions:
      contents: read
      id-token: write
    uses: dev-marzahn/conventions/.github/workflows/npm-publish.yml@X.Y.Z
    with:
      channel: nightly
      version: ${{ needs.package.outputs.version }}
```

The `npm` job runs in [the environment `publishing`](#the-environments), which has no reviewer, so the nightly waits for
no review.

If [a workflow change overtakes the nightly](#when-a-workflow-change-overtakes-a-run), the `npm` job publishes nothing
either and ends green with a notice.

If [the nightly channel is on a newer commit](#when-the-channel-is-on-a-newer-commit), for example because you rerun an
old nightly, the `npm` job publishes nothing. It fails with `Nothing published to npm: the nightly prerelease is on` and
the newer commit, unless the default branch now has other workflow files. You don't need to rerun it: the newer nightly
publishes its own version.

If npm already has this version, neither case applies, because the `npm` job checks that first. It publishes nothing. It
ends green if npm has the same content, and fails with `is already on npm with other content` if not.

#### The release of a package

This is `.github/workflows/release.yml`. You start it like [any promotion](#promoting-a-nightly). It packs the nightly's
commit again, because the nightly's own file carries the nightly's version.

```yaml
name: Release
run-name: Release ${{ inputs.version }}
on:
  workflow_dispatch:
    inputs:
      version:
        description: The version of the release, X.Y.Z
        type: string
        required: true
      nightly:
        description: The commit of the nightly; empty takes the current nightly
        type: string
        default: ''
concurrency:
  group: promote
  cancel-in-progress: false
permissions: {}
jobs:
  check:
    permissions:
      actions: read
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/promote-nightly.yml@X.Y.Z
    with:
      version: ${{ inputs.version }}
      nightly: ${{ inputs.nightly }}
  package:
    needs: check
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/npm-package.yml@X.Y.Z
    with:
      package: packages/library
      version: ${{ needs.check.outputs.version }}
      commit: ${{ needs.check.outputs.commit }}
  release:
    needs: [check, package]
    permissions:
      contents: write
      id-token: write
      attestations: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
  npm:
    needs: [check, package, release]
    permissions:
      contents: read
      id-token: write
    uses: dev-marzahn/conventions/.github/workflows/npm-publish.yml@X.Y.Z
    with:
      channel: release
      version: ${{ needs.package.outputs.version }}
      commit: ${{ needs.check.outputs.commit }}
```

The release asks for [one review](#the-review-before-a-release) on GitHub, before the job `release` publishes. The job
`npm` runs after it in `publishing`, so it doesn't ask for a second one. npm holds the version until a maintainer
[approves it there](#approving-a-release-on-npm).

#### Inputs of the npm workflows

`npm-package.yml` packs one package per run, into the artifact `npm-package`:

| Input | Default | Meaning |
| --- | --- | --- |
| `package` | required | The package's directory, from the repository root |
| `version` | required | The `version` output of `prerelease-version.yml` or `promote-nightly.yml` |
| `commit` | the run's commit | The full SHA of the commit to build |
| `build-command` | `bun run build` | The command that builds the package. Bash runs it from the repository root after `bun install --frozen-lockfile`. |
| `bun-version` | the version the root `package.json` names | The version of Bun |
| `node-version` | `24` | The version of Node.js |

Its output `version` is the version on npm.

`npm-publish.yml` has no outputs:

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `nightly` or `release` |
| `version` | required | The `version` output of `npm-package.yml` |
| `commit` | the run's commit | The full SHA the nightly prerelease or the GitHub release must be on. If it is on another commit, nothing goes to npm. |
| `environment` | `publishing` | The GitHub environment the job runs in, the one [npm's settings](#the-packages-settings-on-npm) name |
| `dry-run` | `false` | Set to `true` to make every check and write to the job summary what would go to npm and as which identity, without publishing |

#### The package's settings on npm

npm accepts a workflow only if the package names it as a trusted publisher. On npmjs.com, open the package's
**Settings**, then **Trusted publishing**, and add one publisher for each workflow. These rules are npm's, and
[its page on trusted publishers](https://docs.npmjs.com/trusted-publishers) has the details.

| Field | For the nightly | For the release |
| --- | --- | --- |
| Organization or user, and repository | yours | yours |
| Workflow filename | `nightly.yml` | `release.yml` |
| Environment name | `publishing` | `publishing` |
| Allowed actions | `npm publish` | only `npm stage publish`: leave `npm publish` off |

- **The filename is your workflow's**, the one with the `npm` job. npm checks the calling workflow, so
  `npm-publish.yml` never goes there.
- **A new publisher expires** unless it completes a first publish within 2 days. Add each one right before its first
  run. Approve the first release within the 2 days too: npm's page doesn't say whether a staged version counts. If one
  has expired, delete it and add it again.
- **A new package needs one publish by hand first**, since only a package on npm has settings. In its `package.json`,
  set a version lower than the first release's, such as `0.0.0`. Build the package, then run this in its directory:

  ```sh
  packed=$(mktemp -d)
  bun pm pack --destination "$packed"
  cd "$packed"
  npm login
  npm publish ./*.tgz --access public
  ```

If npm refuses the `npm` job, its log names the repository, the filename, the environment and the action that the
settings must have. You can't change a publisher once it exists: delete the wrong or expired one and add a correct one.
Then choose **Re-run failed jobs**; the GitHub release stays. Do this for a nightly too: you can't promote it while its
run is red.

#### Approving a release on npm

The release workflow stages the version and ends. No run waits for the approval. Open **Staged Packages** on npmjs.com,
check the version and approve it with your second factor. Until then npm doesn't offer the version to anyone, although
the GitHub release is out ([npm's page on staged publishing](https://docs.npmjs.com/staged-publishing)).

Approve releases in the order of their versions. Each one got its dist-tag when it was staged, so approving an older one
last moves `latest` back to it. This sets `latest` again:

```sh
npm dist-tag add <package>@<version> latest
```

#### Moving a library from its own release

Follow [moving an app to promotion](#moving-an-app-to-promotion), with these differences for a library whose own
workflow publishes to npm when you push a tag:

1. Pin a release of this repo that has `npm-publish.yml`.
2. If the repo has no nightly workflow, create `.github/workflows/nightly.yml` from
   [the nightly example](#the-nightly-of-a-package), with the `tests` job. If it has one, add the example's `package` and
   `npm` jobs to it.
3. Move every suite that the release workflow runs into the nightly's `tests` job, unless the nightly already runs it.
   The release runs no tests itself and relies on the nightly's.
4. Keep the file of your release workflow under its name and replace its content with
   [the release example](#the-release-of-a-package). That deletes:
   - the tag trigger, and an input that releases a tag again
   - the check that the tag matches `package.json`
   - the job that runs the tests
   - the steps that install, build, pack and publish the package
5. If the old workflow also pushes images, delete that job too:
   - Add the jobs `images` and `image-tags` of [a nightly with images](#a-nightly-with-images) to the nightly, and
     `images` to the `needs` of its `publish`.
   - Add the jobs `images` and `image-tags` of [an image's promotion](#promoting-an-image) to the release, and `images`
     to the `needs` of its `release`.
   - Add `image-tags` to the `needs` of `npm` in both, so that the package goes to npm after its images are tagged.
6. If your nightly workflow isn't `nightly.yml`, pass its filename as `nightly-workflow` to `promote-nightly.yml`.
7. After the merge and before the first nightly, [set up `publishing`](#setting-up-signing-and-publishing) and
   [add the nightly's publisher on npm](#the-packages-settings-on-npm). Change `release` as
   [every repo that moves](#moving-release-to-promotion) does.
8. If the trusted publisher of your old release workflow names another environment than `publishing`, or none, replace
   it, since npm doesn't let you change a publisher. Delete it after the merge, and right before the first release add
   [the release's publisher](#the-packages-settings-on-npm). A publisher for another environment makes npm refuse the
   `npm` job, when the GitHub release is already out. If yours names `publishing`, check that it allows
   `npm stage publish`: npm set those created before May 20, 2026 to `npm publish` only.

#### Moving npm's publishers to `publishing`

If a library already publishes with `npm-publish.yml` and its trusted publishers on npm name another environment, such as
`canary` or `release`, move them in this order:

1. [Create `publishing`](#setting-up-signing-and-publishing).
2. Move [the pin](../README.md#pinning-a-release) to a release whose `npm-publish.yml` has
   [the default `publishing`](#inputs-of-the-npm-workflows). In the same pull request, remove `environment: canary` from
   the `npm` job of the nightly and of the release.
3. After the merge, right before the first run of each workflow, delete its publisher on npm and add one that names
   `publishing`, with the other fields as in [the package's settings](#the-packages-settings-on-npm). Replace the
   nightly's before the next nightly, and the release's only before the next release, since an unused publisher expires.

Until a workflow's publisher names `publishing`, npm refuses its `npm` job. Replace the publisher and rerun the failed
job, as [the package's settings on npm](#the-packages-settings-on-npm) describes.

### Pushing a tag by hand

In a repo that doesn't promote nightlies, `release.yml` publishes the release when you push a stable tag (`X.Y.Z` or
`vX.Y.Z`) on the tip of the default branch or any of its ancestors. This applies to both callers below, even without a
nightly. For a commit outside that history, the `gate` job reports
`Tag <tag> (<commit>) is not on the default branch <branch>` and stops the release.

`release.yml` runs tests with Gradle only, so a project on the Kotlin Toolchain gets none of the shared tests from a tag
pushed by hand. [Promote a nightly](#promoting-an-app-on-the-kotlin-toolchain) instead.

The version must be `100.0.0` or higher, numbered `{EPOCH * 100 + MAJOR}.MINOR.PATCH`, and an app's first release is
`100.0.0`. The `gate` job refuses any other tag before `release.yml` runs its own tests, with one of these messages:

- `The version must be 100.0.0 or higher, not <version>: releases are numbered {EPOCH * 100 + MAJOR}.MINOR.PATCH, starting at 100.0.0.`
- `The version must be X.Y.Z, such as 100.0.0, not <tag>.`, for example for a number with a leading zero

Nothing is published then, but the jobs that `release` needs, `apk` or `check` in the examples below, have already run.
Delete the refused tag, here and on GitHub, or
[the notes of a later release](#when-a-release-is-rejected-or-expires) can start at it. Then push a tag from `100.0.0`
up:

```sh
git push origin :refs/tags/<refused tag>
git tag --delete <refused tag>
git tag v100.0.0 <commit>
git push origin v100.0.0
```

After the checks, the release [waits for a review](#the-review-before-a-release) in the environment `release`, which must
[allow your release tags](#setting-up-release). If `cliff.toml` skips every commit since the last release, the run's
summary [shows a warning](#when-the-notes-list-no-commit) for that review.

Grant the `release` job `actions: read` and `contents: write`. The GitHub release includes the notes for the tag and any
assets you supply. Its title is the version without the `v`.

| Release input | Default | Meaning |
| --- | --- | --- |
| `nightly-workflow` | `nightly.yml` | Filename of your nightly workflow. An empty string skips the lookup, not the configured tests. |
| `dry-run` | `false` | Set to `true` to skip the checks of the tag, its version and the default branch, apply the test gate and write `--unreleased` notes without a review or a release. |
| `assets-artifact` | empty | An artifact name or pattern from this run. The release attaches each file in the matching artifacts, with [their checksums](#checksums-and-file-names). A name or pattern that matches no files stops publication. |
| `repo-files` | empty | Paths of files in the tagged commit to attach, from the repository root, one per line ([the rules](#attaching-files)) |

#### With Gradle

A successful nightly on the tagged commit lets you skip the suite. Without one, even if the nightly workflow
is missing (HTTP 404), `release.yml` runs the tasks you configured through the [shared test inputs](#shared-test-inputs).
Other lookup errors and a failed test on any API level block publication.

The job `apk` passes `environment: release` to build the [signed APK](#signed-apk) there, because
[`signing`](#the-environments) allows only the default branch and this run is on a tag. `release` must therefore hold
[the key](#storing-the-key) too. The release asks for two reviews: one when the run starts, before the APK is signed, and
one before the release is published.

In a repo without an Android app, leave out `apk`, `needs` and `assets-artifact`. To ship other files that a build makes,
upload them in a build job, add it to the `needs` of `release` and pass the artifact name as `assets-artifact`. Files
that are in the repository [need no job](#attaching-files).

For [feature flags](flags.md) that a JVM module or KMP library owns, a release that skips the suite relies on a fast
check that ran with release's flags, and on heavy and device tests that ran with the nightly's. When `release.yml` runs
the tasks itself, they all run with release's.
Flags that an Android app owns are [all on](flags.md#which-flags-tests-see) in the tests of its `debug` variant in both
cases. If the app turns on the [unit tests of another build type](quality.md#unit-tests-of-other-variants), such as
`release`, `heavyTest` also runs their heavy ones, on the nightly's flags or release's like a library's tests.

```yaml
name: Release
on:
  push:
    tags: ['[0-9]+.[0-9]+.[0-9]+', 'v[0-9]+.[0-9]+.[0-9]+']
jobs:
  apk:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/android-apk.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ github.ref_name }}
      channel: release
      environment: release
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
  release:
    needs: apk
    permissions:
      actions: read
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/release.yml@X.Y.Z
    with:
      device-test-task: connectedDebugAndroidTest
      device-api-levels: '[26, "37.0"]'
      assets-artifact: android-apk
```

#### Without Gradle

Set both `heavy-test-task` and `lint-task` to `''` to skip the `tests` job. Leave `device-test-task` at
its empty default so neither job sets up Java or Gradle. With `nightly-workflow: ''`, the release relies
on your own check: `needs: check` prevents publication if that job fails.

The `check` job runs [`command-check.yml`](#a-check-without-gradle) on the tagged commit. Give it the same `with:` as in
your check workflow. Every failed test stops the release, also one with [an open `flaky-test` issue](#flaky-tests).

`repo-files` attaches [files from the repository](#attaching-files). Leave it out if the release has none. A file that a
build makes [needs an artifact](#files-that-a-build-makes).

```yaml
name: Release
on:
  push:
    tags: ['[0-9]+.[0-9]+.[0-9]+', 'v[0-9]+.[0-9]+.[0-9]+']
jobs:
  check:
    permissions:
      contents: read
      issues: write
    uses: dev-marzahn/conventions/.github/workflows/command-check.yml@X.Y.Z
    with:
      bun-version: '1.5.0'
      node-version: '26.15.1'
      system-packages: ffmpeg
      run: bunx vitest run --reporter=default --reporter="$FLAKY_TESTS_REPORTER"
      packages: .
      run-after: bunx biome ci .
  release:
    needs: check
    permissions:
      actions: read
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/release.yml@X.Y.Z
    with:
      heavy-test-task: ''
      lint-task: ''
      nightly-workflow: ''
      repo-files: |
        compose.yml
        compose.vpn.yml
        compose.vpn.merged.yml
        .env.example
```

## The environments

Every repo that releases needs the GitHub environment `release`. A repo with a [signed app](#signed-apk) also needs
`signing`, and one with an [npm package](#releasing-an-npm-package) also needs `publishing`.

| Environment | Deploys from | Used by | Required reviewers |
| --- | --- | --- | --- |
| `signing` | the default branch | the APK build of a canary, a nightly and a [promotion](#promoting-a-signed-app) | none, or every canary and nightly would wait for a review |
| `publishing` | the default branch | the `npm` job of a [package's](#what-the-repository-needs) nightly and release | none, or every nightly would wait for a review |
| `release` | the default branch if the repo [promotes nightlies](#promoting-a-nightly), otherwise release tags, `X.Y.Z` and `vX.Y.Z` | the job that publishes a release, and the APK build of a release from [a pushed tag](#with-gradle) | whoever approves releases |

Run the commands below in a checkout of the repository, where `gh` fills in `{owner}/{repo}`, with a login that has admin
rights on it. Replace `main` if your default branch has another name.

In a private repository, GitHub offers required reviewers
[only on GitHub Enterprise](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments#required-reviewers).
On another plan nothing holds a private repository's release back.

### Setting up `release`

Create the environment with yourself as the required reviewer:

```sh
gh api -X PUT 'repos/{owner}/{repo}/environments/release' \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=true' \
  -F 'reviewers[][type]=User' \
  -F "reviewers[][id]=$(gh api user --jq .id)" \
  -F prevent_self_review=false
```

For another reviewer, replace `gh api user` with `gh api users/LOGIN`. `prevent_self_review=false` lets the person who
starts a release approve it too. Set it to `true` only if someone else always approves.

The command also works on an environment that exists, and keeps its branch and tag rules. Its reviewers replace the ones
already there, so name all of them in one call: repeat the two `reviewers` lines for each person. GitHub leaves out a
user without access to the repository and reports no error.

Then allow what your releases run on. If the repo [promotes nightlies](#promoting-a-nightly), that is the default branch:

```sh
gh api -X POST 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  -f name=main -f type=branch
```

If it releases from [a tag pushed by hand](#pushing-a-tag-by-hand), allow the release tags instead. Unlike the push
filter of the [release example](#with-gradle), these patterns also match prerelease tags such as `102.12.0-rc1`: `*`
matches more than digits. Restrict who can create or change matching tags with a tag ruleset, or use one `POST` per
approved tag with its exact name instead of the patterns:

```sh
gh api -X POST 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  -f name='[0-9]*.[0-9]*.[0-9]*' -f type=tag
gh api -X POST 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  -f name='v[0-9]*.[0-9]*.[0-9]*' -f type=tag
```

### Checking `release`

If a run names an environment that doesn't exist,
[GitHub creates it without any protection](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments#creating-an-environment).
In a repo without `release`, the first release would go out without a review. Check the environment before that release:

```sh
gh api 'repos/{owner}/{repo}/environments/release' \
  --jq '.protection_rules[] | select(.type == "required_reviewers") |
    "self-review prevented: \(.prevent_self_review)", (.reviewers[].reviewer | .login // .slug)'
gh api 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  --jq '.branch_policies[] | "\(.type) \(.name)"'
```

The first command prints whether self-review is prevented, then the reviewers. If it prints nothing, no review is
required. `Not Found` means that the environment is missing. The second prints the rules: `branch main` for promotions,
or the two tag patterns.

### Moving `release` to promotion

A repo that released from a pushed tag has tag rules in `release`. A promotion runs on the default branch, so with those
rules alone GitHub refuses the job `Publish the release`, after all the checks and without asking for a review:

```
Branch "main" is not allowed to deploy to release due to environment protection rules.
```

After the pull request that removes the tag-push release is merged, allow the default branch with the `POST` for `main`
under [Setting up `release`](#setting-up-release). Then list the tag rules and delete each by its id:

```sh
gh api 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  --jq '.branch_policies[] | select(.type == "tag") | "\(.id) \(.name)"'
gh api -X DELETE 'repos/{owner}/{repo}/environments/release/deployment-branch-policies/ID'
```

The required reviewer stays. If [the check](#checking-release) shows none, [add one](#setting-up-release).

### Setting up `signing` and `publishing`

For a signed app, create `signing`, open only to the default branch and with no reviewers:

```sh
gh api -X PUT 'repos/{owner}/{repo}/environments/signing' \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST 'repos/{owner}/{repo}/environments/signing/deployment-branch-policies' \
  -f name=main -f type=branch
```

Then [store the key](#storing-the-key) in it.

For an npm package, create `publishing` in the same way:

```sh
gh api -X PUT 'repos/{owner}/{repo}/environments/publishing' \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST 'repos/{owner}/{repo}/environments/publishing/deployment-branch-policies' \
  -f name=main -f type=branch
```

`publishing` needs no secrets, since npm trusts the workflow through
[the package's settings](#the-packages-settings-on-npm).

## Checksums and file names

Every GitHub release that these workflows publish with files also carries `SHA256SUMS`, with the SHA-256 checksum of
each attached file, whether it comes from an artifact or [from the repository](#attaching-files). To check the files you
downloaded, run this in their folder:

```sh
shasum -a 256 --check --ignore-missing SHA256SUMS
```

If the files you attach already include one named `SHA256SUMS`, the release carries yours and the workflow writes none.

In a [promoted release](#promoting-a-nightly), every file and `SHA256SUMS` itself also have
[an attestation](#checking-a-releases-files), which shows where a file comes from. The checksums alone don't.

The files are attached under the names GitHub keeps, and `SHA256SUMS` lists those: `My App.dmg` becomes `My.App.dmg`.

Files that end up with the same name, even from different directories or artifacts, are compared:

- **With the same content**, the file is attached once. The log names each copy it leaves out, in a line that starts with
  `Left out`.
- **With different content**, nothing is published. The log says
  `Duplicate asset: <name>: the contents of <path> differ from those of another file with that name`. `<path>` starts
  with the artifact's name, or with `repo-files/` for a file from the repository.

## Signed APK

`android-apk.yml` builds an Android app's release APK, signs and checks it, gives it the same name in every app, and
uploads it as the artifact `android-apk`. It publishes nothing: the job that publishes the channel or the release
attaches the artifact, as in the examples for [a canary](#canary-and-nightly), [a nightly](#nightly-tests),
[a promotion](#promoting-a-signed-app) and [a tag pushed by hand](#with-gradle).

An app that builds with the Kotlin Toolchain uses [`kotlin-android-apk.yml`](#an-apk-with-the-kotlin-toolchain)
instead. The file names and the secrets below are the same for both.

The app applies [`conventions.android-app`](plugins.md), which takes its version and its signing key from this workflow,
and the repo has [the environments](#the-environments), with [the key](#signing) in them.

| Input | Default | Meaning |
| --- | --- | --- |
| `app-name` | required | The first part of every file name: letters, digits, dots, dashes and underscores, starting with a letter or digit |
| `version` | required | `X.Y.Z`, or on a canary or nightly also the `version` output of [`prerelease-version.yml`](#prerelease-version-and-publication). A leading `v` is dropped. |
| `channel` | required | `canary`, `nightly` or `release`: whose [feature flags](flags.md) the build gets. The `env` at the top of the examples does not reach this workflow. |
| `commit` | the run's commit | The commit to build, as a full SHA |
| `environment` | `signing` | The GitHub environment that holds [the secrets](#the-apks-secrets). Pass `release` in a release from [a pushed tag](#with-gradle). |
| `apk-task` | `:androidApp:assembleRelease` | The Gradle task that builds the signed release APK |
| `app-directory` | `androidApp` | The app module's directory, relative to `working-directory` |
| `abis` | empty | The ABIs [the build splits into](#file-names), separated by spaces or line breaks. Empty expects one APK. |
| `attach-mapping` | `false` | Set to `true` to upload the R8 mapping file too |
| `build-secret-names` | empty | The environment variables your build reads [its own secrets](#secrets-your-build-reads) from, one per line, two at most |
| `java-version` | `25` | The JDK the build runs on |
| `java-distribution` | `temurin` | The JDK's distribution, as [`actions/setup-java`](https://github.com/actions/setup-java#supported-distributions) names it |
| `working-directory` | `.` | The directory holding the Gradle build, relative to the repository root |

The one output, `built`, is `true` when the run left the signed files in the artifact. Publish a canary or nightly only
then, with `if: needs.apk.outputs.built == 'true'`.

If your app module isn't `androidApp`, set `apk-task` and `app-directory`: `:app:assembleRelease` and `app` for a module
`app`.

The workflow runs `./gradlew <apk-task>` with no options, so set the options your build needs in `gradle.properties`. It
passes the version as the Gradle property `conventionsVersion` and the channel as `conventionsChannel`.

The run fails if the build leaves other APKs than expected, if `apksigner` can't verify an APK's signature, or if an
APK's `versionName` isn't `version`.

It runs on `push`, `schedule` and `workflow_dispatch`, and refuses every other event.

### File names

| File | Name | On a nightly, for example | On a release |
| --- | --- | --- | --- |
| The APK | `<app-name>-<label>.apk` | `example-nightly.apk` | `example-102.12.0.apk` |
| The APK of an ABI, with splits | `<app-name>-<label>-<abi>.apk` | `example-nightly-arm64-v8a.apk` | `example-102.12.0-arm64-v8a.apk` |
| The R8 mapping file, with `attach-mapping` | `<app-name>-<label>-mapping.txt` | `example-nightly-mapping.txt` | `example-102.12.0-mapping.txt` |

The label is `canary` or `nightly` on those channels, so a download link stays the same from build to build. On a release
it is the version.

If your build splits by ABI, name in `abis` exactly the ABIs under `splits { abi { include(...) } }`, and leave
`isUniversalApk` off: a universal APK beside the splits fails the run. List each file in `required-assets`. In the canary
example, this adds `abis` to the job `apk` and replaces the `required-assets` of `publish`:

```yaml
      abis: arm64-v8a x86_64
```

```yaml
      required-assets: |
        example-canary-arm64-v8a.apk
        example-canary-x86_64.apk
```

If the run also builds [desktop installers](#desktop-installers), publish them together with the APK: add their job to
the `needs` of `publish`, or of `release`, and replace its `assets-artifact` with one pattern that takes both. The quotes
are needed:

```yaml
      assets-artifact: '{android-apk,desktop-installers-*}'
```

### The APK's secrets

The calling job passes each secret by name, as in the examples. It names no environment, since GitHub allows none on a
job that calls a workflow: the workflow runs its build in the one from its `environment` input and reads the
secrets there. A secret that the caller doesn't pass is empty in the build, even if the environment has it.

Don't use `secrets: inherit`. It lets the workflow access every secret of the repository and the environment, although it
reads only the four signing secrets, `BUILD_SECRET_1` and `BUILD_SECRET_2`. A secret stored under another name, such as
`MAPS_API_KEY`, doesn't reach the build that way.

A missing or blank secret stops a release, and never fails a canary or nightly:

| Missing | Canary or nightly | Release |
| --- | --- | --- |
| One of the four signing secrets | Ends green with a warning and builds nothing: `built` is `false`, so nothing is published | Fails before the build |
| A secret named in `build-secret-names` | Builds the APK without it, with a warning | Fails before the build |

A nightly that built nothing still counts as passed, so [the next scheduled one](#nightly-tests) on the same commit skips
its tests and publishes nothing either. After you set the secrets, start the nightly by hand.

#### Secrets your build reads

If the build needs a secret of your own, such as an API key it compiles into the app, name the environment
variable it reads in `build-secret-names` and pass the secret as `BUILD_SECRET_1`. This adds to the job `apk` in each
workflow:

```yaml
    with:
      build-secret-names: MAPS_API_KEY
    secrets:
      BUILD_SECRET_1: ${{ secrets.MAPS_API_KEY }}
```

For two, write both names under `build-secret-names: |`, one per line, and pass the second secret as `BUILD_SECRET_2`. A
name starts with a capital letter, has only letters, digits and underscores, and is not one the build already uses, such
as `PATH` or `ANDROID_KEY_ALIAS`.

Set the secret in `signing`:

```sh
gh secret set MAPS_API_KEY --env signing
```

If the app releases from [a tag pushed by hand](#pushing-a-tag-by-hand), set it in `release` too:

```sh
gh secret set MAPS_API_KEY --env release
```

The variable is unset in local builds and in a canary or nightly without the secret. The build has to pass there too.

### An APK with the Kotlin Toolchain

`kotlin-android-apk.yml` does the same for an Android app that builds with
[this fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). It runs
`./kotlin build -m <module> -v release` and leaves files with [the same names](#file-names) in the artifact
`android-apk`, so the jobs that publish them don't differ. It takes [the same secrets](#the-apks-secrets), has the same
output `built`, and runs on the same events.

The app module enables the plugin `app-version`, which gives the APK
[its version](toolchain/app-version.md#setting-the-version) and
[signs it](toolchain/app-version.md#signing-the-release). The workflow sets the environment variables that the plugin
reads and, for [the feature flags](toolchain/feature-flags.md), `CONVENTIONS_CHANNEL`.

In [the canary](#canary-and-nightly), this is the job `apk` of an app named `example` in the module `android-app`:

```yaml
jobs:
  apk:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-android-apk.yml@X.Y.Z
    with:
      app-name: example
      module: android-app
      version: ${{ needs.version.outputs.version }}
      channel: canary
    secrets:
      ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
      ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
      ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
      ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
```

The examples of [the nightly](#a-nightly-with-the-kotlin-toolchain) and of
[the release that promotes it](#promoting-an-app-on-the-kotlin-toolchain) have the same job.

The inputs `app-name`, `version`, `channel`, `commit`, `environment`, `attach-mapping` and `build-secret-names` are
[those of `android-apk.yml`](#signed-apk). Two are different:

| Input | Default | Meaning |
| --- | --- | --- |
| `module` | required | The name of the app module, as `./kotlin show modules` prints it |
| `working-directory` | `.` | The folder that holds the `kotlin` script, relative to the repository root |

What differs from Gradle:

- **One APK for all ABIs.** There is no input `abis`.
- **No Android Lint in this job.** [The nightly](#a-nightly-with-the-kotlin-toolchain) runs it, also on the release
  variant. On your machine, `./kotlin check lint -m <module> -v release` does.
- **No inputs for the JDK.** The app sets its JDK in `module.yaml`, under `settings.jvm.jdk`.
- **The build results are kept for the next run**, in [the same caches as the check](#what-is-kept-between-runs). Pull
  requests can read the caches of `main`. The key and its passwords are not in them, but the key's alias is, and so is
  what your build writes of [a secret of its own](#secrets-your-build-reads) into `build/`, such as generated code.

## Signing

An Android app's canary, nightly and release builds are signed from four secrets, kept in
[GitHub environments](#the-environments). [`android-apk.yml`](#signed-apk) and
[`kotlin-android-apk.yml`](#an-apk-with-the-kotlin-toolchain) read them there and sign with the action
`dev-marzahn/conventions/.github/android-signing`.

| Secret | Holds |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The keystore file, base64-encoded |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore's password |
| `ANDROID_KEY_ALIAS` | The signing key's alias in the keystore |
| `ANDROID_KEY_PASSWORD` | The signing key's password |

If the app [promotes nightlies](#promoting-a-signed-app), only `signing` needs them, and the key there also signs the
releases. If it releases from [a tag pushed by hand](#with-gradle), `signing` and `release` each hold secrets with these
names.

A pull request's jobs name neither environment, so they see no signing secret, even from a branch in the same
repository. A repository-level secret would reach any branch that edits a workflow.

The action checks and masks all four secrets, decodes the keystore into the runner's temporary directory and exports only
`ANDROID_KEYSTORE_FILE` to the job. The build step that signs takes `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` on its own `env`, so later steps do not see them. With Gradle,
[`conventions.android-app`](plugins.md#signing-the-release-build) reads all four to sign the `release` build type. With
the Kotlin Toolchain, [the plugin `app-version`](toolchain/app-version.md#signing-the-release) does.

### Storing the key

[Set up the environments](#the-environments) first. Keep the keystore outside the checkout. Set `keystore` to its path
and run this in an interactive terminal. If the app releases from [a tag pushed by hand](#with-gradle), write
`for env in signing release; do` instead, so that both environments get the same key. `gh` prompts for the other values
so passwords stay out of shell history.

```sh
(
  set -e
  keystore="$HOME/.keys/release.keystore"
  if [ ! -f "$keystore" ] || [ ! -r "$keystore" ] || [ ! -s "$keystore" ]; then
    printf 'Expected a readable, nonempty keystore: %s\n' "$keystore" >&2
    exit 1
  fi
  encoded=$(base64 < "$keystore")
  for env in signing; do
    printf '%s' "$encoded" | gh secret set ANDROID_KEYSTORE_BASE64 --env "$env"
    gh secret set ANDROID_KEYSTORE_PASSWORD --env "$env"
    gh secret set ANDROID_KEY_ALIAS --env "$env"
    gh secret set ANDROID_KEY_PASSWORD --env "$env"
  done
)
```

### Checking which key signed the APKs

After a change to the app's signing or its secrets, compare the certificates of the canary and the nightly with that of
your last release from before the change:

1. Wait for a canary and a nightly that started after the change was merged or the secret stored, and check on each run's
   page that it published:
   - The job `publish` is green, not skipped.
   - No notice starts with `No canary published from` or `No nightly published from`. A run
     [overtaken by a workflow change](#when-a-workflow-change-overtakes-a-run) or
     [older than its channel](#when-the-channel-is-on-a-newer-commit) has one, although its `publish` is green.

   If a run published nothing, wait for one that does. Until then, the commands of step 2 can download an APK from before
   the change, whose certificate proves nothing.
2. Print the certificates, with the version of your Android SDK's build tools in place of `37.0.0`. If you have released
   since the change, add the tag of the release before it after the last `gh release download`:

   ```sh
   apks=$(mktemp -d)
   gh release download canary --pattern '*.apk' --dir "$apks/canary"
   gh release download nightly --pattern '*.apk' --dir "$apks/nightly"
   gh release download --pattern '*.apk' --dir "$apks/release"
   find "$apks" -name '*.apk' -print \
     -exec "$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs {} \;
   ```

   The `certificate SHA-256 digest` must be the same for every file.

### Moving an app's secrets to `signing`

If an app's signing secrets are in `canary` or `release`, move them in this order:

1. Before the pin moves, [create `signing`](#setting-up-signing-and-publishing). Store in it
   [the key](#storing-the-key) of your releases and [the build's own secrets](#secrets-your-build-reads). GitHub never
   shows a stored secret, so you can't copy them from the old environment: you need the keystore, its passwords, the
   key's alias and the value of each build secret. `gh secret list --env signing` prints the names of the stored ones.
2. Move [the pin](../README.md#pinning-a-release) to a release whose `android-apk.yml` has
   [the default `signing`](#signed-apk). In the same pull request, remove `environment: canary` from the `apk` job of the
   promotion. If the app releases from [a tag pushed by hand](#with-gradle), pass `environment: release` to the `apk` job
   of the release.
3. After the merge, [check which key signed the APKs](#checking-which-key-signed-the-apks). If the digests differ,
   `signing` holds another key than the one your releases are signed with: store the right one and check again. Go on to
   step 4 only when they are the same.
4. Delete the signing secrets and the build's own secrets from `canary` and `release`. If the app releases from a tag
   pushed by hand, delete them only from `canary`, since `release` signs those releases: write `for env in canary; do`
   and leave out the commands for `release`. The signing secrets first:

   ```sh
   for env in canary release; do
     for name in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
       gh secret delete "$name" --env "$env"
     done
   done
   ```

   `gh` reports an error for a secret that an environment doesn't have, and the loop goes on. Then list what is left and
   delete each of the build's own secrets by its name, here `MAPS_API_KEY`:

   ```sh
   gh secret list --env canary
   gh secret delete MAPS_API_KEY --env canary
   gh secret list --env release
   gh secret delete MAPS_API_KEY --env release
   ```

If the pin moves before step 1, the first run that signs makes GitHub
[create `signing` without protection or secrets](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments#creating-an-environment).
Canaries and nightlies then end green and publish nothing, with only a warning in the run, and a release that is signed
there fails before its build. Do step 1 then: its commands also work on the environment that GitHub created. Afterwards
[start the nightly by hand](#the-apks-secrets). The next push builds a canary, or open the last canary's run and choose
**Re-run all jobs**. For a release, open the failed promotion and choose
[**Re-run failed jobs**](#when-a-promotion-is-refused).

### What fails

In `android-apk.yml`:

| Failure | Message |
| --- | --- |
| A release misses a signing or build secret, or has a blank one | `A release needs these missing secrets:` and each name |
| `BUILD_SECRET_1` or `BUILD_SECRET_2` is passed without a name for it | `has no name in build-secret-names` |
| `ANDROID_KEYSTORE_BASE64` is not base64 or decodes to nothing | `Failed to decode ANDROID_KEYSTORE_BASE64` |
| `app-directory` isn't the module that `apk-task` builds | `Expected one release build in`, then the directory and `found: none`: set [`app-directory`](#signed-apk) |
| `apk-task` builds more than one product flavor | `Expected one release build in`, then the directory and the builds found: name one flavor's task in `apk-task`, such as `:androidApp:assembleFreeRelease` |
| The build split into other ABIs than `abis` names, or made a universal APK too | `Expected these APKs in`, then the expected and the found ones |
| The app sets its own `versionName` or a `versionNameSuffix` | `has versionName '...', expected '...'`: [remove it](plugins.md#moving-an-app-to-it) |
| The build doesn't sign the APK | `is unsigned or its signature does not verify` |
| `attach-mapping` is `true`, but the app turns R8 off for its release build | `The build left no mapping file at` and the path: turn R8 on or leave `attach-mapping` out |
| The workflow runs on another event, such as `pull_request` | `android-apk.yml signs only on push, schedule or workflow_dispatch` |

In `kotlin-android-apk.yml`, the failures of the secrets, the signature, the `versionName` and the event have the same
messages, the last one with this workflow's name. These have a cause of their own:

| Failure | Message |
| --- | --- |
| `module` isn't an `android/app` module | `The build left no release APK at` and the path |
| The app module doesn't enable [`app-version`](toolchain/app-version.md#setting-the-version) | `is unsigned or its signature does not verify`, or, if the module sets up its signing itself, `has versionName '...', expected '...'` |

In a job of your own that runs the action and then Gradle:

| Failure | Message |
| --- | --- |
| A signing secret is missing or blank | The action: `Missing Android signing secrets:` and each missing name |
| The Gradle step omits `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` or `ANDROID_KEY_PASSWORD` | `conventions.android-app`: `Incomplete Android release signing configuration; missing environment variables:` and each missing name |

For failures during the Gradle build, see [the plugin's signing cases](plugins.md#signing-the-release-build).

## Desktop installers

`desktop-installers.yml` builds the installers of a Compose Desktop app from the app's own Gradle tasks. It is built for
Gloriana and Tessera, its first callers. It publishes nothing: it uploads the installers, and any
[extra files](#extra-files-with-the-installers) you name, as artifacts of the run, and the job that publishes the channel
or the release attaches them. An app that builds with the Kotlin Toolchain calls
[`kotlin-desktop-installers.yml`](#dmgs-with-the-kotlin-toolchain) instead.

| Input | Default | Meaning |
| --- | --- | --- |
| `app-name` | required | The first part of every file name: letters, digits, dots, dashes and underscores, starting with a letter or digit |
| `version` | required | `X.Y.Z`, or on `canary` and `nightly` also `X.Y.Z+<commit count>.<sha>` with a sha of 7 to 40 characters, as [`prerelease-version.yml`](#prerelease-version-and-publication) outputs it. A leading `v` is dropped. |
| `channel` | required | `canary`, `nightly` or `release`: whose [feature flags](flags.md) the build gets. The `env` at the top of the [canary and nightly examples](#canary-and-nightly) does not reach this workflow. |
| `commit` | the run's commit | The commit to build, as a full SHA |
| `macos-app-task` | empty | The Gradle task that leaves the macOS `.app`. It runs on an arm64 and an x64 Mac, and the workflow makes a dmg of each `.app`. |
| `msi-task` | empty | The Gradle task that leaves the msi |
| `deb-task` | empty | The Gradle task that leaves the deb |
| `linux-app-task` | empty | The Gradle task that leaves the Linux app directory. The workflow makes [the AppImage](#the-appimage) of it. |
| `appimage-desktop-entry` | empty | The AppImage's desktop entry, relative to the repository root. Required with `linux-app-task`. |
| `appimage-icon` | empty | The AppImage's icon, relative to the repository root. Required with `linux-app-task`. |
| `max-installer-mb` | empty | The most megabytes (1,000,000 bytes each) an installer may have, a whole number. A bigger one fails the build. Empty sets no limit. |
| `extra-files` | empty | Paths of [files to upload with the installers](#extra-files-with-the-installers), from the repository root, one per line. Every build job has to leave each file. |
| `java-version` | `25` | The JDK the build runs on |
| `java-distribution` | `zulu` | The JDK's distribution, as [`actions/setup-java`](https://github.com/actions/setup-java#supported-distributions) names it. Compose's release tasks need a JDK with a `jmods` folder, which Temurin 25 lacks. |
| `working-directory` | `.` | The directory holding the Gradle build, relative to the repository root |

An empty task skips its format, so an app that ships only for macOS passes `macos-app-task` alone and gets its two dmgs.
At least one task is required.

The workflow runs `./gradlew <task>` with no options, so set the options your build needs in `gradle.properties`. Each
task must leave exactly one `.app`, `.msi`, `.deb` or app directory in a module's `build/compose/binaries`, Compose's
default output directory. None or several fail the build.

### Installer names

| Installer | File | Artifact |
| --- | --- | --- |
| dmg for Apple silicon | `<app-name>-<label>-macos-arm64.dmg` | `desktop-installers-macos-arm64` |
| dmg for Intel Macs | `<app-name>-<label>-macos-x64.dmg` | `desktop-installers-macos-x64` |
| msi | `<app-name>-<label>-windows-x64.msi` | `desktop-installers-windows-x64` |
| deb | `<app-name>-<label>-linux-x64.deb` | `desktop-installers-linux-x64` |
| AppImage | `<app-name>-<label>-linux-x64.AppImage` | `desktop-installers-linux-x64` |

The label is `canary` or `nightly` on those channels, so download links stay the same from build to build. For a release
it is the version, as in `example-102.12.0-macos-arm64.dmg`.

### The version in the app

The workflow passes the version and the channel to Gradle as properties:

| Gradle property | Holds | In a nightly, for example |
| --- | --- | --- |
| `conventionsVersion` | The `version` input without a leading `v`, to show in the app | `102.11.0+5.abc1234` |
| `conventionsPackageVersion` | Only its `X.Y.Z`, for `packageVersion`: a dmg and an msi don't accept the longer form | `102.11.0` |
| `conventionsChannel` | The `channel` input, which [`conventions.feature-flags`](flags.md) reads | `nightly` |

Read the first two in the desktop module's `build.gradle.kts`, with a fallback for local builds. This example hands the
full version to the app as the system property `app.version`. It also adds the module that
[the checks of each installer](#what-is-checked-in-each-installer) need:

```kotlin
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

compose.desktop {
    application {
        mainClass = "com.example.app.MainKt"
        jvmArgs("-Dapp.version=${providers.gradleProperty("conventionsVersion").getOrElse("1.0.0")}")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Example"
            packageVersion = providers.gradleProperty("conventionsPackageVersion").getOrElse("1.0.0")
            modules("java.instrument")
        }
    }
}
```

### The AppImage

In the desktop entry, `Exec` starts with the name of the app's launcher, which is its `packageName`. Put a name with a
space in double quotes. `Icon` is a name without a path or file extension.

```ini
[Desktop Entry]
Type=Application
Name=Example
Exec=Example
Icon=example
Categories=Utility;
```

### What is checked in each installer

A build job uploads its installers only after three checks:

- **The macOS signature:** `codesign --verify --deep --strict` has to accept the app in the finished dmg. An unsigned
  Apple silicon app fails, because Apple silicon Macs don't run it. An unsigned Intel app passes, and the log says that
  it is unsigned. A broken signature fails on both. An ad hoc signature, which Compose gives an Apple silicon app that
  has no signing identity, passes.
- **The classes:** for every installer it built, the job loads each class in the app's jars on the Java runtime packed
  with the app. No code of the app runs. A class that doesn't load, or that Java's verifier refuses, fails the check. A
  class passes unchecked if the class it lacks is from a package of which the app ships nothing: the check takes that
  for an optional library that the app doesn't ship. If the app ships other classes of that package, the check fails,
  because a part of a shipped library is missing.
- **The first screen:** the job starts the app from every installer it built, with an empty home directory. On Linux it
  uses a virtual display. The app has 90 seconds to show a window with a drawing of at least two colours. The job reads
  the app's output until five seconds after that. An uncaught exception or a `LinkageError`, such as a `VerifyError`,
  fails the check even if the app keeps running. The job then asks the app to end, which it has to do within 10 seconds.

If a check fails, the job fails and uploads nothing. With `installers` in the `needs` of the job that publishes, as in
the examples for [a canary or nightly](#installers-in-a-canary-or-nightly) and [a release](#installers-in-a-release),
nothing is published.

The app needs the module `java.instrument`, through which the job loads the classes and sees what the app has drawn. Add
it to `nativeDistributions`, as in [the example above](#the-version-in-the-app). The check of the classes needs nothing
else from the app, neither an input nor a list of exceptions: an app with that module changes only its pin to get it.

The check of the classes doesn't find these:

- A call to a missing class or method. The class that makes the call can load, and the error comes when the call runs.
- A whole library that was left out by mistake or that ProGuard removed. The log names a class that can't load without
  the library, but not one that only calls it.
- A module of the JDK that is missing from the packaged runtime. The log names a class that can't load without it, in the
  same words as for a library.
- A broken class outside the jars on the app's class path.
- A broken class for another Java version in a multi-release jar. Only the classes for the app's Java version are
  checked.
- A broken copy of a class that the packaged runtime has too. The app uses the runtime's.

The check of the first screen has limits:

- An app that draws part of its first screen and then swallows an error passes.
- A `LinkageError` in the output fails the check even if the app handled it.
- On Windows, the check can miss a process that the app leaves behind, if the process that started it lived less than
  0.1 seconds.

### When an installer fails a check

The run shows the error as an annotation, and `<file>` in it is the installer's name. If the app's start failed, its
output is in the log of the step `Start the apps`, under `The output of <file>`. For a signature, the log of the step
`Build the dmg` has all that `codesign` said.

Each refused class has an error of its own, and the job still checks the first screen after it.

The log of `Start the apps` also names each class that passed unchecked, whether or not the job fails:
`<file>: the app's class <class> is not checked: it needs <missing class>, whose library the app does not ship`. If the
app needs that library, add it to the app's dependencies, or keep it in the ProGuard rules. If the missing class is one
of the JDK's, such as `java.sql.Wrapper`, add its module to `modules(...)`.

| Message | Likely cause | What to do |
| --- | --- | --- |
| `<file>: the app's class <class> does not load: ` and a `VerifyError`, `IncompatibleClassChangeError` or `ClassFormatError` | ProGuard changed the class so that Java refuses it | [Correct the ProGuard rules](#a-class-refused-after-proguard) |
| `<file>: the app's class <class> does not load: java.lang.NoClassDefFoundError: ` and a missing class | The app ships other classes of the missing class's package, but not this one. ProGuard removed it, or a dependency that has it is missing or has the wrong version. | [Find out whether ProGuard removed it](#a-class-refused-after-proguard). If it did, keep the missing class. If not, correct the dependency. |
| `<file>: the app's class <class> does not load: java.lang.UnsupportedClassVersionError: ` and a reason | The class is compiled for a newer Java than the packaged runtime | Package a newer runtime, which is the one of `java-version` unless your build sets another, or use a version of the library for the older Java |
| `<file>: the app's class <class> does not load: ` and another error | ProGuard changed the class or one it uses, or the versions of two dependencies don't fit together. An `IllegalAccessError`, for example, can say that the class can't access its superclass. | [Find out whether ProGuard caused it](#a-class-refused-after-proguard) |
| `<file>: the app's classes could not be checked` | The app ended before its classes were loaded, or the check itself failed. With ` within 300 seconds` at the end, loading them took longer than that. | Read the output. If its stack trace names `EveryClass`, correct the check in this repository's `.github/desktop-installers/launch/`. After the time limit, rerun the failed job once. |
| `<file>: the app failed: ` and a `VerifyError`, `IncompatibleClassChangeError` or `ClassFormatError` | ProGuard changed a class of the release build so that Java refuses it | [Correct the ProGuard rules](#a-class-refused-after-proguard) |
| `<file>: the app failed: ` and another exception | The app threw it and didn't catch it, or logged a `LinkageError`. After a `NoClassDefFoundError` or `NoSuchMethodError`, look for a class that ProGuard removed or a module missing from `modules(...)`. | Follow the stack trace in the output |
| `<file>: the app did not draw its first screen within 90 seconds` | The app swallowed an error, waits for something that a fresh machine lacks, or shows no window or only one colour | Read the output, then start the packaged app with an empty home directory |
| `<file>: the app exited with status <n> before it was asked to end` | The app crashed or ended itself | Read the output for the reason |
| `<file>: the app was still running 10 seconds after it was asked to end` | A shutdown hook hangs, or a process that the app started still runs | Let the hook return, and end the app's processes in it |
| `<file>: the app's runtime lacks the module java.instrument: add it to modules(...) in nativeDistributions` | The module isn't in the packaged runtime | Add `modules("java.instrument")`, as in [the example](#the-version-in-the-app) |
| `<file>: the app could not be installed` | The installer is damaged, a dmg stayed busy, a deb needs a package that `apt-get` can't find, or an msi or deb doesn't hold exactly one `app/*.cfg` | Read the installer's error in the output. If it is `Resource temporarily unavailable` for a dmg, `hdiutil` was busy at all five tries: rerun the failed job. |
| `<file>: the check could not look at the app's first screen` | The check itself failed, for example on a skiko version that it can't read | Read the stack trace in the output and correct the check in this repository's `.github/desktop-installers/launch/` |
| `<file>: the signature of <App>.app is not valid: a sealed resource is missing or invalid` | The build added, changed or removed files in the app's `Contents` after signing it. The log names them. | [Sign the app last](#files-added-after-signing) |
| `<file>: the signature of <App>.app is not valid: ` and `invalid Info.plist (plist or signature have been modified)` or `invalid signature (code or signature have been modified)` | The build changed the app's `Info.plist` or its main program after signing it | [Sign the app last](#files-added-after-signing) |
| `<file>: the signature of <App>.app is not valid: unsealed contents present in the bundle root` | The app holds a file or folder beside `Contents` | Move it into a folder in `Contents`, such as `Contents/Resources`, then [sign the app](#files-added-after-signing) |
| `<file>: the signature of <App>.app is not valid: code object is not signed at all` | The Apple silicon app is unsigned, or a program or library in the app of either Mac is. For the second, the log names it after `In subcomponent:`. | Sign it, then [sign the app](#files-added-after-signing) |
| `<file>: the signature of <App>.app is not valid: ` and another reason | `codesign` refused the app for that reason, for example because the build replaced the main program or removed `Contents/_CodeSignature` | Read all that `codesign` said in the log, correct what it names and [sign the app last](#files-added-after-signing) |
| `hdiutil could not open <file>: ` and a reason | macOS couldn't open the finished dmg, so its signature wasn't checked. If the reason ends in `Resource temporarily unavailable`, `hdiutil` was busy and the job had already tried five times, five seconds apart. For any other reason it doesn't try again. | If it was busy, rerun the failed job. For another reason, rerun it once, which makes the dmg again. If that fails too, run this repository's `.github/desktop-installers/create-dmg.sh <app> <output-file>` on a Mac with the `.app` from your `macos-app-task`. If it fails there too, the cause is in the app or in how the dmg is made: follow the script's output. If it succeeds, the cause is in the job's runner: compare the output with the log of the step `Build the dmg`. |

#### A class refused after ProGuard

An error with `does not load` names the class, whichever screen uses it. For `the app failed`, the class is in the stack
trace in the output.

To find out whether ProGuard caused the error, check the app without ProGuard. If the macOS app packs the class too, you
can do that on a Mac. Build the `.app` with Compose's task `createDistributable`, then run these commands in a checkout
of this repository at the release you pin. They need JDK 17 or newer, and the app opens for a few seconds:

```sh
.github/desktop-installers/create-dmg.sh <app> /tmp/example.dmg
.github/desktop-installers/launch/check.sh /tmp/example.dmg
```

A class that only the Windows or Linux app packs, for example from a dependency for that platform, gives no error on a
Mac, with or without ProGuard. Build that platform's installer without ProGuard, for example with Compose's task
`packageMsi` or `packageDeb`, and pass it to `launch/check.sh` there. The script takes an msi on Windows, in Git Bash,
and a deb or AppImage on Debian or Ubuntu, where it needs `xvfb-run`. It installs a deb with `sudo` and leaves it
installed.

If the error is gone without ProGuard, ProGuard caused it. If it is still there, look for dependencies whose versions
don't fit together.

In a rules file of the desktop module, keep the class with `-keep`, or switch off the optimization that broke it with
`-optimizations`. Pass the file to Compose:

```kotlin
compose.desktop {
    application {
        buildTypes.release.proguard {
            configurationFiles.from(layout.projectDirectory.file("proguard-rules.pro"))
        }
    }
}
```

To check your correction, repeat the check that showed the cause on a build with ProGuard. For the `.app`, that is
Compose's task `createReleaseDistributable`.

#### Files added after signing

Compose signs an Apple silicon app when it packages it, and an Intel app only with a signing identity. If your build then
adds or changes a file in a signed app, such as a browser's libraries, sign again as the last step of the task you pass
as `macos-app-task`. If you added files to a bundle in the app, such as `Contents/runtime`, sign that bundle first. Put
no files directly in `Contents` or beside it in the app's root: `codesign` refuses to sign the app then.

These commands sign an app ad hoc, keep the entitlements it was signed with, and check it as the workflow does:

```sh
codesign --force --preserve-metadata=entitlements --sign - Example.app
codesign --verify --deep --strict --verbose=1 Example.app
```

For an app with a signing identity, pass the identity to `--sign` instead of `-`, and add `--options runtime` and
`--timestamp`, as Compose does. Apple's notarization requires both, and the workflow's check passes without them.

### What the workflow leaves out

The workflow signs and notarizes nothing. An app has only the signature that its Gradle task gives it.

A check that only one app needs, such as whether its native libraries are in the package, belongs in that app's Gradle
tasks. Make it part of the task you pass, so that its failure fails the build.

### Installers in a canary or nightly

Change [the canary or nightly workflow](#canary-and-nightly) you have:

1. Add the job `installers` under `jobs:`. For a nightly, set `channel: nightly`.
2. Add `installers` to the `needs` of `publish`, so that a failed build or check publishes nothing.
3. Pass `assets-artifact: desktop-installers-*` to `publish-prerelease.yml`.

For a canary with all five installers, the two jobs are then as follows. Without a `smoke` job, leave its name out.

```yaml
  installers:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/desktop-installers.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.version.outputs.version }}
      channel: canary
      macos-app-task: ':desktopApp:createReleaseDistributable'
      msi-task: ':desktopApp:packageReleaseMsi'
      deb-task: ':desktopApp:packageReleaseDeb'
      linux-app-task: ':desktopApp:createReleaseDistributable'
      appimage-desktop-entry: desktopApp/packaging/example.desktop
      appimage-icon: desktopApp/packaging/example.png
  publish:
    needs: [version, smoke, installers]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      built-version: ${{ needs.version.outputs.version }}
      assets-artifact: desktop-installers-*
```

If `publish` already attaches [an APK](#signed-apk), name both artifacts in one pattern:
`'{android-apk,desktop-installers-*}'`.

GitHub can be short of arm64 Mac runners, and then cancels the build job.
[`retry-unacquired-jobs.yml`](#when-github-has-no-runner) reruns a canary, nightly or promotion that this happens to.

### Installers in a release

When you [release a nightly](#promoting-a-nightly), build the installers again from its commit. The version and the
feature flags are compiled into the app, so the nightly's own files would show the nightly's version. The tests don't
run a second time.

Add the job `installers` between the job that calls `promote-nightly.yml`, here `check`, and the one that calls
`publish-promotion.yml`, here `release`. Pass the same tasks, AppImage files and
[`extra-files`](#extra-files-with-the-installers) as in your nightly:

```yaml
  installers:
    needs: check
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/desktop-installers.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.check.outputs.version }}
      channel: release
      commit: ${{ needs.check.outputs.commit }}
      macos-app-task: ':desktopApp:createReleaseDistributable'
      msi-task: ':desktopApp:packageReleaseMsi'
      deb-task: ':desktopApp:packageReleaseDeb'
      linux-app-task: ':desktopApp:createReleaseDistributable'
      appimage-desktop-entry: desktopApp/packaging/example.desktop
      appimage-icon: desktopApp/packaging/example.png
  release:
    needs: [check, installers]
    permissions:
      contents: write
      id-token: write
      attestations: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.check.outputs.commit }}
      version: ${{ needs.check.outputs.version }}
      assets-artifact: desktop-installers-*
```

If GitHub cancels a build job because it has no runner, nothing is published until a rerun gets one.
[`retry-unacquired-jobs.yml`](#when-github-has-no-runner) reruns the release if its `workflows:` list names the promotion
workflow. Otherwise, re-run the failed jobs by hand.

### Extra files with the installers

If the Gradle build of your installers also makes other files, name them in `extra-files`. They are then attached to the
canary, nightly or release beside the installers.

This canary job builds the dmgs of an app that bundles ffmpeg, and attaches the library's source archive with them:

```yaml
  installers:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/desktop-installers.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.version.outputs.version }}
      channel: canary
      macos-app-task: ':desktopApp:createReleaseDistributable'
      extra-files: |
        desktopApp/build/ffmpeg/ffmpeg-source.tar.gz
```

The job `publish` needs no change if its `assets-artifact` already takes `desktop-installers-*`, as in
[the canary with all five installers](#installers-in-a-canary-or-nightly): each file is in the same artifact as the
installers, under its own name.

Write one path per line, from the repository root even if you set `working-directory`, with forward slashes. A path can
have spaces. Folders, symbolic links, patterns such as `*.tar.gz` and paths with `..` don't work. The files aren't
checked like the installers and don't count towards `max-installer-mb`.

**Every build job of the call has to leave each file.** There is one job for each artifact in
[the table of names](#installer-names), so `macos-app-task` alone already starts two. The workflow runs only the tasks
you pass, so let them depend on the task that writes the file.

The jobs' copies must also have the same content, or the publish stops with
[`Duplicate asset:`](#checksums-and-file-names). An archive that records when it was packed differs from job to job.

**If only one system makes a file**, call the workflow twice, from two jobs with names of their own: once with that
system's tasks and `extra-files`, and once with the other tasks. Keep `deb-task` and `linux-app-task` in the same call,
since both upload the artifact `desktop-installers-linux-x64` and the later upload replaces the earlier one. Add both jobs
to the `needs` of the job that publishes. Its pattern `desktop-installers-*` takes the artifacts of both.

A build job fails and uploads nothing, its installers included, with one of these errors:

| Message | What to do |
| --- | --- |
| `extra-files takes paths of regular files that the build leaves, from the repository root. These are not: <paths>` | Correct the paths, or make the tasks you pass write the files on every system of the call |
| `extra-files must each have a file name of their own. An installer or another extra file has the name of: <paths>` | Give each file a name that no other file in the job has. On macOS and Windows, names that differ only in upper and lower case clash too. |

### DMGs with the Kotlin Toolchain

`kotlin-desktop-installers.yml` builds the two dmgs of a desktop app that builds with
[this fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). It runs one job on GitHub's
`macos-15` for Apple silicon and one on `macos-15-intel` for Intel Macs, each with a limit of 60 minutes. Each job runs
`./kotlin package -m <module> --format=dmg`, then [checks the dmg](#what-is-checked-in-each-installer) and uploads it
under the [same file and artifact names](#installer-names) as `desktop-installers.yml`. It builds no msi, deb or AppImage.

| Input | Default | Meaning |
| --- | --- | --- |
| `app-name`, `version`, `channel`, `commit` | | The same as [for `desktop-installers.yml`](#desktop-installers) |
| `module` | required | The name of the desktop module, as `./kotlin show modules` prints it |
| `checks` | empty | The names of [checks to run before the dmg is built](#checks-before-the-dmg), one per line |
| `working-directory` | `.` | The folder that holds the `kotlin` script, for a project that isn't at the repository's root |

The desktop module's `module.yaml` needs the product `jvm/app` and these settings:

```yaml
product: jvm/app

settings:
  jvm:
    desktopApp:
      name: Example
      jdkModules: [ java.instrument ]
      macos:
        bundleId: com.example.app
```

- `macos.bundleId` is required for a dmg.
- `java.instrument` lets the job load the app's classes and see its first screen. If it is missing, the error names
  `modules(...) in nativeDistributions`, its place in a Gradle build. Here it belongs in `jdkModules`.
- `name` is the app's name on the Mac, by default the name of the module. The dmg's file name doesn't depend on it.

The [toolchain's reference](https://github.com/dev-marzahn/kotlin-toolchain/blob/no-gradle/docs/src/reference/module.md#settingsjvmdesktopapp)
lists the other settings.

The build gets the version, without a leading `v`, in the environment variable `CONVENTIONS_VERSION` and the channel in
`CONVENTIONS_CHANNEL`. The toolchain reads neither of them itself. Two plugins do:

- `app-version` gives the dmg and the app's code [the version](toolchain/app-version.md#setting-the-version). Without it,
  the app has the version in `settings.jvm.desktopApp.version`, by default `1.0.0`, in every channel.
- `feature-flags` turns on [the channel's feature flags](toolchain/feature-flags.md#using-it).

Both are [named in `project.yaml`](toolchain/plugins.md#naming-them-in-projectyaml) with the release you pin. In an app
that is a single module, its `module.yaml` then enables them:

```yaml
plugins:
  app-version: enabled
  feature-flags: enabled
```

With more modules, the plugins' pages say which module enables which.

In a canary or nightly, this job takes the place of `installers` in [the example](#installers-in-a-canary-or-nightly),
and the job `publish` stays as it is there. For a nightly, set `channel: nightly`.

```yaml
  installers:
    needs: version
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-desktop-installers.yml@X.Y.Z
    with:
      app-name: example
      module: desktop-app
      version: ${{ needs.version.outputs.version }}
      channel: canary
```

In a [release](#installers-in-a-release), it is this job, and the jobs `check` and `release` stay as they are there:

```yaml
  installers:
    needs: check
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/kotlin-desktop-installers.yml@X.Y.Z
    with:
      app-name: example
      module: desktop-app
      version: ${{ needs.check.outputs.version }}
      channel: release
      commit: ${{ needs.check.outputs.commit }}
```

If a build leaves no dmg, or more than one, the job fails with
`./kotlin package must leave one DMG of the module <module> in build/tasks, but left <n>`. A dmg of an earlier run
doesn't count. For the errors of the checks, see [when an installer fails a check](#when-an-installer-fails-a-check).
Where a remedy there names a task, an input or a setting of a Gradle build, do this instead:

- **A module missing from `modules(...)`:** add it to `jdkModules`.
- **`UnsupportedClassVersionError`:** the packaged runtime is made from the module's JDK. Set a newer one in
  `settings.jvm.jdk.version` of its `module.yaml`, or use a version of the library for the older Java.
- **`hdiutil could not open <file>`, again after a rerun:** run `./kotlin package -m <module> --format=dmg` on a Mac and
  open the dmg it leaves in `build/tasks`. If that fails too, the cause is in the app or in how the toolchain makes the
  dmg. If it opens, the cause is in the job's runner: compare the output with the log of the step `Build the dmg`.

Each Mac keeps [caches of its own](#what-is-kept-between-runs).

#### Checks before the dmg

`./kotlin package` runs none of the project's checks. Name those that a dmg must not be built without in `checks`, in the
canary, the nightly and the release:

```yaml
    with:
      checks: |
        detekt
        copyPaste
```

Each job runs `./kotlin check` for one name after the other, on both Macs and with the version and channel of the dmg.
At the first check that fails, the job fails and builds no dmg. It does the same at a name that the project doesn't
have, with `Unknown check '<name>'` in the log of the step `Run the project's checks`. `./kotlin show checks` prints the
names.

## Moving from release-workflows

A caller of `dev-marzahn/release-workflows` changes only its `uses:` lines, to
`dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z` and
`dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z`. Every input it passes is accepted here:

| `release-workflows` input | Here | Change |
| --- | --- | --- |
| `channel` (required) | `channel` (required) | None |
| `app-name` (required) | `app-name` (optional) | Ignored: the title here does not name the app. Drop it when convenient. |
| `built-version` | `built-version` | None |
| `assets-artifact` | `assets-artifact` | None |
| `extra-notes` | `extra-notes` | None |

`prerelease-version.yml` takes no inputs in either repository, and both output `version`. See
[Prerelease version and publication](#prerelease-version-and-publication) for the title format and how to read
the version with or without a stable tag.

## Testing a change

On every pull request, `Workflow tests` runs `actionlint` on the workflows and on the sample callers in
`.github/prerelease/tests/sandbox-promotion/.github/workflows/` and
`.github/android-apk/tests/sandbox/.github/workflows/`. It also runs the workflow tests that read a file the pull
request changes. It runs all of them on a push to `main` that touches `.github/` or this page, in
[this repo's nightly](../CONTRIBUTING.md#testing), and on a pull request that changes `.github/workflow-tests/` or
`workflow-tests.yml`.

`.github/workflow-tests/tests.json` lists the tests under `jobs`, by the job that runs them. A new test needs an entry
there:

| Key | Meaning |
| --- | --- |
| `script` | The test. It reads every file in its own folder. |
| `reads` | The other files and folders it reads, those that its scripts call included |
| `runs` | The files named like a test that it runs or sources itself |

`startedByHand` lists the sandbox tests, which no job runs.

A file under `.github/` that is not in `tests.json` fails the run with its name if it is named like a test: `test*`,
`*-test` or `*_test` with the ending `.sh` or `.py`, or `*.test.mjs`. Each test runs in a copy of the checkout that
holds only the files of its entry, so a file missing from `reads` fails the test when it needs that file. Keep each job
under 5 minutes, its time limit. To run a test the same way on your machine:

```sh
.github/workflow-tests/workflow-tests.py run .github/pr-size/test.sh
```

`.github/workflow-tests/test.sh` checks the picking and the copies on a small repo.
`.github/links/test_links.py` checks that every symbolic link in the repo leads to a file or folder in it. It reads the
whole repo, so it runs on every pull request.
`.github/smoke/test.sh` judges recorded device logs.
`.github/kotlin-smoke/test.sh` checks that an app that isn't shrunk fails the build, and that a walk ended at its limit
names its last test lines. It has stand-ins for the `kotlin` script, `adb` and `timeout`.
`.github/doc-examples/test.sh` checks [the environment](#the-environments) of each example on this page that signs an
APK or publishes to npm.
`.github/npm/test.sh` packs a small package and publishes it to a registry in a local container. It needs Docker,
Node.js, `npm` and `jq`.
`.github/docker-images/test.sh` builds, promotes and tags small images in a registry in a local container, against a
simulated GitHub. It needs Docker, `jq`, `curl` and `zip`.
`.github/runner-retry/test.sh` runs the retry script against a simulated GitHub, with recorded runs among its cases.
`.github/flaky-tests/test.sh` runs the script that judges failed tests against a simulated GitHub too.
`.github/desktop-installers/test.sh` checks the inputs, file names, size limit, signature check and
[extra files](#extra-files-with-the-installers) against a simulated Gradle build, `hdiutil` and `codesign`. It needs
`jq`.
`.github/desktop-installers/launch/test.sh` starts a stand-in app from a dmg, msi, deb and AppImage, and breaks it in
ways that [the check of the first screen](#what-is-checked-in-each-installer) has to catch.
`.github/desktop-installers/launch/test-classes.sh` packs classes in the stand-in app that the check of the classes has
to refuse, accept or name as unchecked. For both, the tools of macOS and Windows are simulated. Both run only on Debian
or Ubuntu, install and remove a small deb, and need a JDK, `xvfb-run` and `sudo`.
`.github/release-gating/test-report/test.sh` checks [the list of failed and skipped tests](#failed-and-skipped-tests)
against recorded reports of Gradle, Vitest, `bun test` and Playwright, and handwritten ones for device tests. It also
checks [when the reports fail a job](#when-the-reports-fail-a-device-test-job).
`.github/release-gating/device-tests/test.sh` checks [the time limit](#the-time-limit-of-a-device-test-run) and
[the device's last test lines](#the-devices-last-test-lines) with a simulated Gradle and `adb` and a handwritten device
log. It needs `timeout` and `uuidgen`.
`.github/android-apk/test.sh` checks the inputs and secrets of `android-apk.yml` and needs Python with PyYAML.
`.github/android-apk/test-collect.sh` checks and names small APKs that it makes with the Android SDK in `ANDROID_HOME`.

`.github/command-setup/test.sh` runs the steps of `command-check.yml` in a scratch repository, and
`.github/command-nightly/test.sh` those of `command-nightly.yml`. Checkouts, the setup of Bun and Node.js, `apt-get`,
`bun` and the GitHub API are simulated. Both need `jq` and Python with PyYAML, and the first also needs Node.js.
`.github/kotlin-setup/test.sh` runs the steps of `kotlin-check.yml` the same way, with a stand-in for the project's
`kotlin` script. It checks the command that runs, the cache keys, the files' times and what becomes of a failed test, and
needs `jq` and Python with PyYAML too.
`.github/kotlin-nightly/test.sh` does so for `kotlin-nightly.yml`. It checks the channel of each job, that a failed job
leaves the others running, that a heavy run without a test fails, and that a commit with a green nightly is skipped.
`.github/kotlin-android-apk/test.sh` does so for `kotlin-android-apk.yml`, with a throwaway key. It checks the files'
names, version and signer, the missing secrets on each channel, and the builds that must upload nothing. It also needs
a JDK, `openssl` and the Android SDK in `ANDROID_HOME`.
`.github/kotlin-desktop-installers/test.sh` does so for `kotlin-desktop-installers.yml`, with `hdiutil`, `codesign` and
the check of the first screen simulated too. It checks the version and channel that the build gets, the names of the
installers, and that a build without exactly one dmg, with a broken signature or with a failed or unknown check uploads
nothing.

`Workflow tests` also runs `.github/desktop-installers/test-appimage.sh`, which packages a stand-in app as an AppImage
and starts it with arguments. It runs only on x64 Linux.

`Workflow tests` also runs two scripts for the [Vitest action](#in-a-vitest-repo). Both install Vite+ from npm and need
Node.js, `npm` and `jq`:

- `.github/flaky-tests/test-action.sh` runs the whole action on a small repo against the simulated GitHub. It also needs
  Python with PyYAML.
- `.github/flaky-tests/vitest/test.sh` checks which failed tests a change can reach, and when nothing is forgiven, on
  each version in `.github/flaky-tests/vitest/vitest-of-vite-plus.json`.

To check the nightly and release on a pull request, add one of these labels, then remove it. Every release they
run uses `dry-run: true`, which skips the job `publish` and its review.

- `release-gating-self-test`: on a fresh commit, check that the Android fixture passes on API 26 and 37.0
  and the rules jobs start no emulator. After a successful run, reapply the label on the same commit to see
  both workflows skip the suite.
- `release-gating-device-failure`: run a failing device test in a nightly and a release, and four planted cases in a
  nightly each, all on API 26. The run always ends red, after about half an hour. It is right when both of these hold:
  - The device test jobs of `nightly` and `release` fail and name `OutcomeDeviceTest#passesOnlyInThePassingFlavor`, and
    `release` skips its `prepare` job. No job checks this for you.
  - The last job, `Every planted case failed in its device test job, for its own cause`, passes. Otherwise its errors name
    each wrong case, with how its job ended or the line its log lacks.

  | Planted case | What its device test job has to show |
  | --- | --- |
  | `StartupCrash`: the app crashes as it starts | `A test report holds no test, so nothing shows that the tests ran.` |
  | `CutOffBetweenTests`: the run ends between two tests | `The test command passed, but its reports hold a failed test.` |
  | `ProcessEndsBeforeTest`: a test's process ends before the test starts | `ProcessEndsBeforeTestTest#secondTest` as a failed test |
  | `HangOutsideTest`: the run hangs before a test starts | `The device tests were ended at their time limit.` |
- `release-non-gradle-self-test`: check that a release [without Gradle](#without-gradle) skips the `tests` and
  `device-tests` jobs and lists two files in the `prepare` job's log: the artifact's, and the repo's `.gitignore` as
  `gitignore`.

To run `command-check.yml` and `command-nightly.yml` on a pull request, add one of these labels, then remove it:

- `command-check-self-test`: check that the versions, a system package, the Vitest test in
  `.github/command-setup/fixture` and the name `check / Run fastCheck` are right. The run must be green.
- `command-check-failure`: plant a failed test, a failed command and a failed command in `run-after`. The run always
  ends red: it is right when its last job, `Only the planted failures failed, each in its own step`, passes.
- `command-nightly-self-test`: run a list of two jobs, one of them with a skipped test for the summary, and a list that
  a command prints. The run must be green. Reapplied on the same commit after a green run, the label skips the jobs.
- `command-nightly-failure`: plant a failed test, a job without a report, a job over its time limit and a mistake in
  the list. The run always ends red: it is right when its last job,
  `Only the planted failures failed, and their files were kept`, passes.

Add the `kotlin-check-self-test` label to a pull request to run `kotlin-check.yml` on the projects in
`.github/kotlin-check/samples`, then remove it. `check` and `unchanged` run one after the other on `healthy`, a library
for the JVM and Android with an app for each and a heavy test that would fail. Both must pass, and `unchanged` must
compile nothing. The `broken` jobs must fail, one each for a compile error in a module without tests, a detekt finding, a
copied block and a failed test. The `on-changed-files` jobs run detekt on the changed files only. The one on
`detekt-finding` must pass, as long as the pull request leaves the sample's `src/Sizes.kt` alone. The one on
`changed-finding` must fail: its `baseBranch` names a commit older than the sample, so its finding always counts as
changed. It is written `HEAD-0-g<commit>`, which git reads as that commit, because the plugin puts `origin/` in front.
The run always ends red: it is right when its last job,
`Only the broken samples failed, each for its own cause`, passes. The samples share the `kotlin` script in
`.github/kotlin-setup/`, and link to the plugins and to `testing` in `toolchain/`, so each sample that compiles also
runs the tests of the plugins it lists. The callers don't grant `issues: write`, so no run opens an issue.

Add the `kotlin-nightly-self-test` label to a pull request to run `kotlin-nightly.yml`, then remove it. `healthy` starts
after a `kotlin-check.yml` run on `.github/kotlin-nightly/samples/library` and must pass, device tests on API 26 and 37.0
included. Its fast check must compile nothing. `unchanged` then runs on the same files without the device tests, and no
job of it may compile anything. The other callers must fail, one each for a failed fast test, a failed heavy test, an
Android Lint error in two modules, an Android Lint error that only the release variant has, and a device test run that
fails, that hangs until the time limit and in which no test ran. `publish-after-release-lint-error` stands for a
caller's publish job and must be skipped. The run always ends red, after about half an hour: it is right when its last
job, `Only the planted breaks failed, each for its own cause`, passes. That job looks for each cause in the logs.

Add the `pr-size-self-test` label to a pull request to run `pr-size-self-test.yml` with a limit of 1.
More than one counted line fails the check unless the pull request also has the `oversize` label.
Remove `pr-size-self-test` afterwards. To try another limit, dispatch it on the branch with a `limit` input:

```sh
gh workflow run pr-size-self-test.yml --repo dev-marzahn/conventions --ref <branch> -f limit=<lines>
```

Add the `android-signing-self-test` label to a pull request to run `android-signing-self-test.yml`, then remove it.
It builds the fixture app in `.github/android-signing/fixture` unsigned, signs it through the action with a
throwaway keystore and step-level secrets, checks the APK's certificate with `apksigner`, and checks that a later
step sees `ANDROID_KEYSTORE_FILE` and none of the four signing secrets. It names no environment and reads no secret.

Add the `android-apk-self-test` label to a pull request to run `android-apk.yml` on the apps in
`.github/android-apk/tests/sample` with a throwaway key, then remove it. It builds a canary with a build secret and a
mapping file, and a release split by ABI, and checks the files' names, versions and signer. A nightly with a blank
signing secret must build nothing. A release without its build secret, `broken`, must fail. The run always ends red: it
is right when its last job, `Only the broken caller failed, for its own cause`, passes.

Add the `kotlin-android-apk-self-test` label to a pull request to run `kotlin-android-apk.yml` on the app
`toolchain/samples/app-version-android` with a throwaway key, then remove it. It builds a canary with a mapping file and
then a release, and checks the files' names, versions and signer. A canary with a blank keystore must build nothing. Two
callers must fail: `no-secrets`, a release without its key and its build secret, and `library`, whose module leaves no
APK. The run always ends red: it is right when its last job, `Only the broken callers failed, each for its own cause`,
passes.

Add the `smoke-self-test` label to a pull request to run `smoke.yml` on API 26 and 37.0, then remove it. It walks the
app in `.github/smoke/fixture` once healthy and once with a planted crash at start. The run always ends red: it is
right when its last job, `Only the planted crashes failed`, passes.

Add the `kotlin-smoke-self-test` label to a pull request to run `kotlin-smoke.yml` on the project in
`.github/kotlin-smoke/sample`, then remove it. The `healthy` jobs walk its app on API 26 and 37.0 as a canary and must
pass. `crashing` walks it as a nightly, whose flag makes it crash at start. Each `broken` job has another walk: one
freezes the app, one hangs until the walk's time limit, and one has only a skipped test. The run always ends red: it is
right when its last job, `Only the planted breaks failed, each for its own cause`, passes. That job looks for each cause
in the reports. The sample links to the feature flag plugin and to `testing` in `toolchain/`, which the plugin's tests
need.

Add the `desktop-installers-self-test` label to a pull request to run `desktop-installers.yml` on the app in
`.github/desktop-installers/sample`, then remove it. The caller `sample` builds and checks all five installers and has to
pass, and a job of its own then checks the version, channel and commit in each. `sample` also names an
[extra file](#extra-files-with-the-installers), `library source.txt`, which its Gradle build writes, and the same job
checks that every artifact holds it with the right content. These callers have to fail:

- `no-extra-file` names an extra file that its build doesn't leave.
- `no-deb` passes a `deb-task` that builds no deb.
- `throwing` builds all five installers of an app that throws a `VerifyError` on its first frame.
- `refused-class` builds all five installers of an app that draws its first screen and packs a class Java refuses.
- `changed-after-signing` adds a file to the macOS app after signing. Only its Apple silicon build is judged.

The run always ends red: it is right when its last job, `Only the broken callers failed, each for its own cause`, passes.
That job looks for each cause in the logs.

Add the `kotlin-desktop-installers-self-test` label to a pull request to run `kotlin-desktop-installers.yml` on the apps
in `.github/kotlin-desktop-installers/samples`, then remove it. `sample` and `unchanged` build a canary of the same app
one after the other, each on both Macs. Both must pass, and `unchanged` must compile and download nothing. `release` then
builds the app's release from the same caches. After the canary and after the release, a job of its own checks the names
of both dmgs, the version of the package, and the version and the canary-only flag `PREVIEW` in the app's code.
The app links to the plugins `app-version` and `feature-flags` in `toolchain/`, and to `testing`, which their tests need.
`throwing` must fail on both Macs, because its app throws a `VerifyError` on its first frame. The run always ends red: it
is right when its last job, `Only the broken app failed, for its own cause`, passes.

When you change `prerelease-version.yml`, `publish-prerelease.yml`, `smoke.yml`, a script they run, a smoke plugin or
how `conventions.feature-flags` reads the channel, push the commit and publish real canaries with it in the
sandbox repository [`dev-marzahn/conventions-sandbox`](https://github.com/dev-marzahn/conventions-sandbox). CI does
not run this test:

```sh
.github/prerelease/sandbox-test.sh <commit>
```

`<commit>` is a SHA of 7 to 40 lowercase hex digits that is on GitHub in `dev-marzahn/conventions`; branch names and
`HEAD` are refused. You need `jq`, `gh` logged in with push access to the sandbox and the `workflow` scope, and `git`
able to push there with the protocol `gh` uses. Set git's `user.name` and `user.email` in your global config: the
script commits in a fresh clone, which does not see an identity set only in this checkout.

The script waits for unfinished sandbox runs and resets the sandbox. It deletes every release, drafts and versions such
as `v1.0.0` included, and the tags `canary` and `nightly`. It keeps every other tag: the promotion and APK tests find
the next free version from the version tags.

The script then pushes to the sandbox's `main`. Each push starts a canary through the workflows at `<commit>`. Its build
job runs the app in `.github/prerelease/flags-fixture` with the conventions built from `<commit>` and the channel
`canary`, and fails unless the app's canary-only flag is on. Its smoke job walks the app in `.github/smoke/fixture`.
Run one test at a time: they share the sandbox's `canary` channel. A test builds four canaries, in about 20 minutes.

A pass exits 0 and prints a link to each run, then `Passed: the crash was stopped, its fix and the newest of the burst
were published:` and the release link. It shows that a crashing canary failed in its smoke job alone, listed the
commits since the last published one and left the tag and the release as they were. Of three pushes while the fixed
canary was building, only the newest was built, and the fixed one finished. Each published canary left the `canary` tag
on its own commit, with one published prerelease there and no other release or draft. The last canary stays in the
sandbox until the next test. The canaries carry no assets: `.github/prerelease/test-publish.sh` covers uploads
against a simulated GitHub.

When you change `promote-nightly.yml`, `publish-promotion.yml`, a script they run or a file in
`.github/prerelease/tests/sandbox-promotion/`, push the commit and promote real nightlies with it in the same sandbox.
CI doesn't run this test either:

```sh
.github/prerelease/tests/sandbox-promotion-test.sh <commit>
```

It takes the same `<commit>` and needs the same logins and git identity as the canary test, and `curl`. Don't run the two
at the same time. It takes about 12 minutes.

The script pushes the sample app in `.github/prerelease/tests/sandbox-promotion/` to the sandbox's `main`, with the
workflows pinned to `<commit>`. It then publishes nightlies and promotes them under the next free major version, `100`
or higher:

- **An image**, with a second nightly on the same commit that pushes another image and is cancelled. The release's image
  must have the platforms and layers of the nightly that passed, and report the release version.
- **Files**, built from the nightly's commit.
- **A nightly that failed**. The promotion must be refused and leave nothing behind.
- **A nightly from before a workflow change**. GitHub refuses the tag, the script runs the printed command and reruns the
  failed job.

A pass exits 0 and prints a line that starts with `Passed: an image and files were promoted`. The releases stay in the
sandbox until the next canary test deletes them. The sample caller `promote-image.yml` promotes the image with steps of
its own, so this test doesn't run the Docker image workflows.

No script runs those for real. When you change `docker-images.yml`, `promote-docker-images.yml`, `tag-docker-images.yml`
or a script they run, push the commit and use the sandbox's own callers `docker-canary.yml`, `docker-nightly.yml` and
`docker-release.yml`. Pin them to the commit on the sandbox's `main` and start them by hand while no other test runs
there. When you change these callers, change the examples under [Docker images](#docker-images) and
[Promoting an image](#promoting-an-image) too.

When you change `android-apk.yml` or a script it runs, push the commit and publish a canary, a nightly and a release with
a signed APK in the same sandbox. CI doesn't run this test:

```sh
.github/android-apk/tests/sandbox-test.sh <commit>
```

It takes the same `<commit>` and needs the same logins and git identity as the canary test. Your `gh` login must also be
able to change the sandbox's environments and their secrets. It needs `keytool`, `openssl` and the Android SDK's build
tools in `ANDROID_HOME`. Don't run it at the same time as another sandbox test. It takes about 10 minutes.

The script puts a throwaway key into the sandbox's environment `signing`, pushes the app in
`.github/android-apk/tests/sandbox/` to its `main` and checks:

- **A canary without signing secrets** ends green and publishes nothing.
- **A canary, a nightly and a promoted release** each carry an APK with the right version, commit and signer. The release
  has a higher `versionCode` than the nightly.
- **An older canary started again** ends green and leaves the channel on the newer commit.
- **Every run** has its APK job in `signing` and no job in `canary`.

A pass exits 0 and prints a line that starts with `Passed: a canary, a nightly and the release`. When you change the
sample caller `android-release.yml`, change the example under [Promoting a signed app](#promoting-a-signed-app) too.

The sandbox's `release` has no required reviewer, so these tests run unattended. To test
[the review](#the-review-before-a-release) itself, add a [required reviewer](#setting-up-release) to the sandbox's
`release`, start a promotion there and approve it. Then remove the reviewer in the environment's settings, or the next
`sandbox-promotion-test.sh` stops at its first promotion. `.github/android-apk/tests/sandbox-test.sh` removes the
reviewer itself before its first run.

To reproduce a Lint or detekt failure from the `tests` job, run `./gradlew lint --continue` or
`./gradlew detektNonDebug --continue` in the consumer's Gradle build directory. Substitute the caller's `lint-task`
or `detekt-task` if it differs from the default.
