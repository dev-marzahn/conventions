#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 4 ] || { echo 'retry: usage: retry.sh <run id> <run number> <workflow id> <head branch>' >&2; exit 2; }
run=$1
run_number=$2
workflow=$3
branch=$4

max_attempts=48
actions=repos/$GITHUB_REPOSITORY/actions
run_link="[run $run]($GITHUB_SERVER_URL/$GITHUB_REPOSITORY/actions/runs/$run)"

call() { "$(dirname "$0")/../prerelease/gh-call.sh" retry "$*" api "$@"; }

leave_alone() {
  echo "Left $run_link alone: $1."
  exit 0
}

jobs=$(call --paginate --slurp "$actions/runs/$run/jobs?per_page=100" | jq 'map(.jobs[])')

failed_jobs=$(jq -c '.[] | select(.conclusion | IN("success", "skipped") | not)' <<<"$jobs")
[ -n "$failed_jobs" ] || leave_alone 'no job failed'

attempt=$(jq 'map(.run_attempt) | max' <<<"$jobs")
[ "$attempt" -lt "$max_attempts" ] || leave_alone "it was already tried $attempt times"

while read -r job; do
  annotations=$(call "repos/$GITHUB_REPOSITORY/check-runs/$(jq .id <<<"$job")/annotations?per_page=100")
  never_acquired=$(jq --argjson annotations "$annotations" '
    .runner_id == 0 and .steps == [] and
    any($annotations[]; .message | contains("was not acquired by Runner"))
  ' <<<"$job")
  [ "$never_acquired" = true ] ||
    leave_alone "$(jq -r '"job \"\(.name)\" (\(.conclusion // .status))"' <<<"$job") did not end for want of a runner"
done <<<"$failed_jobs"

encoded_branch=$(jq -rn --arg branch "$branch" '$branch | @uri')
newer_run=$(call "$actions/workflows/$workflow/runs?branch=$encoded_branch&per_page=100" |
  jq -r --argjson run_number "$run_number" 'first(.workflow_runs[] | select(.run_number > $run_number) | .html_url) // empty')
[ -z "$newer_run" ] || leave_alone "a newer run of the workflow is on $branch: $newer_run"

call --method POST "$actions/runs/$run/rerun-failed-jobs" >/dev/null
echo "Reran the failed jobs of $run_link, which GitHub never gave a runner: attempt $((attempt + 1)) of $max_attempts."
