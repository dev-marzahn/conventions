#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || {
  echo 'green-nightlies: usage: green-nightlies.sh <nightly workflow file> <commit>' >&2
  echo 'prints the successful runs on the commit, newest first, one JSON object per line' >&2
  echo 'exits 1 when the repository has no such workflow, 2 when the lookup fails' >&2
  exit 2
}
workflow=$1
commit=$2
page_size=100

page=1
found=$page_size
while [ "$found" -eq "$page_size" ]; do
  runs=$("$(dirname "$0")/../prerelease/gh-get.sh" \
    "repos/$GITHUB_REPOSITORY/actions/workflows/$workflow/runs?head_sha=$commit&status=success&per_page=$page_size&page=$page")
  jq -c '.workflow_runs[]' <<<"$runs"
  found=$(jq '.workflow_runs | length' <<<"$runs")
  page=$((page + 1))
done
