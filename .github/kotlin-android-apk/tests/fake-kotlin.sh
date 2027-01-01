#!/usr/bin/env bash
set -euo pipefail

echo "ran $* in ${PWD#"$GITHUB_WORKSPACE"}/ for $CONVENTIONS_CHANNEL with ${MAPS_KEY-no build secret}"
outcome=$(<outcome-of-build)
version=$CONVENTIONS_VERSION
[ "$outcome" != 'sets its own version' ] || version=0.0.7
apk=build/tasks/_app_buildAndroidRelease/app-release.apk
mapping=build/tasks/_app_codeAndroidRelease/mapping.txt
build_tools=$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools")
platform=$ANDROID_HOME/platforms/$(ls "$ANDROID_HOME/platforms")

[ "$outcome" != 'leaves no APK' ] || exit 0
mkdir -p "$(dirname "$apk")" "$(dirname "$mapping")"
"$build_tools/aapt2" link --manifest AndroidManifest.xml -I "$platform/android.jar" \
  --version-code 1 --version-name "$version" -o "$apk"
[ "$outcome" = 'does not sign' ] ||
  "$build_tools/apksigner" sign --ks "$ANDROID_KEYSTORE_FILE" --ks-key-alias "$ANDROID_KEY_ALIAS" \
    --ks-pass env:ANDROID_KEYSTORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD "$apk"
[ "$outcome" = 'leaves no mapping file' ] || echo 'a.b -> c:' >"$mapping"
[ "$outcome" != fails ]
