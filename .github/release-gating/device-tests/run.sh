#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 0 ] || { echo 'usage: run.sh <command that runs the tests on the connected device>...' >&2; exit 2; }
: "${DEVICE_LOG:?}" "${JOB_STARTED_AT:?}" "${TIME_LIMIT_SECONDS:?}" "${KILL_AFTER_SECONDS:?}"

follow_device_log() {
  while true; do
    adb logcat -v threadtime -s TestRunner AndroidTestOrchestrator TestRunnable OdoInstrResultPrinter \
      AndroidRuntime:E libc:F >>"$DEVICE_LOG" 2>>"$DEVICE_LOG.errors" || true
    sleep 1
  done
}

set -m
follow_device_log &
follower_group=$!
set +m
trap 'kill -- "-$follower_group"' EXIT

ends_at=$((JOB_STARTED_AT + TIME_LIMIT_SECONDS))
remaining=$((ends_at - $(date +%s)))
status=0
timeout --kill-after="$KILL_AFTER_SECONDS" "$((remaining > 0 ? remaining : 1))" "$@" || status=$?

if [ "$status" -ne 0 ] && [ "$(date +%s)" -ge "$ends_at" ]; then
  printf '\n::error::The device tests were ended at their time limit.\n'
fi
exit "$status"
