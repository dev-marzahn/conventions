#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

failed=0
fail() { echo "FAIL: $*" >&2; failed=1; }
workflow_tests() {
  status=0
  said=$(.github/workflow-tests/workflow-tests.py "$@" 2>&1) || status=$?
}
commit() {
  git add --all
  git -c user.name=t -c user.email=t@example.com -c commit.gpgSign=false commit --quiet --message "$1"
}
write_test() {
  printf '#!/bin/sh\n%s\n' "$2" >"$1"
  chmod +x "$1"
}

git init --quiet
mkdir -p .github/workflow-tests .github/workflows .github/shared .github/publish .github/count
cp "$here/workflow-tests.py" .github/workflow-tests/
echo 'on: push' | tee .github/workflows/workflow-tests.yml .github/workflows/publish.yml >.github/workflows/other.yml
echo call >.github/shared/call.sh
echo other >.github/shared/other.sh
echo publish >.github/publish/publish.sh
echo count >.github/count/count.sh
write_test .github/publish/test.sh 'cat .github/shared/call.sh'
write_test .github/publish/test-part.sh 'true'
write_test .github/publish/sandbox-test.sh 'true'
write_test .github/count/test.sh 'cat .github/shared/call.sh'
cat >.github/workflow-tests/tests.json <<'JSON'
{
  "startedByHand": [".github/publish/sandbox-test.sh"],
  "jobs": {
    "Publishing": [
      {
        "script": ".github/publish/test.sh",
        "runs": [".github/publish/test-*.sh"],
        "reads": [".github/shared/call.sh", ".github/workflows/publish.yml"]
      }
    ],
    "Counting": [{ "script": ".github/count/test.sh" }]
  }
}
JSON
commit base
git tag base

publishing='{"name": "Publishing", "scripts": ".github/publish/test.sh"}'
counting='{"name": "Counting", "scripts": ".github/count/test.sh"}'
picks() {
  local case=$1 expected=$2
  workflow_tests pick "${@:3}"
  [ "$status $said" = "0 $expected" ] || fail "$case: expected $expected, got exit $status: $said"
}
picks_after_change_of() {
  git checkout --quiet --detach base
  echo >>"$1"
  commit "change $1"
  picks "a change of $1" "$2" --changed-since HEAD^
}

picks 'every test' "[$publishing, $counting]"
picks_after_change_of .github/count/count.sh "[$counting]"
picks_after_change_of .github/shared/call.sh "[$publishing]"
picks_after_change_of .github/workflows/publish.yml "[$publishing]"
picks_after_change_of .github/workflows/other.yml '[]'
picks_after_change_of .github/workflows/workflow-tests.yml "[$publishing, $counting]"
picks_after_change_of .github/workflow-tests/workflow-tests.py "[$publishing, $counting]"

git checkout --quiet --detach base
git mv .github/shared/call.sh .github/shared/renamed.sh
commit 'rename a script'
picks 'a renamed script' "[$publishing]" --changed-since HEAD^

git checkout --quiet --detach base
for unknown in .github/count/{test-new,new-test,new_test}.sh .github/other/tests/{test_new,new_test,new-test}.py \
  .github/other/new.test.mjs; do
  mkdir -p "${unknown%/*}"
  touch "$unknown"
  workflow_tests pick --changed-since HEAD
  { [ "$status" -eq 1 ] && [[ $said == *"$unknown is not in .github/workflow-tests/tests.json"* ]]; } ||
    fail "the unknown test $unknown must fail by name, got exit $status: $said"
  rm "$unknown"
done

workflow_tests run .github/publish/test.sh
{ [ "$status" -eq 0 ] && [[ $said == *$'\ncall\n'* ]]; } || fail "a test reads the files it lists, got exit $status: $said"

workflow_tests run .github/count/test.sh .github/publish/test.sh
{ [ "$status" -eq 1 ] && [[ $said == *'.github/count/test.sh failed.'* && $said != *'.github/publish/test.sh failed.'* ]]; } ||
  fail "a test that reads a file it doesn't list fails, and the next one still runs, got exit $status: $said"

git rm --quiet .github/shared/call.sh
workflow_tests run .github/publish/test.sh
{ [ "$status" -ne 0 ] && [[ $said == *"'.github/shared/call.sh' did not match any file"* ]]; } ||
  fail "a listed file that is gone fails by name, got exit $status: $said"

exit "$failed"
