# Contributing

This repo is the one source for how the apps build, check and release. Every
consumer pins one release of it; nothing is copied into a consumer by hand.

## Layout

| Part | Where | Published as | Details |
| --- | --- | --- | --- |
| Version catalog and the Gradle version | `catalog/` | `com.github.dev-marzahn.conventions:catalog` | [docs/catalog.md](docs/catalog.md) |
| Convention plugins: KMP library, Android app, JVM app | `plugins/` | `com.github.dev-marzahn.conventions:plugins` | [docs/plugins.md](docs/plugins.md) |
| Convention plugins: detekt, test tiers, Android Lint | `plugins/` | `com.github.dev-marzahn.conventions:plugins` | [docs/quality.md](docs/quality.md) |
| Detekt rules | `rules/` | `com.github.dev-marzahn.conventions:rules` | [docs/rules.md](docs/rules.md) |
| Reusable GitHub workflows | `.github/workflows/` | `dev-marzahn/conventions/.github/workflows/<file>@<tag>` | [docs/workflows.md](docs/workflows.md) |
| Renovate preset and drift check | repo root | `github>dev-marzahn/conventions` | [docs/keeping-up.md](docs/keeping-up.md) |

Each Gradle module is one published artifact. The group is JitPack's own for
a multi-module repo, `com.github.dev-marzahn.conventions`: it needs no domain
or DNS record, and JitPack builds any tag without a token. It is set in
`gradle.properties`; changing it breaks every consumer, so it needs a major
release.

The repo builds itself with the catalog in `gradle/libs.versions.toml`. Of
that file, only the detekt version and plugin reach the published catalog
([changing the catalog](docs/catalog.md#changing-the-catalog)).

## Building and checking

You need JDK 17 or newer and an Android SDK with platforms 36 and 37, named
by `ANDROID_HOME` or by `sdk.dir` in the repo's `local.properties`. One
command runs everything a pull request must pass, the same command the
`check` job runs:

```sh
./gradlew build publishToMavenLocal
```

It compiles every module, runs the tests, runs detekt on the repo's own
Kotlin and publishes every artifact to Maven local the way JitPack does, as
version `dev`. Published bytecode targets Java 17.

## Testing

| Part | How it is tested |
| --- | --- |
| Catalog | `./gradlew :catalog:check` publishes the catalog to Maven local, imports it into the empty project in `catalog/consumer`, resolves every library and plugin alias there and checks that its wrapper task takes the Gradle version in `gradle-version.txt`. |
| Plugins | Gradle TestKit tests in `plugins/src/test` build a small project with each plugin applied, from the plugins and rules published to Maven local. Run them with `./gradlew :plugins:test`; the Android samples compile against the [Android SDK](#building-and-checking). |
| Detekt rules | Unit tests in `rules/src/test`: each case a rule flags and each case it must stay silent on. They read the small `api-versions.xml` in `rules/src/test/resources` and need no Android SDK. Run one rule's tests with `./gradlew :rules:test --tests '*NewApi*'`. |
| Workflows | `actionlint` on every workflow file, and a run on the pull request's branch. |
| Renovate preset and drift check | The drift job run against a consumer pinned one and two releases back. |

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

One version covers the whole repo: every artifact, workflow and the preset
ship together under one tag. Versions are epoch semver,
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

## Pinning a release

A consumer names one tag everywhere it uses this repo, and the Renovate
preset bumps them together.

- The catalog: [importing it](docs/catalog.md#importing-it).
- The plugins, in `settings.gradle.kts`: [applying them](docs/plugins.md#applying-them).
- The rules: [turning the rules on](docs/rules.md#turning-the-rules-on).
- The workflows, called at the tag:
  `uses: dev-marzahn/conventions/.github/workflows/<file>@X.Y.Z`.

To try a change before it is tagged, run the check above and point a
consumer at `mavenLocal()` with version `dev`.
