#!/usr/bin/env bash
set -euo pipefail

version_and_label=$("$(dirname "$0")/../app-build/check-inputs.sh")
read -r version label <<<"$version_and_label"

{
  echo "version=$version"
  echo "label=$label"
} >>"$GITHUB_OUTPUT"
