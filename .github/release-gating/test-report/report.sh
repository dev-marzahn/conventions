#!/usr/bin/env bash
set -euo pipefail

action=$(dirname "$0")
errors=$(mktemp)
trap 'rm -f "$errors"' EXIT

"$action/to-summary-and-log.sh" python3 -I -X utf8 "$action/report.py" "$@" "$errors"
if [[ -s $errors ]]; then
  cat "$errors"
  exit 1
fi
