#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
npm_version=$here/npm-version.sh
prerelease_version=$here/../prerelease/version.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failed=0
new_case() { case=$1; echo "  $case"; }
complain() { echo "FAIL: $case: $*" >&2; failed=1; }

repo_of() {
  git init --quiet "$work/$1"
  cd "$work/$1"
  commits "$2"
}

commits() {
  local count
  for ((count = 0; count < $1; count++)); do
    git -c user.name=test -c user.email=test@example.com -c commit.gpgSign=false \
      commit --quiet --allow-empty -m change
  done
}

nightly() { "$npm_version" "$("$prerelease_version" HEAD)"; }

expect() { [ "$2" = "$1" ] || complain "expected $1, got $2"; }

expect_ascending() {
  local sorted
  sorted=$(npx --yes semver@7.8.6 "$@" | paste -sd ' ' -)
  [ "$sorted" = "$*" ] || complain "expected the order $*, got $sorted"
}

new_case 'a release keeps its version'
expect 100.2.1 "$("$npm_version" 100.2.1)"

new_case 'nightlies sort between the last release and the next, a later one above an earlier one'
repo_of released 3
git tag 100.2.1
commits 9
ninth=$(nightly)
commits 1
tenth=$(nightly)
expect 100.2.2-nightly.9 "$ninth"
expect 100.2.2-nightly.10 "$tenth"
expect_ascending 100.2.1 "$ninth" "$tenth" 100.2.2

new_case 'nightlies before the first release sort below 100.0.0'
repo_of unreleased 9
ninth=$(nightly)
commits 1
before_first_release=$("$prerelease_version" HEAD)
tenth=$("$npm_version" "$before_first_release")
expect 100.0.0-nightly.9 "$ninth"
expect 100.0.0-nightly.10 "$tenth"
expect_ascending "$ninth" "$tenth" 100.0.0

new_case 'a nightly from before the first release keeps its version once that release is tagged'
git tag 100.0.0
expect "$tenth" "$("$npm_version" "$before_first_release")"

new_case 'nightlies after 100.0.0 sort above it'
commits 1
expect 100.0.1-nightly.1 "$(nightly)"

for version in '' 1.2 v1.2.3 1.2.3-rc.1 1.2.3+5 '1.2.3+5.abc1234 ' 1.2.3+5.nightly; do
  new_case "'$version' is refused"
  if output=$("$npm_version" "$version" 2>&1); then complain "it gave $output"; fi
  [[ $output == *"not '$version'"* ]] || complain "the error does not name it: $output"
done

exit "$failed"
