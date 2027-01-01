#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../command-setup/tests/workflow-test.sh"

conventions=$work/conventions
mkdir "$conventions"
cp -R "$here/.." "$conventions/.github"
cp "$here/tests/fake-launch-check.sh" "$conventions/.github/desktop-installers/launch/check.sh"
tests=$conventions/.github/command-setup/tests

installers() {
  run_workflow kotlin-desktop-installers.yml "$event" "$1" "$2" \
    app-name=sample module=app working-directory=apps/player version="$3" channel="$4"
}
build_that() {
  echo "$1" >apps/player/outcome-of-build
  GITHUB_SHA=$(commit "a build that $1")
}
log_has_line() { grep -qxF -- "$1" "$work/out" || complain "no line '$1' in the log: $(<"$work/out")"; }
builds_are_all() {
  local builds
  builds=$(grep '^ran ' "$work/out" || true)
  [ "$builds" = "$1"$'\n'"$1" ] || complain "expected two builds '$1', got '$builds'"
}
installers_are() {
  local platform
  for platform in macos-arm64 macos-x64; do
    log_has_line "started sample-$1-$platform.dmg"
    log_has_line "kept in desktop-installers-$platform: sample-$1-$platform.dmg"
  done
}
fails_without_installers() {
  installers fails "$1" v1.2.3+5.abcdef0 nightly
  log_has "$2"
  log_lacks 'started '
  log_lacks 'kept in'
}

git init -q -b main "$work/remote"
cd "$work/remote"
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {$clone_url}}')
export PATH="$here/../desktop-installers/fakes/bin:$PATH" GITHUB_SHA RUNNER_OS=macOS ANDROID_HOME='' ImageVersion=1 \
  ATTACH_FAILURES=0 ATTACH_FAILURE='' REFUSAL=''
mkdir -p apps/player
cp "$here/tests/fake-kotlin.sh" apps/player/kotlin
echo 'product: jvm/app' >apps/player/module.yaml

build_that 'leaves a DMG'
installers passes 'a nightly, whose version has a leading v' v1.2.3+5.abcdef0 nightly
builds_are_all 'ran package -m app --format=dmg for nightly 1.2.3+5.abcdef0'
installers_are nightly
signature_check='--verify --deep --strict --verbose=1 sample-nightly-macos-x64.dmg/My App.app'
[ "$(<"$CALLS.codesign")" = "$signature_check" ] || complain "codesign got $(<"$CALLS.codesign")"

installers passes 'a release' 1.2.3 release
builds_are_all 'ran package -m app --format=dmg for release 1.2.3'
installers_are 1.2.3

installers fails 'a release with a prerelease version' v1.2.3+5.abcdef0 release
log_has "::error::a release needs a version X.Y.Z, not 'v1.2.3+5.abcdef0'"
log_lacks 'ran package'

REFUSAL='a sealed resource is missing or invalid' fails_without_installers 'a broken signature' \
  '::error::sample-nightly-macos-arm64.dmg: the signature of My App.app is not valid: a sealed resource is missing or invalid'

must_leave_one='::error::./kotlin package must leave one DMG of the module app in build/tasks, but left'
build_that 'leaves two DMGs'
fails_without_installers 'a build with two DMGs' "$must_leave_one 2"
build_that 'fails after the DMG'
fails_without_installers 'a failed build that had made its DMG' 'ran package'

mkdir -p apps/player/build/tasks/_app_dmgJvm
touch apps/player/build/tasks/_app_dmgJvm/earlier.dmg
build_that 'leaves no DMG'
fails_without_installers 'a build without a DMG, with one of an earlier run in the restored build results' "$must_leave_one 0"

exit "$failed"
