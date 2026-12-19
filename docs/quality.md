# Quality plugins

The detekt plugin and its shared config, the test tiers, and Android Lint at release. The
[convention plugins](plugins.md) apply them: `conventions.kmp-library` and `conventions.android-app` all three,
`conventions.kotlin-jvm` detekt and the test tiers. A module can also apply one alone, next to the plugins it
works with:

- `conventions.detekt` with any Kotlin plugin; it feeds the [API-level rule](#the-api-level-rule) only next to
  `com.android.application` or `com.android.kotlin.multiplatform.library`.
- `conventions.test-tiers` with `org.jetbrains.kotlin.jvm`, `org.jetbrains.kotlin.multiplatform` or
  `com.android.application`.
- `conventions.android-lint` with `com.android.application` or `com.android.kotlin.multiplatform.library`.

Next to any other plugin, such as `com.android.library`, the test tiers and Android Lint plugins do nothing and
report no error.

| Task | Runs | In CI |
| --- | --- | --- |
| `fastCheck` | Compiles every target, runs detekt with type resolution and the unit tests not tagged `heavy` | [`gradle-check.yml`](workflows.md#check) |
| `check` | Every detekt task with type resolution and every unit test, `heavy` ones included | |
| `heavyTest` | The unit tests tagged `heavy` | The caller's nightly job ([canary and nightly](workflows.md#canary-and-nightly)) |
| `lint` | Android Lint | The caller's nightly job and [`release.yml`](workflows.md#release) |

## Detekt

`conventions.detekt` applies the detekt Gradle plugin (`dev.detekt`) on top of detekt's default config, with
parallel analysis and one shared config from the plugins artifact. That config:

- fails the build on any finding, warnings included;
- lets `@Composable` functions have PascalCase names;
- turns on the `conventions` rule set, with `NewApi` on only where the [API-level rule](#the-api-level-rule) gets
  its inputs.

The plugin adds the rules artifact to `detektPlugins` at the version of the plugins.

`check` and `fastCheck` run each detekt task that analyses with type resolution: `detektMain` and `detektTest` in a
JVM module, `detektDebug`, `detektRelease` and their test tasks in an app, `detektMainJvm`, `detektMainAndroid` and
the test compilations' tasks in a KMP library. The plain `detekt` task and the `*SourceSet` tasks analyse without
types and stay out of `check`; a build that puts `detekt` back into `check` fails, naming the task.

### A module's own config

A module adds its own file after the shared one, and its settings win:

```kotlin
detekt {
    config.from(file("detekt.yml"))
}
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

`conventions.test-tiers` runs every `Test` task on the JUnit Platform and adds to the unit tests the JUnit BOM at
the catalog's `junit` version, `kotlin-test-junit5` and `junit-platform-launcher`. It splits one unit-test task
into two tiers:

| Module | Unit tests split | Compiled by `fastCheck` |
| --- | --- | --- |
| JVM | `test` | `classes` |
| Android app | `testDebugUnitTest` | `compileDebugKotlin` |
| KMP library | `jvmTest` | the main compilation of every target |

- `fastTest` runs the tests not tagged `heavy`.
- `heavyTest` runs the tests tagged `heavy`.
- `fastCheck` runs the compile tasks and `fastTest`, in no fixed order, and with `conventions.detekt` the typed
  detekt tasks.

The plain unit-test task still runs every test, and `check` runs it. A KMP library's Android host tests stay out of
the tiers; `check` runs them. A KMP library needs exactly one JVM target: with none it gets no tiers, and with two
the build fails.

Tag a slow test class, or one test in it, with JUnit 5's `@Tag`:

```kotlin
import kotlin.test.Test
import org.junit.jupiter.api.Tag

@Tag("heavy")
class FullArchiveTest {
    @Test
    fun importsEveryEntry() = Unit
}
```

## Android Lint

`conventions.android-lint` sets Lint to fail on warnings in shipped code and to skip test sources
(`warningsAsErrors`, `abortOnError`, `ignoreTestSources`). It takes `lint` out of `check`, so neither `check` nor
`fastCheck` runs it; a build that puts it back fails, naming the task. In a KMP library it applies
`com.android.lint` and lints the Android target only.

Run it with:

```sh
./gradlew lint
```
