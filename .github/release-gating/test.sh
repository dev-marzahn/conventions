#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  [ "$1 $2" = 'api --include' ] || exit 2
  [ "${api:-up}" = up ] || { printf 'HTTP/2.0 500 Internal Server Error\r\n\r\n{}'; exit 1; }
  endpoint=${3%%#*}
  if [[ $endpoint == repos/o/r/compare/* ]]; then
    compare_pattern='^repos/o/r/compare/([^.]+)\.\.\.([^?]+)\?per_page=1$'
    if [[ ! $endpoint =~ $compare_pattern ]] ||
      [ "${BASH_REMATCH[1]}" != "${compare_branch:-main}" ] ||
      [ "${compare_status:-identical}" = missing ]; then
      printf 'HTTP/2.0 404 Not Found\r\n\r\n{}'
      exit 1
    fi
    printf 'HTTP/2.0 200 OK\r\n\r\n{"status":"%s"}' "${compare_status:-identical}"
    exit 0
  fi
  pattern='^repos/o/r/actions/workflows/([^/]+)/runs\?head_sha=([^&]+)(&status=([a-z]+))?&per_page=100&page=1$'
  [[ $3 =~ $pattern ]] || exit 2
  workflow=${BASH_REMATCH[1]}
  commit=${BASH_REMATCH[2]}
  status=${BASH_REMATCH[4]}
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
  shift 5
  : >"$GITHUB_OUTPUT"
  : >"$GITHUB_STEP_SUMMARY"
  history=$history api=${api:-up} compare_branch=${compare_branch:-main} compare_status=${compare_status:-identical} \
    "$here/gate.sh" "$event" "$nightly" abc1234 "${on_lookup_error:-fail}" "$@" \
    >"$work/out" 2>"$work/err" || status=$?
  [ "$status:$(grep '^run-tests=' "$GITHUB_OUTPUT")" = "$expected" ] ||
    { echo "FAIL: $case: exit $status, output $(<"$GITHUB_OUTPUT") $(<"$work/out") $(<"$work/err")" >&2; failed=1; }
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

api=down gate 'an empty nightly workflow skips the nightly API lookup' push '' "$green" '0:run-tests=true'
compare_status=identical gate 'a tag at the tip of the default branch goes on' push nightly.yml "$green" '0:run-tests=false' main 100.2.0
compare_branch='stable%231' compare_status=identical gate 'a default branch with a hash is URL-encoded in the compare request' push nightly.yml "$green" '0:run-tests=false' 'stable#1' 100.2.0
compare_status=behind gate 'a tag behind the tip of the default branch goes on' push nightly.yml "$failed_only" '0:run-tests=true' main 100.2.0
compare_status=identical gate 'a non-Gradle tag on the default branch goes on without a nightly lookup' push '' "$green" '0:run-tests=true' main 100.2.0
for off_branch in ahead diverged missing; do
  compare_status=$off_branch gate "a tag $off_branch of the default branch is refused" push nightly.yml "$green" '1:' main 100.2.0
  grep -qxF '::error::Tag 100.2.0 (abc1234) is not on the default branch main' "$work/out" ||
    { echo "FAIL: $off_branch refusal did not name tag, commit and branch: $(<"$work/out")" >&2; failed=1; }
  [ ! -s "$GITHUB_OUTPUT" ] || { echo "FAIL: $off_branch refusal wrote outputs: $(<"$GITHUB_OUTPUT")" >&2; failed=1; }
done
compare_status=diverged gate 'a non-Gradle tag off the default branch is refused' push '' '' '1:' main 100.2.0
api=down gate 'a failed default-branch lookup fails closed' push nightly.yml "$green" '2:' main 100.2.0
[ ! -s "$GITHUB_OUTPUT" ] || { echo "FAIL: failed branch lookup wrote outputs: $(<"$GITHUB_OUTPUT")" >&2; failed=1; }

python3 -I -c '
import sys, yaml
from pathlib import Path

def expect(field, actual, expected):
    if actual != expected:
        sys.exit(f"FAIL: {field}: expected {expected!r}, got {actual!r}")

_, directory, consumer, judged_commit = sys.argv

def wiring(name, lookup_error):
    with (Path(directory) / f"{name}.yml").open() as workflow:
        doc = yaml.safe_load(workflow)
    inputs = doc[True]["workflow_call"]["inputs"]
    expect(f"{name}.inputs.detekt-task.default", inputs.get("detekt-task", {}).get("default"), "detektNonDebug")
    jobs = doc["jobs"]
    gate, = [s for s in jobs["gate"]["steps"] if s.get("id") == "gate"]
    expect(f"{name}.gate.on-lookup-error", gate.get("with", {}).get("on-lookup-error"), lookup_error)
    tests_step, = [s for s in jobs["tests"]["steps"] if s.get("uses") == "./.release-gating/.github/release-gating/tests"]
    expect(f"{name}.tests.detekt-task", tests_step.get("with", {}).get("detekt-task"), "${{ inputs.detekt-task }}")
    for job in ("tests", "device-tests"):
        checkouts = [step.get("with", {}) for step in jobs[job]["steps"]
                     if step.get("uses", "").startswith("actions/checkout@")
                     and step.get("with", {}).get("repository", consumer) == consumer]
        expect(f"{name}.{job} consumer checkout count", len(checkouts), 1)
        expect(f"{name}.{job} consumer checkout ref", checkouts[0].get("ref"), judged_commit)
    return jobs

nightly = wiring("nightly", "run-tests")
release = wiring("release", "fail")
for field in ("if", "strategy", "timeout-minutes"):
    expect(f"release.device-tests.{field} vs nightly", release["device-tests"].get(field), nightly["device-tests"][field])

nightly_env = yaml.safe_load((Path(directory) / "nightly.yml").read_text()).get("env", {})
for job in ("tests", "device-tests"):
    suite, = [s for s in nightly[job]["steps"] if s.get("uses") == f"./.release-gating/.github/release-gating/{job}"]
    env = {**nightly_env, **nightly[job].get("env", {}), **suite.get("env", {})}
    expect(f"nightly.{job} channel", env.get("ORG_GRADLE_PROJECT_conventionsChannel"), "nightly")
gating = Path(directory).parent / "release-gating"
for source in (Path(directory) / "release.yml", gating / "tests/action.yml", gating / "device-tests/action.yml",
               gating / "emulator/action.yml"):
    expect(f"{source.name} in {source.parent.name} names a channel", "conventionsChannel" in source.read_text(), False)

missing = {"gate", "tests", "device-tests"} - set(release["prepare"].get("needs", []))
if missing:
    sys.exit(f"FAIL: release.prepare.needs missing {sorted(missing)}")

promotion = yaml.safe_load((Path(directory) / "publish-promotion.yml").read_text())["jobs"]
for name, jobs in (("publish-promotion", promotion), ("release", release)):
    writers = [job for job, spec in jobs.items() if "write" in spec["permissions"].values()]
    environments = {job: spec["environment"] for job, spec in jobs.items() if "environment" in spec}
    expect(f"{name}: jobs that can write", writers, ["publish"])
    expect(f"{name}: environments", environments, {"publish": "release"})
    expect(f"{name}.publish.needs", jobs["publish"]["needs"], "prepare")
    expect(f"{name}.publish.if", jobs["publish"]["if"].replace(chr(39), chr(34)),
           "${{ !cancelled() && needs.prepare.result == \"success\" && !inputs.dry-run }}")
' "$here/../workflows" "\${{ github.repository }}" "\${{ needs.gate.outputs.commit }}" || failed=1

gate_action() {
  local case=$1 lookup_nightly=$2 nightly=$3 require_default_branch=$4 history=$5 expected=$6 status=0
  : >"$GITHUB_OUTPUT"
  : >"$GITHUB_STEP_SUMMARY"
  history=$history api=${api:-up} compare_branch=${compare_branch:-main} compare_status=${compare_status:-identical} \
    GITHUB_EVENT_NAME=${event:-push} \
    GITHUB_WORKFLOW_REF=${workflow_ref:-o/r/.github/workflows/nightly.yml@refs/heads/main} \
    python3 -I -c '
import os, re, subprocess, sys, yaml
from pathlib import Path

_, action_path, action_dir, lookup_nightly, nightly, require_default_branch, on_lookup_error, default_branch, tag = sys.argv
action = yaml.safe_load(Path(action_path).read_text())
inputs = {name: str(spec.get("default", "")) for name, spec in action.get("inputs", {}).items()}
overrides = {
    "lookup-nightly": lookup_nightly,
    "nightly-workflow": nightly,
    "require-default-branch": require_default_branch,
    "on-lookup-error": on_lookup_error,
}
unknown = sorted(set(overrides) - set(inputs))
if unknown:
    sys.exit(f"unknown action inputs: {unknown}")
inputs.update(overrides)
context = {
    "github.token": "test-token",
    "github.event.pull_request.head.sha || github.sha": "abc1234",
    "github.event.repository.default_branch": default_branch,
    "github.ref_name": tag,
    "github.action_path": action_dir,
    **{f"inputs.{name}": value for name, value in inputs.items()},
}

def resolve(match):
    expr = match.group(1).strip()
    if expr not in context:
        sys.exit(f"unknown action expression: {expr}")
    return context[expr]

step = action["runs"]["steps"][0]
env = os.environ.copy()
for name, raw in step.get("env", {}).items():
    env[name] = re.sub(r"\$\{\{(.*?)\}\}", resolve, str(raw))
sys.exit(subprocess.run(["bash", "-euo", "pipefail", "-c", step["run"]], env=env).returncode)
' "$here/gate/action.yml" "$here/gate" \
    "$lookup_nightly" "$nightly" "$require_default_branch" \
    "${on_lookup_error:-fail}" "${default_branch-main}" "${tag:-100.2.0}" \
    >"$work/out" 2>"$work/err" || status=$?
  [ "$status:$(grep '^run-tests=' "$GITHUB_OUTPUT")" = "$expected" ] ||
    { echo "FAIL: $case: exit $status, output $(<"$GITHUB_OUTPUT") $(<"$work/out") $(<"$work/err")" >&2; failed=1; }
}

gate_action 'gate action with lookup-nightly=true and empty nightly falls back to GITHUB_WORKFLOW_REF' \
  true '' false "$green" '0:run-tests=false'
api=down workflow_ref='o/r/.github/workflows/release.yml@refs/heads/main' \
  gate_action 'gate action with lookup-nightly=false skips nightly lookup' \
  false '' false "$green" '0:run-tests=true'
compare_status=diverged \
  gate_action 'gate action with require-default-branch refuses an off-branch tag' \
  true nightly.yml true "$green" '1:'
grep -qxF '::error::Tag 100.2.0 (abc1234) is not on the default branch main' "$work/out" ||
  { echo "FAIL: gate action off-branch refusal did not name tag, commit and branch: $(<"$work/out")" >&2; failed=1; }
compare_status=identical \
  gate_action 'gate action with require-default-branch and lookup-nightly=false passes on-branch tag' \
  false '' true "$green" '0:run-tests=true'
compare_status=diverged \
  gate_action 'gate action with require-default-branch=false skips the default-branch check' \
  true nightly.yml false "$green" '0:run-tests=false'
default_branch='' \
  gate_action 'gate action with require-default-branch=true and empty default branch fails closed' \
  true nightly.yml true "$green" '1:'
grep -qxF '::error::Could not determine the repository default branch for tag 100.2.0' "$work/out" ||
  { echo "FAIL: gate action empty default branch refusal did not name tag: $(<"$work/out")" >&2; failed=1; }
[ ! -s "$GITHUB_OUTPUT" ] || { echo "FAIL: gate action empty default branch refusal wrote outputs: $(<"$GITHUB_OUTPUT")" >&2; failed=1; }

gate_usage() {
  local case=$1 status=0
  shift
  "$here/gate.sh" "$@" >"$work/out" 2>"$work/err" || status=$?
  [ "$status" -eq 2 ] && grep -q '^gate: usage:' "$work/err" ||
    { echo "FAIL: $case: exit $status, stderr $(<"$work/err")" >&2; failed=1; }
}

gate_usage 'three arguments' push nightly.yml abc1234
gate_usage 'an unknown lookup choice' push nightly.yml abc1234 skip
gate_usage 'five arguments' push nightly.yml abc1234 fail main
gate_usage 'empty default branch' push nightly.yml abc1234 fail '' 100.2.0
gate_usage 'empty tag' push nightly.yml abc1234 fail main ''

"$here/test-promote.sh" || failed=1

exit "$failed"
