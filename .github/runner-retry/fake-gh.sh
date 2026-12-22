#!/usr/bin/env bash
set -euo pipefail

if [[ -n $FAKE_GH_FAIL && $* == *"$FAKE_GH_FAIL"* ]]; then
  echo '{"message":"simulated failure","status":"500"}'
  echo 'gh: simulated failure (HTTP 500)' >&2
  exit 1
fi

actions=repos/o/r/actions
case "$*" in
  "api --paginate --slurp $actions/runs/7/jobs?per_page=100")
    jq '[{jobs: .jobs[:100]}, {jobs: .jobs[100:]}]' "$FAKE_GH_RUN" ;;
  'api repos/o/r/check-runs/'*'/annotations?per_page=100')
    job=${2#repos/o/r/check-runs/}
    jq --arg job "${job%%/*}" '.annotations[$job] // []' "$FAKE_GH_RUN" ;;
  "api $actions/workflows/5/runs?branch=release%2Fnext&per_page=100")
    jq '{workflow_runs: map(select(.head_branch == "release/next"))}' <<<"$FAKE_GH_WORKFLOW_RUNS" ;;
  "api --method POST $actions/runs/7/rerun-failed-jobs")
    echo rerun >>"$FAKE_GH_RERUNS"
    echo '{}' ;;
  *)
    echo "unexpected gh: $*" >&2
    exit 2 ;;
esac
