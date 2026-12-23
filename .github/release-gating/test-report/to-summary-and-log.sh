#!/usr/bin/env bash
set -euo pipefail
exec 2>&1

resume_commands=$(uuidgen)
trap 'echo "::$resume_commands::"' EXIT
echo "::stop-commands::$resume_commands"
"$@" | tee -a "$GITHUB_STEP_SUMMARY"
