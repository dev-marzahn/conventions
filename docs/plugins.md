# Convention plugins

The KMP library, Android app and JVM app plugins: their ids, what each sets, and the values a consumer sets itself.
The detekt, test-tier and Android Lint plugins they apply are in [quality.md](quality.md).

| Id | For | Applies |
| --- | --- | --- |
| `conventions.kmp-library` | A Kotlin Multiplatform library with a JVM and an Android target | `org.jetbrains.kotlin.multiplatform`, `com.android.kotlin.multiplatform.library`, `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` |
| `conventions.android-app` | An Android app | `com.android.application`, `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` |
| `conventions.kotlin-jvm` | A Kotlin JVM app or library | `org.jetbrains.kotlin.jvm`, `conventions.detekt`, `conventions.test-tiers` |

## Applying them

Move the build's wrapper first: [the Gradle version](catalog.md#the-gradle-version).

Every plugin ships in one artifact, `com.github.dev-marzahn.conventions:plugins`. JitPack serves the plugin markers
under its own group, as `com.github.dev-marzahn.conventions:conventions.<name>.gradle.plugin`, not at
`conventions.<name>:conventions.<name>.gradle.plugin`, where Gradle looks a plugin id up. So the consumer's
`settings.gradle.kts` maps the `conventions` ids to the artifact, at the tag it pins
([pinning a release](../README.md#pinning-a-release)).

In `pluginManagement`, insert `exclusiveContent` first in your existing `repositories` block. Keep your repositories
and their content filters. The example lists only the repositories the conventions need:

```kotlin
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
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

Renovate bumps it: [the Renovate preset](keeping-up.md#the-renovate-preset).

Use the same `exclusiveContent` block in [`dependencyResolutionManagement`](catalog.md#importing-it) for the
[rules artifact](quality.md#detekt) the detekt plugin adds.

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

A build-logic module imports the catalog in its own `settings.gradle.kts` the same way and takes the same aliases as
dependencies, each as its plugin marker artifact:

```kotlin
fun pluginArtifact(plugin: Provider<PluginDependency>) =
    plugin.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version.requiredVersion}" }

dependencies {
    implementation(pluginArtifact(conventions.plugins.kotlin.compose))
    implementation(pluginArtifact(conventions.plugins.kotlin.allopen))
}
```

With a Kotlin compiler plugin newer than the catalog's `kotlin`, the build classpath does not resolve:
`Could not resolve org.jetbrains:annotations:{strictly 13.0}`. The catalog's Koin compiler plugin is the release this
repo's tests compile with the catalog's Kotlin under warnings as errors.

## What each sets

| Setting | `kmp-library` | `android-app` | `kotlin-jvm` |
| --- | --- | --- | --- |
| Targets | `jvm()` and `android`, with a `jvmShared` source set group over both (`jvmSharedMain`, `jvmSharedTest`) | | |
| JVM target | 17, on both targets | 17, through `compileOptions` | 17 |
| Compiles against the JDK API of the JVM target | `jvm` target: `-Xjdk-release` | | `-Xjdk-release` for Kotlin, `release` for Java |
| `compileSdk` | 37 | 37 | |
| `minSdk` | 26 | 26 | |
| `targetSdk` | | 37 | |
| Kotlin warnings are errors | yes | yes | yes |
| Release build | | minified, resources shrunk, `proguard-android-optimize.txt` | |

## Setting your own values

Each plugin writes its values into the Kotlin and Android DSL when it is applied. The module's build script runs
after it, so a value set there wins. The `-Xjdk-release` and Java `release` levels follow the JVM target the module
ends up with.

Every Android module sets its own `namespace`. An app also sets its application id, version, signing and ProGuard
files; `proguardFiles(...)` in its release build type adds to the shared one.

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

## What adopting them breaks

An app that moves its modules onto these plugins meets these failures, each with its fix:

- **Kotlin warnings fail the compile**, in main and test code: `e: warnings found and -Werror specified`, followed by
  each warning. Fix the code, or suppress one warning where it is raised with `@Suppress`.
- **The JDK API is the JVM target's** in a JVM module and a KMP library's `jvm` target. At 17, a JDK 18+ API is an
  unresolved reference: `Math.ceilDiv` gives `Unresolved reference 'ceilDiv'`. Raise the module's JVM target as in
  [setting your own values](#setting-your-own-values).
- **A KMP library's JVM and Android code shares one source set group**, `jvmShared`: code both targets use goes in
  `src/jvmSharedMain/kotlin` and its tests in `src/jvmSharedTest/kotlin`. Its dependencies go in
  `kotlin { sourceSets { getByName("jvmSharedMain").dependencies { ... } } }`.
- **Unit tests run on the JUnit Platform** with `kotlin-test-junit5`, which brings no JUnit 4. JUnit 4 tests run
  once the module declares `junit:junit`: [test tiers](quality.md#test-tiers).
- **A module's own `kotlin-test-junit` conflicts with `kotlin-test-junit5`**: both provide the capability
  `org.jetbrains.kotlin:kotlin-test-framework-impl`, so the unit tests' dependencies do not resolve:
  `Cannot select module because of conflict with org.jetbrains.kotlin:kotlin-test-junit5:<version>`, followed by
  `Both provide capability 'org.jetbrains.kotlin:kotlin-test-framework-impl:<version>'`. Remove `kotlin-test-junit`
  from the module's test dependencies, and any `kotlin-test` artifact pinned to a Kotlin version other than the
  Kotlin plugin's (the catalog's `kotlin`). `kotlin-test-junit5` brings `kotlin.test`. `kotlin-test-junit` was what
  brought `junit:junit`, so JUnit 4 tests need it declared as in the previous item.
- **Detekt reports every finding of its default config**, since the plugins run it from `check` and `fastCheck` and
  fail on warnings. Record the existing ones in a baseline ([existing findings](quality.md#existing-findings)), or
  change the settings for every module from the root ([settings and config files](quality.md#settings-and-config-files)).
  A module that ran compose-rules adds the catalog's release of it ([compose rules](quality.md#compose-rules)).
