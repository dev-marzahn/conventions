# Convention plugins

The KMP library, Android app and JVM app plugins: their ids, what each sets, and the values a consumer sets itself.
The detekt, test-tier and Android Lint plugins they apply are in [quality.md](quality.md), and
`conventions.feature-flags`, which a module adds beside one of them, in [flags.md](flags.md).

| Id | For | Applies |
| --- | --- | --- |
| `conventions.kmp-library` | A Kotlin Multiplatform library with a JVM and an Android target | `org.jetbrains.kotlin.multiplatform`, `com.android.kotlin.multiplatform.library`, `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` |
| `conventions.android-app` | An Android app | `com.android.application`, `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` |
| `conventions.kotlin-jvm` | A Kotlin JVM app or library | `org.jetbrains.kotlin.jvm`, `conventions.detekt`, `conventions.test-tiers` |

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

| Setting | `kmp-library` | `android-app` | `kotlin-jvm` |
| --- | --- | --- | --- |
| Targets | `jvm()` and `android`, with a `jvmShared` source set group over both (`jvmSharedMain`, `jvmSharedTest`) | | |
| JVM target | 17, on both targets | 17, through `compileOptions` | 17 |
| Compiles against the JDK API of the JVM target | `jvm` target: `-Xjdk-release` | | `-Xjdk-release` for Kotlin, `release` for Java |
| `compileSdk` | 37.1 | 37.1 | |
| `minSdk` | 26 | 26 | |
| `targetSdk` | | 37 | |
| Kotlin warnings are errors | yes | yes | yes |
| Release build | | minified, resources shrunk, `proguard-android-optimize.txt`, [signed from the environment](#signing-the-release-build) | |

## Setting your own values

Each plugin writes its values into the Kotlin and Android DSL when it is applied. The module's build script runs
after it, so a value set there wins. The `-Xjdk-release` and Java `release` levels follow the JVM target the module
ends up with.

Every Android module sets its own `namespace`. An app also sets its application id, version and ProGuard files;
`proguardFiles(...)` in its release build type adds to the shared one. Its release signing comes from the
environment ([signing the release build](#signing-the-release-build)).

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

## Signing the release build

`conventions.android-app` signs the `release` build type from four environment variables, read when the build is
configured. For CI setup, see [Signing](workflows.md#signing).

| Variable | Holds |
| --- | --- |
| `ANDROID_KEYSTORE_FILE` | The keystore's path; a relative path resolves against the module's directory |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore's password |
| `ANDROID_KEY_ALIAS` | The signing key's alias |
| `ANDROID_KEY_PASSWORD` | The signing key's password |

A blank variable counts as unset.

- **All four set**: the plugin creates the `release` signing config from them and signs the `release` build type
  with it.
- **None set**: the release APK is built unsigned (`*-release-unsigned.apk`), as on a developer's machine or in a
  pull request's check.
- **Some set**: every release build fails before it starts, with
  `Incomplete Android release signing configuration; missing environment variables:` and each missing name.

The debug build keeps the debug key in all three cases.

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
- **JUnit 4 tests**: see [how to run them in the test tiers](quality.md#test-tiers).
- **A module's own `kotlin-test-junit` conflicts with `kotlin-test-junit5`**: both provide the capability
  `org.jetbrains.kotlin:kotlin-test-framework-impl`. Remove `kotlin-test-junit` from the module's test dependencies
  and any `kotlin-test` artifact pinned to a Kotlin version other than the catalog's `kotlin`.
  `kotlin-test-junit5` brings `kotlin.test`.
- **`check` and `fastCheck` run detekt**. See [which findings fail the check](quality.md#detekt).
  Record [existing findings](quality.md#existing-findings) in a baseline, or
  change the settings for every module from the root ([settings and config files](quality.md#settings-and-config-files)).
  A module that ran compose-rules adds the catalog's release of it ([compose rules](quality.md#compose-rules)).
