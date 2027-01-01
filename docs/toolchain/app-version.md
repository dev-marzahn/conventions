# The app's version and signing on the Kotlin Toolchain fork

An app built with the [fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain) gets its version
from the plugin `app-version`: in the APK, the AAB, the DMG and its code. The plugin also names the environment variables
with the key that signs the release. For apps built with Gradle, see
[the app's version](../plugins.md#the-apps-version) and [signing](../plugins.md#signing-the-release-build).

The version comes from the environment variable `CONVENTIONS_VERSION`. It takes the same values as the Gradle property
`conventionsVersion`, with the `versionName` and `versionCode` that [the app's version](../plugins.md#the-apps-version)
lists for each. That section also has the format and its limits. An empty variable fails the build.

## Setting the version

These steps start from a project that [names the plugin in `project.yaml`](plugins.md#naming-them-in-projectyaml).

1. Pick one module that every module reading the version is or depends on, such as the app's shared multiplatform
   library. Enable the plugin in its `module.yaml`:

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

3. Enable the plugin in each `android/app` module, and in each `jvm/app` module that is packaged as a DMG. If the module
   isn't the one from step 1, turn off `generateCode`. Otherwise it gets a second class `AppVersion`, and the release
   build of an Android app fails with `AppVersion is defined multiple times`.

   ```yaml
   plugins:
     app-version:
       enabled: true
       generateCode: false
   ```

4. Name the version in the shell you build from:

   ```sh
   export CONVENTIONS_VERSION=102.11.0
   ```

   Then build the package. Substitute your modules' names for `android-app` and `desktop-app`:

   | Package | Command |
   | --- | --- |
   | APK | `./kotlin build -m android-app -v release` |
   | AAB | `./kotlin package -m android-app` |
   | DMG, on a Mac | `./kotlin package -m desktop-app --format=dmg` |

   In CI, [`kotlin-android-apk.yml`](../workflows.md#an-apk-with-the-kotlin-toolchain) builds the APK of a canary, a
   nightly or a release, with the version and [the key](#signing-the-release) that your job passes it.
   [`kotlin-desktop-installers.yml`](../workflows.md#dmgs-with-the-kotlin-toolchain) builds the DMGs for both kinds of
   Mac, with the version that your job passes it.

`NAME` is a `const val`. A build with another version compiles the modules that read it again, without a clean build. A
build with the same version doesn't.

### The version of each package

| Package | Version |
| --- | --- |
| APK and AAB, of every variant | The `versionName` and `versionCode` of `CONVENTIONS_VERSION`. They replace those under `settings.android`. |
| DMG | The three numbers alone: `102.11.0` for `102.11.0+5.abc1234`. They replace `settings.jvm.desktopApp.version`. |
| DMG of a version below `1.0.0`, such as the `0.0.0` of a build without the variable | `settings.jvm.desktopApp.version`, by default `1.0.0`, because the first number of a DMG's version must be at least 1 |

The fork builds one APK for all ABIs, so its `versionCode` has nothing added for an ABI, unlike
[a Gradle build that splits by ABI](../plugins.md#how-versioncodes-are-ordered).

## Signing the release

An `android/app` module with the plugin takes its key from `ANDROID_KEYSTORE_FILE`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`. Its `module.yaml` doesn't list them. What each variable holds, and what
a blank one means, is [the same as with Gradle](../plugins.md#signing-the-release-build).

If the module sets `propertiesFile` under `settings.android.signing`, remove that line: the fork doesn't allow it
together with the variables.

- **All four set**: the release APK and AAB are signed with that key.
- **None set**: they are unsigned, and the build warns `The app is not signed`.
- **Some set**: the release build fails with
  `some of the environment variables with its key are not set:` and each missing name.

The debug build keeps the debug key in all three cases. A variant based on `release` is signed like the release, unless
it has its own `signing`. A `smoke` variant therefore names the debug key:

```yaml
variants:
  smoke:
    basedOn: release
    signing: debug
```

In a module with the plugin that isn't an `android/app`, each command warns that
``Setting `signing` cannot be applied to product type``, and in a `jvm/app` also that
``Setting `android` doesn't have any effect on platform `jvm` ``. Neither changes the build.

[`toolchain/samples/app-version-android`](../../toolchain/samples/app-version-android/module.yaml) and
[`toolchain/samples/app-version-desktop`](../../toolchain/samples/app-version-desktop/module.yaml) have the whole setup.
The Android sample lists the four variables because it uses the plugin from its own project, where they don't come with
it.

## What differs from Gradle

| | Gradle | The fork |
| --- | --- | --- |
| Where the version comes from | The Gradle property `conventionsVersion` | The environment variable `CONVENTIONS_VERSION` |
| The app's code | Gets no version from the plugin | Reads `AppVersion.NAME` |
| The app's own `versionCode` | Replaces the shared one | Is replaced by the shared one |
