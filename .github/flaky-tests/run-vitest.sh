#!/usr/bin/env bash
set -euo pipefail

: "${TEST_COMMAND:?The run input names no test command}" "${RUNNER_TEMP:?}"

vitest=$(cd "$(dirname "$0")" && pwd)/vitest
verdict=$RUNNER_TEMP/flaky-tests-verdict.json

if [ -n "${DEFAULT_BRANCH:-}" ] && ! git remote set-head origin "$DEFAULT_BRANCH"; then
  echo "::error::The checkout has no origin/$DEFAULT_BRANCH to compare the change with. Set fetch-depth: 0 on actions/checkout."
  exit 1
fi

rm -f "$verdict"
FLAKY_TESTS_RESULTS=$(mktemp -d "$RUNNER_TEMP/flaky-tests.XXXXXX")
export FLAKY_TESTS_RESULTS FLAKY_TESTS_REPORTER="$vitest/reporter.mjs"
export GITHUB_ENV=/dev/null GITHUB_PATH=/dev/null

run_status=0
bash -eo pipefail -c "$TEST_COMMAND" || run_status=$?

FLAKY_TESTS_RUN_STATUS=$run_status FLAKY_TESTS_VERDICT=$verdict node "$vitest/verdict.mjs"
[ -e "$verdict" ] || { echo '::error::The verdict on the failed tests is missing, so the check fails.'; exit 1; }
