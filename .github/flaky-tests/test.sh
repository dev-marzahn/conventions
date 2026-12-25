#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
ln -s "$here/fake-gh.sh" "$work/bin/gh"
export PATH="$work/bin:$PATH" FAKE_GITHUB="$work/github.json" GITHUB_STEP_SUMMARY="$work/summary" \
  GITHUB_REPOSITORY=o/r GITHUB_SERVER_URL=https://github.com GITHUB_RUN_ID=7 GITHUB_RUN_ATTEMPT=1 GITHUB_REF_TYPE=branch

failed=0
complain() { echo "FAIL: $case: $*" >&2; failed=1; }

new_case() {
  case=$1
  echo '{"labels": [], "issues": []}' >"$FAKE_GITHUB"
}

failure() {
  jq -nc --arg test "$1" --argjson reachable "$2" --arg message "${3:-works: lost rows}" '{$test, $reachable, $message}'
}

judge() {
  local expected=$1 status=0
  shift
  printf '%s\n' "$@" | jq -s '{failures: .}' >"$work/verdict.json"
  : >"$GITHUB_STEP_SUMMARY"
  FAKE_GH_REFUSE=${refused:-} "$here/judge.sh" "$work/verdict.json" >"$work/out" 2>&1 || status=$?
  case $expected in
    passes) [ "$status" -eq 0 ] || complain "exit $status: $(<"$work/out")" ;;
    fails) [ "$status" -eq 1 ] || complain "exit $status: $(<"$work/out")" ;;
  esac
}

summary_has() {
  local line
  for line in "$@"; do
    grep -qF -- "$line" "$GITHUB_STEP_SUMMARY" || complain "no '$line' in the summary: $(<"$GITHUB_STEP_SUMMARY")"
  done
}

github_has() {
  jq -e "$1" "$FAKE_GITHUB" >/dev/null || complain "GitHub does not have $1: $(<"$FAKE_GITHUB")"
}

set_state() {
  local changed
  changed=$(jq --arg state "$1" '.issues[].state = $state' "$FAKE_GITHUB")
  echo "$changed" >"$FAKE_GITHUB"
}

blocks='## Failed tests that fail this check'
reported='## Flaky tests reported'
quarantined='## Quarantined tests that failed'

new_case 'a failure the change can reach'
judge fails "$(failure a.FooTest true)"
summary_has "$blocks" a.FooTest 'works: lost rows'
github_has '.issues == []'

new_case 'a failure the change cannot reach, then its later failures'
judge passes "$(failure a.FooTest false)"
summary_has "$reported" a.FooTest https://github.com/o/r/issues/1
github_has '.issues | length == 1 and .[0].title == "Flaky test: a.FooTest" and .[0].labels == ["flaky-test"]'
github_has '.issues[0].body | contains("works: lost rows") and contains("https://github.com/o/r/actions/runs/7/attempts/1")'
github_has '.issues[0].body | contains("It still fails a nightly and a release.")'
judge passes "$(failure a.FooTest false)"
summary_has "$quarantined" a.FooTest https://github.com/o/r/issues/1
judge passes "$(failure a.FooTest true 'works: lost again')"
summary_has "$quarantined"
github_has '.issues | length == 1 and (.[0].comments | length == 2 and (.[1] | contains("works: lost again")))'

before_the_tag=$(<"$FAKE_GITHUB")
case='a tag where a test with an open issue and one without fail'
GITHUB_REF_TYPE=tag judge fails "$(failure a.FooTest false)" "$(failure a.NewTest false)"
summary_has "$blocks" a.FooTest a.NewTest
! grep -qF -e "$reported" -e "$quarantined" "$GITHUB_STEP_SUMMARY" || complain "it set a test aside: $(<"$GITHUB_STEP_SUMMARY")"
[ "$(<"$FAKE_GITHUB")" = "$before_the_tag" ] || complain "it wrote to GitHub: $(<"$FAKE_GITHUB")"

set_state closed
case='a failure the change can reach after its issue was closed'
judge fails "$(failure a.FooTest true)"
case='a failure the change cannot reach after its issue was closed'
judge passes "$(failure a.FooTest false)"
summary_has "$reported" https://github.com/o/r/issues/2

new_case 'an open issue of a test whose name only starts the same'
judge passes "$(failure a.FooTest false)" "$(failure a.BarTest false)"
judge fails "$(failure a.Foo true)"
case='an open issue on the second page'
judge passes "$(failure a.BarTest true)"

new_case 'a pull request with the title and label of an issue'
jq -n '{labels: ["flaky-test"], issues: [{
  title: "Flaky test: a.FooTest", number: 1, state: "open", labels: ["flaky-test"], comments: [], pull_request: {}
}]}' >"$FAKE_GITHUB"
judge fails "$(failure a.FooTest true)"

new_case 'one failure of each kind'
judge passes "$(failure a.OpenTest false)"
judge fails "$(failure a.OpenTest false)" "$(failure a.NewTest false)" "$(failure a.ReachedTest true)"
summary_has "$blocks" "$reported" "$quarantined" a.OpenTest a.NewTest a.ReachedTest

for refused in state=open labels/flaky-test 'POST repos/o/r/labels' 'POST repos/o/r/issues'; do
  new_case "a refused call to $refused"
  judge fails "$(failure a.FooTest false)"
  summary_has "$blocks" a.FooTest
  github_has '.issues == []'
done
unset refused

for refused in state=open /comments; do
  new_case "a quarantined test and a refused call to $refused"
  refused='' judge passes "$(failure a.FooTest false)"
  judge fails "$(failure a.FooTest false)"
  summary_has "$blocks" a.FooTest
done
unset refused

new_case 'a message that tries to run, to mention and to leave its code block'
hostile='works: $(touch '"$work"'/ran) `touch '"$work"'/ran`
```
@someone fixes #1
````
::error::planted'
judge passes "$(failure a.FooTest false "$hostile")"
[ ! -e "$work/ran" ] || complain 'the message ran as shell'
! grep -q '^::error::planted' "$work/out" || complain 'the message reached the log as a workflow command'
jq -r '.issues[0].body' "$FAKE_GITHUB" >"$work/body"
for text in "$work/body" "$GITHUB_STEP_SUMMARY"; do
  [ "$(sed -n '/^`````text$/,/^`````$/p' "$text")" = '`````text
a.FooTest
'"$hostile"'
`````' ] || complain "the message is not one code block: $(<"$text")"
done

new_case 'a run where no test failed'
judge passes
[ ! -s "$GITHUB_STEP_SUMMARY" ] || complain "wrote a summary: $(<"$GITHUB_STEP_SUMMARY")"

case='a build without a verdict'
"$here/judge.sh" "$work/missing.json" >"$work/out" 2>&1 || complain "exit $?: $(<"$work/out")"

for broken in '' '{}' '{"failures": null}' '{"failures": {}}' '{"failures": [' '{"failures": [{"test": "a.FooTest"}]}'; do
  case="the broken verdict '$broken'"
  echo "$broken" >"$work/broken.json"
  ! FAKE_GH_REFUSE='' "$here/judge.sh" "$work/broken.json" >"$work/out" 2>&1 || complain "it passed: $(<"$work/out")"
done

case='the permissions of gradle-check.yml'
! grep -q 'permissions:' "$here/../workflows/gradle-check.yml" ||
  complain 'it must name none, so its job gets what the caller grants: a call that grants less than it names does not start'

exit "$failed"
