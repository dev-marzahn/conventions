#!/usr/bin/env bash
set -euo pipefail

: "${SMOKE_DIR:?}" "${APPLICATION_ID:?}" "${CHANNEL:?}" "${ARTIFACT:?}"
here=$(cd "$(dirname "$0")" && pwd)

report() {
  local headline=$1 details=$2
  printf '## %s\n\n' "$headline"
  [ -z "$details" ] || printf '```text\n%s\n```\n\n' "$details"
  "$here/suspects.sh" "$CHANNEL" "$GITHUB_SERVER_URL/$GITHUB_REPOSITORY"
  printf '\nThe artifact `%s` of this run has the logs, and the R8 mapping if the app was built.\n' "$ARTIFACT"
}

collect_mappings() {
  local mapping
  find . -path '*/build/outputs/mapping/*' -name mapping.txt | while read -r mapping; do
    mkdir -p "$SMOKE_DIR/$(dirname "$mapping")"
    cp "$mapping" "$SMOKE_DIR/$mapping"
  done
}

fail() {
  local headline=$1 details=${2:-}
  echo "::error::$headline"
  collect_mappings
  report "$headline" "$details" >"$SMOKE_DIR/report.md"
  tee -a "$GITHUB_STEP_SUMMARY" <"$SMOKE_DIR/report.md"
  exit 1
}

failed_steps() {
  LC_ALL=C awk '$5 == "E" && $6 == "TestRunner:" { print substr($0, index($0, ": ") + 2) }' "$SMOKE_DIR/logcat.txt"
}

end_of_log() {
  tail -n 40 "$SMOKE_DIR/$1.log"
}

require_success() {
  local pass=$1 details=$2
  case $(<"$SMOKE_DIR/$pass.status") in
    0) ;;
    124 | 137) fail "The $pass failed: it ran out of time" "$details" ;;
    *) fail "The $pass failed" "$details" ;;
  esac
}

[ -e "$SMOKE_DIR/emulator-started" ] || fail 'The emulator never started'
[ -e "$SMOKE_DIR/walk.status" ] && [ -e "$SMOKE_DIR/logcat.txt" ] ||
  fail 'The emulator stopped before its log could be read'

finding=$(LC_ALL=C awk -v app="$APPLICATION_ID" -f "$here/app-failure.awk" "$SMOKE_DIR/logcat.txt")
case ${finding%%$'\n'*} in
  crash) fail "$APPLICATION_ID crashed" "${finding#*$'\n'}" ;;
  anr) fail "$APPLICATION_ID stopped responding (ANR)" "${finding#*$'\n'}" ;;
  never-started) fail "The walk failed: $APPLICATION_ID never started" "$(end_of_log walk)" ;;
esac

require_success walk "$(failed_steps; end_of_log walk)"
[ "$MONKEY_EVENTS" -eq 0 ] || require_success monkey "$(end_of_log monkey)"
