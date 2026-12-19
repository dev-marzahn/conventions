#!/usr/bin/env bash
set -euo pipefail

root=$(mktemp -d "$RUNNER_TEMP/release.XXXXXXXX")
mkdir "$root/assets"
printf 'ASSETS_DIR=%s/assets\nNOTES_FILE=%s/notes.md\n' "$root" "$root" >>"$GITHUB_ENV"
