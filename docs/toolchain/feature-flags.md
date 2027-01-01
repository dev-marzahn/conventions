# Feature flags on the Kotlin Toolchain fork

The plugin `feature-flags` turns [feature flags](../flags.md) on by channel in apps built with the
[fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). `features.toml`, the channels and
`Features.<FLAG>` in the code are the same as with Gradle. This page has what is different.

The channel comes from the environment variable `CONVENTIONS_CHANNEL`, which takes [the same
channels](../flags.md#feature-flags) and has the same default. Any other value fails the build, and so does an empty
variable.

## Using it

These steps start from a project that [names the plugin in `project.yaml`](plugins.md#naming-them-in-projectyaml).

1. Pick the module that owns the flags [as with Gradle](../flags.md#applying-the-plugin). Enable the plugin in its
   `module.yaml`, and in no other module:

   ```yaml
   plugins:
     feature-flags: enabled
   ```

2. Create [`features.toml`](../flags.md#applying-the-plugin) in that module's folder, next to its `module.yaml`.
   [Adding a flag](../flags.md#adding-a-flag) has the format and how code reads a flag.
3. In each other module that reads a flag, add a dependency on the owner to its `module.yaml`. Substitute the owner's
   path for `shared`:

   ```yaml
   dependencies:
     - //shared
   ```

4. Name the channel in your canary workflow, at its top level beside `on:` and `jobs:`, and do the same in your nightly
   workflow with `nightly`:

   ```yaml
   env:
     CONVENTIONS_CHANNEL: canary
   ```

   Leave it out of your check and release workflows, [as with Gradle](../flags.md#passing-the-channel-in-ci). A reusable
   workflow that yours calls needs [an input for the channel](../flags.md#reusable-workflows-that-run-gradle), and sets
   `CONVENTIONS_CHANNEL` from it. These shared workflows do so from their `channel` input:
   [`kotlin-smoke.yml`](../workflows.md#a-smoke-job-with-the-kotlin-toolchain), and
   [`kotlin-android-apk.yml`](../workflows.md#an-apk-with-the-kotlin-toolchain) and
   [`kotlin-desktop-installers.yml`](../workflows.md#dmgs-with-the-kotlin-toolchain), to which a release passes `release`.
   [`kotlin-nightly.yml`](../workflows.md#a-nightly-with-the-kotlin-toolchain) has no such input: it sets `nightly` for
   everything it runs but the fast check.

A build for a channel with other flags on compiles the modules that read the flags again, without a clean build. A build
with the same flags on doesn't.

## Every flag on, on your own machine

Set the `debug` channel once, in the startup file of your shell, such as `~/.zshrc`, not in the repository:

```sh
export CONVENTIONS_CHANNEL=debug
```

It reaches every build you start from a new terminal. To use another channel for one build, name it in the command:

```sh
CONVENTIONS_CHANNEL=release ./kotlin build
```

## Which flags tests see

The tests of every module see the flags of the build's channel:

```sh
CONVENTIONS_CHANNEL=canary ./kotlin test
```

## What differs from Gradle

| | Gradle | The fork |
| --- | --- | --- |
| Where the channel comes from | The Gradle property `conventionsChannel` | The environment variable `CONVENTIONS_CHANNEL` |
| The debug build of an Android app that owns its flags | Has every flag on, whatever the channel | Has the flags of the channel it is given, so without one, those of `release` |
| The tests of its debug variant | Run with every flag on | Run with the flags of that channel |
