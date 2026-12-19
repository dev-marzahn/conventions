# Reusable workflows

The check, pull request size, canary, nightly and release workflows: their files and the inputs a consumer passes.
Call each one at the release tag the consumer pins ([pinning a release](../README.md#pinning-a-release)).

No workflow takes a secret. Each job asks for the least permission it needs, so the caller grants that much to the
calling job.

| File | Runs | Caller grants |
| --- | --- | --- |
| `gradle-check.yml` | `./gradlew fastCheck` | `contents: read` |
| `pr-size.yml` | Counts a pull request's changed lines of code against a limit | `contents: read` |
| `prerelease-version.yml` | Works out the prerelease version | `contents: read` |
| `publish-prerelease.yml` | Moves the `canary` or `nightly` tag and replaces its prerelease | `contents: write` |
| `release.yml` | Android Lint, then the GitHub release for the pushed tag | `contents: write` |

## Check

`gradle-check.yml` runs the consumer's `fastCheck` task on Temurin with Gradle's own cache.

| Input | Default | Meaning |
| --- | --- | --- |
| `java-version` | `25` | The JDK the build runs on |
| `working-directory` | `.` | The directory holding the Gradle build, for a repo whose build is not at its root |

```yaml
name: Check
on:
  pull_request:
  push:
    branches: [main]
concurrency:
  group: check-${{ github.ref }}
  cancel-in-progress: true
jobs:
  check:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/gradle-check.yml@X.Y.Z
```

## Pull request size

`pr-size.yml` fails a pull request with more changed lines of code than its limit, unless the pull request has the
`oversize` label. Its job summary gives the count and lists each counted file, biggest first.

| Input | Default | Meaning |
| --- | --- | --- |
| `limit` | `1500` | The most changed lines of code that pass without the label, a whole number |
| `exclude` | empty | More globs to leave out, one per line, from the repository root; a glob without a `/` matches in every directory |

Call it from a workflow of its own, not from the check: adding or removing the label then reruns only the count.
It needs the `labeled` and `unlabeled` events, since rerunning a job reuses the event it first ran for.

```yaml
name: Size
on:
  pull_request:
    types: [opened, synchronize, reopened, labeled, unlabeled]
concurrency:
  group: size-${{ github.ref }}
  cancel-in-progress: true
jobs:
  pr-size:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/pr-size.yml@X.Y.Z
```

A changed line is one added or deleted between the merge base and the head of the pull request. A renamed file counts
only the lines its rename changed, and a binary file counts none. These are left out, in every directory:

- tests: `test/`, `tests/`, any directory whose name contains `Test` (such as `commonTest/`), `__tests__/`, and files
  named `*.test.*`, `*_test.*` or `*.spec.*`
- generated code: `generated/`, and any file the head's `.gitattributes` marks `linguist-generated`
- lockfiles: `*.lock`, `*.lockfile`, `*.lockb`, `package-lock.json`, `pnpm-lock.yaml`, `go.sum`
- goldens and snapshots: `golden/`, `goldens/`, `*.golden`, `__snapshots__/`, `snapshots/`, `*.snap`

The `oversize` label is for a mechanical change only, such as a rename, a move or a generated migration, with a line
in the pull request's description saying why. Anything else is split into pull requests under the limit.

## Canary and nightly

The caller decides when to publish: canary on each merge to the default branch, nightly on a schedule once the
heavy tests pass. Serialize publishes per channel so two runs never move the same tag at once. Keep a `cliff.toml`
at the root of the calling repository and at least one stable tag, `X.Y.Z` or `vX.Y.Z`, reachable from the build
commit.

```yaml
name: Canary
on:
  push:
    branches: [main]
concurrency:
  group: canary
  queue: max
jobs:
  version:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z
  publish:
    needs: version
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: canary
      built-version: ${{ needs.version.outputs.version }}
```

For Android nightlies, the caller must run Android Lint as well as the heavy tests. The publisher runs neither.
Given jobs named `version`, `heavy-tests` and `android-lint`, gate publication like this. Non-Android callers
omit `android-lint`.

```yaml
  publish:
    needs: [version, heavy-tests, android-lint]
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z
    with:
      channel: nightly
      built-version: ${{ needs.version.outputs.version }}
```

`prerelease-version.yml` takes no inputs. Its `version` output is `<stable>+<commits since>.<short sha>`: for
example, `102.11.0+5.abc1234` is five commits after `102.11.0` (or `v102.11.0`), the highest stable tag reachable
from the commit. To ship binaries, add a build job that embeds this output and uploads artifacts, then make
`publish` depend on both jobs.

`publish-prerelease.yml` has no outputs. It moves the channel tag to `github.sha` and replaces that channel's GitHub
prerelease. The title is only the channel and the version without the commit: `Canary 102.11.0+5`,
`Nightly 102.11.0+5`. The notes link to the build and list the changes since the previous publish on that channel
and since the last stable tag, both through the caller's git-cliff configuration.

| Input | Default | Meaning |
| --- | --- | --- |
| `channel` | required | `canary` or `nightly` |
| `built-version` | empty | Refuse to publish if the computed version does not match the build |
| `assets-artifact` | empty | A pattern of artifact names from this run. Every file is attached. Duplicate filenames across directories or artifacts stop publication. Use unique, stable file names such as `Example-canary.zip` so download links survive updates. Each asset's label carries the full commit SHA. |
| `extra-notes` | empty | The path of a Markdown file relative to its artifact root, appended to the notes and attached. Needs `assets-artifact`. |
| `app-name` | empty | Ignored. It is accepted so that a call written for `release-workflows` runs. |

## Release

`release.yml` runs on a stable tag push, `X.Y.Z` or `vX.Y.Z`, and refuses any other ref. Its `lint` job runs Android
Lint; an error Lint reports fails the job, and the release is not published. The `publish` job then creates the
GitHub release for the tag, titled with the version without a `v`, with the caller's git-cliff notes for the tag
and the assets attached. Building and signing the assets stays in the caller: a job of its own that uploads them as
artifacts, which `release` waits for through `needs`.

| Input | Default | Meaning |
| --- | --- | --- |
| `lint-task` | `lint` | The Gradle task that runs Android Lint |
| `java-version` | `25` | The JDK Lint runs on |
| `working-directory` | `.` | The directory holding the Gradle build |
| `assets-artifact` | empty | A pattern of artifact names; every file is attached and filenames must be unique |

```yaml
name: Release
on:
  push:
    tags: ['[0-9]*.[0-9]*.[0-9]*']
jobs:
  apk:
    uses: ./.github/workflows/package-apk.yml
  release:
    needs: apk
    permissions:
      contents: write
    uses: dev-marzahn/conventions/.github/workflows/release.yml@X.Y.Z
    with:
      assets-artifact: apk-*
```

## Moving from release-workflows

A caller of `dev-marzahn/release-workflows` changes only its `uses:` lines, to
`dev-marzahn/conventions/.github/workflows/prerelease-version.yml@X.Y.Z` and
`dev-marzahn/conventions/.github/workflows/publish-prerelease.yml@X.Y.Z`. Every input it passes is accepted here:

| `release-workflows` input | Here | Change |
| --- | --- | --- |
| `channel` (required) | `channel` (required) | None |
| `app-name` (required) | `app-name` (optional) | Ignored: the title here does not name the app. Drop it when convenient. |
| `built-version` | `built-version` | None |
| `assets-artifact` | `assets-artifact` | None |
| `extra-notes` | `extra-notes` | None |

`prerelease-version.yml` takes no inputs in either repository, and both output `version`. Two things differ for
the reader, not the caller: the prerelease title, `Example canary 102.11.0+5 (abc1234)` there and `Canary 102.11.0+5`
here, and the stable tag the version counts from, which here may be a bare `X.Y.Z` as well as `vX.Y.Z`.

## Testing a change

The `Workflow tests` workflow runs `actionlint` on every workflow and the scripts' tests in `.github/prerelease/`,
`.github/pr-size/` and `.github/release-this-repo/` on every pull request that touches `.github/`.

`pr-size-self-test.yml` runs `pr-size.yml` on a pull request's branch at a limit of 1, so it fails unless the branch
changes at most one counted line. It runs when the pull request gets the `pr-size-self-test` label; remove the label
afterwards. To try another limit, dispatch it on the branch with a `limit` input:

```sh
gh workflow run pr-size-self-test.yml --repo dev-marzahn/conventions --ref <branch> -f limit=<lines>
```

`canary-self-test.yml` publishes a real canary of this repository through the workflows on a pull request's
branch. It runs only when the pull request gets the `canary-self-test` label. It needs a stable tag reachable from
the branch. Afterwards, delete the `canary` release and tag:

```sh
gh release delete canary --repo dev-marzahn/conventions --cleanup-tag --yes
```

To see the release workflow stop on Lint, plant a Lint error in a consumer's checkout, such as a call above its
`minSdk`, and run the `lint` job's step there: `./gradlew lint` fails, so `publish` never starts.
