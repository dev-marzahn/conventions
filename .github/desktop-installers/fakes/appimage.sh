#!/usr/bin/env bash
set -euo pipefail

printf '%s|' "$@" >"$CALLS"
echo AppImage >"$4"
