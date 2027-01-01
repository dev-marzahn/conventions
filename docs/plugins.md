# Convention plugins

The KMP library, Android app, JVM app and smoke plugins: their ids, what each sets, and the values a consumer sets.
The detekt, test-tier and Android Lint plugins they apply are in [quality.md](quality.md), with
`conventions.affected-check`, which the root project [adds](quality.md#adding-affectedcheck).
`conventions.feature-flags`, which a module adds beside one of them, is in [flags.md](flags.md).

| Id | For | Applies |
| --- | --- | --- |
| `conventions.kmp-library` | A Kotlin Multiplatform library with a JVM and an Android target | `org.jetbrains.kotlin.multiplatform`, `com.android.kotlin.multiplatform.library`, `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` |
| `conventions.android-app` | An Android app | `com.android.application`, `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` |
| `conventions.kotlin-jvm` | A Kotlin JVM app or library | `org.jetbrains.kotlin.jvm`, `conventions.detekt`, `conventions.test-tiers` |
| `conventions.android-smoke` | An Android app, beside `conventions.android-app`: [the smoke build](#the-smoke-build) | `com.android.application` |
| `conventions.android-smoke-test` | The module that walks that build | `com.android.test`, `conventions.detekt` |

## Applying them

Move the build's wrapper first: [the Gradle version](catalog.md#the-gradle-version).

Every plugin ships in one artifact, `com.github.dev-marzahn.conventions:plugins`. The Pages Maven repository does not
publish plugin markers, and JitPack serves them under `com.github.dev-marzahn.conventions` rather than
`conventions.<name>:conventions.<name>.gradle.plugin`, where Gradle looks a plugin id up. So the consumer's
`settings.gradle.kts` maps the `conventions` ids to the artifact, at the tag it pins
([pinning a release](../README.md#pinning-a-release)).

In `pluginManagement`, insert `exclusiveContent` first in your existing `repositories` block (or replace an existing
`com.github.dev-marzahn.conventions` `exclusiveContent` block). Keep your other repositories and their content filters.
The example lists only the repositories the conventions need:

```kotlin
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven(
                    if (providers.gradleProperty("conventionsRepo").orNull == "jitpack") {
                        "https://jitpack.io"
                    } else {
                        "https://dev-marzahn.github.io/conventions/maven"
                    },
                )
            }
            filter { includeGroup("com.github.dev-marzahn.conventions") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.namespace == "conventions") {
                useModule("com.github.dev-marzahn.conventions:plugins:X.Y.Z")
            }
        }
    }
}
```

Renovate bumps it: [the Renovate preset](keeping-up.md#the-renovate-preset). Pin the same version as
[the catalog](catalog.md#importing-it).

Use the same `exclusiveContent` block in [`dependencyResolutionManagement`](catalog.md#importing-it) for the
[rules artifact](quality.md#detekt) the detekt plugin adds, and configure
[signature verification](catalog.md#verifying-signatures). For a GitHub Pages outage, see
[JitPack fallback](catalog.md#jitpack-fallback).

The artifact brings the Kotlin Gradle plugin and AGP at the catalog's `kotlin` and `agp` versions, and the detekt
Gradle plugin at the catalog's `detekt`. Load the plugins once in the root `build.gradle.kts`:

```kotlin
plugins {
    id("conventions.kmp-library") apply false
    id("conventions.android-app") apply false
}
```

and apply one in each module, with no version:

```kotlin
plugins {
    id("conventions.android-app")
}
```

Every Kotlin compiler plugin the build applies runs at the catalog's `kotlin` version, and Koin's compiler plugin at
the catalog's `koin-plugin`. A plugin the catalog has an alias for comes from that alias, not the app's own catalog:

| Plugin | Alias |
| --- | --- |
| `org.jetbrains.kotlin.plugin.compose` | `conventions.plugins.kotlin.compose` |
| `org.jetbrains.kotlin.plugin.serialization` | `conventions.plugins.kotlin.serialization` |
| `io.insert-koin.compiler.plugin` | `conventions.plugins.koin.compiler` |

Any other Kotlin compiler plugin, such as `org.jetbrains.kotlin.plugin.allopen`, goes into the `conventions` block
with `versionRef("kotlin")` ([adding the app's own entries](catalog.md#adding-the-apps-own-entries)):

```kotlin
create("conventions") {
    from("com.github.dev-marzahn.conventions:catalog:X.Y.Z")
    plugin("kotlin-allopen", "org.jetbrains.kotlin.plugin.allopen").versionRef("kotlin")
}
```

A module applies the catalog's aliases and its own entries the same way:

```kotlin
plugins {
    id("conventions.kmp-library")
    alias(conventions.plugins.kotlin.compose)
    alias(conventions.plugins.kotlin.serialization)
    alias(conventions.plugins.kotlin.allopen)
}
```

A `build-logic` build imports the catalog in its own `settings.gradle.kts`, with the
[same repository block and version](catalog.md#importing-it) as the root build. It takes the same aliases as
dependencies, each as its plugin marker artifact:

```kotlin
fun pluginArtifact(plugin: Provider<PluginDependency>) =
    plugin.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version.requiredVersion}" }

dependencies {
    implementation(pluginArtifact(conventions.plugins.kotlin.compose))
    implementation(pluginArtifact(conventions.plugins.kotlin.allopen))
}
```

This repo's tests compile a KMP library with the catalog's Kotlin and Koin compiler plugin versions and treat
warnings as errors.

## What each sets

| Setting | `kmp-library` | `android-app` | `kotlin-jvm` | `android-smoke-test` |
| --- | --- | --- | --- | --- |
| Targets | `jvm()` and `android`, with a `jvmShared` source set group over both (`jvmSharedMain`, `jvmSharedTest`) | | | |
| JVM target | 17, on both targets | 17, through `compileOptions` | 17 | 17, through `compileOptions` |
| Compiles against the JDK API of the JVM target | `jvm` target: `-Xjdk-release` | | `-Xjdk-release` for Kotlin, `release` for Java | |
| `compileSdk` | 37.1 | 37.1 | | 37.1 |
| `minSdk` | 26 | 26 | | 26 |
| `targetSdk` | | 37 | | 37 |
| Kotlin warnings are errors | yes | yes | yes | yes |
| [Incremental compilation of common code](#incremental-compilation-of-common-code) | off | | | |
| Version | | [from the property `conventionsVersion`](#the-apps-version) | | |
| Release build | | minified, resources shrunk, `proguard-android-optimize.txt`, [signed from the environment](#signing-the-release-build) | | |

`conventions.android-smoke` sets only [the smoke build](#the-smoke-build).

## Setting your own values

Each plugin writes its values into the Kotlin and Android DSL when it is applied. The module's build script runs
after it, so a value set there wins. The `-Xjdk-release` and Java `release` levels follow the JVM target the module
ends up with.

Every Android module sets its own `namespace`. An app also sets its application id and ProGuard files;
`proguardFiles(...)` in its release build type adds to the shared one. It sets no version, which comes from
[a Gradle property](#the-apps-version), and no release signing, which comes from the environment
([signing the release build](#signing-the-release-build)).

A KMP library:

```kotlin
kotlin {
    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
    }
    android {
        namespace = "com.example.library"
        compileSdk = 36
        minSdk = 31
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
    }
}
```

An Android app, whose Kotlin follows `targetCompatibility`:

```kotlin
android {
    namespace = "com.example.app"
    compileSdk = 36
    defaultConfig {
        minSdk = 31
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
```

A JVM module:

```kotlin
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}
```

`JvmTarget` is `org.jetbrains.kotlin.gradle.dsl.JvmTarget`. The detekt `NewApi` rule reads the `minSdk` each
Android variant ends up with ([quality.md](quality.md#the-api-level-rule)).

## Incremental compilation of common code

`conventions.kmp-library` turns this off, so an edit in `commonMain` recompiles the whole module for its JVM and Android
targets. On Kotlin 2.5.0, compiling only the files the edit affects can fail correct code in two ways:

- **`EXPECT_ACTUAL_IR_MISMATCH`** on a declaration you didn't edit, with the message
  `The 'actual' declaration '...' doesn't match the 'actual' declaration '...'`. This is
  [KT-90955](https://youtrack.jetbrains.com/issue/KT-90955), fixed in Kotlin 2.5.20-Beta1.
- **`Unhandled intrinsic in ExpressionCodegen`**, a compiler crash on a composable that calls an `expect fun`. It has no
  known upstream issue.

A false failure can stay after you undo the edit, until a full compile such as the one after `./gradlew clean`.

Unless you turn it on, the plugin keeps it off on every Kotlin version, 2.5.20 included, where Kotlin's own default is
on. It can become the plugin's default on a Kotlin release where an edit to a common file passes in both cases:
KT-90955's, and a composable that calls an `expect fun`.

Turning it on makes builds after a common edit faster. In one app's UI module on Kotlin 2.5.0, `compileKotlinJvm` after
a one-line edit to a function body took 1.7 s with it and 63 s without, on a busy Mac. To turn it on for every module,
set the property in the root's `gradle.properties`, or in its `local.properties` for your machine only:

```properties
kotlin.jvm.enableIncrementalCompilationOfCommonSources=true
```

A value in `gradle.properties` wins over one in `local.properties`. To turn it on for one module, set it in the
module's `build.gradle.kts`:

```kotlin
extra["kotlin.jvm.enableIncrementalCompilationOfCommonSources"] = "true"
```

Don't add the workaround KT-90955 names,
`kotlin.internal.jvm.enableKmpClasspathMetadataForIncrementalCompilation=false`. With it, common code sees the
declarations in `jvmMain`, so correct code can fail to compile and broken code can compile.

## The app's version

`conventions.android-app` sets the app's `versionName` and `versionCode` from the Gradle property `conventionsVersion`.
[`android-apk.yml`](workflows.md#signed-apk) passes it on every canary, nightly and release.
An app built with the fork of the Kotlin Toolchain uses the plugin in
[The app's version and signing on the Kotlin Toolchain fork](toolchain/app-version.md).

| `conventionsVersion` | `versionName` | `versionCode` |
| --- | --- | --- |
| `102.11.0`, a release | `102.11.0` | 102120000 |
| `102.11.0+5.abc1234`, a canary or nightly | `102.11.0+5.abc1234` | 102120000 |
| Not set, as on a developer's machine | `0.0.0` | 10000 |

A leading `v` is dropped. Any other format fails the build. The first number can be at most 2098, the other two at most
99.

**A build outside CI has to pass the property itself**, or it gets version `0.0.0`. For F-Droid, which builds from the
release's tag, put `conventionsVersion=102.11.0` under `gradleprops` in the recipe
([F-Droid's docs](https://f-droid.org/docs/Build_Metadata_Reference/#build_gradleprops)). On the command line:

```sh
./gradlew assembleRelease -PconventionsVersion=102.11.0
```

### How versionCodes are ordered

For the version `X.Y.Z`, the `versionCode` is 10000 + X × 1000000 + Y × 10000 + Z × 100, plus a number for the ABI if
the build [splits by ABI](https://developer.android.com/build/configure-apk-splits):

| APK | Added |
| --- | --- |
| Without splits, or the universal APK | 0 |
| `armeabi-v7a` | 1 |
| `x86` | 2 |
| `arm64-v8a` | 3 |
| `x86_64` | 4 |

The build fails on a split for any other ABI.

A higher version always has a higher code, whatever the ABI, so it installs over a lower one. A canary or nightly has the
code of the release it counts from: `102.11.0+5.abc1234` has the one of `102.11.0`. All prereleases between two releases
therefore share a code, and Android doesn't stop someone from installing an older canary over a newer one.

Before an app's first release, [its canaries count from `100.0.0`](workflows.md#prerelease-version-and-publication).
They have the code of [the first release, `100.0.0`](workflows.md#promoting-a-nightly), so it installs over them.

### Moving an app to it

Remove the app's own `versionName` and `versionCode`, the `versionNameSuffix` of its `release` build type and product
flavors, and any code in `androidComponents` that sets a `versionCode` for each ABI. The plugin keeps what the app sets:

- **Its own `versionCode`**, in `defaultConfig`, a product flavor or `onVariants`, replaces the shared one, and no build
  fails.
- **Its own `versionName` or a `versionNameSuffix`** makes `android-apk.yml` fail, because the APK must have the version
  the workflow was given.

Android refuses an update with a lower `versionCode`, so check first that the next version's code is at least the highest
one your users have.

Your build script can read the shared version from `defaultConfig.versionName`, but `defaultConfig.versionCode` is null
there: the plugin sets the code on each APK.

## Signing the release build

`conventions.android-app` signs the `release` build type from four environment variables, read when the build is
configured. For CI setup, see [Signing](workflows.md#signing).
An app built with the fork of the Kotlin Toolchain reads the same variables through
[the plugin `app-version`](toolchain/app-version.md#signing-the-release).

| Variable | Holds |
| --- | --- |
| `ANDROID_KEYSTORE_FILE` | The keystore's path; a relative path resolves against the module's directory |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore's password |
| `ANDROID_KEY_ALIAS` | The signing key's alias |
| `ANDROID_KEY_PASSWORD` | The signing key's password |

A blank variable counts as unset.

- **All four set**: the plugin creates the `release` signing config from them and signs the `release` build type
  with it.
- **None set**: the release APK is built unsigned (`*-release-unsigned.apk`), as on a developer's machine.
- **Some set**: every release build fails before it starts, with
  `Incomplete Android release signing configuration; missing environment variables:` and each missing name.

The debug build keeps the debug key in all three cases.

## The smoke build

`conventions.android-smoke` adds the build type `smoke`: a copy of the app's `release`, shrunk by the same R8 rules, but
signed with the debug key and running on fake data. A module of its own holds the walk, a test that opens that build
and uses it from outside, as a user would.

Start from an app that applies `conventions.android-app`. Add each line to what the named block holds and keep the
app's own settings there. Substitute the app's module for `:app` and its application id for `com.example.app`.

1. In `settings.gradle.kts`, add `include(":smoke-test")` below the other modules. In the root `build.gradle.kts`, add
   `id("conventions.android-smoke") apply false` and `id("conventions.android-smoke-test") apply false` to `plugins`.
2. In the app's `build.gradle.kts`, add `id("conventions.android-smoke")` to `plugins`, below `conventions.android-app`.
3. Give the app fake data. Where `src/main` gets its data, call a function that `src/debug`, `src/release` and
   `src/smoke` each define, and return the fakes from the one in `src/smoke/kotlin`. The smoke build reads neither
   `src/debug` nor `src/release`, so whatever both define needs a version in `src/smoke`.

   If only the smoke build uses the fakes, keep them all in `src/smoke/kotlin` and go on to step 4. If the debug build
   uses them too, share them through a library module, since the [copy-paste check](quality.md#copy-paste-check) fails
   on a copy:

   - Add `include(":fakes")` to `settings.gradle.kts`.
   - Create `fakes/build.gradle.kts`, which applies `conventions.kmp-library` and sets
     [its `namespace`](#setting-your-own-values), and move the fakes to `fakes/src/commonMain/kotlin`, or to
     `fakes/src/androidMain/kotlin` if they use Android's API. The module can't depend on the app, so the app's types
     that the fakes use go in a library module too.
   - In the app's `build.gradle.kts`, add both lines to `dependencies`:

     ```kotlin
     "debugImplementation"(project(":fakes"))
     "smokeImplementation"(project(":fakes"))
     ```

4. Create `smoke-test/build.gradle.kts`:

   ```kotlin
   plugins {
       id("conventions.android-smoke-test")
   }

   android {
       namespace = "com.example.app.walk"
       targetProjectPath = ":app"
   }

   dependencies {
       implementation(conventions.androidx.test.ext.junit)
       implementation(conventions.androidx.test.runner)
       implementation(conventions.androidx.test.uiautomator)
   }
   ```

5. Create `smoke-test/src/main/kotlin/com/example/app/walk/AppWalk.kt`. Replace `Home` with a text on the first screen:

   ```kotlin
   package com.example.app.walk

   import android.content.Intent
   import androidx.test.ext.junit.runners.AndroidJUnit4
   import androidx.test.platform.app.InstrumentationRegistry
   import androidx.test.uiautomator.By
   import androidx.test.uiautomator.UiDevice
   import androidx.test.uiautomator.Until
   import org.junit.Assert.assertNotNull
   import org.junit.Test
   import org.junit.runner.RunWith

   @RunWith(AndroidJUnit4::class)
   class AppWalk {
       @Test
       fun opensHome() {
           val instrumentation = InstrumentationRegistry.getInstrumentation()
           val context = instrumentation.context
           val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage("com.example.app"))
           context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

           val home = UiDevice.getInstance(instrumentation).wait(Until.findObject(By.text("Home")), 10_000)
           assertNotNull("The first screen never showed", home)
       }
   }
   ```

6. Start an emulator and run `./gradlew :smoke-test:connectedSmokeAndroidTest`. If the app's release build is installed
   there, uninstall it first: it has the same application id but another key.
7. Add [the smoke job](workflows.md#the-smoke-job) to the canary and nightly workflows.

Open the app only as above, never with `am start -W` or with UI Automator's `startApp`, `startActivity` or
`startActivityIntent` inside `uiAutomator { ... }`, which run it. On API 26 that command does not return when the app
crashes at start, so the smoke job would report the crash only after 40 minutes.

The smoke build's own settings go in the app's `build.gradle.kts`, where they apply after the copy of `release`:

```kotlin
androidComponents {
    finalizeDsl { it.buildTypes.getByName("smoke").applicationIdSuffix = ".smoke" }
}
```

This example changes the smoke build's application id. With it, use `com.example.app.smoke` in the walk's
`getLaunchIntentForPackage` and as the `application-id` of [the smoke job](workflows.md#the-smoke-job).

Most settings in `buildTypes { getByName("smoke") { ... } }` fail the build with that hint. These are dropped there
without a message: `externalNativeBuild`, `shaders`, `javaCompileOptions`, `optimization`, `vcsInfo`, the test coverage
switches and the legacy multidex files.

`assemble` and `build` also build `smoke`; `check`, `fastCheck`, `lint` and
[`affectedCheck`](quality.md#what-it-compiles) leave it out. `detektNonDebug` checks it and the walk, which it holds to
the rules of test code. If the app has a detekt baseline per variant,
[record one](quality.md#existing-findings) for `smoke` too.

## What adopting them breaks

An app that moves its modules onto these plugins meets these failures, each with its fix:

- **Kotlin warnings fail compilation** in main and test code. Fix the code or suppress a specific warning with `@Suppress`.
- **The JVM target limits the JDK API** in a JVM module and a KMP library's `jvm` target. To use an API introduced
  after JDK 17, raise the module's JVM target as in
  [setting your own values](#setting-your-own-values).
- **A KMP library's JVM and Android code shares one source set group**, `jvmShared`: code both targets use goes in
  `src/jvmSharedMain/kotlin` and its tests in `src/jvmSharedTest/kotlin`. Its dependencies go in
  `kotlin { sourceSets { getByName("jvmSharedMain").dependencies { ... } } }`.
- **An app's own `release` signing config fails** wherever the four signing variables are set: the plugin has
  already created a signing config named `release`, so the module's `signingConfigs.create("release")` is a
  duplicate. Remove the app's signing config and its signing steps in CI, and use the
  [four variables](#signing-the-release-build).
- **An app's own `versionName` fails its APK build in CI**, and its own `versionCode` replaces the shared one without a
  failure. [Remove both](#moving-an-app-to-it).
- **JUnit 4 tests**: see [how to run them in the test tiers](quality.md#test-tiers).
- **A module's own `kotlin-test-junit` conflicts with `kotlin-test-junit5`**: both provide the capability
  `org.jetbrains.kotlin:kotlin-test-framework-impl`. Remove `kotlin-test-junit` from the module's test dependencies
  and any `kotlin-test` artifact pinned to a Kotlin version other than the catalog's `kotlin`.
  `kotlin-test-junit5` brings `kotlin.test`.
- **`check` and `fastCheck` run detekt**. See [which findings fail the check](quality.md#detekt).
  Record [existing findings](quality.md#existing-findings) in a baseline, or
  change the settings for every module from the root ([settings and config files](quality.md#settings-and-config-files)).
  A module that ran compose-rules adds the catalog's release of it ([compose rules](quality.md#compose-rules)).
