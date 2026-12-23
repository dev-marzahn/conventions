#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$work"' EXIT

failed=0
start_case() { case=$1; echo "case: $case"; }
complain() { echo "FAIL: $case: $*" >&2; failed=1; }

commit() {
  git add .
  git -c user.name=t -c user.email=t@example.com -c commit.gpgSign=false commit -q --allow-empty -m "$1"
  git rev-parse HEAD
}
merge_into_head() {
  git -c user.name=t -c user.email=t@example.com -c commit.gpgSign=false merge -q --no-ff -m merge "$1"
  git rev-parse HEAD
}

git init -q -b main "$work/remote"
cd "$work/remote"
cp "$here/fixture/check-surroundings.sh" .
first=$(commit first)
main=$(commit 'on main')
git checkout -q -b topic
topic_start=$(commit 'topic starts')
topic=$(commit 'topic goes on')
git checkout -q --detach main
main_moved=$(commit 'main moves on')
merged=$(merge_into_head topic)
git checkout -q --orphan unrelated
unrelated=$(commit 'a history of its own')
git update-ref refs/heads/main "$main_moved"

base_of() {
  local head=$1 event=$2
  git checkout -q --detach "$head"
  env GITHUB_EVENT_NAME="$event" DEFAULT_BRANCH=main MERGE_GROUP_BASE='' PUSHED_ONTO='' "${@:3}" \
    "$here/base-sha.sh" || echo "exit $?"
}
compares_with() {
  start_case "$1"
  local expected=$2 got
  got=$(base_of "${@:3}")
  [ "$got" = "$expected" ] || complain "expected $expected, got $got"
}

git update-ref refs/remotes/origin/main "$main_moved"
never_pushed=0000000000000000000000000000000000000000
compares_with 'a pull request, after its base branch moved on' "$main_moved" "$merged" pull_request PUSHED_ONTO="$topic_start"
compares_with 'a merge queue' "$main" "$topic" merge_group MERGE_GROUP_BASE="$main"
compares_with 'a push' "$topic_start" "$topic" push PUSHED_ONTO="$topic_start"
compares_with 'the first push of a branch' "$main" "$topic" push PUSHED_ONTO="$never_pushed"
compares_with 'a push that rewrote the branch' "$main" "$topic" push PUSHED_ONTO="$unrelated"
compares_with 'a push that replaced a commit no longer on GitHub' "$main" "$topic" push PUSHED_ONTO=1111111111111111111111111111111111111111
compares_with 'the first push of the default branch' "$main" "$main_moved" push PUSHED_ONTO="$never_pushed"
compares_with "the first push of a repo's only commit" "$first" "$first" push PUSHED_ONTO="$never_pushed"
compares_with 'the first push of a branch with a history of its own' "$unrelated" "$unrelated" push PUSHED_ONTO="$never_pushed"
compares_with 'a run by hand' "$main" "$topic" workflow_dispatch
compares_with 'a pull request whose event names no default branch' "$main_moved" "$merged" pull_request DEFAULT_BRANCH=''
compares_with 'a scheduled run whose event names no default branch' "$main" "$main_moved" schedule DEFAULT_BRANCH=''

mkdir "$work/bin" "$work/temp"
for tool in sudo apt-get apt-cache bun; do ln -s "$here/fake-tool.sh" "$work/bin/$tool"; done

export PATH="$work/bin:$PATH" CALLS="$work/calls" RUNNER_TEMP="$work/temp" GITHUB_WORKSPACE="$work/runner/repo" \
  GITHUB_STEP_SUMMARY="$work/summary" GITHUB_REPOSITORY=o/r GITHUB_SERVER_URL=https://github.com GITHUB_RUN_ID=7 \
  GITHUB_RUN_ATTEMPT=1 GITHUB_EVENT_NAME=push GITHUB_SHA="$topic"
event=$(jq -n --arg before "$topic_start" --arg clone_url "file://$work/remote" \
  '{$before, repository: {default_branch: "main", $clone_url}}')

job_failed=10
check() {
  local expected=$1 status=0
  start_case "$2"
  rm -rf "$work/runner"
  mkdir -p "$GITHUB_WORKSPACE"
  : >"$CALLS"
  python3 -I "$here/run-steps.py" "$here/../workflows/command-check.yml" "$GITHUB_WORKSPACE" \
    "$event" bun-version=1 node-version=24 "${@:3}" >"$work/out" 2>&1 || status=$?
  case $expected in
    passes) [ "$status" -eq 0 ] || complain "exit $status: $(<"$work/out")" ;;
    fails) [ "$status" -eq "$job_failed" ] || complain "exit $status: $(<"$work/out")" ;;
  esac
}
log_has() { grep -qF -- "$1" "$work/out" || complain "no '$1' in the log: $(<"$work/out")"; }
log_lacks() { ! grep -qF -- "$1" "$work/out" || complain "'$1' in the log: $(<"$work/out")"; }
calls_are() { [ "$(<"$CALLS")" = "$1" ] || complain "expected the calls $1, got $(<"$CALLS")"; }

check passes 'only the versions and a command that passes' 'run=echo checked'
log_has checked
calls_are 'bun install --frozen-lockfile'

check fails 'only the versions and a command that fails' $'run=false\necho went on'
log_lacks 'went on'

check passes 'system packages, on one line and on several' 'run=true' $'system-packages=ffmpeg g++\nunar\n'
calls_are 'apt-get update -qq
apt-get install -y -qq --no-install-recommends ffmpeg g++ unar
bun install --frozen-lockfile'

check fails 'system packages with names that are none' 'run=echo checked' 'run-after=echo checked after' \
  'system-packages=ffmpeg --purge unar- lib.*'
log_has '::error::system-packages names what is no Ubuntu package: --purge lib.* unar-'
log_lacks checked
calls_are 'apt-get update -qq'

check fails 'an install that fails' 'install=false' 'run=echo checked' 'run-after=echo checked after'
log_lacks checked

check passes 'an install that sets a variable for later steps' 'install=echo PLANTED=planted >>"$GITHUB_ENV"' \
  'run=echo "${PLANTED:-nothing} set"'
log_has 'nothing set'

check fails 'commands after a check that failed' 'run=false' $'run-after=echo checked after\ntrue'
log_has 'checked after'

check fails 'commands after the check that fail' 'run=true' $'run-after=false\necho went on'
log_lacks 'went on'

check passes 'commands after the check that set a variable and a path for the steps that clean up' 'run=true' \
  'run-after=echo PLANTED=planted | tee -a "$GITHUB_ENV" "$GITHUB_PATH"'
log_has PLANTED=planted
for settings in GITHUB_ENV GITHUB_PATH; do
  [ ! -s "$RUNNER_TEMP/$settings" ] || complain "$settings got $(<"$RUNNER_TEMP/$settings")"
done

check fails 'a package without a Vitest result' 'run=true' $'packages=app\nlib'
log_has 'Vitest left no result for the package lib.'

view='./check-surroundings.sh; echo "compared with $BASE_SHA"'
check passes 'what the commands of the repo see' 'install=! env | grep "ghs[_]"' "run=$view" "run-after=$view"
[ "$(grep -cxF "compared with $topic_start" "$work/out")" -eq 2 ] || complain "expected two commands to compare with $topic_start: $(<"$work/out")"

exit "$failed"
