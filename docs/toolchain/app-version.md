# The app's version on the Kotlin Toolchain fork

The plugin `app-version` gives the code of an app its version, for apps built with the
[fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). For apps built with Gradle, see
[the app's version](../plugins.md#the-apps-version).

The version comes from the environment variable `CONVENTIONS_VERSION`. It takes the same values as the Gradle property
`conventionsVersion`, and `AppVersion.NAME` is the `versionName` that [the app's version](../plugins.md#the-apps-version)
lists for each. That section also has the format and its limits. An empty variable fails the build.

## Using it

These steps start from a project whose `project.yaml` lists the plugin's module under `plugins`, as
[`toolchain/project.yaml`](../../toolchain/project.yaml) does.

1. Pick one module that every module reading the version is or depends on, such as the app's shared multiplatform
   library. Enable the plugin in its `module.yaml`, and in no other module: each module that enables it gets its own
   class of the same name.

   ```yaml
   plugins:
     app-version: enabled
   ```

2. Read the version in the module's code, for any platform, or in its tests:

   ```kotlin
   import dev.marzahn.conventions.version.AppVersion

   fun about() = "Version ${AppVersion.NAME}"
   ```

   Another module needs a dependency on the one with the plugin, in its `module.yaml`. Substitute that module's path
   for `shared`:

   ```yaml
   dependencies:
     - //shared
   ```

3. Name the version when you build one:

   ```sh
   CONVENTIONS_VERSION=102.11.0 ./kotlin build
   ```

   In CI, [`kotlin-android-apk.yml`](../workflows.md#an-apk-with-the-kotlin-toolchain) sets the variable for the
   APK of a canary, a nightly or a release. It refuses an APK whose `versionName` is another version, and this plugin
   doesn't set the `versionName`.

`NAME` is a `const val`. A build with another version compiles the modules that read it again, without a clean build. A
build with the same version doesn't.

## What differs from Gradle

| | Gradle | The fork |
| --- | --- | --- |
| Where the version comes from | The Gradle property `conventionsVersion` | The environment variable `CONVENTIONS_VERSION` |
| The app's code | Gets no version from the plugin | Reads `AppVersion.NAME` |
| The `versionName` and `versionCode` of the APK | Set by `conventions.android-app` | Those under `settings.android` in the app's `module.yaml`; the plugin doesn't set them |
