#!/usr/bin/env bash
set -euo pipefail

: "${WALK_MODULE:?}" "${VARIANT:?}" "${WALK_LIMIT_SECONDS:?}"

last_test_lines() {
  timeout 30 adb logcat -d -v threadtime -s TestRunner | tail -n 5
}

status=0
timeout --kill-after=60 "$WALK_LIMIT_SECONDS" ./kotlin test -m "$WALK_MODULE" -v "$VARIANT" || status=$?
case $status in
  124 | 137)
    printf '\nThe walk was ended at its limit of %s seconds. Its last test lines on the device:\n' "$WALK_LIMIT_SECONDS"
    last_test_lines || echo 'The device did not answer.'
    ;;
esac
exit "$status"
