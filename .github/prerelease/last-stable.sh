#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || [ $# -eq 2 ] || { echo "last-stable: usage: last-stable.sh <commit> [<version whose tag does not count>]" >&2; exit 2; }
commit=$1
uncounted=${2:-}

git rev-parse --verify --quiet "$commit^{commit}" >/dev/null ||
  { echo "last-stable: not a commit: $commit" >&2; exit 2; }

git tag --merged "$commit" |
  awk -v uncounted="$uncounted" '$0 != uncounted && $0 != "v" uncounted' |
  "$(dirname "$0")/highest-stable.sh"
