#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 4 ] || {
  echo "pack: usage: pack.sh <package directory> <npm version> <build command> <destination>" >&2
  exit 2
}
package=$1 version=$2 build_command=$3 destination=$4
manifest=$package/package.json

bun install --frozen-lockfile

versioned=$(jq --arg version "$version" '.version = $version' "$manifest")
printf '%s\n' "$versioned" >"$manifest"

bash -euo pipefail -c "$build_command"

cd "$package"
bun pm pack --destination "$destination"
