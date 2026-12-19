#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "last-stable: usage: last-stable.sh <commit>" >&2; exit 2; }
commit=$1

stable_tag=$(git tag --merged "$commit" | grep -E '^v?[0-9]+\.[0-9]+\.[0-9]+$' |
  awk '{ version = $0; sub(/^v/, "", version); print version, $0 }' | sort -V -k 1,1 | tail -n 1 | cut -d ' ' -f 2 || true)
[ -n "$stable_tag" ] || { echo "last-stable: no X.Y.Z or vX.Y.Z tag is reachable from $commit" >&2; exit 1; }
echo "$stable_tag"
