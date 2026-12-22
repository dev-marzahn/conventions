#!/usr/bin/env bash
set -euo pipefail

source_repository=dev-marzahn/conventions
sandbox=dev-marzahn/conventions-sandbox
releases=repos/$sandbox/releases
channel=canary
caller=.github/workflows/canary.yml
api_level=37.0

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

in_sandbox() { git -C "$checkout" "$@"; }

write_app() {
  cp "$scripts/sandbox-gradlew" "$checkout/gradlew"
  echo "$tested" >"$checkout/tested-commit"
}

crash_on() { echo "$1" >"$checkout/crashing-channel"; }

write_caller() {
  local workflows="$source_repository/.github/workflows"
  mkdir -p "$checkout/${caller%/*}"
  cat >"$checkout/$caller" <<YAML
name: Canary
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
  smoke:
    permissions:
      contents: read
    uses: $workflows/smoke.yml@$tested
    with:
      channel: $channel
      application-id: dev.marzahn.conventions.smokefixture
      smoke-task: ':walk:connectedSmokeAndroidTest'
      api-level: '$api_level'
  publish:
    needs: [version, build, smoke]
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

channel_state() {
  "$scripts/previous.sh" "$sandbox" "$channel" && list_releases
}

commit_change() {
  in_sandbox add --all
  in_sandbox commit --quiet --allow-empty -m "test: $1 from $tested"
}

newest_commit() { in_sandbox rev-parse HEAD; }

start_canary() {
  local name=$1 commit run_url
  commit_change "$name canary"
  in_sandbox push --quiet origin HEAD:refs/heads/main
  commit=$(newest_commit)
  run_url=$(run_url_of "$commit")
  echo "The $name canary, of $sandbox@${commit:0:7}: $run_url"
}

query_run() {
  local run_url=$1 field=$2 filter=$3
  call "reading the $field of $run_url" run view "${run_url##*/}" --repo "$sandbox" --json "$field" --jq "$filter"
}

expect_published() {
  local name=$1 commit=$2 run_url conclusion
  run_url=$(run_url_of "$commit")
  conclusion=$(conclusion_of "$run_url")
  [ "$conclusion" = success ] || die "the $name canary's run did not pass ($conclusion): $run_url"
  verify_channel "$commit" "$run_url"
}

expect_stopped_by_crash() {
  local commit=$1 last_published=$2 state_before=$3 run_url conclusion failed_jobs report suspects expected state_after
  run_url=$(run_url_of "$commit")
  conclusion=$(conclusion_of "$run_url")
  failed_jobs=$(query_run "$run_url" jobs '[.jobs[] | select(.conclusion == "failure") | .name | split(" / ")[0]] | join(" ")')
  [ "$conclusion $failed_jobs" = 'failure smoke' ] ||
    die "the crashing canary should fail in its smoke job alone, but ended in $conclusion with failed jobs '$failed_jobs': $run_url"

  call "downloading the smoke report of $run_url" run download "${run_url##*/}" --repo "$sandbox" \
    --name "smoke-$channel-api-$api_level" --dir "$work/smoke"
  report=$work/smoke/report.md
  grep -qF 'Planted crash at start' "$report" || die "the smoke job failed on something else than the planted crash: $run_url"
  suspects=$(sed -nE 's#^- \[.*/commit/([0-9a-f]{40})\).*#\1#p' "$report")
  expected=$(in_sandbox rev-list "$last_published..$commit")
  [ "$suspects" = "$expected" ] ||
    die "the summary should list the commits"$'\n'"$expected"$'\n'"but lists"$'\n'"$suspects"$'\n'"in $run_url"

  state_after=$(channel_state)
  [ "$state_after" = "$state_before" ] || die "the crashing canary changed the $channel tag or release: $run_url"
}

wait_until_building() {
  local run_url status
  run_url=$(run_url_of "$1")
  for _ in {1..30}; do
    status=$(query_run "$run_url" status .status)
    case $status in
      in_progress) return ;;
      completed) die "the run ended before the burst could be pushed: $run_url" ;;
    esac
    sleep 4
  done
  die "the run is $status and did not start within two minutes: $run_url"
}

expect_unfinished() {
  local run_url status
  run_url=$(run_url_of "$1")
  status=$(query_run "$run_url" status .status)
  [ "$status" != completed ] || die "the run ended before the burst was pushed, so the burst proves nothing: $run_url"
}

expect_never_built() {
  local commit=$1 run_url conclusion started_jobs
  run_url=$(run_url_of "$commit")
  conclusion=$(conclusion_of "$run_url")
  started_jobs=$(query_run "$run_url" jobs '[.jobs[] | select(.steps | length > 0) | .name] | join(", ")')
  [ "$conclusion" = cancelled ] && [ -z "$started_jobs" ] ||
    die "a newer push should have replaced this waiting run, but it ended in $conclusion with started jobs '$started_jobs': $run_url"
}

tested=$(find_tested_commit "$1")
echo "Testing the prerelease workflows of $source_repository@$tested in $sandbox"

wait_for_unfinished_runs
reset_sandbox
gh repo clone "$sandbox" "$checkout" -- --quiet --branch main
write_caller
write_app

crash_on nightly
start_canary healthy
healthy=$(newest_commit)
expect_published healthy "$healthy"
healthy_state=$(channel_state)

commit_change 'a harmless change'
crash_on "$channel"
start_canary crashing
crashing=$(newest_commit)
expect_stopped_by_crash "$crashing" "$healthy" "$healthy_state"

crash_on nightly
start_canary fixed
fixed=$(newest_commit)
wait_until_building "$fixed"
start_canary 'first waiting'
first_waiting=$(newest_commit)
start_canary 'second waiting'
second_waiting=$(newest_commit)
start_canary newest
newest=$(newest_commit)
expect_unfinished "$fixed"

expect_published fixed "$fixed"
expect_never_built "$first_waiting"
expect_never_built "$second_waiting"
expect_published newest "$newest"
echo "Passed: the crash was stopped, its fix and the newest of the burst were published: https://github.com/$sandbox/releases/tag/$channel"
