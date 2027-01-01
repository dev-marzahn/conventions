#!/usr/bin/env bash
set -euo pipefail

case ${0##*/} in
  adb)
    echo "$*" >>"$CALLS"
    [[ $* != logcat\ -b\ all\ -d* ]] || echo 'the device log'
    exit
    ;;
  gradlew)
    echo 'gradlew' >>"$CALLS"
    exit "$WALK_STATUS"
    ;;
esac

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
app=dev.marzahn.conventions.smokefixture
export SMOKE_DIR="$work/results" GITHUB_STEP_SUMMARY="$work/summary" GITHUB_SERVER_URL=https://github.com \
  GITHUB_REPOSITORY=o/r APPLICATION_ID=$app CHANNEL=canary ARTIFACT=smoke-canary-api-36 SMOKE_TASK=:walk:walk \
  MONKEY_EVENTS=0 MONKEY_SEED=7 R8_MAPPINGS='*/build/outputs/mapping/*/mapping.txt'

failed=0
complain() {
  echo "FAIL: $1" >&2
  failed=1
}

commit() {
  git -c user.name=test -c user.email=test@example.com commit --quiet --allow-empty -m "$1"
}

mkdir -p "$work/repo/app/build/outputs/mapping/smoke" "$work/bin"
cd "$work/repo"
git init --quiet
echo 'a.b -> c:' >app/build/outputs/mapping/smoke/mapping.txt
commit 'feat: published'
published=$(git rev-parse HEAD)
commit 'feat: first suspect'
commit 'fix: second suspect'
tested=$(git rev-parse HEAD)

results() {
  local log=$1 walk=$2
  rm -rf "$SMOKE_DIR"
  mkdir "$SMOKE_DIR"
  touch "$SMOKE_DIR/emulator-started"
  echo 'gradle said this' >"$SMOKE_DIR/walk.log"
  echo "$walk" >"$SMOKE_DIR/walk.status"
  cp "$here/logs/$log.txt" "$SMOKE_DIR/logcat.txt"
}

judge() {
  local case=$1 headline=$2 status=0 expected=1
  shift 2
  [ -n "$headline" ] || expected=0
  : >"$GITHUB_STEP_SUMMARY"
  "$here/judge.sh" >"$work/out" 2>&1 || status=$?
  [ "$status" -eq "$expected" ] || complain "$case: exit $status, said $(<"$work/out")"
  if [ -z "$headline" ]; then
    [ ! -s "$GITHUB_STEP_SUMMARY" ] || complain "$case: a pass wrote a summary: $(<"$GITHUB_STEP_SUMMARY")"
    return
  fi
  [[ $(<"$work/out") = *"$(<"$GITHUB_STEP_SUMMARY")" ]] || complain "$case: the log does not end with the summary: $(<"$work/out")"
  grep -qxF "## $headline" "$GITHUB_STEP_SUMMARY" || complain "$case: summary is $(<"$GITHUB_STEP_SUMMARY")"
  for line in "$@"; do
    grep -qF -- "$line" "$GITHUB_STEP_SUMMARY" || complain "$case: no '$line' in $(<"$GITHUB_STEP_SUMMARY")"
  done
}

results healthy 0
judge 'a passed walk on an app that keeps running' ''
results crash 0
judge 'a crash in a walk that reports success' "$app crashed" 'shell-induced crash' \
  'at android.app.ActivityThread.throwRemoteServiceException(ActivityThread.java:2377)'
[ "$(<"$SMOKE_DIR/app/build/outputs/mapping/smoke/mapping.txt")" = 'a.b -> c:' ] ||
  complain 'a failure does not keep the R8 mapping'
