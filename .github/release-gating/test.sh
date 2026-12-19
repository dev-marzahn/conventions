#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  pattern='^repos/o/r/actions/workflows/([^/]+)/runs\?head_sha=([^&]+)(&status=([a-z]+))?&per_page=1$'
  [ "$1 $2" = 'api --include' ] && [[ $3 =~ $pattern ]] || exit 2
  workflow=${BASH_REMATCH[1]}
  commit=${BASH_REMATCH[2]}
  status=${BASH_REMATCH[4]}
  [ "${api:-up}" = up ] || { printf 'HTTP/2.0 500 Internal Server Error\r\n\r\n{}'; exit 1; }
  [ "$workflow" = nightly.yml ] || { printf 'HTTP/2.0 404 Not Found\r\n\r\n{}'; exit 1; }
  printf 'HTTP/2.0 200 OK\r\n\r\n'
  while read -r run_commit conclusion id; do
    [ "$run_commit" = "$commit" ] && [ "${status:-$conclusion}" = "$conclusion" ] &&
      printf '{"workflow_runs":[{"html_url":"https://runs/%s"}]}' "$id" && exit 0
  done <<<"$history"
  printf '{"workflow_runs":[]}'
  exit 0
fi

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
ln -s "$here/test.sh" "$work/bin/gh"
export PATH="$work/bin:$PATH" GITHUB_REPOSITORY=o/r GITHUB_OUTPUT="$work/output" GITHUB_STEP_SUMMARY="$work/summary"

failed=0
gate() {
  local case=$1 event=$2 nightly=$3 history=$4 expected=$5 status=0
  : >"$GITHUB_OUTPUT"
  : >"$GITHUB_STEP_SUMMARY"
  history=$history api=${api:-up} "$here/gate.sh" "$event" "$nightly" abc1234 "${on_lookup_error:-fail}" \
    >"$work/out" 2>"$work/err" || status=$?
  [ "$status:$(grep '^run-tests=' "$GITHUB_OUTPUT")" = "$expected" ] ||
    { echo "FAIL: $case: exit $status, output $(<"$GITHUB_OUTPUT") $(<"$work/err")" >&2; failed=1; }
}

green='abc1234 failure 1
abc1234 success 2'
failed_only='abc1234 failure 1'
green_elsewhere='def5678 success 3'

gate 'a scheduled nightly on a commit with a green nightly skips' schedule nightly.yml "$green" '0:run-tests=false'
grep -qxF 'Skipped the tests: the nightly https://runs/2 already passed on abc1234.' "$GITHUB_STEP_SUMMARY" ||
  { echo "FAIL: a skip does not name the green run: $(<"$GITHUB_STEP_SUMMARY")" >&2; failed=1; }
gate 'a scheduled nightly on a commit whose only nightly failed runs' schedule nightly.yml "$failed_only" '0:run-tests=true'
[ ! -s "$GITHUB_STEP_SUMMARY" ] || { echo 'FAIL: a run claims a skip in its summary' >&2; failed=1; }
grep -qxF 'commit=abc1234' "$GITHUB_OUTPUT" ||
  { echo "FAIL: the gate does not name the commit the tests check out: $(<"$GITHUB_OUTPUT")" >&2; failed=1; }
gate 'a scheduled nightly on an untested commit runs' schedule nightly.yml '' '0:run-tests=true'
gate 'a green nightly on another commit does not count' schedule nightly.yml "$green_elsewhere" '0:run-tests=true'
gate 'a manual nightly on a commit with a green nightly runs' workflow_dispatch nightly.yml "$green" '0:run-tests=true'
api=down gate 'a manual nightly asks nothing of the API' workflow_dispatch nightly.yml "$green" '0:run-tests=true'
gate 'a release on a commit with a green nightly skips the tests' push nightly.yml "$green" '0:run-tests=false'
gate 'a release on a commit whose only nightly failed runs the tests' push nightly.yml "$failed_only" '0:run-tests=true'
gate 'a green run of another workflow does not count' push canary.yml "$green" '0:run-tests=true'
api=down gate 'a failed lookup fails a gate that must fail closed' push nightly.yml "$green" '2:'
api=down on_lookup_error=run-tests gate 'a failed lookup runs the tests of a gate that may' schedule nightly.yml "$green" \
  '0:run-tests=true'
grep -q '^::warning::Could not look up' "$work/out" ||
  { echo 'FAIL: a failed lookup that runs the tests warns of nothing' >&2; failed=1; }
wiring() {
  python3 -I -c '
import sys, yaml
with open(sys.argv[1]) as workflow:
    jobs = yaml.safe_load(workflow)["jobs"]
gate, = [s for s in jobs["gate"]["steps"] if s.get("id") == "gate"]
checkouts = [jobs[job]["steps"][0] for job in ("tests", "device-tests")]
print(gate["with"]["on-lookup-error"], *[c["uses"].split("@")[0] + " " + c["with"]["ref"] for c in checkouts],
      *sorted(jobs.get("publish", {}).get("needs", [])))' \
    "$here/../workflows/$1.yml"
}
judged="actions/checkout \${{ needs.gate.outputs.commit }}"
[ "$(wiring nightly)" = "run-tests $judged $judged" ] ||
  { echo "FAIL: the nightly gate or its tests checkouts are wired wrong: $(wiring nightly)" >&2; failed=1; }
[ "$(wiring release)" = "fail $judged $judged device-tests gate tests" ] ||
  { echo "FAIL: the release gate, its tests checkouts or what publish waits on are wired wrong: $(wiring release)" >&2
    failed=1; }
"$here/gate.sh" push nightly.yml abc1234 >/dev/null 2>&1 && { echo 'FAIL: three arguments pass' >&2; failed=1; }
"$here/gate.sh" push nightly.yml abc1234 skip >/dev/null 2>&1 && { echo 'FAIL: an unknown lookup choice passes' >&2; failed=1; }

exit "$failed"
