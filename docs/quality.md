# Quality plugins

See [Convention plugins](plugins.md) for the quality plugins each module gets by default. To apply a quality
plugin on its own, use these pairings:

- `conventions.detekt` with any Kotlin plugin; it feeds the [API-level rule](#the-api-level-rule) only next to
  `com.android.application` or `com.android.kotlin.multiplatform.library`.
- `conventions.test-tiers` with `org.jetbrains.kotlin.jvm`, `org.jetbrains.kotlin.multiplatform` or
  `com.android.application`.
- `conventions.android-lint` with `com.android.application` or `com.android.kotlin.multiplatform.library`.

Without a matching plugin, `conventions.test-tiers` skips tier registration and `conventions.android-lint` skips
Lint configuration. `conventions.test-tiers` always configures every `Test` task to use the JUnit Platform.

| Task | Runs | In CI |
| --- | --- | --- |
| `fastCheck` | Compiles every target, runs detekt with type resolution and the unit tests not [marked heavy](#test-tiers) | [`gradle-check.yml`](workflows.md#check) |
| `check` | Every detekt task with type resolution and every unit test, heavy ones included | |
| `heavyTest` | The unit tests marked heavy | The caller's nightly job ([canary and nightly](workflows.md#canary-and-nightly)) |
| `lint` | Android Lint | The caller's nightly job and [`release.yml`](workflows.md#release) |

## Detekt

`conventions.detekt` applies the detekt Gradle plugin (`dev.detekt`) on top of detekt's default config, with
parallel analysis and one shared config from the plugins artifact. By default, detekt fails the build on
error-level findings. The shared config:

- treats configuration validation warnings as errors;
- lets `@Composable` functions have PascalCase names;
- turns on the `conventions` rule set, with `NewApi` on only where the [API-level rule](#the-api-level-rule) gets
  its inputs.

The plugin adds the rules artifact to `detektPlugins` at the version of the plugins.

`check` and `fastCheck` run each detekt task that analyses with type resolution: `detektMain` and `detektTest` in a
JVM module, `detektDebug`, `detektRelease` and their test tasks in an app, `detektMainJvm`, `detektMainAndroid` and
the test compilations' tasks in a KMP library. The plain `detekt` task and the `*SourceSet` tasks analyse without
types and stay out of `check`; a build that puts `detekt` back into `check` fails, naming the task. The typed tasks
skip sources under the module's build directory, where generated code lands.

### Compose rules

The catalog's `compose-rules-detekt` runs on the shared detekt. A module with Compose code adds it:

```kotlin
dependencies {
    detektPlugins(conventions.compose.rules.detekt)
}
```

### Settings and config files

The plugin's `buildUponDefaultConfig = true` and `parallel = true` are defaults: a value the consumer sets wins. To
set one for every module, the root `build.gradle.kts` sets it wherever the detekt plugin is applied:

```kotlin
subprojects {
    pluginManager.withPlugin("dev.detekt") {
        extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
            buildUponDefaultConfig = false
        }
    }
}
```

A `config/detekt/detekt.yml` in the root project applies to every module, after the shared config, and its
settings win. A module adds its own file after both:

```kotlin
detekt {
    config.from(file("detekt.yml"))
}
```

### Existing findings

A module that has never run detekt on this config records what it reports in a baseline, and detekt then reports
only new findings:

```kotlin
detekt {
    baseline = file("detekt-baseline.xml")
}
```

Each typed detekt task has a baseline task that writes its own file next to that path: `detektBaselineMain` writes
`detekt-baseline-main.xml`, which `detektMain` reads. `./gradlew :<module>:tasks --all` lists a module's baseline
tasks; run each one for the typed tasks in [`check`](#detekt):

```sh
./gradlew :<module>:detektBaselineMain :<module>:detektBaselineTest
```

### The API-level rule

The [`NewApi` rule](rules.md#conventions--newapi) needs the module's `minSdk` and the compile SDK's
`api-versions.xml`. For each Android variant, the plugin writes them into an extra config for that variant's main
detekt task: `detektDebug` and `detektRelease` in an app, `detektMainAndroid` in a KMP library.

| Input | Value |
| --- | --- |
| `minSdk` | The variant's `minSdk`, after the module's build script has set its own |
| `apiDatabase` | `data/api-versions.xml` next to the compile SDK's `android.jar` |

It also puts that `android.jar` on the classpath of the variant's detekt tasks, its test tasks included. A module
sets neither input itself. In tests and outside Android, `NewApi` stays off.

## Test tiers

In Kotlin JVM modules, Kotlin Multiplatform modules with one JVM target and Android apps,
`conventions.test-tiers` adds these dependencies to the unit tests: the JUnit BOM at
the catalog's `junit` version, `kotlin-test-junit5`, `junit-platform-launcher`, the JUnit Vintage engine and
`com.github.dev-marzahn.conventions:testing` at the version of the plugins. It splits one unit-test task into two
tiers:

| Module | Unit tests split | Compiled by `fastCheck` |
| --- | --- | --- |
| JVM | `test` | `classes` |
| Android app | `testDebugUnitTest` | `compileDebugKotlin` |
| KMP library | `jvmTest` | the main compilation of every target |

- `fastTest` runs the tests not marked heavy.
- `heavyTest` runs the tests marked heavy.
- `fastCheck` runs the compile tasks and `fastTest`, in no fixed order, and with `conventions.detekt` the typed
  detekt tasks.

The plain unit-test task still runs every test, and `check` runs it. If you enable Android host tests in a KMP
library, they stay out of the tiers. A KMP library needs exactly one JVM target: with none it gets no tiers,
and with two the build fails.

Mark a slow JUnit 5 test class, or one test in it, with `@Tag("heavy")`:

```kotlin
import kotlin.test.Test
import org.junit.jupiter.api.Tag

@Tag("heavy")
class FullArchiveTest {
    @Test
    fun importsEveryEntry() = Unit
}
```

JUnit 4 tests run in the tiers through the Vintage engine. In a Kotlin JVM module or an Android app, declare
JUnit 4 in `build.gradle.kts`:

```kotlin
dependencies {
    testImplementation("junit:junit:4.13.2")
}
```

In a `conventions.kmp-library` module, declare it on the `jvmTest` source set instead:

```kotlin
kotlin.sourceSets.named("jvmTest") {
    dependencies {
        implementation("junit:junit:4.13.2")
    }
}
```

Mark a slow JUnit 4 test with the `Heavy` category from the `testing` artifact:

```kotlin
import dev.marzahn.conventions.testing.Heavy
import org.junit.Test
import org.junit.experimental.categories.Category

class LegacyArchiveTest {
    @Category(Heavy::class)
    @Test
    fun importsEveryEntry() = Unit
}
```

## Android Lint

`conventions.android-lint` sets Lint to fail on warnings in shipped code and to skip test sources
(`warningsAsErrors`, `abortOnError`, `ignoreTestSources`). It takes `lint` out of `check`, so neither `check` nor
`fastCheck` runs it; a build that puts it back fails, naming the task.

In an app, `assembleRelease` and `bundleRelease` run full Lint before packaging. For each release variant,
including flavors, `package<Variant>`, `package<Variant>Bundle` and `bundle<Variant>` depend on `lint<Variant>`.
If Lint fails, Gradle writes neither the APK nor the AAB for that variant. The plugin sets
`checkReleaseBuilds = false` so `lintVital` doesn't run.

When you upgrade, remove any `dependsOn` calls in your app that make packaging tasks wait for `lint<Variant>`
and drop your `checkReleaseBuilds` override.

In a KMP library, the plugin applies `com.android.lint` and lints the Android target only. It adds no packaging
dependencies.

To run Lint on its own:

```sh
./gradlew lint
```
