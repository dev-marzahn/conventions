#!/usr/bin/env bash
set -euo pipefail

stand_in_for_adb() {
  echo "$$" >>"$ADB_PIDS"
  case $DEVICE in
    answers) cat "$RECORDED" ;;
    stops-answering) head -n 4 "$RECORDED" ;;
    never-answers) ;;
    refuses)
      printf 'adb: error %d\n' 1 1 2 3 4 5 6 >&2
      exit 1
      ;;
    drops-its-first-reader)
      if [ "$(wc -l <"$ADB_PIDS")" -eq 1 ]; then
        head -n 4 "$RECORDED"
        exit 1
      fi
      cat "$RECORDED"
      ;;
  esac
  exec sleep 60
}

stand_in_for_gradle() {
  echo "gradle ran $*"
  until [ "$(sort -u "$DEVICE_LOG" "$DEVICE_LOG.errors" | wc -l)" -ge "$LINES_BEFORE_THE_END" ]; do sleep 0.1; done
  case $GRADLE in
    hangs) hang ;;
    hangs-and-ignores-term)
      trap '' TERM
      hang
      ;;
    *) exit "$GRADLE" ;;
  esac
}

hang() {
  set -m
  sleep 60 &
  echo "$!" >"$DAEMON_PID"
  printf 'cut off in the middle of a li'
  wait
}

case ${0##*/} in
  adb) stand_in_for_adb ;;
  gradlew) stand_in_for_gradle "$@" ;;
esac

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/build"
ln -s "$here/test.sh" "$work/bin/adb"
ln -s "$here/test.sh" "$work/build/gradlew"
cd "$work/build"
export PATH="$work/bin:$PATH" DEVICE_LOG="$work/device-log" ADB_PIDS="$work/adb-pids" DAEMON_PID="$work/daemon-pid" \
  RECORDED="$here/logs/orchestrated-crash.txt" KILL_AFTER_SECONDS=10
shown=$here/logs/orchestrated-crash.shown.txt
gradle_ran='gradle ran :connectedDebugAndroidTest --continue'
ended_at_limit='::error::The device tests were ended at their time limit.'

failed=0
complain() {
  echo "FAIL: $1" >&2
  failed=1
}

gone_within_seconds() {
  local pid=$1 checks=$(($2 * 10))
  while kill -0 "$pid" 2>/dev/null; do
    [ "$((checks--))" -gt 0 ] || return 1
    sleep 0.1
  done
}

run() {
  local case=$1 expected_status=$2 expected_log=$3 status=0 started=$SECONDS pid log
  : >"$DEVICE_LOG"
  : >"$DEVICE_LOG.errors"
  : >"$ADB_PIDS"
  : >"$DAEMON_PID"
  JOB_STARTED_AT=$(($(date +%s) - ${JOB_AGE:-0})) "$here/run.sh" ./gradlew :connectedDebugAndroidTest --continue \
    >"$work/log" 2>&1 || status=$?
  [ "$status" -eq "$expected_status" ] || complain "$case: exit $status instead of $expected_status"
  log=$(without_the_shells_kill_notice <"$work/log")
  [ "$log" = "$expected_log" ] || complain "$case: the log is $log"
  [ "$((SECONDS - started))" -lt 15 ] || complain "$case: took $((SECONDS - started)) seconds"
  while read -r pid; do
    gone_within_seconds "$pid" 5 || complain "$case: left adb running"
  done <"$ADB_PIDS"
  while read -r pid; do kill -KILL "$pid"; done <"$DAEMON_PID"
}

without_the_shells_kill_notice() {
  sed -e '/run\.sh: line [0-9]*: .*Killed/{' -e 's|/[^ ]*/run\.sh: line .*||' -e N -e 's/\n//' -e '}'
}

last_lines() {
  local case=$1 expected=$2 token
  "$here/last-test-lines.sh" >"$work/lines"
  token=$(sed -n '1s/^::stop-commands:://p' "$work/lines")
  [ -n "$token" ] && [ "$(tail -n 1 "$work/lines")" = "::$token::" ] ||
    complain "$case: workflow commands are not off around the lines: $(<"$work/lines")"
  [ "$(sed '1d;$d' "$work/lines")" = "$expected" ] || complain "$case: the lines are $(<"$work/lines")"
}

recorded_lines=$(wc -l <"$RECORDED")

