#!/usr/bin/env bash
set -euo pipefail

version=$(cd "$(dirname "$0")" && pwd)/version.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
git init --quiet
commit() { git -c user.name=test -c user.email=test@example.com commit --quiet --allow-empty -m "$1"; }

expect() {
  local target=${3:-HEAD}
  local actual sha
  sha=$(git rev-parse "$target")
  actual=$("$version" "$target")
  [ "$actual" = "$1+$2.${sha:0:7}" ] || { echo "expected $1+$2, got $actual" >&2; exit 1; }
}

commit first
expect 100.0.0 1
git tag nightly
commit second
expect 100.0.0 2
expect 100.0.0 1 HEAD~1

git tag v1.9.0
commit third
expect 1.9.0 1

git tag 100.0.0
git tag canary
commit fourth
git tag v2.0.0
commit fifth
expect 100.0.0 2

if failed_out=$(GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=tag.sort GIT_CONFIG_VALUE_0=badfield "$version" HEAD 2>/dev/null); then
  echo "expected version.sh to fail on tag lookup error, got: $failed_out" >&2
  exit 1
fi
