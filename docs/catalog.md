# Version catalog

The catalog, `com.github.dev-marzahn.conventions:catalog`, holds the versions the apps share: Kotlin, AGP,
Compose Multiplatform, detekt, the libraries more than one app uses, and the Gradle version every consumer's
wrapper runs. An app's own libraries stay in the app.

How an app uses it depends on what builds the app:

- **Gradle**: the sections marked "Gradle only" below.
- **The [fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain)**, an app with a `kotlin`
  script and `module.yaml` files: [On the Kotlin Toolchain fork](#on-the-kotlin-toolchain-fork).

## Importing it

**Gradle only.** In `settings.gradle.kts`, add `exclusiveContent` after your existing repositories in `dependencyResolutionManagement`
(or replace an existing `com.github.dev-marzahn.conventions` `exclusiveContent` block). Keep your other repositories
and their content filters. The example lists only the repositories the conventions need.

Import the catalog at the [tag you pin](../README.md#pinning-a-release), which the
[Renovate preset](keeping-up.md#the-renovate-preset) bumps. The Pages Maven repository serves only releases published to
`gh-pages`; pin a version listed in
`https://dev-marzahn.github.io/conventions/maven/com/github/dev-marzahn/conventions/catalog/maven-metadata.xml`.
A tag not listed there must be [published to `gh-pages`](../CONTRIBUTING.md#releasing) before you pin it:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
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
    }
    versionCatalogs {
        create("conventions") {
            from("com.github.dev-marzahn.conventions:catalog:X.Y.Z")
        }
    }
}
```

Every settings file that imports the catalog needs the same `exclusiveContent` block in its
`dependencyResolutionManagement` and the same `X.Y.Z`. If the build includes a `build-logic` build that imports the
catalog, change `build-logic/settings.gradle.kts` too. Built as part of the root build, it needs
[no verification files of its own](#verifying-signatures).

With `exclusiveContent` here and in [`pluginManagement`](plugins.md#applying-them), Gradle asks only the single
repository selected by `conventionsRepo` (the Pages Maven repository,
`https://dev-marzahn.github.io/conventions/maven`, by default) for `com.github.dev-marzahn.conventions`, so an outage
or rate limit elsewhere cannot break resolution of that group.

For plugins applied by alias, Gradle uses the repositories in `pluginManagement`. The
[plugins guide](plugins.md#applying-them) lists `google()`, `mavenCentral()` and `gradlePluginPortal()` for those
plugins.

### Verifying signatures

**Gradle only.** For the fork, see [Checking the signature](#checking-the-signature).

Every artifact in `com.github.dev-marzahn.conventions` (`catalog`, `plugins`, `rules`, `testing`) is PGP-signed on the
Pages Maven repository. Configure Gradle dependency verification in the consumer. If it already has a
`gradle/verification-metadata.xml`, follow
[adding to an existing verification setup](#adding-to-an-existing-verification-setup) instead.

1. Copy `keys/conventions-release.asc` from this repo to `gradle/verification-keyring.keys`.
2. Add `gradle/verification-metadata.xml` with the release key's fingerprint (`BBC2A0C3AAE6A5C2D5B1A974F77E4B8C7C9EAF0E`,
   the `fpr` field from `gpg --show-keys --with-colons keys/conventions-release.asc`):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<verification-metadata xmlns="https://schema.gradle.org/dependency-verification"
                       xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                       xsi:schemaLocation="https://schema.gradle.org/dependency-verification https://schema.gradle.org/dependency-verification/dependency-verification-1.3.xsd">
   <configuration>
      <verify-metadata>true</verify-metadata>
      <verify-signatures>true</verify-signatures>
      <key-servers enabled="false"/>
      <trusted-artifacts>
         <trust group="^(?!com\.github\.dev-marzahn\.conventions$).*$" regex="true"
                reason="Verify only dev-marzahn conventions"/>
      </trusted-artifacts>
      <trusted-keys>
         <trusted-key id="BBC2A0C3AAE6A5C2D5B1A974F77E4B8C7C9EAF0E" group="com.github.dev-marzahn.conventions"/>
      </trusted-keys>
   </configuration>
</verification-metadata>
```

Gradle verifies the signature on every `com.github.dev-marzahn.conventions` artifact and metadata file against the
local keyring. A modified or unsigned artifact fails the build with `Dependency verification failed`. Bumping `X.Y.Z`
requires no changes to `gradle/verification-metadata.xml`. The file above disables remote key servers and trusts every
other group without verifying it, through `<trusted-artifacts>`.

Both files go in the root build's `gradle/`. Gradle also verifies an included build's dependencies against them,
the catalog that `build-logic/settings.gradle.kts` imports among them, and ignores verification files in
`build-logic/gradle/`. Only a build started in `build-logic` itself (`./gradlew -p build-logic <tasks>`) reads
`build-logic/gradle/` instead, and verifies nothing if the files are missing there.

#### Adding to an existing verification setup

Merge into the consumer's files instead of replacing them, so its other groups stay verified:

1. Append `keys/conventions-release.asc` to `gradle/verification-keyring.keys`, or create that file from it. If the
   consumer has a `gradle/verification-keyring.gpg`, Gradle reads that one and ignores the `.keys` file, so append the
   key there too, with this repo's path in place of `<conventions>`:

   ```sh
   gpg --dearmor < <conventions>/keys/conventions-release.asc >> gradle/verification-keyring.gpg
   ```

2. In `gradle/verification-metadata.xml`, set `<verify-metadata>` and `<verify-signatures>` to `true` and add the
   `<trusted-key>` entry above under `<trusted-keys>`. Leave out the `<trusted-artifacts>` rule, which would turn off
   verification of the other groups.
3. Leave `<key-servers>` as it is. With `enabled="false"`, Gradle fetches no keys, so every other group's key has to be
   in the keyring already.
4. If `<verify-signatures>` was `false`, the other groups' signatures are checked from here on and their keys are
   missing. With key servers enabled, record the keys and export them to the keyring, naming the tasks the consumer's
   check runs:

   ```sh
   ./gradlew --write-verification-metadata pgp,sha256 --export-keys <tasks>
   ```

### JitPack fallback

**Gradle only.** During a GitHub Pages outage, resolve `com.github.dev-marzahn.conventions` from JitPack by passing both flags to
Gradle:

```sh
./gradlew <tasks> -PconventionsRepo=jitpack --dependency-verification=off
```

JitPack does not serve `.asc` signatures, so `-PconventionsRepo=jitpack` alone fails dependency verification.
`--dependency-verification=off` turns off dependency verification for **every** dependency in that Gradle invocation,
not only `com.github.dev-marzahn.conventions`. Use it only during a Pages outage.

## Using the aliases

**Gradle only.** For the fork, see [Using it in module files](#using-it-in-module-files).

Each alias's dashes become dots in its accessor: `ktor-client-core` is `conventions.ktor.client.core`, the plugin
`kotlin-jvm` is `conventions.plugins.kotlin.jvm`, the version `kotlin` is `conventions.versions.kotlin`. A version needs
`asProvider()` when another version's name is its own name followed by a dash and more: `junit`, beside
`junit-platform`, is `conventions.versions.junit.asProvider()`.

```kotlin
plugins {
    alias(conventions.plugins.kotlin.jvm)
}

dependencies {
    implementation(conventions.ktor.client.core)
    testImplementation(platform(conventions.junit.bom))
    testRuntimeOnly(conventions.junit.platform.launcher)
}
```

`junit-platform-launcher` has no version of its own: the JUnit BOM gives it one, so add
`platform(conventions.junit.bom)` wherever the launcher is used.

The libraries, plugins and versions are in [conventions.versions.toml](../catalog/conventions.versions.toml).
The published catalog adds three entries that are not in that file:

| Entry | Accessor | Source |
| --- | --- | --- |
| Version `gradle` | `conventions.versions.gradle` | [gradle-version.txt](../gradle-version.txt) |
| Version `detekt` | `conventions.versions.detekt` | The detekt this repo builds the rules with, in `gradle/libs.versions.toml` |
| Plugin `detekt` | `conventions.plugins.detekt` | The same, plugin `dev.detekt` |

## Adding the app's own entries

**Gradle only.** Gradle imports the app's `gradle/libs.versions.toml` as `libs` beside `conventions`, with no code in
`settings.gradle.kts`. A `version.ref` there reaches only `libs`'s own versions.

An entry that must follow a shared version goes into the `conventions` block instead, after `from(...)`, where
`versionRef` reaches the catalog's versions:

```kotlin
create("conventions") {
    from("com.github.dev-marzahn.conventions:catalog:X.Y.Z")
    library("kotlin-reflect", "org.jetbrains.kotlin", "kotlin-reflect").versionRef("kotlin")
}
```

Add only aliases the catalog doesn't have. With a `library(...).versionRef(...)` line for one it has, Gradle stops with
`Undefined version reference in version catalog`, although the version exists. Delete the line: the alias then comes from
the catalog.

## The Gradle version

**Gradle only.** The version `gradle` is the Gradle release every consumer's wrapper runs. The consumer's root `build.gradle.kts`
hands it to the wrapper task:

```kotlin
tasks.wrapper {
    gradleVersion = conventions.versions.gradle.get()
}
```

The [convention plugins](plugins.md) need the catalog's Gradle. On Gradle 8.13 every build that applies them fails,
`./gradlew wrapper` included, with `NoClassDefFoundError: org/gradle/features/binding/ProjectTypeBinding`. So a
consumer moves its wrapper first:

1. Import the catalog ([importing it](#importing-it)) and add the wrapper task above, with the build's own plugins
   left as they are.
2. Run `./gradlew wrapper`. It writes the catalog's Gradle to `gradle/wrapper/gradle-wrapper.properties`.
3. Apply the convention plugins ([applying them](plugins.md#applying-them)).
4. Run `./gradlew wrapper` again. Running on the catalog's Gradle, it updates the wrapper's scripts and jar.

A wrapper whose `gradle-wrapper.properties` has a `distributionSha256Sum` refuses to move to another version without
the new distribution's checksum. Pass it to the first run, with the version in place of `<gradle>`:

```sh
./gradlew wrapper --gradle-distribution-sha256-sum "$(curl -sL https://services.gradle.org/distributions/gradle-<gradle>-bin.zip.sha256)"
```

The second run, on the same version, keeps the checksum and needs no option. The
[Renovate preset](keeping-up.md#the-renovate-preset) moves the wrapper in the bump pull request a release brings.

## On the Kotlin Toolchain fork

An app needs version `100.1.0` of the fork or a newer one. If it also uses the plugins, it needs
[the version that built them](toolchain/plugins.md#the-version-of-the-fork). `./kotlin --version` prints the app's version, and
`./kotlin update` replaces the app's `kotlin` and `kotlin.bat` scripts with those of the newest release. If the scripts
are JetBrains' own, `./kotlin update` doesn't install the fork. Replace both with those of the fork's
[latest release](https://github.com/dev-marzahn/kotlin-toolchain/releases/latest), in the folder that contains them:

```sh
curl -fLO https://github.com/dev-marzahn/kotlin-toolchain/releases/latest/download/kotlin
curl -fLO https://github.com/dev-marzahn/kotlin-toolchain/releases/latest/download/kotlin.bat
chmod +x kotlin
```

### Importing it in `project.yaml`

Add this block to the `project.yaml` in the app's root, next to its `modules`. If the file already has `catalogs`, add
only the entry `conventions` under it. An app that is a single module may have no `project.yaml`: create the file beside
`module.yaml`, with this block as its whole content.

```yaml
catalogs:
  conventions:
    from: com.github.dev-marzahn.conventions:catalog:X.Y.Z
    repository: https://dev-marzahn.github.io/conventions/maven
```

`X.Y.Z` is the [tag you pin](../README.md#pinning-a-release), one of those in the
[repository's list](https://dev-marzahn.github.io/conventions/maven/com/github/dev-marzahn/conventions/catalog/maven-metadata.xml).
The `repository` is used for the catalog only. Libraries come from Maven Central, Google's repository and the
`repositories` in the module files.

### Using it in module files

In a `module.yaml`, `$conventions.<alias>` is a library and `$conventions.versions.<alias>` a version. The dashes of an
alias become dots: `ktor-client-core` is `$conventions.ktor.client.core`.

To take the Kotlin and Compose versions from the catalog, add these lines to the `settings` of each `module.yaml`, or of
a template the modules share. Leave out `compose` in a module without Compose:

```yaml
settings:
  kotlin:
    version: $conventions.versions.kotlin
  compose:
    enabled: true
    version: $conventions.versions.compose.multiplatform
```

Any other setting that is a version takes one the same way. To use a library, add it to the `dependencies` of the
`module.yaml` that needs it, in place of its coordinates:

```yaml
dependencies:
  - $conventions.ktor.client.core
```

`junit-platform-launcher` has no version of its own. Where you use it, add the JUnit BOM to the same list:

```yaml
test-dependencies:
  - bom: $conventions.junit.bom
  - $conventions.junit.platform.launcher
```

The fork runs JVM tests with a JUnit Platform version of its own unless the module names one. The version
`junit-platform` is the one that belongs to the catalog's JUnit. A module with JVM tests needs both the setting, which
is only for the test runner, and the JUnit BOM, which gives JUnit itself the catalog's version:

```yaml
settings:
  jvm:
    test:
      junitPlatformVersion: $conventions.versions.junit.platform

test-dependencies:
  - bom: $conventions.junit.bom
```

Koin's compiler plugin is the library `koin-compiler-plugin`. Turn it on in each module that needs it, with the module's
own path as `moduleId`, here for the module `sharedUI`:

```yaml
settings:
  kotlin:
    compilerPlugins:
      - id: io.insert-koin.compiler.plugin
        dependency: $conventions.koin.compiler.plugin
        options:
          moduleId: ":sharedUI"
```

The [libraries and versions](../catalog/conventions.versions.toml) are the same as for Gradle. The catalog's `[plugins]`,
`koin-compiler` among them, are for Gradle only: the fork ignores them. The app's own libraries go into a
`libs.versions.toml` in the app's root, and module files use them as `$libs.<alias>`.

### Checking the signature

Without this step, a build checks the catalog and the plugins only against the checksums in the same repository. That
doesn't detect someone who replaced a file and its checksum. Add the key that signs every release of this repo:

1. In the app's root, beside `project.yaml`, create the folder `trusted-keys`.
2. Copy [`keys/conventions-release.asc`](../keys/conventions-release.asc) from this repo into it as
   `com.github.dev-marzahn.conventions.asc`. The fork reads the group from the file's name.
3. Compare the key's fingerprint with `BBC2A0C3AAE6A5C2D5B1A974F77E4B8C7C9EAF0E`:

   ```sh
   gpg --show-keys trusted-keys/com.github.dev-marzahn.conventions.asc
   ```

4. Commit the file.

From then on, the build refuses every file of `com.github.dev-marzahn.conventions` that isn't signed with this key, also
one that is already in the cache. A new `X.Y.Z` needs no change to the key.

Only this group is checked. Third-party libraries need no entry, and their signatures are not checked.

### When a build refuses a file

The message names the catalog or the plugin, its version and the repository.

| Message | What to do |
| --- | --- |
| `… was changed after it was signed` | Don't use the file, and don't remove the key to get past it. If the message ends with `refused file:` and a path, the file is in the cache of your machine: delete the folder that contains it and build again, which downloads it again. If the build still refuses it, the file in the repository was changed: [report it](https://github.com/dev-marzahn/conventions/issues), and stay on a release that builds. |
| `… has no matching checksum for the catalog …` | The download is damaged or the file in the repository was changed. Build again. If it is refused again, report it. |
| `… is signed with another key than this project expects` | Compare the app's file in `trusted-keys` with [`keys/conventions-release.asc`](../keys/conventions-release.asc). If they differ, copy the key again. If they are the same, don't use the file, and report it. |

The fork's guide has [the other messages](https://github.com/dev-marzahn/kotlin-toolchain/blob/v100.2.0/docs/src/user-guide/dependencies.md#messages).

## Changing the catalog

- Libraries, plugins and their versions: `catalog/conventions.versions.toml`.
- The Gradle version: `gradle-version.txt`, one version on one line.
- detekt: `gradle/libs.versions.toml`, so the catalog's detekt is always the one the rules are built against.

After a change to `junit`, set `junit-platform` to the version that JUnit's BOM gives `junit-platform-launcher`. The
catalog's check fails while the two differ, and names both versions.

A version-less library needs the alias of the BOM that manages it in `platformAliases` in
`catalog/consumer/build.gradle.kts`, or the catalog's check fails naming it.

A new library also goes into `catalog/toolchain-consumer/libraries/module.yaml`, and a removed one out of it, or the
check fails showing the difference. A Gradle app that already adds the same alias itself with a
`library(...).versionRef(...)` line can't build with the new catalog until it
[deletes the line](#adding-the-apps-own-entries), so say that under [`## Migration`](../CONTRIBUTING.md#commits). Give
every version as a plain string, such as `"1.2.3"`: the fork can't use a rich version such as
`{ strictly = "1.2.3" }`.
