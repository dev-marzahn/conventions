# Reusable workflows

The check, pull request size, release build, canary, nightly, smoke, desktop installer, retry and release workflows:
their files and the inputs a consumer passes, and two actions, for [flaky tests in a Vitest repo](#in-a-vitest-repo) and
for [Android signing](#signing). Call each one at the release tag the consumer pins ([pinning a
release](../README.md#pinning-a-release)).

No workflow takes a secret; the signing action reads the ones its job passes it. Grant the calling job the permissions
in the table. `gradle-check.yml` runs with whatever the caller grants ([its permissions](#the-checks-permissions)); the
jobs of the other workflows ask for the least they need.

| File | Runs | Caller grants |
| --- | --- | --- |
| `gradle-check.yml` | `./gradlew fastCheck`, then sets [flaky tests](#flaky-tests) aside | `contents: read`, `issues: write` |
| `pr-size.yml` | Counts a pull request's changed lines of code against a limit | `contents: read` |
| `release-build.yml` | Builds an Android app's release variant on a pull request, signed with a throwaway key | `contents: read` |
| `prerelease-version.yml` | Works out the prerelease version | `contents: read` |
| `publish-prerelease.yml` | Moves the `canary` or `nightly` tag and replaces its prerelease | `contents: write` |
| `nightly.yml` | Tests the commit before a nightly publish | `actions: read`, `contents: read` |
| `smoke.yml` | Walks an app's shrunk build on an emulator before a canary or nightly publish | `contents: read` |
| `desktop-installers.yml` | Builds a desktop app's [installers](#desktop-installers) on macOS, Windows and Linux | `contents: read` |
| `retry-unacquired-jobs.yml` | Reruns a canary or nightly whose job never got a runner | `actions: write`, `checks: read` |
| `release.yml` | Checks the tagged commit and publishes the GitHub release | `actions: read`, `contents: write` |

## Check

`gradle-check.yml` runs the consumer's `fastCheck` task on Temurin with Gradle's own cache.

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

Set exactly `contents: read` and `issues: write` on the calling job, as above. `gradle-check.yml` doesn't limit the
token itself: a caller that names no permissions passes on its repository's default, which can include write access to
the code, to a job that runs the pull request's code.

- `contents: read` checks out the code.
- `issues: write` opens the issues for [flaky tests](#flaky-tests) and comments on them. Without it, any failed test
  fails the check.

## Flaky tests

A failed test doesn't always fail the check [in a Gradle build](#in-a-gradle-build) with `conventions.affected-check`,
or [in a Vitest repo](#in-a-vitest-repo) that runs its tests through the `flaky-tests` action. It depends on whether the
test has an open issue and whether the change can reach it:

| The failed test | The check |
| --- | --- |
| Has an open `flaky-test` issue | Passes, and adds the failure to the issue as a comment |
| Has none, and the change can reach it | Fails |
| Has none, and the change can't reach it | Takes the test for flaky: passes, and opens an issue for it |

The job summary lists the failed tests under the same three outcomes.

The issue has the label `flaky-test` and the title `Flaky test: <test>`. The test is a test class in a Gradle build, and
a test file's path from the repository root in a Vitest repo. While the issue is open, that class or file is
quarantined: it still runs, but no failure in it fails the check, on any pull request or on `main`, even if the change
can reach it. On your machine it still fails, since only CI reads the issues. The check finds the issue by its label and
exact title, so leave both as they are.

**To bring the test back, close the issue** once the test is fixed. From the next run on, its failures count again:
one the change can reach fails the check, and one it can't reach opens a new issue. If two runs reported the test at the
same moment, it can have two issues: close both.

Read the failure in the issue before you call the test flaky. The change may have broken it in a way the check can't
see, in [a Gradle build](quality.md#what-it-cant-see) or [a Vitest repo](#limits-in-a-vitest-repo).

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

### In a Vitest repo

The action `dev-marzahn/conventions/.github/flaky-tests` runs the tests and decides whether the job passes. Vitest
itself says which tests a changed file reaches. The action needs Node.js 22 or later on the `PATH`.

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

What `run` writes to `GITHUB_ENV` or `GITHUB_PATH` doesn't reach later steps. Set variables and paths they need in a
step of its own.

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

In the first three cases the job fails even if every test passed. Except when it can't write issues, the action logs the
cause after `No failed test can be forgiven.`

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
- **A coverage limit belongs in a step of its own,** after the action. With a failed test, Vitest skips its coverage
  limits unless `coverage.reportOnFailure` is on, so a forgiven test hides a missed limit. With the option on, a missed
  limit fails the check and nothing is forgiven. Turn it on without limits in Vitest, and let the later step check the
  report.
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
- generated code: `generated/`, and any file the head's `.gitattributes` marks `linguist-generated`
- lockfiles: `*.lock`, `*.lockfile`, `*.lockb`, `package-lock.json`, `pnpm-lock.yaml`, `go.sum`
- goldens and snapshots: `golden/`, `goldens/`, `*.golden`, `__snapshots__/`, `snapshots/`, `*.snap`

The `oversize` label is for a mechanical change only, such as a rename, a move or a generated migration, with a line
in the pull request's description saying why. Anything else is split into pull requests under the limit.

## Release build

`release-build.yml` builds an Android app's release variant, so a change that breaks only that build fails on its pull
request instead of its canary. The job signs with a throwaway key, reads no secret and uploads nothing. It fails on:

- **An R8 error**, such as a missing class.
- **A Lint warning or error in the app module's release variant.** `assembleRelease` runs
  [full Lint before packaging](quality.md#android-lint). A finding in a library module shows only when the nightly or
  the release runs `lint`.
- **A signing mistake.** A release APK is unsigned or has another key, or the build needs a variable other than
  [the four it signs from](plugins.md#signing-the-release-build).
- **A typed detekt finding in code [the check leaves out](quality.md#which-tasks-run-where)**, such as `src/release`.
  Detekt runs even if the build failed, so one run shows both.

It does not run the app: a crash in the shrunk app shows in [the smoke job](#the-smoke-job). It builds with release's
[feature flags](flags.md), so a break in code that only a canary or nightly turns on shows there.

| Input | Default | Meaning |
| --- | --- | --- |
| `gradle-task` | `assembleRelease` | The Gradle task that builds the signed APK. It must leave the APK in a module's `build/outputs/apk/`, in a `release/` directory: a task that builds only a bundle, or moves the APK, fails. |
| `detekt-task` | `detektNonDebug` | The Gradle task for typed detekt on [the variants `check` leaves out](quality.md#which-tasks-run-where). An empty string skips detekt. |
| `java-version` | `25` | The Temurin JDK the build runs on |
| `working-directory` | `.` | The directory holding the Gradle build, relative to the repository root |

```yaml
name: Release build
on:
  pull_request:
  merge_group:
concurrency:
  group: release-build-${{ github.ref }}
  cancel-in-progress: true
jobs:
  release:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/release-build.yml@X.Y.Z
```

### Adding it to an app

These steps start from an app that applies `conventions.android-app` and has a check workflow.

1. Bring [every pin of this repo](../README.md#pinning-a-release) to one release that has `release-build.yml`. The job
   runs `detektNonDebug`, which comes from the plugins. If that moves your pins, merge it first, as a pull request of
   its own: Renovate's from `renovate/conventions`, or your own. The release's catalog can need changes in your code.
   Do the other steps, up to the merge, in one pull request after it.
2. Move the Gradle options your build needs from your workflows to `gradle.properties`. The job runs only
   `./gradlew <task> --continue`, so it misses any option you pass on the command line or in an environment variable.
   Without `org.gradle.jvmargs`, Gradle gets a heap of 512 MB. Find the options with:

   ```sh
   grep -rnE -- 'jvmargs|JVMARGS|GRADLE_OPTS|ORG_GRADLE_PROJECT_|(^|[[:space:]"'\''(])-[DP][a-zA-Z]' .github
   ```

   Write each one in the form `gradle.properties` takes:

   | In the workflow | In `gradle.properties` |
   | --- | --- |
   | `-Dorg.gradle.jvmargs="-Xmx4096m"` | `org.gradle.jvmargs=-Xmx4096m` |
   | Any other `-Dname=value`, also in `GRADLE_OPTS` | `systemProp.name=value` |
   | `-Pname=value` | `name=value` |
   | `ORG_GRADLE_PROJECT_name: value` | `name=value` |

   Leave out options that differ per build, such as its version or
   its [feature flag channel](flags.md#passing-the-channel-in-ci). For example:

   ```properties
   org.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8
   kotlin.compiler.execution.strategy=in-process
   ```

3. Create `.github/workflows/release-build.yml` from the example above. Keep the job out of your check workflow if that
   one also runs on pushes to `main`, where the canary already builds the release.
4. Set the job's inputs in a `with:` block below its `uses:` line:

   - If the job that builds your canary's APK runs `assembleRelease`, for all modules or as `:app:assembleRelease`,
     leave `gradle-task` out. If it runs a release task of your own, name that task without its options.
   - If that job builds on a JDK other than 25, or your Gradle build is not at the repository's root, set `java-version`
     or `working-directory`.

   For an app whose own task `releaseApk` builds on JDK 27:

   ```yaml
       uses: dev-marzahn/conventions/.github/workflows/release-build.yml@X.Y.Z
       with:
         gradle-task: releaseApk
         java-version: '27'
   ```

5. If your build reads its signing key from variables other than
   [these four](plugins.md#signing-the-release-build), rename them in the build and in the jobs that set them. The job
   sets only these, so any other name is empty there.
6. Add the `merge_group` trigger to the workflows you already have ([merge queue](#merge-queue)).
7. Correct any doc in your repo that says pull requests don't build the release or run Lint.
8. Open the pull request. The job runs on it as `release / Build the release variant`. Fix what it reports, or record
   existing detekt findings in [a baseline](quality.md#existing-findings).
9. After the merge, add `release / Build the release variant` to the required status checks of your `main` ruleset, so
   that a failure blocks the merge. A pull request opened earlier reports the check after its next push.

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

`gradle-check.yml` and `release-build.yml` run on the queue's commit. `pr-size.yml` skips its count there, since each
pull request was counted before it was queued, and GitHub counts a skipped job as passed.

## Canary and nightly

Trigger a canary on pushes to the default branch and a nightly on a schedule. Serialize publishes per channel
so two runs never move the same tag at once. In the examples, a newer push replaces the waiting run and never cancels
the running one, so the next canary builds the newest commit. Don't set `queue: max`: it builds every push in turn,
and a busy `main` then gets ever further ahead of its canary.
Keep a `cliff.toml` at the root of the calling repository. You can publish before your first stable release.

A canary or nightly publishes nothing, leaves the channel as it is and still ends green when
[a workflow change overtakes it](#when-a-workflow-change-overtakes-a-run).

Keep GitHub's immutable releases off in a repository that publishes `canary` or `nightly`. Each publish replaces the
release under one tag and moves that tag. GitHub locks the tag of an immutable release, so the next publish fails.
Turning the setting off afterwards does not free the channel: a tag name that an immutable release used can't be used
again, even after you delete the release
([GitHub's docs](https://docs.github.com/en/code-security/concepts/supply-chain-security/immutable-releases)).
In a checkout of the repository, this prints `false` when the setting is off:

```sh
gh api 'repos/{owner}/{repo}/immutable-releases' --jq .enabled
```

The `env` at the top of each example passes the channel to the app's own [build job](#the-build-job), which turns on
that channel's [feature flags](flags.md). Without [a smoke build](plugins.md#the-smoke-build), leave out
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
  smoke:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/smoke.yml@X.Y.Z
    with:
      channel: canary
      application-id: com.example.app
      smoke-task: ':smoke-test:connectedSmokeAndroidTest'
  publish:
    needs: [version, smoke]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      built-version: ${{ needs.version.outputs.version }}
```

### Nightly tests

A scheduled nightly skips the suite only if your nightly workflow has a successful run on the same commit.
Failed, cancelled and unfinished runs don't count. If the run history lookup returns HTTP 404, the nightly
runs the suite without a warning. Other API errors trigger a warning and the suite still runs.

The example skips publication when the gate skips the suite (`tested: 'false'`). A manual run
(`workflow_dispatch`) always runs the suite (`tested: 'true'`) and publishes again on success, even on the
same commit. Keep the normal job success check so a failed test stops publication.

`nightly.yml` runs the suite on the `nightly` channel and needs no input for it. Which feature flags that turns on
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
    needs: [version, smoke]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
```

### What each channel checks

With the examples on this page, these run on a pull request, and a channel publishes only after its own passed:

| Check | Pull request | Canary | Nightly | Release |
| --- | --- | --- | --- | --- |
| [`fastCheck`](#check) | yes | no | no | no |
| [Changed lines](#pull-request-size) | yes | no | no | no |
| The release variant builds: R8, Lint on the app module, signing | [yes, with a throwaway key](#release-build) | [yes](#the-build-job) | [yes](#the-build-job) | [yes](#the-build-job) |
| `detektNonDebug` | [yes](#release-build) | no | yes | yes, unless a nightly passed on the commit |
| `lint` in every module | no | no | yes | yes, unless a nightly passed on the commit |
| Heavy tests, device tests | no | no | yes | yes, unless a nightly passed on the commit |
| [The walk](#the-smoke-job) on the shrunk app | no | yes | yes, then random events | only as part of a nightly that passed on the commit |
| [The desktop installers](#desktop-installers) build, and the AppImage starts | no | yes | yes | yes |

`fastCheck` also runs on pushes to `main`, but no channel waits for it.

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

### When the smoke job fails

Nothing is published, and the channel's release and tag stay as they are. The job's summary, repeated in the log
of its step `Judge the walk`, says what failed, with the stack trace of a crash. R8 renamed the app's code there.
Translate it with `retrace` from the Android SDK's command-line tools, here for a canary of the module `app`:

```sh
gh run download RUN_ID --name smoke-canary-api-37.0 --dir smoke-report
retrace smoke-report/app/build/outputs/mapping/smoke/mapping.txt smoke-report/report.md
```

The artifact also has the device's log (`logcat.txt`) and Gradle's (`walk.log`). Under `Suspect commits`, the summary
lists every commit since the channel's last published build, those whose own canary was replaced included. If that
build passed the walk, one of them broke the app or the walk. `None` means that build has the same commits: look for a
cause outside the code. If the channel has no tag, as before its first publish, the summary names only the tested
commit.

### Shared test inputs

Pass the same inputs to `nightly.yml` and `release.yml`. The release checks the nightly's result, not which
checks you enabled. If you have no device tests, drop `device-test-task` and `device-api-levels` from both
examples. For a JVM-only build, set `lint-task: ''` under `with:`. If your build has no `heavyTest` task,
set `heavy-test-task` to the name of the Gradle task that runs your heavy tests. If no module applies
`conventions.detekt`, set `detekt-task: ''`: without the plugin there is no `detektNonDebug` task and the job fails.

| Input | Default | Meaning |
| --- | --- | --- |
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

### Prerelease version and publication

`prerelease-version.yml` takes no inputs. Its `version` output is `<base>+<commit count>.<short sha>`.

- The base is the highest stable tag (`X.Y.Z` or `vX.Y.Z`) reachable from the build commit, without the `v`.
  Five commits after `v102.11.0`, for example, you get `102.11.0+5.abc1234`.
- Without a reachable stable tag, the base is `100.0.0` and the count includes every commit from the start
  through the build commit. For a history of three commits, you get `100.0.0+3.abc1234`.

To ship binaries, add a build job that embeds this output and uploads artifacts, then add it to the `needs` of
`publish`.

`publish-prerelease.yml` has no outputs. It moves the channel tag to `github.sha` and replaces that channel's GitHub
prerelease. The title is only the channel and the version without the commit: `Canary 102.11.0+5`,
`Nightly 102.11.0+5`. The notes link to the build and list the changes since the previous publish on that channel
and since the last stable tag. Without a reachable stable tag, git-cliff reads the entire history through the build
commit for the second section. The caller's git-cliff configuration controls which commits appear in each section.

The workflow leaves the channel as it is when
[a workflow change overtakes the run](#when-a-workflow-change-overtakes-a-run).

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `canary` or `nightly` |
| `built-version` | empty | Refuse to publish if the computed version does not match the build |
| `assets-artifact` | empty | A pattern of artifact names from this run. Every file is attached, with [their checksums](#checksums-and-file-names). `#` in a path or control characters in a filename stop publication. Use unique, stable file names such as `Example-canary.zip` so download links survive updates. Each asset's label carries the full commit SHA. |
| `extra-notes` | empty | The path of a Markdown file relative to its artifact root, appended to the notes and attached. Needs `assets-artifact`. |
| `app-name` | empty | Ignored. It is accepted so that a call written for `release-workflows` runs. |

### When a workflow change overtakes a run

If the files under `.github/workflows` on the default branch change while a canary or nightly runs, that run publishes
nothing and leaves the channel as it is, except possibly after
[a change in the last seconds](#a-workflow-change-in-the-last-seconds). Other commits on the default branch don't stop
a run.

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

A run can't rerun its own jobs before it ends, so call it from a workflow of its own. Add this as a new file on the
default branch, for example `.github/workflows/retry.yml`, beside your canary and nightly workflows. GitHub starts a
`workflow_run` workflow only from the default branch.

```yaml
name: Retry unacquired jobs
on:
  workflow_run:
    workflows: [Canary, Nightly]
    types: [completed]
permissions: {}
jobs:
  retry:
    permissions:
      actions: write
      checks: read
    uses: dev-marzahn/conventions/.github/workflows/retry-unacquired-jobs.yml@X.Y.Z
```

The names under `workflows:` must match the `name:` of your canary and nightly workflows exactly. A run of a
workflow with any other name does not start the retry.

It reruns a finished run only when every job that failed or was cancelled never got a runner. It leaves the run
alone when:

- another job failed in its own steps, such as a build or signing error
- a person or a newer push cancelled a job
- two reruns are used up, counting any you started by hand
- someone has already started the failed jobs again
- a newer run of the same workflow exists on the same branch, whatever its state: rerunning the older one could
  publish an older build over a newer one

The retry job's log and summary say whether it reran the run, or why not. If a GitHub API call fails, the retry job
fails without rerunning anything, and its log names the call.

## Release

Push a stable tag (`X.Y.Z` or `vX.Y.Z`) on the tip of your repository's default branch or any of its
ancestors. This applies to both callers, even without a nightly. For a commit outside that history, the
`gate` job reports `Tag <tag> (<commit>) is not on the default branch <branch>` and stops the release.

Grant the `release` job `actions: read` and `contents: write`. Keep `cliff.toml` at the repository root
for git-cliff. The GitHub release includes the notes for the tag and any assets you supply. Its title is
the version without the `v`.

| Release input | Default | Meaning |
| --- | --- | --- |
| `nightly-workflow` | `nightly.yml` | Filename of your nightly workflow. An empty string skips the lookup, not the configured tests. |
| `dry-run` | `false` | Set to `true` to skip the tag and default branch checks, apply the test gate and write `--unreleased` notes without creating a release. |
| `assets-artifact` | empty | An artifact name or pattern from this run. The release attaches each file in the matching artifacts, with [their checksums](#checksums-and-file-names). A name or pattern that matches no files stops publication. |

### With Gradle

A successful nightly on the tagged commit lets you skip the suite. Without one, even if the nightly workflow
is missing (HTTP 404), `release.yml` runs the tasks you configured through the [shared test inputs](#shared-test-inputs).
Other lookup errors and a failed test on any API level block publication. To ship binaries, sign and upload
them in a build job, add it to `release.needs` and pass the artifact name as `assets-artifact`.

For [feature flags](flags.md) that a JVM module or KMP library owns, a release that skips the suite relies on tests
that ran with the nightly's flags, not release's. When `release.yml` runs the tasks itself, they run with release's.
Flags that an Android app owns are [all on](flags.md#which-flags-tests-see) in the tests of its `debug` variant in both
cases. If the app turns on the [unit tests of another build type](quality.md#unit-tests-of-other-variants), such as
`release`, `heavyTest` also runs their heavy ones, on the nightly's flags or release's like a library's tests.

```yaml
name: Release
on:
  push:
    tags: ['[0-9]+.[0-9]+.[0-9]+', 'v[0-9]+.[0-9]+.[0-9]+']
jobs:
  release:
    permissions:
      actions: read
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/release.yml@X.Y.Z
    with:
      device-test-task: connectedDebugAndroidTest
      device-api-levels: '[26, "37.0"]'
```

### Without Gradle

Set both `heavy-test-task` and `lint-task` to `''` to skip the `tests` job. Leave `device-test-task` at
its empty default so neither job sets up Java or Gradle. With `nightly-workflow: ''`, the release relies
on your own check: `needs: check` prevents publication if that job fails.

For this Bun example, commit `bun.lock` and pin Bun in `package.json` with `"packageManager": "bun@1.5.0"`.
Use your project's `check` and `build` scripts and set `path` to the build output you want to ship.
Match `assets-artifact` to the upload's `name` (`theme`), not the filename readers download (`style.css`).

```yaml
name: Release
on:
  push:
    tags: ['[0-9]+.[0-9]+.[0-9]+', 'v[0-9]+.[0-9]+.[0-9]+']
jobs:
  check:
    runs-on: ubuntu-latest
    permissions:
      contents: read
    steps:
      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1
        with:
          persist-credentials: false
      - uses: oven-sh/setup-bun@0c5077e51419868618aeaa5fe8019c62421857d6
        with:
          bun-version-file: package.json
      - run: bun install --frozen-lockfile
      - run: bun run check
      - run: bun run build
      - uses: actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9
        with:
          name: theme
          path: dist/style.css
          if-no-files-found: error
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
      assets-artifact: theme
```

## Checksums and file names

Every GitHub release that these workflows publish with files also carries `SHA256SUMS`, with the SHA-256 checksum of
each attached file. To check the files you downloaded, run this in their folder:

```sh
shasum -a 256 --check --ignore-missing SHA256SUMS
```

If your artifacts already hold a file named `SHA256SUMS`, the release carries yours and the workflow writes none.

The files are attached under the names GitHub keeps, and `SHA256SUMS` lists those: `My App.dmg` becomes `My.App.dmg`.
Two files that end up with the same name stop publication, even from different directories or artifacts.

## Signing

An Android app signs its canary, nightly and release builds in its own build jobs, from four secrets kept in two
GitHub environments, `canary` and `release`. The action `dev-marzahn/conventions/.github/android-signing` checks and
masks all four secrets, decodes the keystore into the runner's temporary directory and exports only
`ANDROID_KEYSTORE_FILE` to the job. The Gradle step that signs takes `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` on its own `env`, so later steps do not see them, and
[`conventions.android-app`](plugins.md#signing-the-release-build) reads all four to sign the `release` build type.

### The environments

| Environment | Deploys from | Named by | Required reviewers |
| --- | --- | --- | --- |
| `canary` | the default branch | the canary and nightly build jobs | never: canary and nightly publish without an approval |
| `release` | release tags, `X.Y.Z` and `vX.Y.Z` | the release build job | optional, the only place one may go |

Both hold secrets with the same four names. Two environments let `release` take its own key or reviewers without
touching the prereleases.
A pull request's jobs name neither environment, so they see no signing secret, even from a branch in the same
repository. A repository-level secret would reach any branch that edits a workflow.

| Secret | Holds |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The keystore file, base64-encoded |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore's password |
| `ANDROID_KEY_ALIAS` | The signing key's alias in the keystore |
| `ANDROID_KEY_PASSWORD` | The signing key's password |

### Setting them up

Run these in a checkout of the app's repository, where `gh` fills in `{owner}/{repo}`. Create `canary`, open only
to the default branch (replace `main` if yours has another name), with no reviewers:

```sh
gh api -X PUT 'repos/{owner}/{repo}/environments/canary' \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST 'repos/{owner}/{repo}/environments/canary/deployment-branch-policies' \
  -f name=main -f type=branch
```

Create `release` with tag rules. Unlike the [release workflow's push filter](#release), these patterns also
match prerelease tags such as `1.2.3-rc1`: `*` matches more than digits. Restrict who can create or change
matching tags with a tag ruleset, or use one `POST` per approved tag with its exact name instead of the patterns:

```sh
gh api -X PUT 'repos/{owner}/{repo}/environments/release' \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  -f name='[0-9]*.[0-9]*.[0-9]*' -f type=tag
gh api -X POST 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' \
  -f name='v[0-9]*.[0-9]*.[0-9]*' -f type=tag
```

Keep the keystore outside the checkout. Set `keystore` to its path and run this in an interactive terminal.
Both environments get the same file. `gh` prompts for the other values so passwords stay out of shell history.

```sh
(
  set -e
  keystore="$HOME/.keys/release.keystore"
  if [ ! -f "$keystore" ] || [ ! -r "$keystore" ] || [ ! -s "$keystore" ]; then
    printf 'Expected a readable, nonempty keystore: %s\n' "$keystore" >&2
    exit 1
  fi
  encoded=$(base64 < "$keystore")
  for env in canary release; do
    printf '%s' "$encoded" | gh secret set ANDROID_KEYSTORE_BASE64 --env "$env"
    gh secret set ANDROID_KEYSTORE_PASSWORD --env "$env"
    gh secret set ANDROID_KEY_ALIAS --env "$env"
    gh secret set ANDROID_KEY_PASSWORD --env "$env"
  done
)
```

### The build job

The job that builds the APK names its environment and, after its checkout and JDK setup, runs the action pinned to
the release tag, then the Gradle build. For an app with `gradlew` at the repository root, add this under `jobs:` in
the canary and nightly examples:

```yaml
  build:
    needs: version
    environment: canary
    permissions:
      contents: read
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1
        with:
          persist-credentials: false
      - uses: actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880
        with:
          distribution: temurin
          java-version: '25'
      - uses: dev-marzahn/conventions/.github/android-signing@X.Y.Z
        env:
          ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
          ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
          ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
      - env:
          ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
          ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
        run: ./gradlew assembleRelease
```

In the canary and nightly examples, set `needs: [version, build, smoke]` on `publish`.
Gradle takes the channel for the [feature flags](flags.md#passing-the-channel-in-ci) from the `env` at the top of
those examples; without it, the build ships with release's flags.

For the [release example](#release), add `build` under `jobs:`, remove `needs: version` from `build` (there is no
`version` job) and set `environment: release` on it. Set `needs: build` on the `release` job. Pass no channel: the
default is release's flags.

To attach the APK, upload it as an artifact at the end of `build` and pass its artifact name as `assets-artifact`
to `publish-prerelease.yml` or `release.yml`.

### What fails

| Failure | Message |
| --- | --- |
| A required signing secret is missing or blank | The action: `Missing Android signing secrets:` and each missing name |
| `ANDROID_KEYSTORE_BASE64` is not base64 or decodes to nothing | The action: `Failed to decode ANDROID_KEYSTORE_BASE64` |
| The Gradle step omits `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` or `ANDROID_KEY_PASSWORD` | `conventions.android-app`: `Incomplete Android release signing configuration; missing environment variables:` and each missing name |

For failures during the Gradle build, see [the plugin's signing cases](plugins.md#signing-the-release-build).

## Desktop installers

`desktop-installers.yml` builds the installers of a Compose Desktop app from the app's own Gradle tasks. It is built for
Gloriana and Tessera, its first callers. It publishes nothing: it uploads the installers as artifacts of the run, and
the job that publishes the channel or the release attaches them.

| Input | Default | Meaning |
| --- | --- | --- |
| `app-name` | required | The first part of every file name: letters, digits, dots, dashes and underscores, starting with a letter or digit |
| `version` | required | `X.Y.Z` without a `v`, or the `version` output of [`prerelease-version.yml`](#prerelease-version-and-publication) |
| `channel` | required | `canary`, `nightly` or `release`: whose [feature flags](flags.md) the build gets. The `env` at the top of the [canary and nightly examples](#canary-and-nightly) does not reach this workflow. |
| `commit` | the run's commit | The commit to build, as a full SHA |
| `macos-app-task` | empty | The Gradle task that leaves the macOS `.app`. It runs on an arm64 and an x64 Mac, and the workflow makes a dmg of each `.app`. |
| `msi-task` | empty | The Gradle task that leaves the msi |
| `deb-task` | empty | The Gradle task that leaves the deb |
| `linux-app-task` | empty | The Gradle task that leaves the Linux app directory. The workflow makes [the AppImage](#the-appimage) of it. |
| `appimage-desktop-entry` | empty | The AppImage's desktop entry, relative to the repository root. Required with `linux-app-task`. |
| `appimage-icon` | empty | The AppImage's icon, relative to the repository root. Required with `linux-app-task`. |
| `max-installer-mb` | empty | The most megabytes (1,000,000 bytes each) an installer may have, a whole number. A bigger one fails the build. Empty sets no limit. |
| `java-version` | `25` | The JDK the build runs on |
| `java-distribution` | `temurin` | The JDK's distribution, as [`actions/setup-java`](https://github.com/actions/setup-java#supported-distributions) names it |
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
it is the version, as in `example-1.2.3-macos-arm64.dmg`.

### The version in the app

The workflow passes the version and the channel to Gradle as properties:

| Gradle property | Holds | In a nightly, for example |
| --- | --- | --- |
| `conventionsVersion` | The `version` input as given, to show in the app | `102.11.0+5.abc1234` |
| `conventionsPackageVersion` | Only its `X.Y.Z`, for `packageVersion`: a dmg and an msi don't accept the longer form | `102.11.0` |
| `conventionsChannel` | The `channel` input, which [`conventions.feature-flags`](flags.md) reads | `nightly` |

Read the first two in the desktop module's `build.gradle.kts`, with a fallback for local builds. This example hands the
full version to the app as the system property `app.version`:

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

The workflow starts the finished AppImage once on a virtual display, with an empty home directory. The build fails if
the app exits within 10 seconds, or if it still runs 10 seconds after a SIGTERM.

### What the workflow leaves out

The installers are unsigned, and the AppImage is the only one the workflow starts.

A check that only one app needs, such as whether its native libraries are in the package, belongs in that app's Gradle
tasks. Make it part of the task you pass, so that its failure fails the build.

### Installers in a canary or nightly

Change [the canary or nightly workflow](#canary-and-nightly) you have:

1. Add the job `installers` under `jobs:`. For a nightly, set `channel: nightly`.
2. Add `installers` to the `needs` of `publish`, so that a failed build publishes nothing.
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

If `publish` already attaches an artifact, such as `apk`, name both in one pattern: `'{apk,desktop-installers-*}'`.

GitHub can be short of arm64 Mac runners, and then cancels the build job.
[`retry-unacquired-jobs.yml`](#when-github-has-no-runner) reruns a canary or nightly that this happens to.

### Installers in a release

When you [release a nightly](#release), build the installers again from its commit. The version and the feature flags
are compiled into the app, so the nightly's own files would show the nightly's version. The tests don't run a second
time.

Add the job `installers` between the job that calls `promote-nightly.yml`, here `promote`, and the one that calls
`publish-promotion.yml`. Pass the same tasks and AppImage files as in your nightly:

```yaml
  installers:
    needs: promote
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/desktop-installers.yml@X.Y.Z
    with:
      app-name: example
      version: ${{ needs.promote.outputs.version }}
      channel: release
      commit: ${{ needs.promote.outputs.commit }}
      macos-app-task: ':desktopApp:createReleaseDistributable'
      msi-task: ':desktopApp:packageReleaseMsi'
      deb-task: ':desktopApp:packageReleaseDeb'
      linux-app-task: ':desktopApp:createReleaseDistributable'
      appimage-desktop-entry: desktopApp/packaging/example.desktop
      appimage-icon: desktopApp/packaging/example.png
  publish:
    needs: [promote, installers]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-promotion.yml@X.Y.Z
    with:
      commit: ${{ needs.promote.outputs.commit }}
      version: ${{ needs.promote.outputs.version }}
      assets-artifact: desktop-installers-*
```

If GitHub cancels a build job because it has no runner, nothing is published: re-run the failed jobs of the release run by
hand.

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

On pull requests and pushes to `main` that touch `.github/`, `Workflow tests` runs `actionlint`, the
`test-*.sh` scripts in `.github/prerelease/` and the `test.sh` in each of `.github/pr-size/`,
`.github/release-this-repo/`, `.github/release-gating/`, `.github/runner-retry/`, `.github/flaky-tests/`,
`.github/smoke/`, `.github/android-signing/` and `.github/desktop-installers/`. `.github/smoke/test.sh` judges recorded
device logs.
`.github/runner-retry/test.sh` runs the retry script against a simulated GitHub, with recorded runs among its cases.
`.github/flaky-tests/test.sh` runs the script that judges failed tests against a simulated GitHub too.
`.github/desktop-installers/test.sh` checks the inputs, file names and size limit against a simulated Gradle build.

`Workflow tests` also runs `.github/desktop-installers/test-appimage.sh`, which packages a stand-in app as an AppImage
and starts it. It runs only on x64 Linux and needs `xvfb-run`.

`Workflow tests` also runs two scripts for the [Vitest action](#in-a-vitest-repo). Both install Vite+ from npm and need
Node.js, `npm` and `jq`:

- `.github/flaky-tests/test-action.sh` runs the whole action on a small repo against the simulated GitHub. It also needs
  Python with PyYAML.
- `.github/flaky-tests/vitest/test.sh` checks which failed tests a change can reach, and when nothing is forgiven, on
  each version in `.github/flaky-tests/vitest/vitest-of-vite-plus.json`.

To check the nightly and release on a pull request, add one of these labels, then remove it. Every release they
run uses `dry-run: true`.

- `release-gating-self-test`: on a fresh commit, check that the Android fixture passes on API 26 and 37.0
  and the rules jobs start no emulator. After a successful run, reapply the label on the same commit to see
  both workflows skip the suite.
- `release-gating-device-failure`: check that the failing fixture on API 26 fails the nightly and the release
  skips its `publish` job.
- `release-non-gradle-self-test`: check that a release [without Gradle](#without-gradle) skips the `tests` and
  `device-tests` jobs and lists its asset in the `publish` job's log.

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

Add the `release-build-self-test` label to a pull request to run `release-build.yml` on the apps in
`.github/release-build/samples`, then remove it. The `healthy` and `own-inputs` jobs must pass. Each `broken` job must
fail for its sample's cause, such as R8, Lint, detekt or signing, and `no-apk` because its task builds no APK. The run
always ends red: it is right when its last job, `Only the broken samples failed, each for its own cause`, passes. That
job looks for each cause in the logs.

Add the `smoke-self-test` label to a pull request to run `smoke.yml` on API 26 and 37.0, then remove it. It walks the
app in `.github/smoke/fixture` once healthy and once with a planted crash at start. The run always ends red: it is
right when its last job, `Only the planted crashes failed`, passes.

Add the `desktop-installers-self-test` label to a pull request to run `desktop-installers.yml` on the app in
`.github/desktop-installers/sample`, then remove it. It builds all five installers and checks the version, channel and
commit in each. A second caller, `broken`, passes a `deb-task` that builds no deb. The run always ends red: it is right
when its last job, `Only the broken caller failed, for its own cause`, passes.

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

The script waits for unfinished sandbox runs, deletes every release in the sandbox and its `canary` tag, then pushes
to the sandbox's `main`. Each push starts a canary through the workflows at `<commit>`. Its build job runs the
app in `.github/prerelease/flags-fixture` with the conventions built from `<commit>` and the channel `canary`, and
fails unless the app's canary-only flag is on. Its smoke job walks the app in `.github/smoke/fixture`.
Run one test at a time: they share the sandbox's `canary` channel. A test builds four canaries, in about 20 minutes.

A pass exits 0 and prints a link to each run, then `Passed: the crash was stopped, its fix and the newest of the burst
were published:` and the release link. It shows that a crashing canary failed in its smoke job alone, listed the
commits since the last published one and left the tag and the release as they were. Of three pushes while the fixed
canary was building, only the newest was built, and the fixed one finished. Each published canary left the `canary` tag
on its own commit, with one published prerelease there and no other release or draft. The last canary stays in the
sandbox until the next test. The canaries carry no assets: `.github/prerelease/test-publish.sh` covers uploads
against a simulated GitHub.

To reproduce a Lint or detekt failure from the `tests` job, run `./gradlew lint --continue` or
`./gradlew detektNonDebug --continue` in the consumer's Gradle build directory. Substitute the caller's `lint-task`
or `detekt-task` if it differs from the default.
