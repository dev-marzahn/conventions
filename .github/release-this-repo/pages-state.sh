#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::pages-state: $*" >&2; exit 1; }
usage() { echo 'pages-state: usage: pages-state.sh <owner/repo>' >&2; exit 2; }

[ $# -eq 1 ] || usage
repository=$1
err_file=$(mktemp)
trap 'rm -f "$err_file"' EXIT
deploys_from_gh_pages='.build_type == "legacy" and .source.branch == "gh-pages" and .source.path == "/"'

if state=$(gh api "repos/$repository/pages" --jq "if $deploys_from_gh_pages then \"ready\" else \"elsewhere\" end" 2>"$err_file"); then
  echo "$state"
elif grep -Fq 'HTTP 404' "$err_file"; then
  echo off
else
  die "failed to check GitHub Pages for $repository: $(<"$err_file")"
fi
