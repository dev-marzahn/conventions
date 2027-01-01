#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../command-setup/tests/workflow-test.sh"
source "$here/../android-apk/tests/sample/read-apk.sh"
workflow=$here/../workflows/kotlin-android-apk.yml
installed_sdk=$ANDROID_HOME
installed_platform=$installed_sdk/platforms/$(ls "$installed_sdk/platforms" | sort -V | tail -n 1)
prerelease=102.11.0+5.abc1234
store_password=made-up-store-password
key_password=made-up-key-password

build_apk() {
  rm -rf "$RUNNER_TEMP/android-apk"
  run_workflow kotlin-android-apk.yml "$event" "$1" "$2" app-name=sample module=app working-directory=apps/player \
    channel=canary version="v$prerelease" build-secret-names=MAPS_KEY "secrets.ANDROID_KEYSTORE_BASE64=$keystore" \
    secrets.ANDROID_KEYSTORE_PASSWORD="$store_password" secrets.ANDROID_KEY_ALIAS=release \
    secrets.ANDROID_KEY_PASSWORD="$key_password" secrets.BUILD_SECRET_1=made-up-build-secret "${@:3}"
}
release=(channel=release version=102.11.0)
build_that() {
  echo "$1" >apps/player/outcome-of-build
  GITHUB_SHA=$(commit "a build that $1")
}
artifact_is() {
  local kept
  kept=$(sed -n 's/^kept in android-apk: //p' "$work/out" | xargs)
  [ "$kept" = "$*" ] || complain "the artifact has '$kept', not '$*'"
  log_has "output built=$([ $# -gt 0 ] && echo true || echo false)"
}
apk_is() {
  local apk=$RUNNER_TEMP/android-apk/$1 version=$2
  [ "$(version_of "$apk")" = "1 $version" ] || complain "$1 has the version $(version_of "$apk")"
  [ "$(signer_of "$apk")" = "$certificate" ] || complain "$1 is signed by $(signer_of "$apk")"
}
log_hides_passwords() {
  ! grep -v '^::add-mask::' "$work/out" | grep -qE "$store_password|$key_password" || complain 'a password is in the log'
}

keytool -genkeypair -keystore "$work/release.keystore" -storetype JKS -storepass "$store_password" -alias release \
  -keypass "$key_password" -keyalg RSA -dname CN=test 2>/dev/null
keystore=$(base64 <"$work/release.keystore" | tr -d '\n')
certificate=$(keytool -exportcert -keystore "$work/release.keystore" -storepass "$store_password" -alias release 2>/dev/null |
  openssl dgst -sha256 -r | cut -d ' ' -f 1)

git init -q -b main "$work/remote"
cd "$work/remote"
event=$(jq -n --arg clone_url "file://$work/remote" '{repository: {$clone_url}}')
export GITHUB_SHA GITHUB_EVENT_NAME=push ANDROID_HOME="$work/android-sdk" ImageVersion=1
mkdir -p "$ANDROID_HOME"/{platforms/android-1,build-tools/1.0.0} apps/player
ln -s "$installed_platform/android.jar" "$ANDROID_HOME/platforms/android-1/"
ln -s "$build_tools"/{aapt2,apksigner,lib} "$ANDROID_HOME/build-tools/1.0.0/"
cp "$here/tests/fake-kotlin.sh" apps/player/kotlin
echo 'product: android/app' >apps/player/module.yaml
cat >apps/player/AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="dev.marzahn.conventions.built">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
  <application android:hasCode="false" />
</manifest>
XML

build_that 'signs the APK'
build_apk passes 'a canary'
log_has 'ran build -m app -v release in /apps/player/ for canary with made-up-build-secret'
artifact_is sample-canary.apk
apk_is sample-canary.apk "$prerelease"
log_hides_passwords
start_case 'the caches of the APK beside those of the other jobs on the same commit'
grep '^set up actions/cache ' "$work/out" | grep -qE '"key": "kotlin-Linux-X64-[0-9a-f]+-results-signed-apk-[0-9a-f]+"' ||
  complain 'the key of the build results is not its own'
grep '^set up actions/cache ' "$work/out" | grep -qE '"key": "kotlin-Linux-X64-[0-9a-f]+-downloads-[0-9a-f]+-signed-apk"' ||
  complain 'the key of the downloads is not its own'
