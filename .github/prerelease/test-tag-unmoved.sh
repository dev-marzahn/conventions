#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  [ "$*" = "api repos/o/r/commits/refs/tags/100.1.0 --jq .sha" ] || exit 2
  [ "$remote" != fail ] || exit 1
  printf '%s\n' "$remote"
  exit 0
fi

tag_unmoved=$(cd "$(dirname "$0")" && pwd)/tag-unmoved.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
ln -s "$(cd "$(dirname "$0")" && pwd)/test-tag-unmoved.sh" "$work/bin/gh"
export PATH="$work/bin:$PATH" GITHUB_REPOSITORY=o/r

failed=0
check() {
  local case=$1 remote=$2 status=$3 output=$4 actual=0
  remote=$remote "$tag_unmoved" 100.1.0 abc1234 'Release tag moved since Lint.' >"$work/out" 2>&1 || actual=$?
  [ "$actual" = "$status" ] || { echo "FAIL: $case: exit $actual, not $status" >&2; failed=1; }
  [ "$(<"$work/out")" = "$output" ] || { echo "FAIL: $case: said $(<"$work/out")" >&2; failed=1; }
}

check 'an unmoved tag' abc1234 0 ''
check 'a moved tag' def5678 1 '::error::The tag 100.1.0 is on def5678, not on abc1234. Release tag moved since Lint.'
check 'a failed lookup' fail 1 ''

exit "$failed"
