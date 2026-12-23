# Quality plugins

See [Convention plugins](plugins.md) for the quality plugins each module gets by default. To apply a quality
plugin on its own, use these pairings:

- `conventions.detekt` with any Kotlin plugin; it feeds the [API-level rule](#the-api-level-rule) only next to
  `com.android.application` or `com.android.kotlin.multiplatform.library`.
- `conventions.test-tiers` with `org.jetbrains.kotlin.jvm`, `org.jetbrains.kotlin.multiplatform` or
  `com.android.application`.
- `conventions.android-lint` with `com.android.application` or `com.android.kotlin.multiplatform.library`.
- `conventions.affected-check` on the root project, for a build whose modules have `conventions.test-tiers`
  ([adding it](#adding-affectedcheck)).

Without a matching plugin, `conventions.test-tiers` skips tier registration and `conventions.android-lint` skips
Lint configuration. `conventions.test-tiers` always configures every `Test` task to use the JUnit Platform.

| Task | Runs | In CI |
| --- | --- | --- |
| `fastCheck` | [Compilation and fast tests](#test-tiers), [typed detekt on debug variants and JVM code](#which-tasks-run-where) and the [copy-paste check](#copy-paste-check) | [`gradle-check.yml`](workflows.md#check) |
| `affectedCheck` | [Compilation, typed detekt on the changed files and the fast tests a change can reach](#affected-check), once the app adds `conventions.affected-check` | |
| `check` | The same typed detekt, the [copy-paste check](#copy-paste-check) and the unit tests not marked heavy, [Android host tests and other variants' unit tests](#test-tiers) included | |
| `detektNonDebug` | [Typed detekt on the other variants and the device tests](#which-tasks-run-where) | [Release build](workflows.md#release-build) on pull requests, [nightly tests](workflows.md#nightly-tests) and [release conditions](workflows.md#release) |
| `heavyTest` | The [unit tests marked heavy](#test-tiers) | [Nightly tests](workflows.md#nightly-tests) and [release conditions](workflows.md#release) |
| `lint` | Android Lint | [Nightly tests](workflows.md#nightly-tests) and [release conditions](workflows.md#release) |

## Detekt

`conventions.detekt` applies the detekt Gradle plugin (`dev.detekt`) on top of detekt's default config, with one shared
config from the plugins artifact. By default, detekt fails the build on error-level findings and analyses on
[one thread](#parallel-analysis). The shared config:

- treats warnings from detekt's configuration validation as errors (`config.warningsAsErrors`);
- adjusts naming, complexity and style checks for [Compose](#compose-rules);
- turns on the `conventions` rule set, with `NewApi` on only where the [API-level rule](#the-api-level-rule) gets
  its inputs.

The plugin adds the rules artifact to `detektPlugins` at the version of the plugins.

### Which tasks run where

A typed detekt task analyses with type resolution. `check` runs a module's typed tasks, test fixtures included, except
the ones it leaves to `detektNonDebug`:

- in an Android app or a `com.android.library` module, every task of a build type other than `debug`, and the device
  tests of `debug`;
- in a KMP library, the Android device tests;
- in a `com.android.test` module, every task.

With test fixtures, host tests and device tests turned on, and no build types beyond `debug` and `release`, the tasks
are:

| Module | `check` | `detektNonDebug` |
| --- | --- | --- |
| JVM | `detektMain`, `detektTest`, `detektTestFixtures` | None |
| Android app or `com.android.library` | `detektDebug`, `detektDebugUnitTest`, `detektDebugTestFixtures` | `detektRelease`, `detektReleaseTestFixtures`, `detektDebugAndroidTest` |
| KMP library | `detektMainJvm`, `detektTestJvm`, `detektMainAndroid`, `detektHostTestAndroid` | `detektDeviceTestAndroid` |
| `com.android.test` | None | Every variant's task, `detektDebug` included |

`fastCheck` runs the same typed tasks as `check`, but only modules with [test tiers](#test-tiers) have it. A
`com.android.library` module has no `fastCheck`, so [`gradle-check.yml`](workflows.md#check) skips its typed detekt:
run `check` for that module.

The shared [release build](workflows.md#release-build), nightly and release workflows run `detektNonDebug` by default,
through their `detekt-task` input. A finding in `src/release` or `src/androidTest` therefore passes `check` and fails
the pull request's release build, or the nightly if the app has no release build job. To catch it before you push, run:

```sh
./gradlew detektNonDebug
```

The plain `detekt` task and the `*SourceSet` tasks analyse without types and stay out of `check`; a build that puts
`detekt` back into `check` fails, naming the task. The typed tasks skip sources under the module's build directory,
where generated code lands.

### Unused imports in common code

If you disabled `UnusedImport` in a KMP module because a platform member shadows a common extension, you can
turn it back on. For example, keep `import kotlinx.coroutines.IO` in `commonMain` when you use `Dispatchers.IO`.
The typed tasks `detektMainJvm` and `detektMainAndroid` resolve `IO` to a platform member but accept the import
that common code needs. Both tasks still report unused imports in `commonMain` and respect your `UnusedImport`
settings and [baselines](#existing-findings).

### Compose rules

The [shared config](../plugins/src/main/resources/dev/marzahn/conventions/gradle/detekt.yml) applies these settings
in all modules that use `conventions.detekt`:

- `TopLevelPropertyNaming.constantPattern` accepts PascalCase alongside `SCREAMING_SNAKE_CASE` for top-level
  `const val` names so you can name colour constants like `BrandAccentHex`. The pattern also accepts `MaxRetries`
  in plain Kotlin. It rejects `lowerCamel` and `Mixed_Case`.
- `FunctionNaming.ignoreAnnotated` skips `@Composable` functions so you can use PascalCase for UI components
  like `DetailCard`.
- `LongParameterList.ignoreAnnotated` skips `@Composable` functions because components often take a modifier,
  callbacks and several options with defaults. The exemption covers required parameters too. In plain Kotlin,
  parameters with defaults still count toward the limit.
- `MagicNumber.ignoreAnnotated` skips numeric literals inside `@Composable` functions so you can write spacing,
  text sizes and opacity inline, as in `16.dp`, `14.sp` and `0.5f`. Detekt's default `ignorePropertyDeclaration`
  also covers properties like `val DefaultPadding = 16.dp` outside composables.

For previews, use `@Preview`, `@PreviewLightDark`, `@PreviewScreenSizes`, `@PreviewFontScale` or
`@PreviewDynamicColors`. The IDE renders these functions without a call from your app, so
`UnusedPrivateFunction.ignoreAnnotated` lets you keep them private. You can group several previews with a
component without counting them toward the file's function limit (`TooManyFunctions.ignoreAnnotatedFunctions`).
`@Composable` alone grants neither exception.

Baseline entries for findings these settings suppress are stale. [Regenerate the affected baselines](#existing-findings)
to drop those entries. Review the diff for unrelated findings before you commit.

For additional Compose checks, add the catalog's `compose-rules-detekt` to the module:

```kotlin
dependencies {
    detektPlugins(conventions.compose.rules.detekt)
}
```

### Settings and config files

The plugin's `buildUponDefaultConfig = true` is a default: a value the consumer sets wins. To set it, or another detekt
setting, for every module, the root `build.gradle.kts` sets it wherever the detekt plugin is applied:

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

### Parallel analysis

Detekt analyses on one thread by default. To make the whole-module tasks faster, set `parallel = true` in the module's
`detekt { }` block, or [for every module](#settings-and-config-files). The risk is a random crash in modules with
Android classes: the task fails with an `ArrayIndexOutOfBoundsException` from the Kotlin compiler, and the same code can
pass on the next run ([detekt#9121](https://github.com/detekt/detekt/issues/9121)).
[`detektChanged`](#detekt-on-the-changed-files) uses one thread either way.

### Existing findings

To suppress existing findings, add this line inside the module's `detekt { }` block in `build.gradle.kts`:

```kotlin
baseline = file("detekt-baseline.xml")
```

From the project root, substitute your module's path for `:shared`. Run `./gradlew :shared:tasks --all` to list
its tasks. For each typed task in [`check` and `detektNonDebug`](#which-tasks-run-where), including test
compilations, run the matching baseline task. For example, in a JVM module:

```sh
./gradlew :shared:detektBaselineMain :shared:detektBaselineTest
```

JVM modules keep `detekt-baseline-main.xml` for `detektMain`. Android apps keep a file per variant, such as
`detekt-baseline-debug.xml` for `detektDebug`. A KMP module with just one JVM or Android target keeps
`detekt-baseline-main.xml` even if it also targets other platforms such as JS.

With both JVM and Android targets, a KMP module has a file per compilation and target:

| Baseline task | File | Read by |
| --- | --- | --- |
| `detektBaselineMainJvm` | `detekt-baseline-mainJvm.xml` | `detektMainJvm` |
| `detektBaselineMainAndroid` | `detekt-baseline-mainAndroid.xml` | `detektMainAndroid` |
| `detektBaselineTestJvm` | `detekt-baseline-testJvm.xml` | `detektTestJvm` |

Each typed task reads its target's file first. If that file is missing, the task reads the compilation's
shared file (`detekt-baseline-main.xml` for main, `detekt-baseline-test.xml` for test), then falls back to
`detekt-baseline.xml` if neither file exists.

To switch from the shared file, keep the module's `baseline` setting and any test task overrides.
Remove baseline overrides only for `detektMainJvm`, `detektMainAndroid` and their two baseline tasks.
Then record both main baselines:

```sh
./gradlew :shared:detektBaselineMainJvm :shared:detektBaselineMainAndroid
```

Once both files exist, you can delete `detekt-baseline-main.xml`. Review the findings in the XML files,
run `./gradlew :shared:check` and commit the baseline changes.

### The API-level rule

The [`NewApi` rule](rules.md#conventions--newapi) needs the module's `minSdk` and the compile SDK's
`api-versions.xml`. For each Android variant, the plugin writes them into an extra config for that variant's main
detekt task: `detektDebug` and `detektRelease` in an app, `detektMainAndroid` in a KMP library.

| Input | Value |
| --- | --- |
| `minSdk` | The variant's `minSdk`, after the module's build script has set its own |
| `apiDatabase` | `data/api-versions.xml` next to the compile SDK's `android.jar` |

A module sets neither input itself. In tests and outside Android, `NewApi` stays off.

## Copy-paste check

`conventions.detekt` adds `cpdCheck` to `check`, and to `fastCheck` in modules with [test tiers](#test-tiers). It
flags repeated blocks of at least 17 Kotlin tokens within a module. It compares `.kt` files across the module's main
source sets, including shared and platform code in KMP and the static Kotlin and Java source directories of Android
app variants. It skips imports, test and test fixture source sets, and generated files under the module's build
directory.

**On adoption**, existing duplicates fail both checks. To accept those copies, run this from the consumer's root:

```sh
./gradlew cpdBaseline
```

Commit each module's `config/cpd/baseline.txt` with the version bump so CI uses the same baseline. This file is
separate from the [detekt baseline](#existing-findings). Running `cpdBaseline` again replaces it with all current
matches.

For each match outside the baseline, `cpdCheck` lists all copies by file and starting line. The baseline key
includes the sorted relative file paths but not the line numbers. Adding a copy fails the check, and renaming a
file can break a match even if the tokens stay the same.

For all matches, run `cpdReport` and open the module's `build/reports/cpd/duplicates.txt`.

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
| KMP library | `<JVM target name>Test` (`jvmTest` by default) | the main compilation of each platform target |

- `fastTest` and the plain task in the table run the tests not marked heavy. `check` runs the plain task.
- `heavyTest` runs the tests marked heavy.
- `fastCheck` runs the compile tasks and `fastTest` in no fixed order. The [task table](#quality-plugins) includes
  the checks from `conventions.detekt`.

A KMP library needs exactly one JVM target: with none it gets no tiers, so its plain test tasks run heavy tests too,
and with two the build fails.

Android host tests in a KMP library, and an Android app's unit tests on any variant but `debug`, are off by default. If
you turn them on, `check` runs their plain task, and their heavy tests get a task named after it plus `Heavy`:

| Unit tests | Plain task, run by `check` | Heavy tests |
| --- | --- | --- |
| [Android host tests](#android-host-tests) in a KMP library | `testAndroidHostTest` | `testAndroidHostTestHeavy` |
| [Unit tests of another variant](#unit-tests-of-other-variants) in an Android app, such as `release` | `testReleaseUnitTest` | `testReleaseUnitTestHeavy` |

`heavyTest` starts each `...Heavy` task after its own tests, even if one of them fails. `fastCheck` runs neither kind.

The plugin leaves the selection of a `Test` task you register yourself alone. Such a task runs heavy tests too, unless
you exclude them, and neither `check` nor `heavyTest` runs it unless you add it there.

To keep tests out of every tier, give them [a tag of your own](#tests-with-a-tag-of-your-own).

### The time limit on fast tests

On your machine, a JUnit 5 test that takes over 10 seconds fails `fastTest` and [`affectedTest`](#which-tests-it-runs),
and with them `fastCheck` and `affectedCheck`. The time includes the test's `@BeforeEach` and `@AfterEach` methods. A
test over the limit still runs to its end, then fails with its time and what to do about it:

```text
sample.ImportTest > importsEveryEntry(): Took 12.3 s, over the limit of 10.0 s for this fast test. Make it faster, raise its own limit with @TimeLimit(seconds = ...) from dev.marzahn.conventions.testing on the test or its class, or move it to the heavy tier with @Tag("heavy").
```

The limit doesn't apply:

- **On CI**, where runners are slower: the environment variable `CI` is `true` there, as GitHub Actions sets it.
- **In any other test task**: the plain task, `heavyTest`, the `...Heavy` tasks and the ones you register yourself.
- **To JUnit 4 tests**, in any task.

It counts elapsed time, so a test close to the limit can fail while your machine is busy.

If you can't make the test faster, choose by when it should run:

- **On every pull request**: keep it in the fast tier and raise its limit.
- **Only in the nightly and before a release**: [mark it heavy](#marking-a-test-heavy). Do this when the test isn't
  worth the wait in every `fastCheck`.

To raise the limit, put `@TimeLimit` on the test, or on its class for all tests in it. If both have one, the test's
own counts:

```kotlin
import dev.marzahn.conventions.testing.TimeLimit
import kotlin.test.Test

@TimeLimit(seconds = 20)
class ImportTest {
    @Test
    fun importsEveryEntry() = Unit

    @TimeLimit(seconds = 40)
    @Test
    fun importsTheLargestArchive() = Unit
}
```

The limit also applies to a KMP library's tests in `src/commonTest`, but neither `@TimeLimit` nor `@Tag("heavy")`
compiles there. For such a test, set the module's limit, or move the test to `src/jvmTest` and annotate it there. It
then runs on the JVM only.

To change the limit for a module, set it in the module's `build.gradle.kts`. A `@TimeLimit` still wins:

```kotlin
testTiers { fastTestLimitSeconds = 20 }
```

To change it for the whole app, set it in the root `build.gradle.kts`. A module that sets its own keeps it:

```kotlin
subprojects {
    pluginManager.withPlugin("conventions.test-tiers") {
        extensions.configure<dev.marzahn.conventions.gradle.TestTiersExtension> {
            fastTestLimitSeconds = 20
        }
    }
}
```

### Android host tests

Turn them on in the KMP library's `build.gradle.kts`. The plugin adds no dependencies to them, so declare what they
need on the `androidHostTest` source set:

```kotlin
kotlin {
    android {
        withHostTest {}
    }

    sourceSets.named("androidHostTest") {
        dependencies {
            implementation(project.dependencies.platform(conventions.junit.bom))
            implementation("org.jetbrains.kotlin:kotlin-test-junit5")
            runtimeOnly(conventions.junit.platform.launcher)
        }
    }
}
```

JUnit 4 host tests need [three more dependencies](#marking-a-test-heavy).

### Unit tests of other variants

Turn them on for a build type in the Android app's `build.gradle.kts`:

```kotlin
androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.hostTests.getValue("UnitTest").enable = true
    }
}
```

A build type of your own works the same way: with `staging` in place of `release`, the heavy tests run in
`testStagingUnitTestHeavy`. A heavy test in `src/test` runs on `debug` and on each variant you turn on, whose
[feature flags](flags.md#which-flags-tests-see) can differ.

### Marking a test heavy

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

For JUnit 4 tests in `src/androidHostTest`, declare it on the `androidHostTest` source set too, with the Vintage engine
and the `testing` artifact, next to the [dependencies every host test needs](#android-host-tests). Replace `X.Y.Z` with
the version of the plugins:

```kotlin
kotlin.sourceSets.named("androidHostTest") {
    dependencies {
        implementation("junit:junit:4.13.2")
        implementation("com.github.dev-marzahn.conventions:testing:X.Y.Z")
        runtimeOnly("org.junit.vintage:junit-vintage-engine")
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

### Running one heavy test

Name the test on the module's `heavyTest`. Substitute your module's path for `:shared`:

```sh
./gradlew :shared:heavyTest --tests '*FullArchiveTest'
```

`--tests` filters only the task it follows, so the module's `...Heavy` tasks, if it has any, still run all their tests.
To skip one, exclude it by name, as in `-x testAndroidHostTestHeavy` or `-x testReleaseUnitTestHeavy`.

For a heavy test in Android host tests or in another variant's unit tests, name it on the `...Heavy` task instead:

```sh
./gradlew :shared:testAndroidHostTestHeavy --tests '*FullArchiveTest'
```

Check the name: if it matches no heavy test, `heavyTest` and the `...Heavy` tasks pass without running any.

On a plain task such as `jvmTest`, a name that matches only heavy tests fails with `No tests found for given includes`.
If you name a class that has both kinds, the plain task runs only the tests not marked heavy.

### Tests with a tag of your own

Some tests fit no tier, such as those that need a file only one machine has. Mark them with a tag of your own, for
example `@Tag("rom")`, and name the tag in the module's `build.gradle.kts`:

```kotlin
testTiers { ownTags.add("rom") }
```

The plain task, `fastTest`, `affectedTest`, `heavyTest` and the `...Heavy` tasks then leave these tests out, even those
also marked heavy. For a JUnit 4 category, add the full name of its class.

**These tests run only in a task you register yourself.** Without one they never run, and no check tells you. This task
runs the ones among the module's unit tests in the [tier table](#test-tiers):

```kotlin
tasks.register<Test>("romTest") {
    val fastTest = tasks.named<Test>("fastTest").get()
    testClassesDirs = fastTest.testClassesDirs
    classpath = fastTest.classpath
    useJUnitPlatform { includeTags("rom") }
}
```

Run it by name, as in `./gradlew :shared:romTest`, or [add it to `affectedCheck`](#adding-a-check-of-your-own).

## Affected check

Run this one command while you work, and again before you hand over your change:

```sh
./gradlew affectedCheck
```

Your change is each file that differs from the merge base with the [base branch](#adding-affectedcheck), whether
committed, staged, unstaged or untracked. If nothing changed since the last run, the tests, detekt and the selection of
tests are up to date.

The check aims to finish within a minute. That is an aim, not a limit: only the tests have a
[budget](#the-test-budget), and compiling takes as long as it takes.

### What a pass guarantees

- Every module [compiles](#what-it-compiles), its tests and device tests included.
- Every test class you added or changed passes, as far as it is in the fast tier.
- So does every other fast test [your change can reach](#which-tests-it-runs), in the module you changed and in those
  that depend on it, except the ones the output names as [left out by the budget](#the-test-budget).
- The typed detekt tasks [that `check` runs](#which-tasks-run-where) report nothing that fails the build in the Kotlin
  files you changed, apart from [what a run on those files alone can miss](#detekt-on-the-changed-files). They don't
  cover device tests, the sources of a build type other than `debug`, such as `src/release`, or a `com.android.test`
  module: after a change there, run `./gradlew detektNonDebug`.

CI runs most of the rest. With the [shared workflows](workflows.md#what-each-channel-checks), that is:

| Left out | Runs in |
| --- | --- |
| The tests the budget left out, other fast tests your change breaks in a way [the check can't see](#what-it-cant-see), and, in modules with [test tiers](#test-tiers), typed detekt on the whole module and the [copy-paste check](#copy-paste-check) | The pull request's [check](workflows.md#check), which runs `fastCheck` |
| The release variant of an Android app, and [`detektNonDebug`](#which-tasks-run-where) | The pull request's [release build](workflows.md#release-build) |
| [The walk](workflows.md#the-smoke-job) on the shrunk app | The canary and the nightly |
| [Heavy tests](#marking-a-test-heavy), device tests and `lint` in every module | The nightly, or the release if no nightly passed on its commit |

**By default, no shared workflow runs the other tests outside the fast tier**: Android host tests and other variants'
unit tests not marked heavy, a KMP library's other targets such as `iosTest`, unit tests in modules without test tiers,
and tests with a tag of your own. Run `check` or your own task for them, as the table under
[What it can't see](#what-it-cant-see) says. `check` is also what runs whole-module detekt and the copy-paste check in a
module without test tiers.

To see what the pull request's check would report before you push, run `fastCheck`:

| | `affectedCheck` | `fastCheck` |
| --- | --- | --- |
| Tests | The fast tests your change can reach, within the budget | Every fast test |
| Typed detekt | On the Kotlin files you changed | On whole modules |
| Copy-paste check | no | yes |
| Compiles device tests | yes | no |

### What it compiles

| Module | Compiled |
| --- | --- |
| JVM | Every source set |
| Kotlin Multiplatform | The main and test code of every target, Android host and device tests included |
| `com.android.application`, `com.android.library`, `com.android.test` | The `debug` build type, with its unit tests and device tests |

`affectedCheck` doesn't compile the [smoke walk](plugins.md#the-smoke-build): the `conventions.android-smoke-test`
module has no debug variant. After you change the walk, compile it yourself:

```sh
./gradlew :smoke-test:compileSmokeSources
```

### Which tests it runs

Each module with [test tiers](#test-tiers) gets the task `affectedTest`, which selects from the tests of `fastTest`. A
test class runs when you change its own file or a source file it reaches: one whose code it uses, directly or through
other classes, in its module or in one it depends on. That includes the files of `inline` functions and Kotlin `const`s.
If your change reaches no test, `affectedTest` passes without running any.

For some files the classes don't show who uses them, so `affectedTest` falls back to more tests. A test reaches a module
when it reaches a class in it, so a module's own tests always reach it.

| You change | Tests that run |
| --- | --- |
| A build file: `*.gradle.kts`, `*.gradle`, `*.versions.toml`, `gradle.properties`, `gradlew`, `gradlew.bat`, or anything in the root's `gradle/` or `buildSrc/` or in an included build such as `build-logic` | Every fast test, whatever the budget. The output names the build files and says that this may take over a minute |
| A Kotlin or Java file that only device tests compile: in `src/androidDeviceTest` of a KMP library or `src/androidTest` of an Android module | None through its module. A Kotlin file still runs the tests that use Konsist |
| A module's [copy-paste baseline](#copy-paste-check), `config/cpd/baseline.txt` | None |
| A resource or another file in a module that is neither Kotlin nor Java | Every test that reaches the module |
| A source file with no class to follow: one you deleted or moved, or one that holds only `typealias`es | Every test that reaches the module |
| A file that declares a `typealias` beside other code | Every test that reaches the module or the file |
| A file with an `expect` declaration | The tests that reach the file, or a file with an `actual` in the same package and module. If one of these files declares a `typealias`, every test that reaches the module |
| Any Kotlin file | Also each test that uses Konsist, whatever else it reaches |
| A test class, new or changed | That class, whatever else it reaches |

To see what a run selected, open `build/affected-check/changed-files.txt` in the root project and
`build/affected-check/selected-tests.txt` in a module. The second also lists helper classes and heavy test classes, from
which `affectedTest` runs nothing.

It runs more than your change needs in these cases:

- **Source sets that no `affectedTest` compiles**, such as `iosMain` and `androidHostTest`. A changed file there runs
  every test that reaches its module. So does one in the device tests of a single build type or flavor, such as
  `src/androidTestDebug`.
- **Files with the same name and package** count as one, even in different modules: a change to either runs the tests
  that reach the other. A changed file that no `affectedTest` compiles, device tests included, counts as one only with
  a file in its own module.
- **Constants with the same name**: `affectedTest` finds the users of a `const` by its name in the source, so it can
  take a file that names another one for a user.

### The test budget

`affectedCheck` spends at most about 20 seconds on tests, so that compiling and detekt fit into the same minute. Out of
the tests your change can reach, it picks in this order:

1. The test classes you added or changed. They always run, and their time counts.
2. The others, nearest first, across all modules: a test that uses a changed file directly comes before one that gets
   there through other classes. Tests that no chain of classes links to the change, such as those a changed resource
   selects, come last.

It stops once the picked classes add up to the budget. The class that crosses the line still runs, so one slow class
can take the run past it. The times come from [a file the app commits](#recorded-test-durations), not from your
machine, so the same change picks the same tests in every checkout.

Once the tests have run, the output names the test classes left out, by module:

```text
Test classes the test budget left to the pull request's checks (1):
  :app: ScreenTest
```

If there are none, it says `The test budget left no test to the pull request's checks.` Detekt and
other tasks can print after it. Each module also lists its own in `build/affected-check/tests-left-out.txt`. To run one
yourself, name it on the module's `fastTest`:

```sh
./gradlew :app:fastTest --tests '*ScreenTest'
```

The budget doesn't count compiling or starting the test processes. Nor does it count test classes written for an engine
other than JUnit or ArchUnit: they run whenever your change reaches them.

To change the budget, set it in the root `build.gradle.kts`:

```kotlin
affectedCheck {
    testBudget = kotlin.time.Duration.parse("30s")
}
```

To switch it off, so that every test your change can reach runs:

```kotlin
affectedCheck {
    testBudget = kotlin.time.Duration.INFINITE
}
```

**Switch it off in an app whose pull requests run no `fastCheck` on CI.** Nothing else there runs the tests left out
before the change is merged. Run `fastCheck` yourself before you merge in such an app: whole-module detekt and the
copy-paste check have no other place to run either.

### Recorded test durations

`test-durations.txt` in the root project holds how long each fast test class takes, in milliseconds. The budget reads
it. Write it with this task and commit it:

```sh
./gradlew recordTestDurations
```

The task runs `fastTest` in every module that has it and reads the times from its results. Where `fastTest`
is up to date or comes from the build cache, no test runs and the times are those of the earlier run.

A class without a record counts as 300 milliseconds, and without the file every class does. So a test you add needs no
new recording. Record again when the times no longer fit: after you add, rename or move many test classes, or make some
much slower or faster. Do it while the machine is otherwise idle, since a busy one makes tests look slower. To replace
times from a busy machine, measure every class again. This also repeats every other task the tests need, such as
compiling:

```sh
./gradlew recordTestDurations --rerun-tasks
```

The task replaces the whole file. If a merge leaves a conflict in it, run the task again: `affectedCheck` fails on a
line it can't read.

### Detekt on the changed files

`affectedCheck` runs `detektChanged` in each module with `conventions.detekt`. For each typed task
[`check` runs](#which-tasks-run-where), such as `detektMain`, it runs one on the changed `.kt` and `.kts` files alone,
here `detektMainChanged`, with the same config and baseline. A module without such a change runs no analysis. The
whole-module run stays in `fastCheck` and `check`. To run only this part:

```sh
./gradlew detektChanged
```

It can miss findings that the pull request's check reports:

- **Findings in a file you didn't change**, even if your change causes them.
- **Findings that depend on the source of an unchanged file**, which these rules read:
  [`FreshRememberKey`](rules.md#conventions--freshrememberkey),
  [`StateWrittenDuringLayout`](rules.md#conventions--statewrittenduringlayout),
  [`RealTimeWait`](rules.md#conventions--realtimewait), detekt's `AbstractClassCanBeInterface` and, if you turn them on,
  its `CoroutineLaunchedInTestWithoutRunTest` and `AvoidDollarLiteralInterpolation`.
- **A call that `NewApi` reports, behind a `val` from an unchanged file of the module.** The `val` counts as a version
  check, whatever it holds: `if (isLargeScreen)` hides the call as well as a real check of `SDK_INT` does.
- **Everything after a change to only the detekt config or a baseline.** No Kotlin file changed, so no analysis runs.

### What it can't see

`affectedCheck` can pass without running or naming a test that your change breaks. It doesn't follow these changes to
the fast tests they reach, so run `fastCheck` after one:

- **Reflection.** If code finds a class only at run time, by reflection or through `ServiceLoader`, a change to that
  class doesn't run the code's tests. A class name written out in full in one string does count as a use.
- **Constants declared in Java.** The compiler copies a `static final` value into the code that uses it, and only Kotlin
  `const`s are looked up by name.
- **A module that holds only resources.** It has no class for a test to reach.
- **Files outside the modules**, such as a root `README.md` or a folder beside the Gradle root, even if a test reads
  them. If the root project has test tiers of its own, the files under it that no other module holds belong to it.
- **Files git ignores**, such as a `local.properties` in `.gitignore`.

For the last two, `fastCheck` can skip the tests too: Gradle takes `fastTest` as up to date unless the task declares the
file as an input. Force the module's tests to run with `./gradlew :shared:fastTest --rerun`.

Neither `affectedCheck` nor `fastCheck` runs **tests outside the fast tier**. Run them with the task that has them:

| Tests | Task |
| --- | --- |
| Android host tests and unit tests of variants other than `debug`, not marked heavy | `check` |
| Tests of a KMP library's other targets, such as `iosTest` | `check` |
| Unit tests in a module without test tiers, such as `com.android.library` | `check` |
| [Heavy tests](#marking-a-test-heavy) in a module with test tiers | `heavyTest` |
| Device tests | `connectedDebugAndroidTest` in an Android app or `com.android.library`, `connectedAndroidDeviceTest` in a KMP library |
| [Tests with a tag of your own](#tests-with-a-tag-of-your-own) | The task you register for them |

### Adding affectedCheck

1. Add the plugin to the root `build.gradle.kts`, without `apply false`. On any other project it fails the build:

   ```kotlin
   plugins {
       id("conventions.kmp-library") apply false
       id("conventions.android-app") apply false
       id("conventions.affected-check")
   }
   ```

2. The base branch is the default branch of the remote `origin`. To compare with another one, here `origin/develop`,
   name it in the same file:

   ```kotlin
   affectedCheck {
       baseBranch = "develop"
   }
   ```

   `affectedCheck` reads the branch from your clone and fetches nothing. If the clone lacks the merge base, the task
   fails: run `git fetch --unshallow` in a shallow clone, or `git remote set-head origin --auto` if git doesn't know the
   remote's default branch.
3. Look for places that set up test tasks by name, in the build scripts and in `buildSrc` or `build-logic`:

   ```sh
   git grep -nE 'fastTest|heavyTest' -- '*.kts' '*.kt' '*.gradle'
   ```

   Settings put on `fastTest` by name, such as system properties, JVM arguments or left-out tags, don't reach
   `affectedTest`. Put them on both, or add `affectedTest` to the app's own list of task names:

   ```kotlin
   tasks.withType<Test>().named { it == "fastTest" || it == "affectedTest" }.configureEach {
       systemProperty("user.language", "de")
   }
   ```

4. If the app leaves out tests by a tag of its own, name the tag in [`ownTags`](#tests-with-a-tag-of-your-own) in each
   module that has such tests. Otherwise `affectedTest` runs them too, unless step 3 already leaves them out there.
5. If the app registers test tasks of its own that you want in every check, [add them](#adding-a-check-of-your-own).
6. If the app's pull requests run no `fastCheck` on CI, [switch the budget off](#the-test-budget) and skip step 7.
7. Run `./gradlew recordTestDurations` and commit [`test-durations.txt`](#recorded-test-durations).
8. Run `./gradlew affectedCheck`. This first run takes longer than later ones: you changed a build file, so it runs
   every fast test.

### Adding a check of your own

`affectedCheck` doesn't run a task you register yourself, such as an `archTest` for architecture tests. Add it in the
root `build.gradle.kts`:

```kotlin
tasks.named("affectedCheck") {
    dependsOn(":shared:archTest")
}
```

The task runs all its tests, not only those your change can reach, and the [budget](#the-test-budget) doesn't count
them.

## Android Lint

`conventions.android-lint` sets Lint to fail on warnings in shipped code and to skip test sources
(`warningsAsErrors`, `abortOnError`, `ignoreTestSources`). It takes `lint` out of `check`, so neither `check` nor
`fastCheck` runs it; a build that puts it back fails, naming the task.

It turns off the three checks that look for newer versions: `AndroidGradlePluginVersion`, `GradleDependency` and
`NewerVersionAvailable`. With warnings as errors, each one would fail a release build whenever the Android Gradle
Plugin or a library publishes a newer version. Renovate keeps the versions current instead. In this repo it updates
the [catalog](catalog.md) ([Dependency updates](../CONTRIBUTING.md#dependency-updates)), and the
[Renovate preset](keeping-up.md#the-renovate-preset) opens the pull request that brings each release into the app.
The preset updates only the conventions pins; Renovate's own `gradle` manager updates the app's other libraries, so a
Renovate config that restricts `enabledManagers` must keep `gradle`. A `lint.xml` needs no entry for these three
checks.

In an app, `assembleRelease` and `bundleRelease` run full Lint before packaging. For each release variant,
including flavors, `package<Variant>`, `package<Variant>Bundle` and `bundle<Variant>` depend on `lint<Variant>`.
If Lint fails, Gradle writes neither the APK nor the AAB for that variant. The plugin sets
`checkReleaseBuilds = false` so `lintVital` doesn't run. On a pull request, the
[release build](workflows.md#release-build) runs this Lint; the `lint` task runs in the nightly and release workflows.

When you upgrade, remove any `dependsOn` calls in your app that make packaging tasks wait for `lint<Variant>`
and drop your `checkReleaseBuilds` override.

In a KMP library, the plugin applies `com.android.lint` and lints the Android target only. It adds no packaging
dependencies.

To run Lint on its own:

```sh
./gradlew lint
```