sed -n 's/^set up actions\/cache //p' "$work/out" | jq -e 'select(.key | contains("-downloads-")) |
  (.["restore-keys"] | split("\n")[0]) + "signed-apk" == .key' >/dev/null ||
  complain 'it does not start from the downloads of any job with the same dependencies'

build_apk passes 'a nightly with its mapping file' channel=nightly attach-mapping=true
log_has 'for nightly with'
artifact_is sample-nightly-mapping.txt sample-nightly.apk
apk_is sample-nightly.apk "$prerelease"

build_apk passes 'a release' "${release[@]}"
log_has 'for release with'
artifact_is sample-102.11.0.apk
apk_is sample-102.11.0.apk 102.11.0

for name in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
  for channel in canary nightly; do
    build_apk passes "a $channel with a blank $name" channel="$channel" secrets."$name"='  '
    log_has "::warning::Built no APK, since these signing secrets are missing: $name."
    log_lacks 'ran build'
    artifact_is
  done
  build_apk fails "a release without $name" "${release[@]}" secrets."$name"=
  log_has "::error::A release needs these missing secrets: $name."
  log_lacks 'ran build'
  artifact_is
done
build_apk passes 'a canary without its build secret' secrets.BUILD_SECRET_1=
log_has '::warning::Building the APK without these missing secrets: MAPS_KEY.'
log_has 'for canary with no build secret'
artifact_is sample-canary.apk
build_apk fails 'a release without its build secret' "${release[@]}" secrets.BUILD_SECRET_1=
log_has '::error::A release needs these missing secrets: MAPS_KEY.'
artifact_is

build_that 'leaves no mapping file'
build_apk fails 'a build without the mapping file that the caller wants' attach-mapping=true
log_has '::error::The build left no mapping file at apps/player/build/tasks/_app_codeAndroidRelease/mapping.txt'
artifact_is

mkdir -p apps/player/build/tasks
cp -R "$work/runner/repo/apps/player/build/tasks/_app_buildAndroidRelease" apps/player/build/tasks/
restored_apk=apps/player/build/tasks/_app_buildAndroidRelease/app-release.apk

build_that 'leaves no APK'
build_apk fails 'a build without an APK, with a signed one of an earlier run among the restored build results'
log_has "::error::The build left no release APK at $restored_apk"
artifact_is

build_that fails
build_apk fails 'a failed build'
artifact_is

build_that 'does not sign'
build_apk fails 'an unsigned APK'
log_has '::error::app-release.apk is unsigned or its signature does not verify'
artifact_is

build_that 'sets its own version'
build_apk fails 'an APK with another version'
log_has "::error::app-release.apk has versionName '0.0.7', expected '$prerelease'"
artifact_is

build_variables=$(python3 -I "$here/../android-apk/tests/build-variables.py" "$workflow" 'Build the release APK')
for name in $build_variables CONVENTIONS_ANYTHING KOTLIN_CLI_JAVA_HOME; do
  build_apk fails "a build secret with the name $name, which the build uses itself" build-secret-names="$name"
  log_has "don't use themselves, not '$name'"
done
GITHUB_EVENT_NAME=pull_request build_apk fails "an app's pull request"
log_has '::error::kotlin-android-apk.yml signs only on push, schedule or workflow_dispatch, not on pull_request'

start_case 'the steps that read a secret'
reads=$(python3 -I "$here/../android-apk/tests/secret-reads.py" "$workflow")
[ "$reads" = 'signed-apk, Prepare the signing key: secrets.ANDROID_KEYSTORE_BASE64
signed-apk, Prepare the signing key: secrets.ANDROID_KEYSTORE_PASSWORD
signed-apk, Prepare the signing key: secrets.ANDROID_KEY_ALIAS
signed-apk, Prepare the signing key: secrets.ANDROID_KEY_PASSWORD
signed-apk, Build the release APK: secrets.ANDROID_KEYSTORE_PASSWORD
signed-apk, Build the release APK: secrets.ANDROID_KEY_ALIAS
signed-apk, Build the release APK: secrets.ANDROID_KEY_PASSWORD
signed-apk, Build the release APK: secrets.BUILD_SECRET_1
signed-apk, Build the release APK: secrets.BUILD_SECRET_2' ] || complain "$reads"

exit "$failed"
