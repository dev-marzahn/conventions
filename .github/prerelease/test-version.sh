#!/usr/bin/env bash
set -euo pipefail

version=$(cd "$(dirname "$0")" && pwd)/version.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
git init --quiet
commit() { git -c user.name=test -c user.email=test@example.com commit --quiet --allow-empty -m "$1"; }

expect() {
  local actual sha
  sha=$(git rev-parse HEAD)
  actual=$("$version" HEAD)
  [ "$actual" = "$1+$2.${sha:0:7}" ] || { echo "expected $1+$2, got $actual" >&2; exit 1; }
}

commit first
git tag v1.9.0
commit second
expect 1.9.0 1

git tag 100.0.0
git tag canary
commit third
git tag v2.0.0
commit fourth
expect 100.0.0 2
