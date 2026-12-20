#!/usr/bin/env bash
set -euo pipefail

usage='gate: usage: gate.sh <event> <nightly workflow file> <commit> <on a failed lookup: run-tests|fail> [<default branch> <tag>]'
[ $# -eq 4 ] || [ $# -eq 6 ] || { echo "$usage" >&2; exit 2; }
event=$1
nightly=$2
commit=$3
on_lookup_error=$4
default_branch=${5:-}
tag=${6:-}
[[ $on_lookup_error == run-tests || $on_lookup_error == fail ]] || { echo "$usage" >&2; exit 2; }
if [ $# -eq 6 ]; then
  [ -n "$default_branch" ] && [ -n "$tag" ] || { echo "$usage" >&2; exit 2; }
fi

if [ -n "$default_branch" ]; then
  encoded_branch=$(jq -rn --arg branch "$default_branch" '$branch | @uri')
  compare_lookup=0
  compare=$("$(dirname "$0")/../prerelease/gh-get.sh" \
    "repos/$GITHUB_REPOSITORY/compare/$encoded_branch...$commit?per_page=1") ||
    compare_lookup=$?
  compare_status=''
  case $compare_lookup in
    0) compare_status=$(jq -r '.status // empty' <<<"$compare") ;;
    1) ;;
    *) exit "$compare_lookup" ;;
  esac
  if [[ $compare_status != identical && $compare_status != behind ]]; then
    echo "::error::Tag $tag ($commit) is not on the default branch $default_branch"
    exit 1
  fi
fi

green_run=''
if [ "$event" != workflow_dispatch ] && [ -n "$nightly" ]; then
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
