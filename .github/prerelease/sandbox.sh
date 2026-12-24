#!/usr/bin/env bash

source_repository=dev-marzahn/conventions
sandbox=dev-marzahn/conventions-sandbox
releases=repos/$sandbox/releases
program=$(basename "$0" .sh)
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

die() { echo "$program: $*" >&2; exit 1; }

require_commit_argument() {
  [ $# -eq 1 ] || { echo "usage: $program.sh <pushed commit of $source_repository> (it publishes only to $sandbox)" >&2; exit 2; }
  [[ $1 =~ ^[0-9a-f]{7,40}$ ]] || { echo "$program: not a commit SHA: $1" >&2; exit 2; }
}

create_work_directory() {
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  checkout=$work/sandbox
}

call() { "$scripts/gh-call.sh" "$program" "$@"; }

find_tested_commit() {
  local error=$work/lookup-error
  if gh api "repos/$source_repository/commits/$1" --jq .sha 2>"$error"; then return; fi
  if grep -Eq '\(HTTP (404|422)\)' "$error"; then
    die "could not find commit $1 of $source_repository on GitHub; is it pushed?"
  fi
  die "could not look up commit $1 of $source_repository: $(<"$error")"
}

conclusion_of() {
  local run_url=$1 run=${1##*/} conclusion
  gh run watch "$run" --repo "$sandbox" >/dev/null || echo "$program: lost sight of $run_url" >&2
  conclusion=$(gh run view "$run" --repo "$sandbox" --json status,conclusion \
    --jq 'select(.status == "completed") | .conclusion') || conclusion=''
  [ -n "$conclusion" ] || die "could not follow the run to its end, so its result is unknown: $run_url"
  echo "$conclusion"
}

wait_for_unfinished_runs() {
  local unfinished run_url
  unfinished=$(call 'listing the runs' run list --repo "$sandbox" --json url,status --jq '.[] | select(.status != "completed") | .url')
  for run_url in $unfinished; do
    echo "Waiting for an earlier run: $run_url"
    conclusion_of "$run_url" >/dev/null
  done
}

query_run() {
  local run_url=$1 field=$2 filter=$3
  call "reading the $field of $run_url" run view "${run_url##*/}" --repo "$sandbox" --json "$field" --jq "$filter"
}

failed_jobs_of() {
  query_run "$1" jobs '[.jobs[] | select(.conclusion == "failure") | .name | split(" / ")[0]] | join(" ")'
}

list_releases() {
  call "GET $releases" api --paginate --slurp "$releases?per_page=100"
}

in_sandbox() { git -C "$checkout" "$@"; }

clone_sandbox() { gh repo clone "$sandbox" "$checkout" -- --quiet --branch main; }

newest_commit() { in_sandbox rev-parse HEAD; }

merge_change() {
  in_sandbox add --all
  in_sandbox commit --quiet --allow-empty -m "$1" -m '[skip ci]'
  in_sandbox push --quiet origin HEAD:refs/heads/main
}

wait_until() {
  local expected=$1
  shift
  for _ in {1..75}; do
    if "$@"; then return; fi
    sleep 4
  done
  die "waited five minutes in vain until $expected"
}

main_has_workflows() {
  local commit=$1 workflow
  shift
  [ "$(gh api "repos/$sandbox/commits/main" --jq .sha)" = "$commit" ] || return
  for workflow in "$@"; do
    gh workflow view "$workflow" --repo "$sandbox" >/dev/null 2>&1 || return
  done
}

wait_until_installed() {
  local newest
  newest=$(newest_commit)
  wait_until "GitHub shows $* of https://github.com/$sandbox/commit/$newest" main_has_workflows "$newest" "$@"
}

is_readable() { gh run view "${1##*/}" --repo "$sandbox" --json status >/dev/null 2>&1; }

start_run() {
  local workflow=$1 run_url
  shift
  run_url=$(call "starting $workflow" workflow run "$workflow" --repo "$sandbox" --ref main "$@" |
    grep -Eo "https://github.com/$sandbox/actions/runs/[0-9]+") || die "GitHub returned no run for $workflow"
  wait_until "the started run can be read: $run_url" is_readable "$run_url"
  echo "$run_url"
}

expect_conclusion() {
  local expected=$1 run_url=$2 conclusion
  conclusion=$(conclusion_of "$run_url")
  [ "$conclusion" = "$expected" ] || die "expected the run to end in $expected, not in $conclusion: $run_url"
}

next_major() {
  local highest first_major=100
  highest=$(in_sandbox tag | "$scripts/highest-stable.sh") || return
  highest=${highest#v}
  highest=${highest%%.*}
  echo $((highest < first_major ? first_major : highest + 1))
}
