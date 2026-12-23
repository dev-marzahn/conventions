#!/usr/bin/env bash
set -euo pipefail

if [[ -n $FAKE_GH_REFUSE && $* == *"$FAKE_GH_REFUSE"* ]]; then
  echo '{"message":"Resource not accessible by integration","status":"403"}'
  echo 'gh: Resource not accessible by integration (HTTP 403)' >&2
  exit 1
fi

change() {
  local changed
  changed=$(jq "$@" "$FAKE_GITHUB")
  echo "$changed" >"$FAKE_GITHUB"
}

case "$*" in
  'api --paginate --slurp repos/o/r/issues?labels=flaky-test&state=open&per_page=100')
    jq '.issues | map(select(.state == "open" and (.labels | index("flaky-test")))) | [.[:1], .[1:]]' "$FAKE_GITHUB" ;;
  'api --include repos/o/r/labels/flaky-test')
    if jq -e '.labels | index("flaky-test")' "$FAKE_GITHUB" >/dev/null; then
      printf 'HTTP/2.0 200 OK\r\n\r\n{"name":"flaky-test"}\n'
    else
      printf 'HTTP/2.0 404 Not Found\r\n\r\n{"message":"Not Found"}\n'
      exit 1
    fi ;;
  'api --method POST repos/o/r/labels --input -')
    change --argjson label "$(</dev/stdin)" '.labels += [$label.name]'
    echo '{}' ;;
  'api --method POST repos/o/r/issues --input -')
    change --argjson issue "$(</dev/stdin)" '
      if $issue.labels - .labels != [] then error("unknown label") end |
      .issues += [$issue + {number: (.issues | length + 1), state: "open", comments: []}]
    '
    jq '.issues[-1] | {html_url: "https://github.com/o/r/issues/\(.number)"}' "$FAKE_GITHUB" ;;
  'api --method POST repos/o/r/issues/'*'/comments --input -')
    number=${4#repos/o/r/issues/}
    number=${number%/comments}
    change --argjson number "$number" --argjson comment "$(</dev/stdin)" \
      '(.issues[] | select(.number == $number) | .comments) += [$comment.body]'
    jq -n --arg number "$number" '{html_url: "https://github.com/o/r/issues/\($number)#issuecomment-1"}' ;;
  *)
    echo "unexpected gh: $*" >&2
    exit 2 ;;
esac
