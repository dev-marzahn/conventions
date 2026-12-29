#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
recorded=$here/fixtures
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
ln -s "$here/fake-gh.sh" "$work/bin/gh"
export PATH="$work/bin:$PATH" GITHUB_REPOSITORY=o/r GITHUB_SERVER_URL=https://github.com
export FAKE_GH_RERUNS="$work/reruns"

run_on() {
  jq -nc --arg branch "$1" --argjson number "$2" --arg status "$3" \
    '{run_number: $number, status: $status, head_branch: $branch, html_url: "https://runs/\($number)"}'
}
this_run=$(run_on release/next 40 completed)
older_run=$(run_on release/next 39 completed)

failed=0
retry() {
  local case=$1 run_file=$2 expected_status=$3 expected_reruns=$4 expected_output=$5 status=0 reruns
  : >"$FAKE_GH_RERUNS"
  FAKE_GH_RUN=$run_file FAKE_GH_FAIL=${failing_call:-} \
    FAKE_GH_WORKFLOW_RUNS=$(jq -s . <<<"${other_runs:-}$this_run$older_run") \
    "$here/retry.sh" 7 40 5 release/next >"$work/out" 2>&1 || status=$?
  reruns=$(grep -c . "$FAKE_GH_RERUNS" || true)
  if [ "$status:$reruns" != "$expected_status:$expected_reruns" ] || ! grep -qF "$expected_output" "$work/out"; then
    printf 'FAIL: %s: exit %s, %s reruns, said: %s\n' "$case" "$status" "$reruns" "$(<"$work/out")" >&2
    failed=1
  fi
}
reruns() { retry "$1" "$2" 0 1 "Reran the failed jobs of [run 7](https://github.com/o/r/actions/runs/7), which GitHub never gave a runner: attempt $3 of 48."; }
leaves_alone() { retry "$1" "$2" 0 0 "Left [run 7](https://github.com/o/r/actions/runs/7) alone: $3."; }
fails() { retry "$1" "$2" 1 0 "$3"; }

changed() {
  jq "$1" "$recorded/50357559467.json" >"$work/run.json"
  echo "$work/run.json"
}

reruns 'the recorded run 50357559467' "$recorded/50357559467.json" 2
reruns 'the recorded run 51078953076' "$recorded/51078953076.json" 2
leaves_alone 'the recorded run 50279055114, whose APK job failed too' "$recorded/50279055114.json" \
  'job "Build canary APK" (failure) did not end for want of a runner'
leaves_alone 'the recorded run 50311150628, whose APK job failed after the unacquired job' "$recorded/50311150628.json" \
  'job "package / Build signed canary APK" (failure) did not end for want of a runner'

dmg='"package / Build canary DMG"'
leaves_alone 'a run with no failed job' "$(changed '.jobs |= map(select(.conclusion != "cancelled"))')" 'no job failed'
leaves_alone 'a job cancelled without a message' "$(changed '.annotations = {}')" \
  "job $dmg (cancelled) did not end for want of a runner"
leaves_alone 'a job a newer push cancelled' \
  "$(changed '.annotations[][].message = "Canceling since a higher priority waiting request for canary exists"')" \
  "job $dmg (cancelled) did not end for want of a runner"
leaves_alone 'a job that had a runner' "$(changed '.jobs[0].runner_id = 12')" \
  "job $dmg (cancelled) did not end for want of a runner"
leaves_alone 'a job that ran a step' "$(changed '.jobs[0].steps = [{name: "Set up job"}]')" \
  "job $dmg (cancelled) did not end for want of a runner"
leaves_alone 'a run someone already started again' \
  "$(changed '.jobs[0] += {status: "queued", conclusion: null} | .annotations = {}')" \
  "job $dmg (queued) did not end for want of a runner"

reruns 'the attempt before the last' "$(changed '.jobs[].run_attempt = 47')" 48
leaves_alone 'the last attempt' "$(changed '.jobs[].run_attempt = 48')" 'it was already tried 48 times'

leaves_alone 'a job that failed on the second page of jobs' \
  "$(changed '.jobs = [.jobs[0]] + [range(100) as $n | .jobs[1]] + [.jobs[1] + {name: "Last", conclusion: "failure"}]')" \
  'job "Last" (failure) did not end for want of a runner'
reruns 'an unacquired job on the second page of jobs' \
  "$(changed '.jobs = [range(100) as $n | .jobs[1]] + [.jobs[0]]')" 2

for status in queued in_progress completed; do
  other_runs=$(run_on release/next 41 "$status") leaves_alone "a newer $status run on the branch" "$(changed .)" \
    'a newer run of the workflow is on release/next: https://runs/41'
done
other_runs=$(run_on main 41 completed) reruns 'a newer run on another branch' "$(changed .)" 2

for call in /jobs /annotations /workflows/5/runs /rerun-failed-jobs; do
  failing_call=$call fails "a failed call to $call" "$(changed .)" "$call"
done

exit "$failed"
