#!/usr/bin/env bash
set -euo pipefail

source_repository=dev-marzahn/conventions
sandbox=dev-marzahn/conventions-sandbox
releases=repos/$sandbox/releases
channel=canary
caller=.github/workflows/canary.yml

die() { echo "sandbox-test: $*" >&2; exit 1; }
[ $# -eq 1 ] || { echo "usage: sandbox-test.sh <pushed commit of $source_repository> (it publishes only to $sandbox)" >&2; exit 2; }
[[ $1 =~ ^[0-9a-f]{7,40}$ ]] || { echo "sandbox-test: not a commit SHA: $1" >&2; exit 2; }

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
checkout=$work/sandbox

call() { "$scripts/gh-call.sh" sandbox-test "$@"; }

find_tested_commit() {
  local error=$work/lookup-error
  if gh api "repos/$source_repository/commits/$1" --jq .sha 2>"$error"; then return; fi
  if grep -Eq '\(HTTP (404|422)\)' "$error"; then
    die "could not find commit $1 of $source_repository on GitHub; is it pushed?"
  fi
  die "could not look up commit $1 of $source_repository: $(<"$error")"
}

conclusion_of() {
  local run_url=$1 run=${1##*/} conclusion
  gh run watch "$run" --repo "$sandbox" >/dev/null || echo "sandbox-test: lost sight of $run_url" >&2
  conclusion=$(gh run view "$run" --repo "$sandbox" --json status,conclusion \
    --jq 'select(.status == "completed") | .conclusion') || conclusion=''
  [ -n "$conclusion" ] || die "could not follow the run to its end, so its result is unknown: $run_url"
  echo "$conclusion"
}

wait_for_unfinished_runs() {
  local unfinished run_url
  unfinished=$(call 'listing the runs' run list --repo "$sandbox" --json url,status --jq '.[] | select(.status != "completed") | .url')
  for run_url in $unfinished; do
    echo "Waiting for an earlier run: $run_url"
    conclusion_of "$run_url" >/dev/null
  done
}

list_releases() {
  call "GET $releases" api --paginate --slurp "$releases?per_page=100"
}

reset_sandbox() {
  local ids id tag ref="repos/$sandbox/git/refs/tags/$channel"
  ids=$(list_releases | jq -r '.[][].id')
  for id in $ids; do
    call "DELETE $releases/$id" api --method DELETE "$releases/$id" >/dev/null
  done
  tag=$("$scripts/previous.sh" "$sandbox" "$channel")
  if [ -n "$tag" ]; then
    call "DELETE $ref" api --method DELETE "$ref" >/dev/null
  fi
}

write_caller() {
  local title=$1 workflows="$source_repository/.github/workflows"
  mkdir -p "$checkout/${caller%/*}"
  cat >"$checkout/$caller" <<YAML
name: Canary
run-name: $title
on:
  push:
    branches: [main]
concurrency:
  group: $channel
  cancel-in-progress: false
permissions: {}
jobs:
  version:
    permissions:
      contents: read
    uses: $workflows/prerelease-version.yml@$tested
  build:
    needs: version
    runs-on: ubuntu-latest
    timeout-minutes: 15
    steps:
      - run: git clone --quiet --depth 1 --revision=$tested https://github.com/$source_repository .
      - name: Build the app and check that its canary-only flag is on
        env:
          ORG_GRADLE_PROJECT_conventionsChannel: $channel
        run: |
          report=\$(./gradlew --quiet -p .github/prerelease/flags-fixture run)
          echo "\$report"
          grep -qxF 'CANARY_ONLY is on' <<<"\$report"
  publish:
    needs: [version, build]
    permissions:
      contents: write
    uses: $workflows/publish-prerelease.yml@$tested
    with:
      channel: $channel
      built-version: \${{ needs.version.outputs.version }}
YAML
}

run_url_of() {
  local run_url
  for _ in {1..30}; do
    run_url=$(gh run list --repo "$sandbox" --commit "$1" --json url --jq '.[].url')
    if [ -n "$run_url" ]; then
      echo "$run_url"
      return
    fi
    sleep 4
  done
  die "found no run for https://github.com/$sandbox/commit/$1"
}

verify_channel() {
  local commit=$1 run_url=$2 tag published
  tag=$("$scripts/previous.sh" "$sandbox" "$channel")
  [ "$tag" = "$commit" ] || die "the $channel tag is at '$tag', not at $commit: $run_url"
  published=$(list_releases)
  jq -e --arg channel "$channel" --arg commit "$commit" '
    flatten | map({tag_name, target_commitish, draft, prerelease}) ==
    [{tag_name: $channel, target_commitish: $commit, draft: false, prerelease: true}]
  ' <<<"$published" >/dev/null ||
    die "expected one published $channel prerelease at $commit and no other release or draft: https://github.com/$sandbox/releases after $run_url"
}

publish_canary() {
  local ordinal=$1 commit run_url conclusion
  write_caller "$ordinal canary from $tested"
  git -C "$checkout" add "$caller"
  git -C "$checkout" commit --quiet --allow-empty -m "test: $ordinal canary from $tested"
  git -C "$checkout" push --quiet origin HEAD:refs/heads/main
  commit=$(git -C "$checkout" rev-parse HEAD)
  run_url=$(run_url_of "$commit")
  echo "The $ordinal canary, of $sandbox@${commit:0:7}: $run_url"
  conclusion=$(conclusion_of "$run_url")
  [ "$conclusion" = success ] || die "the $ordinal canary's run did not pass ($conclusion): $run_url"
  verify_channel "$commit" "$run_url"
}

tested=$(find_tested_commit "$1")
echo "Testing the prerelease workflows of $source_repository@$tested in $sandbox"

wait_for_unfinished_runs
reset_sandbox
gh repo clone "$sandbox" "$checkout" -- --quiet --branch main
publish_canary first
publish_canary second
echo "Passed: the second canary replaced the first: https://github.com/$sandbox/releases/tag/$channel"
