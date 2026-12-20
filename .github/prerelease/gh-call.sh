#!/usr/bin/env bash
set -euo pipefail

[ $# -ge 3 ] || { echo 'gh-call: usage: gh-call.sh <caller> <label> <gh-arg>...' >&2; exit 2; }
caller=$1
label=$2
shift 2

out_file=$(mktemp)
err_file=$(mktemp)
trap 'rm -f "$out_file" "$err_file"' EXIT

status=0
gh "$@" >"$out_file" 2>"$err_file" || status=$?
if [ "$status" -ne 0 ]; then
  printf '%s: %s failed (exit %d)\n' "$caller" "$label" "$status" >&2
  if [ -s "$err_file" ]; then cat "$err_file" >&2; fi
  if [ -s "$out_file" ]; then cat "$out_file" >&2; fi
  exit "$status"
fi
if [ -s "$err_file" ]; then cat "$err_file" >&2; fi
cat "$out_file"
