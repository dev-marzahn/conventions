#!/usr/bin/env bash
set -euo pipefail

version=$(jq -r '
  ([.devEngines.packageManager] | flatten[] | select(.name? == "bun") | .version // empty),
  ((.packageManager // "") | capture("^bun@(?<version>[^+]+)").version)
' package.json | head -n 1)
[ -n "$version" ] || {
  echo "::error::package.json names no Bun version in devEngines.packageManager or packageManager: add one or set bun-version" >&2
  exit 1
}
echo "$version"
