# Keeping up

The Renovate preset that opens a bump pull request in each consumer, and the drift check that fails a consumer more than one release behind.

## The Renovate preset

Install [Mend's hosted Renovate GitHub app](https://github.com/apps/renovate). Grant it access to each repo that extends the preset. It needs no access to other repos for this setup.

Without the app, Renovate opens no bump pull request. Update the pins by hand or the [drift check](#the-drift-check) fails on the consumer's pull requests once the oldest pin falls two releases behind.

Look for the **Configure Renovate** onboarding pull request or, after a release, a bump pull request from `renovate/conventions`.

- If the default branch has a `renovate.json`, edit that file. Renovate closes any open onboarding pull request on its own.
- Otherwise, edit `renovate.json` in the onboarding pull request before merging it.

Append `github>dev-marzahn/conventions` to `extends` unless it's already there. Keep the other presets (such as `config:recommended`) and all other settings, including `enabledManagers` and `packageRules`. If `extends` is missing, add this key:

```json
{
  "extends": ["github>dev-marzahn/conventions"]
}
```

Renovate reads `default.json` at the root of this repo's default branch and groups these updates in one pull request. If you restrict `enabledManagers`, include the manager for each pin you use:

- `custom.regex` for full `com.github.dev-marzahn.conventions:<artifact>:X.Y.Z` coordinates in `*.gradle.kts` files and `*.versions.toml` catalogs (catalog, plugins and rules);
- `github-actions` for workflows called as `dev-marzahn/conventions/.github/workflows/<file>@X.Y.Z` and steps that run the signing action as `dev-marzahn/conventions/.github/android-signing@X.Y.Z`;
- `gradle-wrapper` for the Gradle wrapper, up to the Gradle version this repo publishes.

If Dependabot also updates GitHub Actions, you can get a second pull request for the same workflow refs. In `.github/dependabot.yml`, remove the `github-actions` entry to stop Dependabot version updates for GitHub Actions. To keep updates for other repos, keep the entry and add these `ignore` items for the repo and its workflow paths:

```yaml
ignore:
  - dependency-name: "dev-marzahn/conventions"
  - dependency-name: "dev-marzahn/conventions/.github/workflows/*"
```

Write the whole coordinate in one quoted string. The preset disables Renovate's Gradle manager for this group and uses a regex that cannot match a coordinate split across `module` and `version.ref`. For each match, Renovate looks up releases in this repo's tags. Because [signature verification](catalog.md#verifying-signatures) trusts the release signing key rather than per-version checksums, bump pull requests need no edits to `gradle/verification-metadata.xml`.

The catalog publishes the version in [gradle-version.txt](../gradle-version.txt). Renovate's wrapper manager gets its one candidate from the same file at the latest stable tag through jsDelivr's `@latest` alias. A change on `main` alone cannot raise the wrapper version. The alias is cached, so a new tag may take time to reach Renovate.

The hosted app runs on its own schedule and caches tag lookups, so the bump pull request may open hours after a tag or propose an older release. To request another run, tick the **rebase/retry** checkbox on the open `renovate/conventions` pull request or start a job for the consumer's repo in [Mend's Developer Portal](https://developer.mend.io/). A push to the consumer's default branch can also trigger a run.

## The drift check

A consumer calls the drift job from its pull request workflow, at the same tag as the rest:

```yaml
jobs:
  drift:
    uses: dev-marzahn/conventions/.github/workflows/drift.yml@X.Y.Z
```

It checks full coordinate strings in tracked Gradle Kotlin scripts and version catalogs, and the `uses:` lines in `.github/workflows/*.yml` and `.yaml` that call a workflow or the signing action from this repo. It compares the oldest pin with this repo's release tags (`X.Y.Z`, other tags ignored). It passes at the latest release or one behind, and fails two or more behind, on a version that is no release, and when nothing is pinned. Its log names the file and version that decided:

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
