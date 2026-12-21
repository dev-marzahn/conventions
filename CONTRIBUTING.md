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
| Workflows and the signing action | The `Workflow tests` workflow, labelled self-test runs and, for the prerelease workflows, real canaries in a sandbox repository ([testing a change](docs/workflows.md#testing-a-change)). |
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

The Pages Maven repository is served only with GitHub Pages on, a one-time repo
setting: [turn it on](#turning-github-pages-on) before you tag or dispatch.

1. Pick the version. Renaming or removing a plugin id, config key, catalog
   alias or workflow input is a major release: `100.4.2` becomes `101.0.0`.
   A new epoch starts at the next hundred, `200.0.0`.
2. Tag `main`: `git tag X.Y.Z && git push origin X.Y.Z`.

The tag push runs the `Release this repo` workflow
(`.github/workflows/release-this-repo.yml`). It runs three jobs:

1. `release` (`.github/release-this-repo/release.sh`): asks JitPack to build
   the tag and waits up to 30 minutes (`jitpack.yml` runs `./gradlew
   publishToMavenLocal -Pversion=$VERSION` with no secrets), checks that
   JitPack built the tag's commit and that `catalog`, `plugins`, `rules` and
   `testing` resolve at the tag, verifies the tag still points at that commit,
   and creates the GitHub release titled `X.Y.Z` if it does not already exist.
   Its notes are the git-cliff notes (`cliff.toml`) since the previous stable
   tag, then a JitPack section (commit built, JitPack page and build log links,
   and resolved coordinates).
2. `publish-pages` (`.github/release-this-repo/publish-pages.sh`): checks that
   the GitHub release exists, checks out the tag, builds and PGP-signs
   (`catalog`, `plugins`, `rules`, `testing`, excluding plugin marker
   publications) with `.github/release-this-repo/publish-pages.init.gradle.kts`,
   writes `.nojekyll` if absent, and pushes the signed artifacts (`.pom`,
   `.module`, `.toml`/`.jar`, and `.asc`) to `maven/` on `gh-pages` without
   `--force`. This step reads two repository secrets, `PGP_SIGNING_KEY`
   (armored private key) and `PGP_SIGNING_PASSWORD`, scoped only to this step.
   The matching armored public key lives at `keys/conventions-release.asc`
   ([verifying signatures](docs/catalog.md#verifying-signatures)).
   Versions on `gh-pages` are write-once: the script fails if any module's
   directory for `X.Y.Z` already exists, and refuses any commit that modifies
   or deletes existing files outside `maven-metadata.xml` and its checksums.
3. `request-pages-build` (`.github/release-this-repo/request-pages-build.sh`):
   requests a GitHub Pages build (`POST /pages/builds`), which needs
   [Pages turned on](#turning-github-pages-on). Because it is a separate job, a
   Pages API failure after `gh-pages` is pushed can be retried with **Re-run
   failed jobs** without hitting the write-once check.

A failed or unfinished JitPack build fails the `release` job with a link to the
build log, creating no GitHub release and leaving `gh-pages` untouched. The
`release` and `publish-pages` jobs append their summaries to the run summary.
To see a release:

| What | Where |
| --- | --- |
| The run | The `Release this repo` workflow on the repo's Actions tab |
| The GitHub release | `https://github.com/dev-marzahn/conventions/releases/tag/X.Y.Z` |
| The Pages Maven repository | `https://dev-marzahn.github.io/conventions/maven` |
| The JitPack build | `https://jitpack.io/#dev-marzahn/conventions/X.Y.Z` |
| The JitPack build log | `https://jitpack.io/com/github/dev-marzahn/conventions/X.Y.Z/build.log` |

To publish an already-pushed tag (for example, after a failed run or to publish
an existing GitHub release to `gh-pages`), dispatch the workflow with its `tag`
input:

```sh
gh workflow run release-this-repo.yml --repo dev-marzahn/conventions -f tag=X.Y.Z
```

If the GitHub release already exists, `release` skips creating another and
`publish-pages` publishes the signed artifacts to `gh-pages`. If `X.Y.Z` is
already on `gh-pages`, `publish-pages` fails without rewriting it.

To see the GitHub release title and notes without creating a release or pushing
`gh-pages`, run the dry run from a checkout that has the tag. It needs `curl`,
`jq` and `npx`, and waits for JitPack like the workflow:

```sh
.github/release-this-repo/release.sh dev-marzahn/conventions X.Y.Z
```

### Turning GitHub Pages on

Pages must deploy from the branch `gh-pages`, folder `/ (root)`: the release
writes the repository to `maven/` there, which Pages serves at
`https://dev-marzahn.github.io/conventions/maven`. You need admin or maintainer
rights on the repo.

1. GitHub accepts only a branch that exists. If
   `git ls-remote --heads origin gh-pages` prints nothing, create the branch
   with only a `.nojekyll` file. This leaves your checkout as it is:

   ```sh
   tree=$(printf '100644 blob %s\t.nojekyll\n' "$(git hash-object -w --stdin </dev/null)" | git mktree)
   git push origin "$(git commit-tree "$tree" -m 'Create gh-pages'):refs/heads/gh-pages"
   ```

2. On GitHub, open **Settings**, then **Pages**. Under **Build and
   deployment**, set **Source** to **Deploy from a branch**, choose `gh-pages`
   and `/ (root)`, and click **Save**. Or run:

   ```sh
   gh api -X POST repos/dev-marzahn/conventions/pages -f 'source[branch]=gh-pages' -f 'source[path]=/'
   ```

3. Check the source. This prints `gh-pages /`:

   ```sh
   gh api repos/dev-marzahn/conventions/pages --jq '.source.branch + " " + .source.path'
   ```

With Pages off, a release run still succeeds and pushes `gh-pages`, but nothing
is served. Its `Request Pages build X.Y.Z` job shows the warning `GitHub Pages is
not enabled for dev-marzahn/conventions; pushed gh-pages without requesting a
Pages build`. Turn Pages on, then re-run that job.
