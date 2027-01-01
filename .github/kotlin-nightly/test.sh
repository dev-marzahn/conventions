#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../command-setup/tests/workflow-test.sh"

ln -s "$here/../release-gating/test.sh" "$work/bin/gh"
ln -s "$here/../command-setup/tests/fake-tool.sh" "$work/bin/xvfb-run"
ln -s "$here/../command-nightly/tests/fake-stat.sh" "$work/bin/stat"

git init -q -b main "$work/remote"
cd "$work/remote"
cp "$here/tests/fake-kotlin.sh" kotlin
GITHUB_SHA=$(commit first)
mkdir "$work/android-sdk"
export GITHUB_SHA GITHUB_WORKFLOW_REF=o/r/.github/workflows/nightly.yml@refs/heads/main GITHUB_EVENT_NAME=schedule \
  ANDROID_HOME="$work/android-sdk" ImageVersion=1 CI=true
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {default_branch: "main", $clone_url}}')

nightly() {
  FAILING=${failing:-} WITHOUT_TESTS=${without_tests:-} history=${history:-} run_workflow kotlin-nightly.yml "$event" "$@"
}
every_command='do fast-check on no channel, CI=true
do heavy-tests on nightly, CI=true
check lint -v debug on nightly, CI=true
check lint -v release on nightly, CI=true'

nightly passes 'a nightly where everything passes'
calls_are "$every_command"
log_has 'output tested=true'

for command in 'do heavy-tests' 'check lint -v debug' 'check lint -v release'; do
  failing=$command nightly fails "a nightly where only ./kotlin $command fails"
  calls_are "$every_command"
done

failing='do fast-check' nightly fails 'a nightly with a failed fast test that the change cannot reach'
calls_are "$every_command"
log_has '::error::A fast test failed'
log_has 'The test command failed'
log_has 'CartTest#adds'

without_tests='do heavy-tests' nightly fails 'a nightly in which no heavy test ran'
log_has '::error::No test ran'

history="$GITHUB_SHA success 1" nightly passes 'a nightly on a commit that a nightly passed on'
calls_are ''
log_has 'output tested=false'

exit "$failed"
