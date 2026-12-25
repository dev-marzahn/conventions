#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo 'flaky-tests: usage: judge.sh <verdict file>' >&2; exit 2; }
verdict=$1
[ -e "$verdict" ] || { echo 'No verdict on failed tests to judge.'; exit 0; }

scripts=$(cd "$(dirname "$0")" && pwd)
prerelease=$scripts/../prerelease
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

label=flaky-test
repository=repos/$GITHUB_REPOSITORY
run_url=$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID/attempts/$GITHUB_RUN_ATTEMPT

call() { "$prerelease/gh-call.sh" flaky-tests "$*" api "$@"; }

as_code_block() {
  jq -r '
    "\(.test)\n\(.message)" as $text |
    ([$text | match("`+"; "g").length] | max // 0) as $longest_backticks |
    ("`" * ([3, $longest_backticks + 1] | max)) as $fence |
    "\($fence)text\n\($text)\n\($fence)"
  ' <<<"$1"
}

list_open_issues() {
  call --paginate --slurp "$repository/issues?labels=$label&state=open&per_page=100" |
    jq 'map(.[] | select(has("pull_request") | not) | {title, number})'
}

ensure_label() {
  local status=0
  "$prerelease/gh-get.sh" "$repository/labels/$label" >/dev/null || status=$?
  [ "$status" -eq 1 ] || return "$status"
  jq -n --arg name "$label" '{
    $name, color: "d4c5f9", description: "While open, a failure of the test it names fails only a nightly or a release"
  }' | call --method POST "$repository/labels" --input - >/dev/null
}

open_issue() {
  local title=$1 failure=$2 body
  body="This test failed in $run_url, on a change that can't reach it.

$(as_code_block "$failure")

While this issue is open, a failure of this test doesn't fail the check on a pull request or on the default branch. It still fails a nightly and a release. Close the issue once the test is fixed: from then on its failures count everywhere again."
  ensure_label &&
    jq -n --arg title "$title" --arg body "$body" --arg label "$label" '{$title, $body, labels: [$label]}' |
    call --method POST "$repository/issues" --input - | jq -er .html_url
}

add_failure_to() {
  local issue=$1 failure=$2 body
  body="It failed again in $run_url.

$(as_code_block "$failure")"
  jq -n --arg body "$body" '{$body}' |
    call --method POST "$repository/issues/$issue/comments" --input - | jq -er .html_url
}

list_under() {
  local outcome=$1 reason=$2 failure=$3
  printf '%s\n\n%s\n\n' "$reason" "$(as_code_block "$failure")" >>"$work/$outcome"
}

judge() {
  local failure=$1 title issue url
  title=$(jq -r '"Flaky test: \(.test)"' <<<"$failure")
  issue=$(jq -r --arg title "$title" 'first(.[] | select(.title == $title) | .number)' <<<"$open_issues")
  if [ -n "$issue" ]; then
    if url=$(add_failure_to "$issue" "$failure"); then
      list_under quarantined "Its issue is open: $url" "$failure"
    else
      list_under blocking "Its issue #$issue is open, but the failure could not be added to it." "$failure"
    fi
  elif [ "$(jq .reachable <<<"$failure")" != false ]; then
    list_under blocking 'The change can reach it.' "$failure"
  elif url=$(open_issue "$title" "$failure"); then
    list_under reported "The change can't reach it, so it now has an issue: $url" "$failure"
  else
    list_under blocking "The change can't reach it, but no issue could be opened for it." "$failure"
  fi
}

block_every_failure() {
  local reason=$1 failure
  while read -r failure; do list_under blocking "$reason" "$failure"; done <"$work/failures"
}

summarize() {
  local outcome=$1 heading=$2
  [ -e "$work/$outcome" ] || return 0
  printf '## %s\n\n%s\n\n' "$heading" "$(<"$work/$outcome")" >>"$GITHUB_STEP_SUMMARY"
}

jq -ce '.failures | if type == "array" then . else error("failures is not a list") end' "$verdict" |
  jq -c '.[]' >"$work/failures"
[ -s "$work/failures" ] || { echo 'No test failed.'; exit 0; }

if [ "$GITHUB_REF_TYPE" = tag ]; then
  block_every_failure 'Every failed test counts on a tag.'
elif open_issues=$(list_open_issues); then
  while read -r failure; do judge "$failure"; done <"$work/failures"
else
  block_every_failure "GitHub's $label issues could not be read, so it counts."
fi

summarize blocking 'Failed tests that fail this check'
summarize reported 'Flaky tests reported'
summarize quarantined 'Quarantined tests that failed'

if [ -e "$work/blocking" ]; then
  echo '::error::Failed tests count against this change. The job summary lists them.'
  exit 1
fi
echo 'No failed test counts against this change. The job summary lists what was reported and what is quarantined.'
