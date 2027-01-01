#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../command-setup/tests/workflow-test.sh"

check() { run_workflow kotlin-check.yml "$event" "$1" "$2" "${@:3}"; }
commit_as_head() { GITHUB_SHA=$(commit "$1"); }
key_of() {
  sed -n 's/^set up actions\/cache //p' "$work/out" | jq -r --arg part "-$1-" '.key + "-" | select(contains($part))'
}
date_of() { sed -n "s|^$1 dated ||p" "$work/out" | sort -u; }
install_android_sdk() {
  rm -rf "$ANDROID_HOME"
  mkdir -p "$ANDROID_HOME"/{platforms/android-37.0,build-tools/37.0.0/lib}
  echo "Pkg.Revision=$1" | tee "$ANDROID_HOME"/{platforms/android-37.0,build-tools/37.0.0}/source.properties >/dev/null
  touch "$ANDROID_HOME"/{platforms/android-37.0/android.jar,build-tools/37.0.0/lib/d8.jar}
}
remember_run() {
  toolchain=$(key_of toolchain) downloads=$(key_of downloads) results=$(key_of results)
  main_dated=$(date_of main.kt) linked_dated=$(date_of linked.kt) link_dated=$(date_of points-to-linked.kt)
  platform_dated=$(date_of android.jar) tools_dated=$(date_of d8.jar)
}
same() { [ -n "$2" ] && [ "$2" = "$3" ] || complain "$1 went from '$2' to '$3'"; }
differs() { [ -n "$2" ] && [ -n "$3" ] && [ "$2" != "$3" ] || complain "$1 stayed '$2'"; }

git init -q -b main "$work/remote"
cd "$work/remote"
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {$clone_url}}')
export GITHUB_SHA ANDROID_HOME="$work/android-sdk" ImageVersion=1
install_android_sdk 1
mkdir src
cp "$here/tests/fake-kotlin.sh" kotlin
echo 'product: jvm/app' >module.yaml
echo 'fun main() = one()' >src/main.kt
echo 'fun one() {}' >src/linked.kt
ln -s linked.kt src/points-to-linked.kt
commit_as_head first

check passes 'a project at the root, without inputs'
[ "$(grep '^ran ' "$work/out")" = $'ran build in /\nran test in /' ] || complain "$(<"$work/out")"
remember_run

commit_as_head 'nothing changed'
install_android_sdk 1
check passes 'another checkout of the same files, on another machine'
same 'the time of the Android platform' "$platform_dated" "$(date_of android.jar)"
same 'the time of the Android build tools' "$tools_dated" "$(date_of d8.jar)"
same 'the key of the toolchain' "$toolchain" "$(key_of toolchain)"
same 'the key of the downloads' "$downloads" "$(key_of downloads)"
same 'the key of the results' "$results" "$(key_of results)"
same 'the time of a file' "$main_dated" "$(date_of main.kt)"
differs 'the time of a link, whose target can change' "$link_dated" "$(date_of points-to-linked.kt)"

ImageVersion=2 check passes 'the same files on a machine with another image'
differs 'the key of the results, which are saved only under a new key' "$results" "$(key_of results)"
log_has "\"restore-keys\": \"${results%-*-}-\""

paths_of() { sed -n 's/^set up actions\/cache //p' "$work/out" | jq -r '.path | split("\n")[] | select(startswith("~"))'; }
on_a_mac() { ANDROID_HOME='' RUNNER_OS=macOS RUNNER_ARCH=$1 check passes "a $1 Mac without an Android SDK"; }
mac_folder='~/Library/Caches/JetBrains/Kotlin'
on_a_mac ARM64
[ "$(paths_of)" = "$mac_folder/cli
$mac_folder/*" ] || complain "a Mac caches $(paths_of)"
log_has "!$mac_folder/telemetry"
arm_toolchain=$(key_of toolchain) arm_downloads=$(key_of downloads) arm_results=$(key_of results)
on_a_mac X64
for kind in toolchain downloads results; do
  arm_key=arm_$kind
  differs "the key of the $kind on a Mac with another processor" "${!arm_key}" "$(key_of "$kind")"
  differs "the key of the $kind on Linux with the same processor" "${!kind}" "$(key_of "$kind")"
done
log_lacks macOS-ARM64

RUNNER_OS=Windows check fails 'a system whose cache folder is not known'
log_has '::error::The setup of the Kotlin Toolchain caches nothing on Windows'
log_lacks 'set up actions/cache'

echo 'fun two() {}' >src/linked.kt
commit_as_head 'a source changed, but not its size'
check passes 'a changed source that a link points to'
same 'the key of the downloads' "$downloads" "$(key_of downloads)"
differs 'the key of the results' "$results" "$(key_of results)"
differs 'the time of the changed file' "$linked_dated" "$(date_of linked.kt)"
same 'the time of the other file' "$main_dated" "$(date_of main.kt)"

install_android_sdk 2
check passes 'a new revision of the Android SDK'
differs 'the time of the Android platform' "$platform_dated" "$(date_of android.jar)"
differs 'the time of the Android build tools' "$tools_dated" "$(date_of d8.jar)"

echo 'product: jvm/lib' >module.yaml
commit_as_head 'a module file changed'
check passes 'a changed module file'
same 'the key of the toolchain' "$toolchain" "$(key_of toolchain)"
differs 'the key of the downloads' "$downloads" "$(key_of downloads)"

old_version=${toolchain%toolchain-}
echo 'kotlin_cli_version=100.1.0' >>kotlin
commit_as_head 'a new version of the toolchain'
check passes 'a new version of the toolchain'
differs 'the key of the toolchain' "$toolchain" "$(key_of toolchain)"
log_lacks "$old_version"

echo 'build fails' >src/main.kt
commit_as_head 'a compile error'
check fails 'a compile error'
log_lacks 'ran test'

echo 'test fails' >src/main.kt
commit_as_head 'a failed test'
check fails 'a failed test'
log_has 'ran test'

mkdir -p apps/player
git mv kotlin module.yaml src apps/player
echo 'fun main() = one()' >apps/player/src/main.kt
commit_as_head 'the project moved into a folder'
check passes 'a project in a folder' working-directory=apps/player
[ "$(grep '^ran ' "$work/out")" = $'ran build in /apps/player/\nran test in /apps/player/' ] || complain "$(<"$work/out")"
log_has 'apps/player/build/*'

exit "$failed"
