# Version catalog

The catalog, `com.github.dev-marzahn.conventions:catalog`, holds the versions the apps share: Kotlin, AGP,
Compose Multiplatform, detekt, the libraries more than one app uses, and the Gradle version every consumer's
wrapper runs. An app's own libraries stay in the app.

## Importing it

In `settings.gradle.kts`, add `exclusiveContent` after your existing repositories in `dependencyResolutionManagement`.
Keep those repositories and their content filters. The example lists only the repositories the conventions need.

Import the catalog at the [tag you pin](../README.md#pinning-a-release), which the
[Renovate preset](keeping-up.md#the-renovate-preset) bumps:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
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

With `exclusiveContent` here and in [`pluginManagement`](plugins.md#applying-them), Gradle asks only JitPack for
`com.github.dev-marzahn.conventions`, so an outage or rate limit elsewhere can't break resolution of that group.

For plugins applied by alias, Gradle uses the repositories in `pluginManagement`. The example lists `google()`,
`mavenCentral()` and `gradlePluginPortal()` for those plugins.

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
