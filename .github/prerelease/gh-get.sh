#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "gh-get: usage: gh-get.sh <endpoint>" >&2; exit 2; }

out_file=$(mktemp)
err_file=$(mktemp)
trap 'rm -f "$out_file" "$err_file"' EXIT

if gh api --include "$1" >"$out_file" 2>"$err_file"; then
  sed -e '1,/^\r\{0,1\}$/d' "$out_file"
  exit 0
fi

if head -n 1 "$out_file" | tr -d '\r' | grep -Eq '^HTTP/[0-9.]+ 404( |$)'; then
  exit 1
fi

cat "$err_file" >&2
exit 2
