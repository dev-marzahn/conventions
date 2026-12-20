#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "last-stable: usage: last-stable.sh <commit>" >&2; exit 2; }
commit=$1

git rev-parse --verify --quiet "$commit^{commit}" >/dev/null ||
  { echo "last-stable: not a commit: $commit" >&2; exit 2; }

git tag --merged "$commit" |
  awk '/^v?[0-9]+\.[0-9]+\.[0-9]+$/ { version = $0; sub(/^v/, "", version); print version, $0 }' |
  sort -V -k 1,1 | tail -n 1 | cut -d ' ' -f 2
