# conventions

How the dev-marzahn apps build, check and release, published as one release that each app pins: a Gradle version
catalog, convention plugins, detekt rules, reusable GitHub workflows and a Renovate preset.

It is internal: built for those apps alone, with no promise of support or stability to anyone else.

## What it publishes

| Part | Published as | Docs |
| --- | --- | --- |
| The version catalog, with the Gradle version for the wrapper | `com.github.dev-marzahn.conventions:catalog` | [Version catalog](docs/catalog.md) |
| The plugins `conventions.kmp-library`, `conventions.android-app`, `conventions.kotlin-jvm` | `com.github.dev-marzahn.conventions:plugins` | [Convention plugins](docs/plugins.md) |
| The plugins `conventions.android-smoke`, `conventions.android-smoke-test` | `com.github.dev-marzahn.conventions:plugins` | [The smoke build](docs/plugins.md#the-smoke-build) |
| The plugins `conventions.detekt`, `conventions.test-tiers`, `conventions.android-lint` | `com.github.dev-marzahn.conventions:plugins` | [Quality plugins](docs/quality.md) |
| The plugin `conventions.affected-check` | `com.github.dev-marzahn.conventions:plugins` | [Affected check](docs/quality.md#affected-check) |
| The plugin `conventions.feature-flags` | `com.github.dev-marzahn.conventions:plugins` | [Feature flags](docs/flags.md) |
| The JUnit 4 category `Heavy`, the time limit on fast tests with its `@TimeLimit`, and the choice of the tests that run, with a record of their times and failures in runs without Gradle. `conventions.test-tiers` adds it to the unit tests, and it brings `asm-commons`, `snakeyaml-engine` and `kotlin-stdlib` onto their class path | `com.github.dev-marzahn.conventions:testing` | [Test tiers](docs/quality.md#test-tiers) |
| The test tiers and the affected check for the Kotlin Toolchain fork | `com.github.dev-marzahn.conventions:test-tiers` | [Test tiers on the fork](docs/toolchain/test-tiers.md) |
| The detekt rule set `conventions` | `com.github.dev-marzahn.conventions:rules` | [Detekt rules](docs/rules.md) |
| The workflows `gradle-check.yml`, `command-check.yml`, `kotlin-check.yml`, `pr-size.yml`, `android-apk.yml`, `kotlin-android-apk.yml`, `prerelease-version.yml`, `publish-prerelease.yml`, `nightly.yml`, `command-nightly.yml`, `kotlin-nightly.yml`, `smoke.yml`, `kotlin-smoke.yml`, `desktop-installers.yml`, `kotlin-desktop-installers.yml`, `retry-unacquired-jobs.yml`, `docker-images.yml`, `promote-docker-images.yml`, `tag-docker-images.yml`, `promote-nightly.yml`, `publish-promotion.yml`, `npm-package.yml`, `npm-publish.yml`, `release.yml` | `dev-marzahn/conventions/.github/workflows/<file>` | [Reusable workflows](docs/workflows.md) |
| The action that sets flaky tests aside in a Vitest repo | `dev-marzahn/conventions/.github/flaky-tests` | [Flaky tests in a Vitest repo](docs/workflows.md#in-a-vitest-repo) |
| The Android signing action | `dev-marzahn/conventions/.github/android-signing` | [Signing](docs/workflows.md#signing) |
| The drift check `drift.yml` | `dev-marzahn/conventions/.github/workflows/drift.yml` | [The drift check](docs/keeping-up.md#the-drift-check) |
| The copy-paste check for the Kotlin Toolchain fork | `com.github.dev-marzahn.conventions:copy-paste` | [Copy-paste check](docs/toolchain/copy-paste.md) |
| Detekt for the Kotlin Toolchain fork | `com.github.dev-marzahn.conventions:detekt` | [Detekt](docs/toolchain/detekt.md) |
| The app's version and signing for the Kotlin Toolchain fork | `com.github.dev-marzahn.conventions:app-version` | [The app's version](docs/toolchain/app-version.md) |
| Feature flags for the Kotlin Toolchain fork | `com.github.dev-marzahn.conventions:feature-flags` | [Feature flags](docs/toolchain/feature-flags.md) |
| The Renovate preset | `github>dev-marzahn/conventions` | [The Renovate preset](docs/keeping-up.md#the-renovate-preset) |

## Pinning a release

A consumer names one release tag, `X.Y.Z`, everywhere it uses this repo:

| Where | Pin | The whole setup |
| --- | --- | --- |
| `settings.gradle.kts`, `versionCatalogs` | `from("com.github.dev-marzahn.conventions:catalog:X.Y.Z")` | [Importing the catalog](docs/catalog.md#importing-it) |
| `project.yaml`, `catalogs`, in an app on the Kotlin Toolchain fork | `from: com.github.dev-marzahn.conventions:catalog:X.Y.Z` | [On the Kotlin Toolchain fork](docs/catalog.md#on-the-kotlin-toolchain-fork) |
| `project.yaml`, `publishedPlugins`, in an app on the Kotlin Toolchain fork | `from: com.github.dev-marzahn.conventions:<plugin>:X.Y.Z` | [Adding the plugins on the fork](docs/toolchain/plugins.md) |
| `settings.gradle.kts`, `pluginManagement`, for every `conventions.*` id | `useModule("com.github.dev-marzahn.conventions:plugins:X.Y.Z")` | [Applying the plugins](docs/plugins.md#applying-them) |
| A job in `.github/workflows/` | `uses: dev-marzahn/conventions/.github/workflows/<file>@X.Y.Z` | [Reusable workflows](docs/workflows.md) |
| The test step of a Vitest repo's pull request job in `.github/workflows/` | `uses: dev-marzahn/conventions/.github/flaky-tests@X.Y.Z` | [Flaky tests in a Vitest repo](docs/workflows.md#in-a-vitest-repo) |
| A step in `.github/workflows/`, in a job of your own that signs an APK | `uses: dev-marzahn/conventions/.github/android-signing@X.Y.Z` | [Signing](docs/workflows.md#signing) |

A build that applies `conventions.detekt` pins no rules artifact ([detekt](docs/quality.md#detekt)); one without it
pins the rules as in [turning the rules on](docs/rules.md#turning-the-rules-on).
The Maven artifacts resolve from this repo's GitHub Pages Maven repository
(`https://dev-marzahn.github.io/conventions/maven`), PGP-signed and verified against the release key
([with Gradle](docs/catalog.md#verifying-signatures),
[on the Kotlin Toolchain fork](docs/catalog.md#checking-the-signature)). With Gradle only, JitPack is an explicit opt-in
for a Pages outage ([JitPack fallback](docs/catalog.md#jitpack-fallback)).
The [Renovate preset](docs/keeping-up.md#the-renovate-preset) needs the Renovate GitHub app and takes no pin.

To try a change before it is tagged, see [CONTRIBUTING.md](CONTRIBUTING.md#building-and-checking), which also covers
the layout, testing and releases.

## License

GPL-3.0-only: [LICENSE](LICENSE).
