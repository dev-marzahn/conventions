# Keeping up

The Renovate preset that opens a bump pull request in each consumer, and the drift check that fails a consumer more than one release behind.

## The Renovate preset

A consumer extends the preset in its `renovate.json`:

```json
{
  "extends": ["github>dev-marzahn/conventions"]
}
```

Renovate reads `default.json` at the root of this repo's default branch. When a release is tagged, the consumer gets one pull request, on the branch `renovate/conventions`, that moves together:

- every `com.github.dev-marzahn.conventions:<artifact>:X.Y.Z` coordinate written out in full in a `*.gradle.kts` file or a `*.versions.toml` catalog: the catalog, the plugins and the rules;
- every workflow called as `dev-marzahn/conventions/.github/workflows/<file>@X.Y.Z`, and every step that runs the
  signing action as `dev-marzahn/conventions/.github/android-signing@X.Y.Z`;
- the Gradle wrapper, to the Gradle version this repo publishes and no further.

Renovate looks the version up in this repo's tags, not in JitPack, so a coordinate split across a `version.ref` is not found: write the whole coordinate on one line.

The catalog publishes the version in [gradle-version.txt](../gradle-version.txt). Renovate's wrapper manager gets its one candidate from the same file at the latest stable tag through jsDelivr's `@latest` alias. A change on `main` alone cannot raise the wrapper version. The alias is cached, so a new tag may take time to reach Renovate.

## The drift check

A consumer calls the drift job from its pull request workflow, at the same tag as the rest:

```yaml
jobs:
  drift:
    uses: dev-marzahn/conventions/.github/workflows/drift.yml@X.Y.Z
```

It checks full coordinate strings in tracked Gradle Kotlin scripts and version catalogs, and the `uses:` lines in `.github/workflows/*.yml` and `.yaml` that call a workflow of this repo. A step's pin of
the signing action is not checked. It compares the oldest pin with this repo's release tags (`X.Y.Z`, other tags ignored). It passes at the latest release or one behind, and fails two or more behind, on a version that is no release, and when nothing is pinned. Its log names the file and version that decided:

```text
settings.gradle.kts pins 100.9.0, 2 of 1 allowed releases behind 101.0.0.
```

The script is `keeping-up/drift.mjs`, always run from this repo's default branch. To try it on a checkout:

```sh
git ls-remote --tags --refs https://github.com/dev-marzahn/conventions | cut -d/ -f3- | node keeping-up/drift.mjs ../my-app
```

## Tests

Use Node.js 26.15.1 as in CI, with `npm` and `npx` on the `PATH`. The check reads `engines.node` from the pinned Renovate package on npm and reports the supported range if your version falls outside it. Run `:keeping-up:nodeTest` through Gradle or `node keeping-up/check.mjs` directly:

- the drift check on a consumer at the latest release, one and two behind, with disagreeing pins, an unreleased pin and no pin, against a fixed tag list;
- Renovate's validator on the preset, and Renovate run offline on a consumer extending it, with local Git tags and an HTTP server that advertises a newer Gradle version on the default branch than at the latest tag: every conventions pin and the wrapper land on the one branch, the wrapper stops at the published Gradle version, and the Gradle manager leaves the conventions coordinates to the preset.

The Renovate version is pinned in `keeping-up/runtime.mjs`. The local server tests the tag path, not jsDelivr's cache. After publishing, compare the [live alias](https://cdn.jsdelivr.net/gh/dev-marzahn/conventions@latest/gradle-version.txt) with the tagged file before checking the wrapper update.
