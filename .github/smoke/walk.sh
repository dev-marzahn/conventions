#!/usr/bin/env bash
set -euo pipefail

: "${SMOKE_TASK:?}"

exec timeout --kill-after=60 "$((40 * 60))" \
  ./gradlew "$SMOKE_TASK" -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
