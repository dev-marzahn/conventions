#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../command-setup/tests/workflow-test.sh"

ln -s "$here/test.sh" "$work/bin/gh"
ln -s "$here/../command-setup/tests/fake-tool.sh" "$work/bin/xvfb-run"
ln -s "$here/../command-nightly/tests/fake-stat.sh" "$work/bin/stat"

git init -q -b main "$work/remote"
cd "$work/remote"
cp "$here/fake-gradlew.sh" gradlew
GITHUB_SHA=$(commit first)
export GITHUB_SHA GITHUB_WORKFLOW_REF=o/r/.github/workflows/nightly.yml@refs/heads/main
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {default_branch: "main", $clone_url}}')

nightly() {
  FAILING=${failing:-} history='' GITHUB_EVENT_NAME=schedule run_workflow nightly.yml "$event" "$@"
}
release() {
  FAILING=${failing:-} history=${history:-} GITHUB_EVENT_NAME=push run_workflow release.yml "$event" "$@" dry-run=true
}
summary_is() { [ "$(<"$GITHUB_STEP_SUMMARY")" = "$1" ] || complain "expected the summary $1, got $(<"$GITHUB_STEP_SUMMARY")"; }

heavy_calls_on() {
  printf '%s\n' "heavyTest on $1" "lint on $1" "detektNonDebug on $1"
}
passed() { printf '## %s\n\nThe reports name no failed or skipped test. Reports read: 1.\n\n' "$1"; }
failed_in() {
  printf '## %s\n\nThe test command failed or could not start. The job'\''s log says why.\n\n' "$1"
  printf '### Failed tests (1)\n\n- ` %s.CartTest#adds `: ` java.lang.AssertionError `\n\n' "$2"
}
only_the_fast_test_failed=$(failed_in 'Fast tests' fastCheck; passed 'Heavy tests')

nightly passes 'a nightly where every check passes'
calls_are "fastCheck on no channel
$(heavy_calls_on nightly)"

failing=fastCheck nightly fails 'a nightly where only a fast test fails'
calls_are "fastCheck on no channel
$(heavy_calls_on nightly)"
summary_is "$only_the_fast_test_failed"

failing=heavyTest nightly fails 'a nightly where only a heavy test fails'
summary_is "$(passed 'Fast tests'; failed_in 'Heavy tests' heavyTest)"

nightly passes 'a nightly without a fast check' fast-check-task=
calls_are "$(heavy_calls_on nightly)"
summary_is "$(passed 'Heavy tests')"

failing=fastCheck release fails 'a release that no nightly passed on, where only a fast test fails'
calls_are "fastCheck on no channel
$(heavy_calls_on 'no channel')"
summary_is "$only_the_fast_test_failed"

history="$GITHUB_SHA success 1" release passes 'a release on a commit a nightly passed on'
calls_are ''

release passes 'a release without Gradle' heavy-test-task= lint-task= nightly-workflow=
calls_are ''
log_lacks 'set up'

exit "$failed"