results crash-at-start 0
judge 'a crash at start' "$app crashed" 'Caused by: java.lang.IllegalStateException: Planted crash at start'
results native-crash 0
judge 'a native crash' "$app crashed" 'signal 11 (SIGSEGV)' 'libc.so (__epoll_pwait+8)'
results anr 0
judge 'an ANR' "$app stopped responding (ANR)" 'Input dispatching timed out'
results other-app-crash 0
judge 'a crash of another app' ''
results failed-walk 1
judge 'a failed step without a crash' 'The walk failed' 'java.lang.AssertionError: The door did not open' 'gradle said this'
results healthy 124
judge 'a walk that hangs' 'The walk failed: it ran out of time'
results healthy 1
: >"$SMOKE_DIR/logcat.txt"
judge 'a build that never installs the app' "The walk failed: $app never started" 'gradle said this'
APPLICATION_ID=dev.marzahn.conventions results crash 0
APPLICATION_ID=dev.marzahn.conventions judge 'an application id that names no started app' \
  'The walk failed: dev.marzahn.conventions never started'

results crash 0
sed "s/Process: $app,/Process: $app:player,/" "$here/logs/crash.txt" >"$SMOKE_DIR/logcat.txt"
judge "a crash of the app's second process" "$app crashed" "Process: $app:player"

results healthy 0
echo 'monkey said this' >"$SMOKE_DIR/monkey.log"
echo 251 >"$SMOKE_DIR/monkey.status"
MONKEY_EVENTS=10 judge 'a monkey pass that could not run' 'The monkey failed' 'monkey said this'

results healthy 0
rm "$SMOKE_DIR/logcat.txt"
judge 'an emulator that died' 'The emulator stopped before its log could be read'
rm "$SMOKE_DIR/emulator-started"
judge 'an emulator that never booted' 'The emulator never started' \
  "There is no \`canary\` tag yet, so no build to compare with. Tested commit: [\`${tested:0:7}\`]"

git tag canary "$published"
judge 'a failure after a published build' 'The emulator never started' \
  "https://github.com/o/r/compare/$published...$tested" 'feat: first suspect' 'fix: second suspect'
! grep -qF 'feat: published' "$GITHUB_STEP_SUMMARY" || complain 'the published commit is a suspect'
git tag --force canary "$tested" >/dev/null
judge 'a failure on the published commit' 'The emulator never started' 'None: the last published canary already has'

ln -s "$here/test.sh" "$work/bin/adb"
ln -s "$here/test.sh" gradlew

run() {
  local walk=$1 expected_order=$2 order
  rm -rf "$SMOKE_DIR"
  mkdir "$SMOKE_DIR"
  : >"$work/calls"
  WALK_STATUS=$walk CALLS="$work/calls" PATH="$work/bin:$PATH" "$here/run.sh" "$here/walk.sh" >/dev/null ||
    complain "run.sh with a walk that exits $walk fails itself"
  [ "$(<"$SMOKE_DIR/walk.status")" = "$walk" ] || complain "a walk that exits $walk is recorded as $(<"$SMOKE_DIR/walk.status")"
  [ "$(<"$SMOKE_DIR/logcat.txt")" = 'the device log' ] || complain "a walk that exits $walk leaves no log"
  order=$(grep -oE 'logcat .*-G|gradlew|keyevent|monkey|logcat .*-d' "$work/calls" | paste -sd ' ' -)
  [ "$order" = "logcat -b main,system,crash,events -G $expected_order logcat -b all -d" ] ||
    complain "a walk that exits $walk with $MONKEY_EVENTS random events ran: $order"
}

run 0 'gradlew keyevent'
run 1 'gradlew keyevent'
MONKEY_EVENTS=300 run 0 'gradlew keyevent monkey keyevent'
grep -qE "^shell monkey -p $app -s 7 .* 300$" "$work/calls" ||
  complain "300 events with seed 7 became $(grep monkey "$work/calls")"
MONKEY_EVENTS=300 run 1 'gradlew keyevent'

check_inputs() {
  local expected=$1 status=0
  "$here/check-inputs.sh" >"$work/out" || status=$?
  [ "$status: $(<"$work/out")" = "$expected" ] ||
    complain "the inputs $CHANNEL, $MONKEY_EVENTS and $MONKEY_SEED: exit $status, said $(<"$work/out")"
}

check_inputs '0: '
CHANNEL=release check_inputs '1: ::error::channel must be canary or nightly, not release'
MONKEY_EVENTS=-1 check_inputs '1: ::error::monkey-events must be a whole number, not -1'
MONKEY_SEED=1.5 check_inputs '1: ::error::monkey-seed must be a whole number, not 1.5'

exit "$failed"
