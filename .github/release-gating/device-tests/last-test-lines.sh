#!/usr/bin/env bash
set -euo pipefail

: "${DEVICE_LOG:?}"

resume_commands=$(uuidgen)
trap 'echo "::$resume_commands::"' EXIT
echo "::stop-commands::$resume_commands"
echo "The device's last test lines:"
lines=$(awk -v most_lines=60 -v most_crash_lines=20 -f "$(dirname "$0")/test-lines.awk" "$DEVICE_LOG")
if [ -n "$lines" ]; then
  printf '%s\n' "$lines"
else
  echo "None were read."
  awk '!seen[$0]++ && ++distinct <= 5 { print substr($0, 1, 300) }' "$DEVICE_LOG.errors"
fi
