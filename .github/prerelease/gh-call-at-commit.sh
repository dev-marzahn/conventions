#!/usr/bin/env bash
set -euo pipefail

[ $# -ge 5 ] || {
  echo 'gh-call-at-commit: usage: gh-call-at-commit.sh <owner/repo> <commit> <caller> <label> <gh-arg>...' >&2
  echo 'exits 3 and prints the newest commit of the default branch when GitHub refuses the call for its workflow files' >&2
  exit 2
}
repository=$1
commit=$2
shift 2
scripts=$(dirname "$0")

errors=$(mktemp)
trap 'rm -f "$errors"' EXIT

status=0
"$scripts/gh-call.sh" "$@" 2>"$errors" || status=$?
cat "$errors" >&2
[ "$status" -ne 0 ] || exit 0
grep -Eq 'Resource not accessible by integration \(HTTP 403\)|\(HTTP 404\)' "$errors" || exit "$status"
newest=$("$scripts/overtaken-by.sh" "$repository" "$commit")
[ -n "$newest" ] || exit "$status"
echo "$newest"
exit 3
