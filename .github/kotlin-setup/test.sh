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
  folder_link_dated=$(date_of points-to-shared)
  platform_dated=$(date_of android.jar) tools_dated=$(date_of d8.jar)
}
same() { [ -n "$2" ] && [ "$2" = "$3" ] || complain "$1 went from '$2' to '$3'"; }
differs() { [ -n "$2" ] && [ -n "$3" ] && [ "$2" != "$3" ] || complain "$1 stayed '$2'"; }

git init -q -b main "$work/remote"
cd "$work/remote"
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {$clone_url, default_branch: "main"}}')
ln -s "$here/../flaky-tests/fake-gh.sh" "$work/bin/gh"
export GITHUB_SHA ANDROID_HOME="$work/android-sdk" ImageVersion=1 FAKE_GITHUB="$work/github.json" FAKE_GH_REFUSE='' \
  GITHUB_SERVER_URL=https://github.com GITHUB_RUN_ID=7 GITHUB_RUN_ATTEMPT=1 GITHUB_REF_TYPE=branch
without_issues='{"labels": [], "issues": []}'
echo "$without_issues" >"$FAKE_GITHUB"
install_android_sdk 1
mkdir src shared
cp "$here/tests/fake-kotlin.sh" kotlin
echo 'fun shared() {}' >shared/shared.kt
echo 'product: jvm/app' >module.yaml
echo 'fun main() = one()' >src/main.kt
echo 'fun one() {}' >src/linked.kt
ln -s linked.kt src/points-to-linked.kt
ln -s ../shared src/points-to-shared
commit_as_head first

check passes 'a project at the root, without inputs'
[ "$(grep '^ran ' "$work/out")" = 'ran do fast-check in /' ] || complain "$(<"$work/out")"
log_has 'No test failed.'
remember_run

check passes 'detekt on the changed files' detekt-on-changed-files=true
[ "$(grep '^ran ' "$work/out")" = 'ran do pull-request-check in /' ] || complain "$(<"$work/out")"

commit_as_head 'nothing changed'
install_android_sdk 1
check passes 'another checkout of the same files, on another machine'
same 'the time of the Android platform' "$platform_dated" "$(date_of android.jar)"
same 'the time of the Android build tools' "$tools_dated" "$(date_of d8.jar)"
same 'the key of the toolchain' "$toolchain" "$(key_of toolchain)"
same 'the key of the downloads' "$downloads" "$(key_of downloads)"
same 'the key of the results' "$results" "$(key_of results)"
same 'the time of a file' "$main_dated" "$(date_of main.kt)"
same 'the time of a link' "$link_dated" "$(date_of points-to-linked.kt)"
differs 'the time of a link to a folder, whose files can change' "$folder_link_dated" "$(date_of points-to-shared)"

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
differs 'the time of the link to it' "$link_dated" "$(date_of points-to-linked.kt)"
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
log_lacks 'No test failed.'

echo 'test in reach fails' >src/main.kt
commit_as_head 'a failed test'
check fails 'a failed test'

mkdir -p apps/player
git mv kotlin module.yaml src apps/player
ln -sfn ../../../shared apps/player/src/points-to-shared
echo 'fun main() = one()' >apps/player/src/main.kt
commit_as_head 'the project moved into a folder'
check_player() { check "$1" "$2" working-directory=apps/player; }
check_player passes 'a project in a folder'
[ "$(grep '^ran ' "$work/out")" = 'ran do fast-check in /apps/player/' ] || complain "$(<"$work/out")"
log_has 'apps/player/build/*'
remember_run
shared_dated=$(date_of shared.kt)

echo 'fun other() {}' >shared/shared.kt
commit_as_head 'a module beside the project changed, but not its size'
check_player passes 'a changed module beside the project'
differs 'the key of the results' "$results" "$(key_of results)"
differs 'the time of the changed file' "$shared_dated" "$(date_of shared.kt)"
same 'the time of the other file' "$main_dated" "$(date_of main.kt)"

github_has() { jq -e "$1" "$FAKE_GITHUB" >/dev/null || complain "GitHub does not have $1: $(<"$FAKE_GITHUB")"; }
summary_has() { grep -qF -- "$1" "$GITHUB_STEP_SUMMARY" || complain "no '$1' in the summary"; }

default_branch=$GITHUB_SHA
git checkout -q -b topic
echo 'test out of reach fails' >apps/player/src/main.kt
out_of_reach=$(commit 'a failed test out of reach')
echo 'test in reach fails' >apps/player/src/main.kt
in_reach=$(commit 'a failed test in reach')

GITHUB_SHA=$out_of_reach FAKE_GH_REFUSE=POST check_player fails 'a failed test out of reach, without issues: write'
github_has '.issues == []'
GITHUB_SHA=$out_of_reach check_player passes 'a failed test out of reach'
log_has "compared with $default_branch"
summary_has '## Flaky tests reported'
github_has '.issues | length == 1 and .[0].title == "Flaky test: app.PlayerTest"'
GITHUB_SHA=$in_reach check_player passes 'a failed test in reach with an open issue'
summary_has '## Quarantined tests that failed'
github_has '.issues | length == 1 and (.[0].comments | length == 1)'
echo "$without_issues" >"$FAKE_GITHUB"
GITHUB_SHA=$in_reach check_player fails 'a failed test in reach without an issue'
summary_has '## Failed tests that fail this check'
github_has '.issues == []'

exit "$failed"