DEVICE=answers GRADLE=0 LINES_BEFORE_THE_END=$recorded_lines TIME_LIMIT_SECONDS=60 run 'a pass' 0 "$gradle_ran"

DEVICE=answers GRADLE=1 LINES_BEFORE_THE_END=$recorded_lines TIME_LIMIT_SECONDS=60 run 'a failure' 1 "$gradle_ran"
last_lines 'a failure' "$(<"$shown")"

DEVICE=answers GRADLE=hangs LINES_BEFORE_THE_END=$recorded_lines TIME_LIMIT_SECONDS=4 \
  run 'the time limit' 124 "$gradle_ran
cut off in the middle of a li
$ended_at_limit"
last_lines 'the time limit' "$(<"$shown")"
[ -z "${SHOW_TIME_LIMIT_LOG:-}" ] || cat "$work/log" "$work/lines"

DEVICE=answers GRADLE=hangs-and-ignores-term LINES_BEFORE_THE_END=$recorded_lines TIME_LIMIT_SECONDS=4 KILL_AFTER_SECONDS=1 \
  run 'a Gradle that ignores the request to end' 137 "$gradle_ran
cut off in the middle of a li
$ended_at_limit"

DEVICE=answers GRADLE=hangs LINES_BEFORE_THE_END=1000 TIME_LIMIT_SECONDS=60 JOB_AGE=90 \
  run 'a boot that took longer than the limit' 124 "$gradle_ran

$ended_at_limit"

DEVICE=drops-its-first-reader GRADLE=1 LINES_BEFORE_THE_END=$recorded_lines TIME_LIMIT_SECONDS=60 \
  run 'a device log that breaks off once' 1 "$gradle_ran"
last_lines 'a device log that breaks off once' "$(<"$shown")"

DEVICE=stops-answering GRADLE=hangs LINES_BEFORE_THE_END=4 TIME_LIMIT_SECONDS=4 \
  run 'a device that stops answering' 124 "$gradle_ran
cut off in the middle of a li
$ended_at_limit"
last_lines 'a device that stops answering' "$(head -n 4 "$shown")"

DEVICE=never-answers GRADLE=1 LINES_BEFORE_THE_END=0 TIME_LIMIT_SECONDS=60 \
  run 'a device that never answers' 1 "$gradle_ran"
last_lines 'a device that never answers' "The device's last test lines:
None were read."

DEVICE=refuses GRADLE=1 LINES_BEFORE_THE_END=6 TIME_LIMIT_SECONDS=60 run 'an adb that fails' 1 "$gradle_ran"
last_lines 'an adb that fails' "The device's last test lines:
None were read.
$(printf 'adb: error %d\n' 1 2 3 4 5)"

started_tests() {
  awk -v count="$1" 'BEGIN { for (i = 1; i <= count; i++) printf "12-25 16:20:15.200  %d  4120 I TestRunner: started: test%d(shop.CartTest)\n", 5000 + i, i }'
}

started_tests 500 >"$DEVICE_LOG"
last_lines 'a long run' "The device's last test lines:
$(started_tests 500 | tail -n 60)"

{ cat "$RECORDED"; started_tests 500; } >"$DEVICE_LOG"
last_lines 'a crash long before the end' "The device's last test lines:
$(grep 'Fatal signal' "$shown")
$(started_tests 500 | tail -n 59)"

{ grep -v 'Fatal signal' "$RECORDED"; started_tests 500; } >"$DEVICE_LOG"
last_lines 'an exception long before the end' "The device's last test lines:
$(grep AndroidRuntime "$shown")
$(started_tests 500 | tail -n 52)"

{
  grep -v 'Fatal signal' "$RECORDED"
  awk 'BEGIN { for (i = 1; i <= 100; i++) printf "12-25 16:20:09.500  4200  4200 E AndroidRuntime: Caused by: shop.Cause%d\n", i }'
  started_tests 500
} >"$DEVICE_LOG"
last_lines 'an exception with many causes' "The device's last test lines:
$(grep AndroidRuntime "$shown")
$(awk 'BEGIN { for (i = 1; i <= 12; i++) printf "12-25 16:20:09.500  4200  4200 E AndroidRuntime: Caused by: shop.Cause%d\n", i }')
$(started_tests 500 | tail -n 40)"

exit "$failed"
