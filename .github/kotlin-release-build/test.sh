#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../command-setup/tests/workflow-test.sh"

release_build() { run_workflow kotlin-release-build.yml "$event" "$1" "$2" module=app working-directory=apps/player; }
build_that() {
  echo "$1" >apps/player/outcome-of-build
  GITHUB_SHA=$(commit "a build that $1")
}
build_command='ran build -m app -v release in /apps/player/'
lint_command='ran check lint -m app -v release in /apps/player/'
apk=build/tasks/_app_buildAndroidRelease/app-release.apk

git init -q -b main "$work/remote"
cd "$work/remote"
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {$clone_url}}')
export GITHUB_SHA ANDROID_HOME="$work/android-sdk" ImageVersion=1
mkdir -p "$ANDROID_HOME"/{platforms,build-tools} apps/player
cp "$here/tests/fake-kotlin.sh" apps/player/kotlin
echo 'product: android/app' >apps/player/module.yaml

build_that 'leaves an APK'
release_build passes 'a build that leaves the release APK'
log_has "$build_command"
log_has "Built $apk"
log_has "$lint_command"

build_that fails
release_build fails 'a failed build, after which Lint still runs'
log_has "$lint_command"

build_that 'leaves no APK'
release_build fails 'a build that leaves no APK'
log_has '::error::The build left no release APK of the module app'

mkdir -p "apps/player/$(dirname "$apk")"
touch "apps/player/$apk"
build_that 'leaves no APK'
release_build fails 'a build that leaves no APK, with one of an earlier run in the restored build results'
log_has '::error::The build left no release APK of the module app'

exit "$failed"
