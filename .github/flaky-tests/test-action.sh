#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$work"' EXIT

mkdir -p "$work/bin" "$work/action" "$work/temp"
ln -s "$here/fake-gh.sh" "$work/bin/gh"
ln -s "$here/../prerelease" "$work/action/prerelease"
cp -R "$here" "$work/action/flaky-tests"
newest_vite_plus=$(jq -r 'keys_unsorted[-1]' "$here/vitest/vitest-of-vite-plus.json")
npm install --silent --no-audit --no-fund --ignore-scripts --prefix "$work/vite-plus" "vite-plus@$newest_vite_plus"

commit() {
  git add .
  git -c user.name=t -c user.email=t@example.com -c commit.gpgSign=false commit -q -m "$1"
}

git init -q --bare "$work/origin"
git init -q -b main "$work/repo"
cd "$work/repo"
"$here/vitest/copy-fixture.sh" "$work/vite-plus" .
printf 'node_modules\nbuild\n' >.gitignore
commit first
git remote add origin "$work/origin"
git push -q origin main

export PATH="$work/bin:$PATH" FAKE_GITHUB="$work/github.json" FAKE_GH_REFUSE='' RUNNER_TEMP="$work/temp" \
  GITHUB_STEP_SUMMARY="$work/summary" GITHUB_ENV="$work/github-env" GITHUB_PATH="$work/github-path" \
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
  action "$@" >"$work/out" 2>&1 || status=$?
  case $expected in
    passes) [ "$status" -eq 0 ] || complain "exit $status" ;;
    fails) [ "$status" -ne 0 ] || complain 'it passed' ;;
  esac
}

log_has() { grep -qF -- "$1" "$work/out" || complain "no '$1' in the log"; }
summary_has() { grep -qF -- "$1" "$GITHUB_STEP_SUMMARY" || complain "no '$1' in the summary"; }
github_has() { jq -e "$1" "$FAKE_GITHUB" >/dev/null || complain "GitHub does not have $1"; }

vitest='vp test run --reporter=default --reporter="$FLAKY_TESTS_REPORTER"'
in_one_run="PATH=\$PWD/node_modules/.bin:\$PATH; $vitest"
per_package="PATH=\$PWD/node_modules/.bin:\$PATH; for name in lib app; do (cd packages/\$name; $vitest); done"

mkdir docs
echo Guide >docs/guide.md
commit 'a guide'

new_case 'a run where every test passes'
FAILING=none run_action passes "run=$in_one_run"
log_has 'No test failed.'

new_case 'a failed test in a change to a file that no test reads by default'
FAILING=sum run_action passes "run=$in_one_run"
summary_has '## Flaky tests reported'

new_case 'a command of several lines where a line after the flaky test fails'
FAILING=sum run_action fails "run=$in_one_run"$'\n(exit 3)\necho went on'
log_has 'exited with status 3'
! grep -q 'went on' "$work/out" || complain 'the line after the failed one ran'
github_has '.issues == []'

echo 1 >root.lock
echo 'export const hour = (date) => date.getUTCHours() + 0;' >packages/app/src/clock.js
commit 'a new clock'
per_package_inputs=("run=$per_package" $'packages=packages/lib\npackages/app' $'unread-files=docs/**\nroot.lock')

new_case 'a failed test, from its first failure to the one after its issue is closed'
FAILING=sum run_action passes "${per_package_inputs[@]}"
summary_has '## Flaky tests reported'
github_has '.issues | length == 1 and .[0].title == "Flaky test: packages/lib/test/sum.test.js"'
echo 'export const sum = (a, b) => a + b;' >packages/lib/src/sum.js
commit 'a new sum'
FAILING=sum run_action passes "${per_package_inputs[@]}"
summary_has '## Quarantined tests that failed'
github_has '.issues | length == 1 and (.[0].comments | length == 1)'
closed=$(jq '.issues[].state = "closed"' "$FAKE_GITHUB")
echo "$closed" >"$FAKE_GITHUB"
FAILING=sum run_action fails "${per_package_inputs[@]}"
summary_has '## Failed tests that fail this check'

new_case 'a checkout without the default branch'
BRANCH=trunk run_action fails 'run=echo ran the tests'
log_has 'fetch-depth: 0'

with_verdict_script() {
  echo "$1" >"$work/action/flaky-tests/vitest/verdict.mjs"
  mkdir -p build/flaky-tests
  echo '{"failures": []}' >build/flaky-tests/verdict.json
}

new_case 'a verdict that breaks after an earlier one was written'
with_verdict_script 'process.exit(1);'
run_action fails 'run=true'

cat >"$work/probe.mjs" <<EOF
const outOfReach = ["secret-token", "$GITHUB_ENV", "$GITHUB_PATH"];
const leaks = Object.keys(process.env).filter((name) => outOfReach.some((value) => process.env[name].includes(value)));
console.log(process.argv[2] ?? "the verdict", "got", leaks.join() || "nothing of the judging step");
EOF

new_case 'a verdict that is missing after an earlier one was written, and what the step before the judge can reach'
with_verdict_script "$(<"$work/probe.mjs")"
run_action fails "run=node '$work/probe.mjs' 'the tests'"
log_has 'the tests got nothing of the judging step'
log_has 'the verdict got nothing of the judging step'
log_has 'verdict on the failed tests is missing'

exit "$failed"
