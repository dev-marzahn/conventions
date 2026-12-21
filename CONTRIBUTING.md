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
| Android signing action | `.github/android-signing/` | [docs/workflows.md](docs/workflows.md#signing) |
| Renovate preset for consumers to extend | `default.json` | [docs/keeping-up.md](docs/keeping-up.md#the-renovate-preset) |
| Dependabot for SHA-pinned GitHub Actions | `.github/dependabot.yml` | [Dependency updates](#dependency-updates) |
| Renovate for this repo | `.github/renovate.json` | [Dependency updates](#dependency-updates) |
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

## Dependency updates

Dependabot checks weekly for updates to GitHub Actions in this repo's
workflows and release-gating actions. It opens pull requests to update
SHA pins. Pin each external action to the full 40-character commit SHA.

Renovate skips those pins. It opens pull requests for catalog and build
dependencies, workflow tools and version tags on actions and reusable
workflows.

Only major updates to Kotlin, the Android Gradle Plugin (AGP) and Compose
Multiplatform need approval. The owner ticks the update in this repo's
**Dependency Dashboard** issue to open the pull request. Renovate never
auto-merges those updates.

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
| Workflows and the signing action | The `Workflow tests` workflow and labelled self-test runs ([testing a change](docs/workflows.md#testing-a-change)). |
| Dependency updates and drift check | `./gradlew :keeping-up:nodeTest`, part of `check`, runs the [drift tests](docs/keeping-up.md#tests), the consumer preset tests (`keeping-up/preset.test.mjs`) and checks for this repo's Renovate rules, Dependabot coverage and action pins (`keeping-up/repo-renovate.test.mjs`). |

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

For a squash merge, mark a breaking change with `!` in the PR title
(`feat(gradle)!: ...`). In the PR body, tell consumers what to change under
`## Migration`:

```md
## Migration

Replace `oldName` with `newName` in your build script.
```

Under the breaking change's bullet, readers see only the text of that
section. The release notes cut it at the next flush-left `#` through
`######` heading (followed by a space), so put any following material under
a flush-left `## ` heading such as `## Evidence`. At the end of the commit
message, only a trailing block of `Co-authored-by:`, `Signed-off-by:`,
`Reviewed-by:`, `Acked-by:`, `Tested-by:` or `Helped-by:` trailers is
removed; other trailers in the section stay in the note. Use plain sentences
with inline code, or a 4-space indented code block for a snippet to copy.
The release notes omit fenced code blocks even inside `## Migration`. Without
that section, readers see just the bullet.

## Releasing

One version covers the whole repo: every artifact and workflow ships under
one tag, and consumers pin them all to it. Versions are epoch semver,
`{EPOCH * 100 + MAJOR}.MINOR.PATCH`, so the first release is `100.0.0` and
the tag is the bare version, with no `v`.

1. Pick the version. Renaming or removing a plugin id, config key, catalog
   alias or workflow input is a major release: `100.4.2` becomes `101.0.0`.
   A new epoch starts at the next hundred, `200.0.0`.
2. Tag `main`: `git tag X.Y.Z && git push origin X.Y.Z`.

The tag push runs the `Release this repo` workflow
(`.github/workflows/release-this-repo.yml`). It:

1. Asks JitPack to build the tag and waits up to 30 minutes for the build.
   JitPack runs `jitpack.yml`, `./gradlew publishToMavenLocal
   -Pversion=$VERSION`, with no secrets.
2. Checks that JitPack built the tag's commit and that the `catalog`,
   `plugins`, `rules` and `testing` artifacts resolve at the tag.
3. Checks that the tag still points at that commit, so it was not moved
   during the wait, then creates the GitHub release for the tag, titled `X.Y.Z`. Its notes are the git-cliff
   notes (`cliff.toml`) since the previous stable tag, then a JitPack
   section: the commit built, links to the JitPack page and build log, and
   the coordinates that resolve.

A failed or unfinished JitPack build fails the run with a link to the
build log, and no release is created. Each run's summary shows the title
and notes it published. To see a release:

| What | Where |
| --- | --- |
| The run | The `Release this repo` workflow on the repo's Actions tab |
| The GitHub release | `https://github.com/dev-marzahn/conventions/releases/tag/X.Y.Z` |
| The JitPack build | `https://jitpack.io/#dev-marzahn/conventions/X.Y.Z` |
| The JitPack build log | `https://jitpack.io/com/github/dev-marzahn/conventions/X.Y.Z/build.log` |

To release a tag that is already pushed but has no GitHub release, such as
one whose run failed, dispatch the workflow with its `tag` input:

```sh
gh workflow run release-this-repo.yml --repo dev-marzahn/conventions -f tag=X.Y.Z
```

To see the title and notes without releasing anything, run the dry run
from a checkout that has the tag. It needs `curl`, `jq` and `npx`, and
waits for JitPack like the workflow:

```sh
.github/release-this-repo/release.sh dev-marzahn/conventions X.Y.Z
```
