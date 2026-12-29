# Keeping up

The Renovate preset that opens a bump pull request in each consumer, and the drift check that fails a consumer whose oldest pin has been superseded for more than 7 days.

## The Renovate preset

Install [Mend's hosted Renovate GitHub app](https://github.com/apps/renovate). Grant it access to each repo that extends the preset. It needs no access to other repos for this setup.

Without the app, Renovate opens no bump pull request. Update the pins by hand, or the consumer's nightly [drift check](#the-drift-check) fails once the oldest pin has been superseded for more than 7 days.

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
- `github-actions` for workflows called as `dev-marzahn/conventions/.github/workflows/<file>@X.Y.Z` and steps that run an action as `dev-marzahn/conventions/.github/<action>@X.Y.Z`;
- `gradle-wrapper` for the Gradle wrapper, up to the Gradle version this repo publishes.

If Dependabot also updates GitHub Actions, you can get a second pull request for the same workflow refs. In `.github/dependabot.yml`, remove the `github-actions` entry to stop Dependabot version updates for GitHub Actions. To keep updates for other repos, keep the entry and add these `ignore` items for the repo, its workflows and its actions:

```yaml
ignore:
  - dependency-name: "dev-marzahn/conventions"
  - dependency-name: "dev-marzahn/conventions/.github/*"
```

Write the whole coordinate in one quoted string. The preset disables Renovate's Gradle manager for this group and uses a regex that cannot match a coordinate split across `module` and `version.ref`. For each match, Renovate looks up releases in this repo's tags. Because [signature verification](catalog.md#verifying-signatures) trusts the release signing key rather than per-version checksums, bump pull requests need no edits to `gradle/verification-metadata.xml`.

The catalog publishes the version in [gradle-version.txt](../gradle-version.txt). Renovate's wrapper manager gets its one candidate from the same file at the latest stable tag through jsDelivr's `@latest` alias. A change on `main` alone cannot raise the wrapper version. The alias is cached, so a new tag may take time to reach Renovate.

For `org.jetbrains.kotlinx:kotlinx-datetime`, the preset skips every version that ends in `-compat`. These are compat builds, for libraries that still need the old `kotlinx-datetime` API. Renovate offers the newest normal version, and the app needs no rule of its own.

An app on a compat build gets an update only when a normal version with a higher number is out. For example, if `0.9.1` is the newest normal version, `0.8.0-0.6.x-compat` moves to `0.9.1`, but `0.9.1-0.6.x-compat` gets no update. If none of the app's libraries need the old API, you can leave the compat build by changing the version by hand.

The hosted app runs on its own schedule and caches tag lookups, so the bump pull request may open hours after a tag or propose an older release. To request another run, tick the **rebase/retry** checkbox on the open `renovate/conventions` pull request or start a job for the consumer's repo in [Mend's Developer Portal](https://developer.mend.io/). A push to the consumer's default branch can also trigger a run.

## The drift check

A consumer runs the drift job every night in a workflow file of its own, `.github/workflows/drift.yml`, at the same tag as its other pins:

```yaml
name: Drift
on:
  schedule:
    - cron: '45 2 * * *'
  workflow_dispatch:
jobs:
  drift:
    permissions:
      contents: read
    uses: dev-marzahn/conventions/.github/workflows/drift.yml@X.Y.Z
```

Keep the job out of two other workflows:

- **The pull request workflow.** A pin becomes too old as time passes, so the job would fail pull requests that never touched it.
- **The nightly workflow.** A failed drift job fails the whole nightly run, even when its tests passed. Until the pin moves:
  - A repo that [promotes nightlies](workflows.md#promoting-a-nightly) can't release those commits. The promotion refuses a commit without a successful nightly run, with `No nightly passed on`.
  - In a Gradle repo that releases from [a tag pushed by hand](workflows.md#pushing-a-tag-by-hand), the fast check and the heavy tests run again at the release, even on a commit they already passed on.
  - The scheduled nightly runs its tests again every night, even on the same commit, because it skips them only after [a successful run](workflows.md#nightly-tests).

The job checks full coordinate strings in tracked Gradle Kotlin scripts and version catalogs, and the `uses:` lines in `.github/workflows/*.yml` and `.yaml` that call a workflow or an action from this repo. It compares the oldest pin with this repo's release tags (`X.Y.Z`, other tags ignored).

| Oldest pin | Result |
| --- | --- |
| The newest release, however old | Passes |
| Superseded for 7 days or less, however many releases behind | Passes |
| Superseded for more than 7 days | Fails |

The 7 days start at the date of the first release newer than the pin, patch releases included. A release's date is the commit date of the tagged commit, or the tag's own date if the tag is annotated. Later releases don't restart the 7 days. The job also fails if any pin is a version that is no release, or if nothing is pinned.

For a superseded pin, the log names the file, the pinned release, the days since it was superseded (rounded up to a tenth) and the newest release:

```text
settings.gradle.kts pins 100.0.0, superseded for 8 of 7 allowed days; the newest release is 101.0.0.
```

The script is `keeping-up/drift.mjs`, always run from this repo's default branch, whichever tag the consumer pins. To try it on an app's checkout, run this at the root of a checkout of this repo:

```sh
git fetch --tags
node keeping-up/drift.mjs ../my-app
```

### Moving the job to its own workflow

If your pull request or nightly workflow already calls the job:

1. Find the call:

   ```sh
   grep -rn 'conventions/.github/workflows/drift.yml' .github/workflows
   ```

2. In the workflow it names, delete the whole job that holds that `uses:` line, usually `drift`.
3. In the same workflow, remove that job's id from every `needs:`, and delete a `needs:` that named only this job. Remove any `needs.<job id>` from expressions too.
4. If a branch rule requires the job's status check, remove that requirement. A required check that no job reports blocks every pull request.
5. Add `.github/workflows/drift.yml` as shown above, with the tag your other pins use.
6. Correct any doc in your repo that says the drift check runs on pull requests or in the nightly.
7. After the merge, start the workflow once and read its log. GitHub runs the schedule and accepts a manual run only once the file is on the default branch:

   ```sh
   gh workflow run drift.yml
   ```

## Tests

Use Node.js 26.15.1 as in CI, with `npm` and `npx` on the `PATH`. The check reads `engines.node` from the pinned Renovate package on npm and reports the supported range if your version falls outside it. Run `:keeping-up:nodeTest` through Gradle or `node keeping-up/check.mjs` directly:

- the drift check on a consumer at the newest release, and with a pin superseded for less than, exactly and more than 7 days, disagreeing pins, an unreleased pin and no pin, against tags with fixed dates;
- Renovate's validator on the preset, and Renovate run offline on a consumer extending it, with local Git tags and an HTTP server that advertises a newer Gradle version on the default branch than at the latest tag: every conventions pin and the wrapper land on the one branch, the wrapper stops at the published Gradle version, and the Gradle manager leaves the conventions coordinates to the preset;
- Renovate run offline against a local Maven server: `kotlinx-datetime` moves to its newest normal version, stays there when only a compat build is newer, and another library is still offered a version that ends in `-compat`.

The Renovate version is pinned in `keeping-up/runtime.mjs`. The local HTTP server for the Gradle version tests the tag path, not jsDelivr's cache. After publishing, compare the [live alias](https://cdn.jsdelivr.net/gh/dev-marzahn/conventions@latest/gradle-version.txt) with the tagged file before checking the wrapper update.
