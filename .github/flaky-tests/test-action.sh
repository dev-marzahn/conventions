#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

mkdir -p "$work/bin" "$work/action/flaky-tests/vitest" "$work/temp"
ln -s "$here/fake-gh.sh" "$work/bin/gh"
ln -s "$here/../prerelease" "$work/action/prerelease"
cp "$here/action.yml" "$here/run-vitest.sh" "$here/judge.sh" "$work/action/flaky-tests"
cat >"$work/action/flaky-tests/vitest/verdict.mjs" <<'EOF'
import { mkdirSync, readFileSync, readdirSync, writeFileSync } from "node:fs";

const { FLAKY_TESTS_RESULTS, FLAKY_TESTS_PACKAGES, FLAKY_TESTS_UNREAD_FILES, FLAKY_TESTS_RUN_STATUS } = process.env;
const failures = readdirSync(FLAKY_TESTS_RESULTS).map((name) => JSON.parse(readFileSync(`${FLAKY_TESTS_RESULTS}/${name}`)));
console.log(`status=${FLAKY_TESTS_RUN_STATUS} packages=${FLAKY_TESTS_PACKAGES} unread=${FLAKY_TESTS_UNREAD_FILES}`);
console.log(`verdict token=${process.env.GH_TOKEN ?? "none"}`);
if (process.env.VERDICT === "breaks" || FLAKY_TESTS_RUN_STATUS !== "0") process.exit(1);
if (process.env.VERDICT !== "missing") {
  mkdirSync("build/flaky-tests", { recursive: true });
  writeFileSync("build/flaky-tests/verdict.json", JSON.stringify({ failures }));
}
EOF

git init -q --bare "$work/origin"
git init -q -b main "$work/repo"
cd "$work/repo"
git -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m first
git remote add origin "$work/origin"
git push -q origin main

export PATH="$work/bin:$PATH" FAKE_GITHUB="$work/github.json" GITHUB_STEP_SUMMARY="$work/summary" RUNNER_TEMP="$work/temp" \
  GITHUB_REPOSITORY=o/r GITHUB_SERVER_URL=https://github.com GITHUB_RUN_ID=7 GITHUB_RUN_ATTEMPT=1

action() {
  python3 -I - "$work/action/flaky-tests" "$@" <<'EOF'
import os, re, subprocess, sys, yaml

folder, *given = sys.argv[1:]
with open(f"{folder}/action.yml") as file:
    action = yaml.safe_load(file)
values = {f"inputs.{name}": spec.get("default", "") for name, spec in action["inputs"].items()}
values |= {"github.token": "secret-token", "github.event.repository.default_branch": os.environ.get("BRANCH", "main")}
values |= {f"inputs.{name}": value for name, value in (pair.split("=", 1) for pair in given)}
for step in action["runs"]["steps"]:
    env = {name: re.sub(r"\$\{\{ (.+?) \}\}", lambda found: values[found[1]], value) for name, value in step["env"].items()}
    ran = subprocess.run(
        ["bash", "-eo", "pipefail", "-c", step["run"]],
        env={**os.environ, **env, "GITHUB_ACTION_PATH": folder},
    )
    if ran.returncode:
        sys.exit(1)
EOF
}

failed=0
complain() { echo "FAIL: $case: $*: $(<"$work/out")" >&2; failed=1; }

new_case() {
  case=$1
  echo '{"labels": [], "issues": []}' >"$FAKE_GITHUB"
}

run_action() {
  local expected=$1 status=0
  shift
  : >"$GITHUB_STEP_SUMMARY"
  FAKE_GH_REFUSE=${refused:-} action "$@" >"$work/out" 2>&1 || status=$?
  case $expected in
    passes) [ "$status" -eq 0 ] || complain "exit $status" ;;
    fails) [ "$status" -ne 0 ] || complain 'it passed' ;;
  esac
}

log_has() { grep -qF -- "$1" "$work/out" || complain "no '$1' in the log"; }
summary_has() { grep -qF -- "$1" "$GITHUB_STEP_SUMMARY" || complain "no '$1' in the summary"; }
github_has() { jq -e "$1" "$FAKE_GITHUB" >/dev/null || complain "GitHub does not have $1"; }

failing_test() {
  printf '%s' "echo '{\"test\": \"src/clock.test.ts\", \"reachable\": $1, \"message\": \"lost rows\"}' >\"\$FLAKY_TESTS_RESULTS/1\""
}
unreachable=$(failing_test false)
reachable=$(failing_test true)

new_case 'a run where every test passes'
run_action passes 'run=[ "${FLAKY_TESTS_REPORTER##*/flaky-tests/}" = vitest/reporter.mjs ]; echo "tests token=${GH_TOKEN:-none}"'
log_has 'tests token=none'
log_has 'verdict token=none'
log_has 'status=0 packages=. unread=**/*.md'

new_case 'a failed test, from its first failure to the one after its issue is closed'
run_action passes "run=$unreachable" $'packages=apps/web\napps/worker' 'unread-files=docs/**'
log_has $'status=0 packages=apps/web\napps/worker unread=docs/**'
summary_has '## Flaky tests reported'
github_has '.issues | length == 1 and .[0].title == "Flaky test: src/clock.test.ts"'
run_action passes "run=$reachable"
summary_has '## Quarantined tests that failed'
github_has '.issues | length == 1 and (.[0].comments | length == 1)'
closed=$(jq '.issues[].state = "closed"' "$FAKE_GITHUB")
echo "$closed" >"$FAKE_GITHUB"
run_action fails "run=$reachable"
summary_has '## Failed tests that fail this check'

new_case 'a failed test without issues: write'
refused='POST repos/o/r' run_action fails "run=$unreachable"

for VERDICT in breaks missing; do
  export VERDICT
  new_case "a verdict that $VERDICT after an earlier one was written"
  mkdir -p build/flaky-tests
  echo '{"failures": []}' >build/flaky-tests/verdict.json
  run_action fails "run=$unreachable"
  github_has '.issues == []'
done
unset VERDICT

new_case 'a command of several lines where a line after the flaky test fails'
run_action fails "run=$unreachable"$'\n(exit 3)\necho went on'
log_has 'status=3'
! grep -q 'went on' "$work/out" || complain 'the line after the failed one ran'
github_has '.issues == []'

new_case 'a checkout without the default branch'
BRANCH=trunk run_action fails 'run=echo ran the tests'
log_has 'fetch-depth: 0'

exit "$failed"
