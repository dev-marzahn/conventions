#!/usr/bin/env bash
set -euo pipefail

usage='gate: usage: gate.sh <event> <nightly workflow file> <commit> <on a failed lookup: run-tests|fail>'
[ $# -eq 4 ] || { echo "$usage" >&2; exit 2; }
event=$1
nightly=$2
commit=$3
on_lookup_error=$4
[[ $on_lookup_error == run-tests || $on_lookup_error == fail ]] || { echo "$usage" >&2; exit 2; }

green_run=''
if [ "$event" != workflow_dispatch ]; then
  lookup=0
  runs=$("$(dirname "$0")/../prerelease/gh-get.sh" \
    "repos/$GITHUB_REPOSITORY/actions/workflows/$nightly/runs?head_sha=$commit&status=success&per_page=1") ||
    lookup=$?
  case $lookup in
    0) green_run=$(jq -r '.workflow_runs[0].html_url // empty' <<<"$runs") ;;
    1) ;;
    *)
      [ "$on_lookup_error" = run-tests ] || exit "$lookup"
      echo "::warning::Could not look up the nightly runs on $commit, so this run tests it." ;;
  esac
fi

echo "commit=$commit" >>"$GITHUB_OUTPUT"
if [ -n "$green_run" ]; then
  echo 'run-tests=false' >>"$GITHUB_OUTPUT"
  echo "Skipped the tests: the nightly $green_run already passed on $commit." >>"$GITHUB_STEP_SUMMARY"
else
  echo 'run-tests=true' >>"$GITHUB_OUTPUT"
fi
