#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
export VITE_PLUS_INSTALLS
VITE_PLUS_INSTALLS=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$VITE_PLUS_INSTALLS"' EXIT

versions=$(jq -r 'keys_unsorted[]' "$here/vitest-of-vite-plus.json")
for version in $versions; do
  npm install --silent --no-audit --no-fund --ignore-scripts --prefix "$VITE_PLUS_INSTALLS/$version" "vite-plus@$version"
done

node --test "$here/verdict.test.mjs"
