# Test tiers on the Kotlin Toolchain fork

The plugin `test-tiers` gives a project built with the
[fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain) the
[test tiers](../quality.md#test-tiers) and the [affected check](../quality.md#affected-check) of the Gradle plugins:

| Command | With Gradle | What it does |
| --- | --- | --- |
| `./kotlin do affected-check` | `affectedCheck` | Compiles every module, tests and device tests included, and runs the fast tests your change can reach and detekt on the Kotlin files you changed |
| `./kotlin do fast-check` | `fastCheck` | Compiles the same, and runs every fast test and the checks of the project's plugins. It leaves out Android Lint |
| `./kotlin do pull-request-check` | none | The same as `fast-check`, but runs [detekt on the changed files](detekt.md#on-the-changed-files) only |
| `./kotlin do heavy-tests` | `heavyTest` | Runs the tests [marked heavy](../quality.md#marking-a-test-heavy) |

Each command covers the whole project and fails when a test fails, after it named the test. `./kotlin test` and
`./kotlin check` run the fast tests and leave the heavy ones out.

## Adding it

1. [Name the plugin in `project.yaml`](plugins.md#naming-them-in-projectyaml).
2. Enable it in the `module.yaml` of one module, such as the app's shared library, and in no other. The commands cover
   every module from there. With the plugin in two modules, each command runs twice at the same time.

   ```yaml
   plugins:
     test-tiers: enabled
   ```

3. Add `testing` and its repository to each module that has tests, with the version of the plugin for `X.Y.Z`. It is what
   tells heavy tests from fast ones. If the `module.yaml` already has one of these sections, add only the entry to it. In
   a JVM module or an Android app:

   ```yaml
   repositories:
     - https://dev-marzahn.github.io/conventions/maven

   test-dependencies:
     - com.github.dev-marzahn.conventions:testing:X.Y.Z
   ```

   In a multiplatform module, name it for each platform it has of these two:

   ```yaml
   repositories:
     - https://dev-marzahn.github.io/conventions/maven

   test-dependencies@jvm:
     - com.github.dev-marzahn.conventions:testing:X.Y.Z

   test-dependencies@android:
     - com.github.dev-marzahn.conventions:testing:X.Y.Z
   ```

   The plugin's commands fail and name the module if it is missing. `./kotlin test` doesn't notice, and runs the module's
   heavy tests too.
4. A change is compared with the default branch of the remote `origin`. To compare with another one, here
   `origin/develop`, name it where you enabled the plugin:

   ```yaml
   plugins:
     test-tiers:
       enabled: true
       baseBranch: develop
   ```

   The commands read the branch from your clone and fetch nothing.
   [Adding affectedCheck](../quality.md#adding-affectedcheck) says what to do if the clone lacks it.

## The affected check

The [same rules](../quality.md#which-tests-it-runs) as with Gradle decide which tests run. The build files that run every
fast test are `project.yaml`, `module.yaml`, `plugin.yaml`, `*.module-template.yaml`, `*.versions.toml`, `kotlin` and
`kotlin.bat`.

It prints the [p90 of the test time](../quality.md#the-p90-of-the-test-time), with the same limit and warning. It counts
its runs in the same folder of the git directory, so a repo that Gradle built at the same path keeps the count.

In the modules that enable the plugin `detekt`, it also runs [detekt on the changed files](detekt.md#on-the-changed-files),
even when a test failed, and fails with its findings. The project's other checks run in `./kotlin do fast-check`.

## Running one heavy test

Set `CONVENTIONS_TESTS=heavy` and name the class. Substitute your module for `shared`:

```sh
CONVENTIONS_TESTS=heavy ./kotlin test -m shared --platform jvm --include-classes '*FullArchiveTest'
```

Without the variable, [the heavy test is left out](../quality.md#tests-started-without-gradle).

## On CI

The shared workflow [`kotlin-check.yml`](../workflows.md#a-check-with-the-kotlin-toolchain) runs `fast-check` on pull
requests, or `pull-request-check`
[if you choose it](../workflows.md#detekt-on-the-changed-files-only), and does all that this section asks for.
[`kotlin-nightly.yml`](../workflows.md#a-nightly-with-the-kotlin-toolchain) runs `fast-check` and `heavy-tests` before a
nightly is published. The rest is for a job of your own.

`heavy-tests` fails on every failed test wherever it runs, but passes in a project that has no heavy test.

All that follows about `fast-check` holds for `pull-request-check` too.

Where `CI` is `true`, `fast-check` passes when only tests failed. It writes the failed tests to
`build/flaky-tests/verdict.json`, each with whether the change can reach it. **Without a step that reads this file, a
failed test passes unnoticed.** Choose which failed tests count:

- **All but the flaky ones**, as on pull requests: run [`judge.sh`](../../.github/flaky-tests/judge.sh) on the file. It
  passes or fails the job by the rules for [flaky tests](../workflows.md#flaky-tests).
- **Every one**, as in the nightly: fail the job unless the list is empty.

  ```sh
  ./kotlin do fast-check && jq -e '.failures == []' build/flaky-tests/verdict.json
  ```

Leave `CI` as GitHub sets it. `CI=false` makes every failed test count too, but it also turns on
[the time limit on fast tests](../quality.md#the-time-limit-on-fast-tests), which a slower runner can exceed.

Anything else still fails `fast-check`: a compile error, a failed check of a plugin, or a test process that stopped early.

To tell what a change reaches, the checkout needs the whole history and the remote's default branch. `actions/checkout`
sets neither by itself. Substitute your default branch for `main`:

```yaml
- uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1
  with:
    fetch-depth: 0
- run: git remote set-head origin main
```

If you set `baseBranch`, leave out the `git remote set-head` step. If the history or the branch is missing and a test
fails, `fast-check` fails and writes no verdict. `pull-request-check` fails without them
before it compiles anything.

## What differs from Gradle

| | Gradle | The fork |
| --- | --- | --- |
| Unit tests of a multiplatform library on Android | `check` runs them, if you turn them on | Every command runs them, beside those on the JVM. A test class in `test` runs once on each |
| Settings of the `testTiers` block | Apply | [Have no effect](../quality.md#tests-started-without-gradle) |

No command runs the tests on iOS: they can't tell heavy tests from fast ones. `./kotlin test` runs them. Device tests run
only when you name their module, as in `./kotlin test -m <module>`.
