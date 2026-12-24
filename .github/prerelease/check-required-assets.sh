#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'check-required-assets: usage: check-required-assets.sh <assets list> <required file names, one per line>' >&2; exit 2; }
assets_list=$1
required=$2

names=()
while IFS= read -r -d '' asset; do names+=("${asset##*/}"); done <"$assets_list"

is_attached() {
  local name
  for name in ${names[@]+"${names[@]}"}; do
    [ "$name" != "$1" ] || return 0
  done
  return 1
}

complete=true
while read -r name; do
  [ -n "$name" ] || continue
  is_attached "$name" || { echo "::error::Required file missing: $name"; complete=false; }
done <<<"$required"
"$complete"
