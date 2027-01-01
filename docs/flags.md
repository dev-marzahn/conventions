# Feature flags

`conventions.feature-flags` lets unfinished work merge to `main`: a flag is on in the channels you list and off in
every other build. Each flag is a `const val`, so the compiler drops the code behind one that is off.

| Channel | Which flags are on |
| --- | --- |
| `canary` | Those that list `canary` |
| `nightly` | Those that list `nightly` |
| `release`, the default when a build names no channel | Those that list `release` |
| `debug` | Every flag |

An app built with the fork of the Kotlin Toolchain uses the plugin in
[Feature flags on the Kotlin Toolchain fork](toolchain/feature-flags.md).

## Applying the plugin

These steps start from an app that already [applies the conventions](plugins.md#applying-them).

1. Pick one module to own the flags: one that every module reading a flag is or depends on, such as the app's shared
   KMP library. Add the plugin to the `plugins` block of its `build.gradle.kts`, beside `conventions.kmp-library`,
   `conventions.android-app` or `conventions.kotlin-jvm`:

   ```kotlin
   plugins {
       id("conventions.kmp-library")
       id("conventions.feature-flags")
   }
   ```

2. Create `features.toml` in that module's folder, next to its `build.gradle.kts`. It can be empty; without the file
   the build fails.
3. Pass the channel in [your canary and nightly workflows](#passing-the-channel-in-ci).
4. Turn the flags on for [your local runs](#local-runs).

## Adding a flag

Add a line to `features.toml` with the channels the flag is on in:

```toml
NEW_PLAYER = ["canary", "nightly"]
```

A name starts with a capital letter and has only capitals, digits and underscores. `[]` turns the flag off everywhere
but `debug`, which can't be listed. A line the plugin can't read fails the build with its line number and the allowed
form.

Read the flag in the condition that guards the feature:

```kotlin
import dev.marzahn.conventions.features.Features

fun openPlayer() {
    if (Features.NEW_PLAYER) openNewPlayer() else openOldPlayer()
}
```

A module other than the owner needs a dependency on it, in the `dependencies` block of an Android or JVM module or of
the source set in a KMP library. Substitute the owner's path for `:shared`:

```kotlin
implementation(project(":shared"))
```

Use `Features.NEW_PLAYER` itself in the condition. If you store it in a property and test that, the branch stays in
the compiled code.

What a build with the flag off still contains:

- **Minified Android release**: nothing of the branch, its lambdas or the classes only it uses. A component declared in
  `AndroidManifest.xml` is not behind the flag.
- **Unshrunk JVM or desktop build**: the branch is gone, but its lambda bodies and the feature's own classes can stay
  as code nothing calls.

## Which flags tests see

It depends on the module that owns the flags:

- **JVM module or KMP library**: the flags of the channel the build names, in the tests of every module that reads
  them. A check that names no channel, such as [`gradle-check.yml`](workflows.md#check), runs on release's flags. Tests
  of a feature that is off there call its code directly, not through the flagged branch. [The
  nightly](workflows.md#nightly-tests) also runs the fast check on release's flags, and the heavy tests and device tests
  on the nightly's.
- **Android app**: every flag is on in its `debug` variant, whatever the channel. `fastTest`, `fastCheck`
  and `connectedDebugAndroidTest` test that variant, so they never run the branch for a flag that is off. `check` and
  `heavyTest` test it too. If you [turn on the unit tests of another build
  type](quality.md#unit-tests-of-other-variants), such as `release`, both also test that one, on the flags of the
  channel the build names, or release's if it names none.

## Local runs

Set the `debug` channel once in your own `~/.gradle/gradle.properties`, not in the repository:

```properties
conventionsChannel=debug
```

Every build on that machine then has every flag on, tests and release builds included. To build what users get, pass
the channel, which overrides the file:

```sh
./gradlew assembleRelease -PconventionsChannel=release
```

The same argument runs the tests on release's flags if a JVM module or KMP library owns them
([which flags tests see](#which-flags-tests-see)).

The `debug` variant of an Android app that owns its flags needs no setting. Flags owned by a library follow the channel
in the app's `debug` variant too, so they need the property.

## Passing the channel in CI

Name the channel in your canary and nightly workflows, so that every job in them that runs Gradle turns its flags on.
Add this to the top level of your canary workflow, beside `on:` and `jobs:`, or to the `env:` already there:

```yaml
env:
  ORG_GRADLE_PROJECT_conventionsChannel: canary
```

Do the same in your nightly workflow with `nightly`. Gradle reads the variable as the property `conventionsChannel`.
Leave it out of your check and release workflows. The shared `nightly.yml` sets `nightly` for every task it runs but the
fast check ([which flags the release's tests ran with](workflows.md#with-gradle)). The shared workflows that build an
app with Gradle for a channel take it as their `channel` input: [`smoke.yml`](workflows.md#the-smoke-job), and
[`android-apk.yml`](workflows.md#signed-apk) and [`desktop-installers.yml`](workflows.md#desktop-installers), to which a
release passes `release`.

### Reusable workflows that run Gradle

GitHub does not pass a workflow's `env` to a reusable workflow it calls. Change every reusable workflow of your own
that runs Gradle and that your canary or nightly calls, such as one that runs Android Lint or tests. In each,
declare a `channel` input under its `workflow_call`, unless it has one, and set the variable at its top level, beside any
`env` entries already there:

```yaml
on:
  workflow_call:
    inputs:
      channel:
        type: string
        required: true
env:
  ORG_GRADLE_PROJECT_conventionsChannel: ${{ inputs.channel || 'release' }}
```

Keep the `release` fallback if the workflow also has a trigger of its own, such as `pull_request`. Such a run has no
`channel` input, and Gradle fails on an empty channel.

Then pass the channel on every job that calls one of them, `canary` in your canary workflow and `nightly` in your
nightly. For example, in a nightly, with your workflow's file name in place of `android-lint.yml`:

```yaml
jobs:
  lint:
    uses: ./.github/workflows/android-lint.yml
    with:
      channel: nightly
```

If any other workflow calls one of them, such as your release or your check, pass `release` there.

## Turning a flag on in release

When the feature is finished, add `release` to its channels:

```toml
NEW_PLAYER = ["canary", "nightly", "release"]
```

The next release ships it. To turn it off again, take `release` out and release again.

## Removing a flag

Remove a flag once its feature stays on in release, or once you drop the feature:

1. Delete its line from `features.toml`.
2. Run `./gradlew fastCheck`. The build fails with `Unresolved reference 'NEW_PLAYER'` where the flag is still read.
3. At each place, keep the branch you ship and delete the condition and the other branch. Repeat until the check
   passes.
4. Search the repository for the flag's name with `git grep NEW_PLAYER`, and clean up what is left. `fastCheck` does not
   compile every source set: a KMP library's iOS tests, for example, are left out.
