#!/usr/bin/env bash
set -euo pipefail

answer_gh() {
  case "$*" in
    *'/git/matching-refs/tags/v '*) [ "$failing" != tags ] || exit 1; echo 'refs/tags/v3.1.0 abc1234' ;;
    *'/releases?per_page=100') [ "$failing" != releases ] || exit 1; echo '[[]]' ;;
    *) echo "unexpected gh: $*" >&2; exit 2 ;;
  esac
}

answer_curl() {
  case "$*" in
    *'https://ghcr.io/token?'*) [ "$failing" != token ] || exit 22; echo '{"token":"t"}' ;;
    *'/manifests/'*) if [ "$failing" = registry ]; then echo '503 '; else echo '404 '; fi ;;
    *) echo "unexpected curl: $*" >&2; exit 2 ;;
  esac
}

case ${0##*/} in
  gh) answer_gh "$@"; exit ;;
  curl) answer_curl "$@"; exit ;;
esac

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
ln -s "$scripts/test-sandbox-release.sh" "$work/bin/gh"
ln -s "$scripts/test-sandbox-release.sh" "$work/bin/curl"
export PATH="$work/bin:$PATH"

failed=0
check() {
  local case=$1 failing=$2 commands=$3 expected=$4 actual=passed
  failing=$failing "$BASH" -c "set -euo pipefail; . '$scripts/sandbox-release.sh'; $commands" >"$work/out" 2>&1 || actual=stopped
  [ "$actual" = "$expected" ] || { echo "FAIL: $case: the script $actual, but should have $expected:"$'\n'"$(<"$work/out")" >&2; failed=1; }
}

compare=$(cat <<'BASH'
before=$(public_state 3.2.0)
expect_nothing_public "$before" 3.2.0 https://example.invalid/runs/1
BASH
)

check 'nothing changed' none "$compare" passed
check 'a release was left behind' none "expect_nothing_public 'refs/tags/v3.1.0 abc1234' 3.2.0 https://example.invalid/runs/1" stopped
check 'the tags cannot be read' tags "$compare" stopped
check 'the releases cannot be read' releases "$compare" stopped
check 'the registry gives no token' token "$compare" stopped
check 'the registry cannot be read' registry "$compare" stopped
check 'the version tags cannot be read' none "checkout=$work/no-checkout; major=\$(next_major)" stopped

git init --quiet "$work/sandbox"
in_sandbox() { git -C "$work/sandbox" -c user.name=test -c user.email=test@example.com "$@"; }
in_sandbox commit --quiet --allow-empty -m released
numbers_next_release() {
  check "the release after $1 is $2" none "checkout=$work/sandbox; major=\$(next_major); echo \"\$major.0.0\"; [ \"\$major.0.0\" = $2 ]" passed
}
in_sandbox tag v3.1.0
in_sandbox tag v17.0.0
numbers_next_release 17.0.0 100.0.0
in_sandbox tag v100.0.0
numbers_next_release 100.0.0 101.0.0

exit "$failed"
