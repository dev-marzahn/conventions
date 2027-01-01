#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failed=0
check() {
  local case=$1
  shift
  if "$@"; then
    echo "ok: $case"
  else
    printf 'FAIL: %s\nexit %s, said:\n%s\n' "$case" "$status" "$said" >&2
    failed=1
  fi
}

plan() {
  : >"$work/output"
  status=0
  said=$(env APP_NAME=sample VERSION=v1.2.3+5.abcdef0 CHANNEL=nightly COMMIT=0123456789abcdef0123456789abcdef01234567 \
    GITHUB_OUTPUT="$work/output" "$@" "$here/plan.sh" 2>&1) || status=$?
}

planned() {
  [ "$status" -eq 0 ] && [ "$(<"$work/output")" = "version=$1"$'\n'"label=$2" ]
}

refused() {
  [ "$status" -ne 0 ] && [[ $said == *"::error::"*"$1"* ]] && [ ! -s "$work/output" ]
}

plan
check 'a nightly is built without the leading v and labelled with its channel' planned 1.2.3+5.abcdef0 nightly
plan VERSION=1.2.3 CHANNEL=release
check 'a release is labelled with its version' planned 1.2.3 1.2.3
plan CHANNEL=release
check 'a release with a prerelease version is refused' refused "a release needs a version X.Y.Z, not 'v1.2.3+5.abcdef0'"

project=$work/project
mkdir "$project"
cp "$here/tests/fake-kotlin.sh" "$project/kotlin"
dmg=$work/installers/sample-canary-macos-arm64.dmg

build_that() {
  local outcome=$1
  shift
  rm -rf "$work/installers"
  : >"$work/calls"
  echo "$outcome" >"$project/outcome-of-build"
  status=0
  said=$(cd "$project" && env PATH="$here/../desktop-installers/fakes/bin:$PATH" CALLS="$work/calls" \
    ATTACH_FAILURES=0 ATTACH_FAILURE='' REFUSAL='' CONVENTIONS_VERSION=1.2.3+5.abcdef0 CONVENTIONS_CHANNEL=canary \
    "$@" "$here/build-dmg.sh" app "$dmg" 2>&1) || status=$?
}

left_dmg() {
  [ "$status" -eq 0 ] && [ -f "$dmg" ]
}

failed_without_dmg() {
  [ "$status" -ne 0 ] && [[ $said == *"$1"* ]] && [ ! -e "$dmg" ]
}

failed_with() {
  [ "$status" -ne 0 ] && [[ $said == *"::error::$1"* ]]
}

says_line() {
  grep -qxF -- "$1" <<<"$said"
}

codesign_got() {
  [ "$(<"$work/calls.codesign")" = "$1" ]
}

build_that 'leaves a DMG'
check 'the DMG gets the name of the installer' left_dmg
check 'the build gets the module, the version and the channel' says_line \
  'ran package -m app --format=dmg for canary 1.2.3+5.abcdef0'
check 'the signature is checked on the app in the finished DMG' codesign_got \
  '--verify --deep --strict --verbose=1 sample-canary-macos-arm64.dmg/My App.app'

must_leave_one='::error::./kotlin package must leave one DMG of the module app in build/tasks, but left'
build_that 'leaves no DMG'
check 'a build without a DMG fails' failed_without_dmg "$must_leave_one 0"
build_that 'fails after the DMG'
check 'a failed build leaves no installer' failed_without_dmg 'ran package'
build_that 'leaves no DMG'
check 'a DMG of an earlier run does not count' failed_without_dmg "$must_leave_one 0"
build_that 'leaves two DMGs'
check 'a build with two DMGs fails' failed_without_dmg "$must_leave_one 2"

build_that 'leaves a DMG' REFUSAL='a sealed resource is missing or invalid'
check 'a broken signature fails with the reason' failed_with \
  'sample-canary-macos-arm64.dmg: the signature of My App.app is not valid: a sealed resource is missing or invalid'

exit "$failed"
