# Contributing

How to build, test and release this repo. What it publishes and how a
consumer pins it is in the [README](README.md).

## Layout

| Part | Where | Details |
| --- | --- | --- |
| Version catalog and the Gradle version | `catalog/` | [docs/catalog.md](docs/catalog.md) |
| Convention plugins: KMP library, Android app, JVM app | `plugins/` | [docs/plugins.md](docs/plugins.md) |
| Convention plugins: detekt, test tiers, Android Lint | `plugins/` | [docs/quality.md](docs/quality.md) |
| The JUnit 4 `Heavy` category the test tiers add | `testing/` | [docs/quality.md](docs/quality.md#test-tiers) |
| Detekt rules | `rules/` | [docs/rules.md](docs/rules.md) |
| Reusable GitHub workflows | `.github/workflows/` | [docs/workflows.md](docs/workflows.md) |
| Renovate preset | `default.json` | [docs/keeping-up.md](docs/keeping-up.md#the-renovate-preset) |
| Drift check | `keeping-up/`, `.github/workflows/drift.yml` | [docs/keeping-up.md](docs/keeping-up.md#the-drift-check) |

Each Gradle module but `keeping-up` is one published artifact. The group is JitPack's own for
a multi-module repo, `com.github.dev-marzahn.conventions`: it needs no domain
or DNS record, and JitPack builds any tag without a token. It is set in
`gradle.properties`; changing it breaks every consumer, so it needs a major
release.

Every published module applies `licensed-publishing` from the included build
in `build-logic/`: it writes the GPL-3.0-only license into each POM, and its
`checkPomLicense` task, part of `check`, fails on a POM that declares any
other.

The repo builds itself with the catalog in `gradle/libs.versions.toml`. Of
that file, only the detekt version and plugin reach the published catalog
([changing the catalog](docs/catalog.md#changing-the-catalog)).

## Building and checking

You need JDK 17 or newer, Node.js with `npm` and `npx` (the version is in
[the drift check's tests](docs/keeping-up.md#tests)), and an Android SDK with
platforms 36 and 37, named by `ANDROID_HOME` or by `sdk.dir` in the repo's
`local.properties`. One
command runs everything a pull request must pass, the same command the
`check` job runs:

```sh
./gradlew build publishToMavenLocal
```

It compiles every module, runs the tests, runs detekt on the repo's own
Kotlin and publishes every artifact to Maven local the way JitPack does, as
version `dev`. Published bytecode targets Java 17.

To try a change in a consumer before it is tagged, run the check and point
the consumer at `mavenLocal()` with version `dev`.

## Testing

| Part | How it is tested |
| --- | --- |
| Catalog | `./gradlew :catalog:check` publishes the catalog to Maven local, imports it into the empty project in `catalog/consumer`, resolves every library and plugin alias there and checks that its wrapper task takes the Gradle version in `gradle-version.txt`. |
| Plugins | Gradle TestKit tests in `plugins/src/test` build a small project with each plugin applied, from the catalog, plugins, rules and `testing` artifact published to Maven local. Run them with `./gradlew :plugins:test`; the Android samples compile against the [Android SDK](#building-and-checking). |
| Detekt rules | Unit tests in `rules/src/test`: each case a rule flags and each case it must stay silent on. They read the small `api-versions.xml` in `rules/src/test/resources` and need no Android SDK. Run one rule's tests with `./gradlew :rules:test --tests '*NewApi*'`. |
| Workflows | The `Workflow tests` workflow and a labelled canary run ([testing a change](docs/workflows.md#testing-a-change)). |
| Renovate preset and drift check | `./gradlew :keeping-up:nodeTest`, part of `check` ([tests](docs/keeping-up.md#tests)). |

Before a release, run it against every consumer's checkout without
committing there: each still builds and passes its own check.

## Commits

Conventional commits, scoped by area, so the release notes group by it:

- `feat(gradle): ...`, `fix(gradle): ...` for the plugins
- `feat(catalog): ...` for the catalog and the Gradle version
- `feat(detekt): ...` for the rules
- `feat(workflows): ...` for the workflows
- `build: ...` for this repo's own build
- `docs: ...` for the docs

Mark a breaking change with `!` (`feat(gradle)!: ...`). Write the migration
note in the commit body as plain sentences, such as `Replace oldName with
newName.` Avoid `Key: value` lines like `Migrate: ...`: git-cliff treats them
as footers and omits them from the release notes.

## Releasing

One version covers the whole repo: every artifact and workflow ships under
one tag, and consumers pin them all to it. Versions are epoch semver,
`{EPOCH * 100 + MAJOR}.MINOR.PATCH`, so the first release is `100.0.0` and
the tag is the bare version, with no `v`.

1. Pick the version. Renaming or removing a plugin id, config key, catalog
   alias or workflow input is a major release: `100.4.2` becomes `101.0.0`.
   A new epoch starts at the next hundred, `200.0.0`.
2. Tag `main`: `git tag X.Y.Z && git push origin X.Y.Z`.
3. Write the notes with `git-cliff --latest --strip header` (config in
   `cliff.toml`) and publish them as the GitHub release for the tag.
4. JitPack builds the tag on its first request, running `jitpack.yml`:
   `./gradlew publishToMavenLocal -Pversion=$VERSION`, with no secrets.
   Open `https://jitpack.io/#dev-marzahn/conventions/X.Y.Z` to start the
   build and read its log.
