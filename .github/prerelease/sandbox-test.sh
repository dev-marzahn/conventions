#!/usr/bin/env bash
set -euo pipefail

. "$(dirname "$0")/sandbox.sh"
channel=canary
caller=.github/workflows/canary.yml
api_level=37.0

require_commit_argument "$@"
create_work_directory

delete_channel_tag() {
  local tagged ref="repos/$sandbox/git/refs/tags/$1"
  tagged=$("$scripts/previous.sh" "$sandbox" "$1")
  if [ -n "$tagged" ]; then
    call "DELETE $ref" api --method DELETE "$ref" >/dev/null
  fi
}

reset_sandbox() {
  local ids id
  ids=$(list_releases | jq -r '.[][].id')
  for id in $ids; do
    call "DELETE $releases/$id" api --method DELETE "$releases/$id" >/dev/null
  done
  delete_channel_tag canary
  delete_channel_tag nightly
}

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

find_run_url() { gh run list --repo "$sandbox" --commit "$1" --json url --jq '.[].url' | grep .; }

run_url_of() { wait_until "a run shows up for https://github.com/$sandbox/commit/$1" find_run_url "$1"; }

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

start_canary() {
  local name=$1 commit run_url
  commit_change "$name canary"
  in_sandbox push --quiet origin HEAD:refs/heads/main
  commit=$(newest_commit)
  run_url=$(run_url_of "$commit")
  echo "The $name canary, of $sandbox@${commit:0:7}: $run_url"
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
  failed_jobs=$(failed_jobs_of "$run_url")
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

is_building() {
  local run_url=$1 status
  status=$(query_run "$run_url" status .status) || return
  [ "$status" != completed ] || die "the run ended before the burst could be pushed: $run_url"
  [ "$status" = in_progress ]
}

wait_until_building() {
  local run_url
  run_url=$(run_url_of "$1")
  wait_until "the run starts: $run_url" is_building "$run_url"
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
clone_sandbox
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
