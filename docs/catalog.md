# Version catalog

The catalog, `com.github.dev-marzahn.conventions:catalog`, holds the versions the apps share: Kotlin, AGP,
Compose Multiplatform, detekt, the libraries more than one app uses, and the Gradle version every consumer's
wrapper runs. An app's own libraries stay in the app.

## Importing it

In `settings.gradle.kts`, add `exclusiveContent` after your existing repositories in `dependencyResolutionManagement`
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

During a GitHub Pages outage, resolve `com.github.dev-marzahn.conventions` from JitPack by passing both flags to
Gradle:

```sh
./gradlew <tasks> -PconventionsRepo=jitpack --dependency-verification=off
```

JitPack does not serve `.asc` signatures, so `-PconventionsRepo=jitpack` alone fails dependency verification.
`--dependency-verification=off` turns off dependency verification for **every** dependency in that Gradle invocation,
not only `com.github.dev-marzahn.conventions`. Use it only during a Pages outage.

## Using the aliases

Each alias's dashes become dots in its accessor: `ktor-client-core` is `conventions.ktor.client.core`, the plugin
`kotlin-jvm` is `conventions.plugins.kotlin.jvm`, the version `kotlin` is `conventions.versions.kotlin`.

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

Gradle imports the app's `gradle/libs.versions.toml` as `libs` beside `conventions`, with no code in
`settings.gradle.kts`. A `version.ref` there reaches only `libs`'s own versions.

An entry that must follow a shared version goes into the `conventions` block instead, after `from(...)`, where
`versionRef` reaches the catalog's versions:

```kotlin
create("conventions") {
    from("com.github.dev-marzahn.conventions:catalog:X.Y.Z")
    library("kotlin-reflect", "org.jetbrains.kotlin", "kotlin-reflect").versionRef("kotlin")
}
```

## The Gradle version

The version `gradle` is the Gradle release every consumer's wrapper runs. The consumer's root `build.gradle.kts`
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

## Changing the catalog

- Libraries, plugins and their versions: `catalog/conventions.versions.toml`.
- The Gradle version: `gradle-version.txt`, one version on one line.
- detekt: `gradle/libs.versions.toml`, so the catalog's detekt is always the one the rules are built against.

A version-less library needs the alias of the BOM that manages it in `platformAliases` in
`catalog/consumer/build.gradle.kts`, or the catalog's check fails naming it.
