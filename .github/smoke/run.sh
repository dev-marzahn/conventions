#!/usr/bin/env bash
set -euo pipefail

: "${SMOKE_DIR:?}" "${SMOKE_TASK:?}" "${APPLICATION_ID:?}" "${MONKEY_EVENTS:?}" "${MONKEY_SEED:?}"

save_log() {
  adb logcat -b all -d -v threadtime >"$SMOKE_DIR/logcat.partial"
  mv "$SMOKE_DIR/logcat.partial" "$SMOKE_DIR/logcat.txt"
}

record() {
  local pass=$1 status=0
  shift
  "$@" 2>&1 | tee "$SMOKE_DIR/$pass.log" || status=$?
  echo "$status" >"$SMOKE_DIR/$pass.status"
  [ "$status" -eq 0 ]
}

surface_pending_anr() {
  adb shell input keyevent KEYCODE_UNKNOWN || true
}

walk() {
  timeout --kill-after=60 "$((40 * 60))" \
    ./gradlew "$SMOKE_TASK" -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
}

monkey() {
  timeout --kill-after=60 "$((20 * 60))" \
    adb shell monkey -p "$APPLICATION_ID" -s "$MONKEY_SEED" --throttle 50 --pct-syskeys 0 \
    --ignore-crashes --ignore-timeouts --ignore-security-exceptions "$MONKEY_EVENTS"
}

touch "$SMOKE_DIR/emulator-started"
trap save_log EXIT
adb logcat -G 16M
adb shell settings put global hide_error_dialogs 1

if record walk walk; then
  surface_pending_anr
  if [ "$MONKEY_EVENTS" -gt 0 ]; then
    record monkey monkey || true
    surface_pending_anr
  fi
fi
