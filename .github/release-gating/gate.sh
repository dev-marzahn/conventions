#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'gate: usage: gate.sh <event> <nightly workflow file> <commit>' >&2; exit 2; }
event=$1
nightly=$2
commit=$3

green_run=''
if [ "$event" != workflow_dispatch ]; then
  runs=$("$(dirname "$0")/../prerelease/gh-get.sh" \
    "repos/$GITHUB_REPOSITORY/actions/workflows/$nightly/runs?head_sha=$commit&status=success&per_page=1") ||
    [ $? -eq 1 ]
  green_run=$(jq -r '.workflow_runs[0].html_url // empty' <<<"$runs")
fi

if [ -n "$green_run" ]; then
  echo 'run-tests=false' >>"$GITHUB_OUTPUT"
  echo "Skipped the tests: the nightly $green_run already passed on $commit." >>"$GITHUB_STEP_SUMMARY"
else
  echo 'run-tests=true' >>"$GITHUB_OUTPUT"
fi
