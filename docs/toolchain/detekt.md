# Detekt

The plugin `detekt` runs [detekt](../quality.md#detekt) with type resolution in a project built with the
[fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). It uses the same
[shared config](../../plugins/src/main/resources/dev/marzahn/conventions/gradle/detekt.yml) and the same
[`conventions` rules](../rules.md) as the Gradle plugin `conventions.detekt`. It checks JVM, Android and multiplatform
modules, main and test code.

## Turning it on

[Name the plugin in `project.yaml`](plugins.md#naming-them-in-projectyaml). Then enable it in the `module.yaml` of each
module it should check:

```yaml
plugins:
  detekt: enabled
```

`./kotlin check` runs it with the other checks, and `./kotlin check detekt` runs it alone. It lists each finding by file
and line and fails with the analyses that have one:

```
e: /path/to/app/src/Sizes.kt:3:61 Keep the exception a fallback replaces: log it, wrap it or pass it on. [FallbackWithoutCause]
ERROR: java.lang.IllegalStateException: app: detekt found problems in debug, release
```

A module whose code, settings, configs and baselines are unchanged since it last passed isn't analysed again.

## On the changed files

[`./kotlin do affected-check`](test-tiers.md#the-affected-check) and `./kotlin do pull-request-check`, which a
[pull request's check can run](../workflows.md#detekt-on-the-changed-files-only), analyse only the `.kt` and `.kts` files
you changed, in main and test code, with the same configs and baselines. A module without such a file isn't analysed.
[`UnresolvedCode`](../rules.md#conventions--unresolvedcode) is off there, even if your config turns it on, and the run
[can miss the same findings as with Gradle](../quality.md#detekt-on-the-changed-files). `./kotlin check` analyses every
file.

Both start the command `detektListedFiles`, which reads its files from `build/detekt/listed-files.txt`. Don't run it
yourself: it fails without that file or without the compiled tests of a listed test, and otherwise analyses the files of
the last run of either.

## What it analyses

| Module | Analyses |
| --- | --- |
| One target, JVM or Android | `main` and `test`, for Android in a multiplatform library `main` and `hostTest` |
| JVM and Android | `mainJvm`, `testJvm`, `mainAndroid`, `hostTestAndroid` |
| Android app | `debug`, one for each other variant with Kotlin code in a folder of its own, such as `release` for `src@release`, and `debugUnitTest` |

Each analysis reads the shared folders and its own, so `src` is checked once per target or variant, and a finding there
can show more than once.

Every variant is analysed with the dependencies of `debug` and with the code generated for `debug`, but without the
classes from `src@debug`. Kotlin code in `src@release` can use Java code in the same folder. If one of the folder's Java
files itself needs Kotlin code from `src@release`, detekt can't use any of the folder's Java code: the check prints the
Java compiler's errors, and the Kotlin code that uses the Java code gets
[`UnresolvedCode`](../rules.md#conventions--unresolvedcode) findings. The same holds for the other variants.

Code for other platforms, such as `src@ios`, isn't checked. If a module has no Kotlin code for the JVM or Android, the
check passes and says so:

```
library: detekt found no Kotlin code for the JVM or Android to read.
```

All code in `test` and folders such as `test@jvm` counts as test code, as does all code of a module with the product
`android/test`. The plugin gives these folders to the
[rules that treat tests apart](../rules.md#which-files-are-tests), so you don't list them. To move a folder from app
code to tests or back, set both `mainSourceRoots` and `testSourceRoots` in your config.

Detekt's rules that leave out tests by default are off in the test folders, and so is `ForbiddenMethodCall`. To run such
a rule in tests, set its `excludes` in your config, for example to `[]`. In a module with `testedApp`, the rules in
[`walk-detekt.yml`](../../plugins/src/main/resources/dev/marzahn/conventions/gradle/walk-detekt.yml) are always off.

[`NewApi`](../rules.md#conventions--newapi) checks Android main code against the module's `minSdk`.

## Settings

The plugin has one setting of its own, `ruleSets`, for [further rule sets](#further-rule-sets). The plugin also reads
these settings of the module:

- `settings.android.minSdk`
- `settings.jvm.release`
- `languageVersion`, `apiVersion`, `explicitApi`, `progressiveMode`, `optIns` and `freeCompilerArgs` under
  `settings.kotlin`; `explicitApi` only for main code, as the compiler does

It reads them only from the block `settings` of `module.yaml` and the templates it applies, not from blocks such as
`settings@android` or `test-settings`. If a `settings@` block in one of these files sets `minSdk`, the check names the
block, its file and the `minSdk` it uses instead. It says nothing about a `minSdk` in `test-settings`, since `NewApi`
doesn't check tests, or about the other settings: an opt-in that only `settings@jvm` has can make correct code report
[`UnresolvedCode`](../rules.md#conventions--unresolvedcode).

## Further rule sets

`ruleSets` lists libraries with more detekt rules, as `detektPlugins` does with Gradle. To add the
[Compose rules](https://mrmans0n.github.io/compose-rules/) at the version of the conventions' catalog,
[import the catalog](../catalog.md#importing-it-in-projectyaml) and name its `compose-rules-detekt` in the `module.yaml`
of each module they should check:

```yaml
plugins:
  detekt:
    enabled: true
    ruleSets:
      - $conventions.compose.rules.detekt
```

Their settings go into the block `Compose` of a [config file](#config-files):

```yaml
Compose:
  Material2:
    active: true
```

As with Gradle, the check fails in a module that has such a block in one of its config files but not the rule set:
`Property 'Compose' is misspelled or does not exist.` If the block is in the project's `config/detekt/detekt.yml`, add
the rule set to every module that enables the plugin.

## Config files

These files apply in this order, and a later one wins:

1. the shared config, with [`InvalidPackageDeclaration` off](#differences-from-gradle);
2. `config/detekt/detekt.yml` in the project's root, for every module;
3. `detekt.yml` in the module's folder, beside `module.yaml`.

Each file needs only the settings it changes:

```yaml
style:
  MagicNumber:
    active: false
```

## Existing findings

To accept the existing findings, run:

```sh
./kotlin do writeDetektBaselines
```

It writes one file per analysis into the folder of every module that enables the plugin, such as
`detekt-baseline-mainJvm.xml`. For one module, add `-m <module>`. Commit the files.

The names are those that Gradle's baseline tasks write, so a baseline from there is read as it is. An analysis reads
the first of these files that exists:

1. its own, such as `detekt-baseline-mainJvm.xml`;
2. in a module with JVM and Android, the one both targets share, such as `detekt-baseline-main.xml`;
3. `detekt-baseline.xml`.

If a Gradle source set, such as device tests, becomes a module, rename its baseline to `detekt-baseline-main.xml`.

## Differences from Gradle

- **All variants are in `check`.** Gradle leaves `release` and other build types to `detektNonDebug`.
- **A module with `testedApp` is test code.** Rules that check only tests read it:
  [`RealTimeWait`](../rules.md#conventions--realtimewait) reports a `Thread.sleep` there. Gradle takes the code of a
  `com.android.test` module in `src/main` for app code, where the rule reports nothing.
- **`InvalidPackageDeclaration` is off.** The rule reports a file whose folder doesn't match its package. On the fork, a
  file can lie directly in `src` or `test`, whatever its package. To turn the rule on, set `active: true` for it under
  `naming` in a [config file](#config-files).
- **Baselines need no setting.** The check reads the files above if they exist.
- **The module's own config needs no setting.** It is always `detekt.yml` in the module's folder.
- **Files are left out in the config.** For each rule set that reports them, such as `style`, set `excludes`, for
  example to `['**/icons/**']`, in the module's `detekt.yml`. Gradle's tasks have `exclude` for it.
- **Further rule sets are a setting.** [`ruleSets`](#further-rule-sets) takes the place of `detektPlugins`.
- **No `detekt { }` block.** `buildUponDefaultConfig` is always on, and detekt's `parallel` always off. The modules
  themselves are checked side by side.
