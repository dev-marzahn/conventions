#!/usr/bin/env bash
set -euo pipefail

: "${SMOKE_DIR:?}" "${APPLICATION_ID:?}" "${MONKEY_EVENTS:?}" "${MONKEY_SEED:?}"
[ $# -eq 1 ] || { echo 'usage: run.sh <walk-script>' >&2; exit 2; }
walk_script=$1

save_log() {
  adb logcat -b all -d -v threadtime >"$SMOKE_DIR/logcat.partial"
  mv "$SMOKE_DIR/logcat.partial" "$SMOKE_DIR/logcat.txt"
}

surface_pending_anr() {
  adb shell input keyevent KEYCODE_UNKNOWN || true
}

run_pass() {
  local pass=$1 status=0
  "$pass" 2>&1 | tee "$SMOKE_DIR/$pass.log" || status=$?
  echo "$status" >"$SMOKE_DIR/$pass.status"
  surface_pending_anr
  [ "$status" -eq 0 ]
}

walk() {
  "$walk_script"
}

monkey() {
  timeout --kill-after=60 "$((20 * 60))" \
    adb shell monkey -p "$APPLICATION_ID" -s "$MONKEY_SEED" --throttle 50 --pct-syskeys 0 \
    --ignore-crashes --ignore-timeouts --ignore-security-exceptions "$MONKEY_EVENTS"
}

touch "$SMOKE_DIR/emulator-started"
trap save_log EXIT
adb logcat -b main,system,crash,events -G 16M
adb shell settings put global hide_error_dialogs 1

if run_pass walk && [ "$MONKEY_EVENTS" -gt 0 ]; then
  run_pass monkey || true
fi
