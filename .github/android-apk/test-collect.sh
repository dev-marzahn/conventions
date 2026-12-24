#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_HOME:?}"
collect=$(cd "$(dirname "$0")" && pwd)/collect.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

version=102.11.0+5.abc1234
build_tools=$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -n 1)
platform=$ANDROID_HOME/platforms/$(ls "$ANDROID_HOME/platforms" | sort -V | tail -n 1)

unsigned_apk() {
  local apk=$1 version_code=$2 version_name=$3
  "$build_tools/aapt2" link --manifest AndroidManifest.xml -I "$platform/android.jar" \
    --version-code "$version_code" --version-name "$version_name" -o "$apk"
}

signed_apk() {
  unsigned_apk "$@"
  "$build_tools/apksigner" sign --ks test.keystore --ks-pass pass:throwaway "$1"
}

cat >AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="dev.marzahn.conventions.collected">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
  <application android:hasCode="false" />
</manifest>
XML
keytool -genkeypair -keystore test.keystore -storepass throwaway -alias test -keyalg RSA -dname CN=test 2>/dev/null
signed_apk first.apk 1 "$version"
signed_apk second.apk 2 "$version"
signed_apk other-version.apk 1 0.0.7
unsigned_apk unsigned.apk 1 "$version"
first_entry_time_offset=10
cp first.apk tampered.apk
printf 'xx' | dd of=tampered.apk bs=1 seek="$first_entry_time_offset" conv=notrunc 2>/dev/null

failed=0
complain() {
  echo "FAIL: $case: $1" >&2
  failed=1
}

start_case() {
  case=$1
  local flavor=${2:-}
  variant=${flavor:+${flavor}Release}
  variant=${variant:-release}
  release_dir=app/build/outputs/apk/${flavor:+$flavor/}release
  rm -rf app out
  mkdir -p "$release_dir" "app/build/outputs/mapping/$variant"
  echo 'a.b -> c:' >"app/build/outputs/mapping/$variant/mapping.txt"
  elements='[]'
  export ABIS='' ATTACH_MAPPING=false
}

leave_apk() {
  local apk=$1 file=$2 abi=${3:-}
  cp "$apk" "$release_dir/$file"
  elements=$(jq --arg file "$file" --arg abi "$abi" \
    '. + [{filters: (if $abi == "" then [] else [{filterType: "ABI", value: $abi}] end), outputFile: $file}]' \
    <<<"$elements")
}

run_collect() {
  jq --arg variant "$variant" '{variantName: $variant, elements: .}' <<<"$elements" >"$release_dir/output-metadata.json"
  status=0
  "$collect" app sample "$version" nightly out >said 2>&1 || status=$?
}

collects() {
  run_collect
  [ "$status" -eq 0 ] || complain "exit $status, said $(<said)"
  local files
  files=$(ls out 2>/dev/null | paste -sd ' ' -)
  [ "$files" = "$*" ] || complain "left '$files', expected '$*'"
  echo "ran: $case"
}

refuses() {
  run_collect
  [ "$status" -eq 1 ] || complain "exit $status, said $(<said)"
  local message=$1
  grep -qF -- "$message" said || complain "no '$message' in $(<said)"
  [ ! -e out ] || complain "left $(ls out)"
  echo "ran: $case"
}

same() {
  cmp -s "$1" "$2" || complain "$2 is not the APK the build left for it"
}

start_case 'a build without splits'
leave_apk first.apk app-release.apk
collects sample-nightly.apk
same first.apk out/sample-nightly.apk

start_case 'a build with splits'
export ABIS=$'x86_64\narm64-v8a\n'
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
leave_apk second.apk app-x86_64-release.apk x86_64
collects sample-nightly-arm64-v8a.apk sample-nightly-x86_64.apk
same first.apk out/sample-nightly-arm64-v8a.apk
same second.apk out/sample-nightly-x86_64.apk

start_case 'a missing ABI'
export ABIS='arm64-v8a x86_64'
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
refuses 'arm64-v8a, x86_64. Found: arm64-v8a'

start_case 'an ABI whose listed APK is gone'
export ABIS='arm64-v8a x86_64'
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
leave_apk second.apk app-x86_64-release.apk x86_64
rm app/build/outputs/apk/release/app-x86_64-release.apk
refuses 'arm64-v8a, x86_64. Found: arm64-v8a'

start_case 'an ABI nobody expected'
export ABIS=arm64-v8a
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
leave_apk second.apk app-x86_64-release.apk x86_64
refuses 'arm64-v8a. Found: arm64-v8a, x86_64'

start_case 'a universal APK beside the splits'
export ABIS=arm64-v8a
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
leave_apk second.apk app-universal-release.apk
refuses 'arm64-v8a. Found: arm64-v8a, universal'

start_case 'splits in a build expected to have none'
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
leave_apk second.apk app-x86_64-release.apk x86_64
refuses 'universal. Found: arm64-v8a, x86_64'

start_case 'a second APK the build does not list'
leave_apk first.apk app-release.apk
cp second.apk app/build/outputs/apk/release/copy.apk
refuses 'universal. Found: copy.apk, universal'

start_case 'no APK'
refuses 'universal. Found: none'

start_case 'an unsigned APK among signed ones'
export ABIS='arm64-v8a x86_64'
leave_apk first.apk app-arm64-v8a-release.apk arm64-v8a
leave_apk unsigned.apk app-x86_64-release-unsigned.apk x86_64
refuses 'app-x86_64-release-unsigned.apk is unsigned or its signature does not verify'

start_case 'an APK changed after it was signed'
leave_apk tampered.apk app-release.apk
refuses 'app-release.apk is unsigned or its signature does not verify'

start_case 'the mapping file'
export ATTACH_MAPPING=true
leave_apk first.apk app-release.apk
collects sample-nightly-mapping.txt sample-nightly.apk
same app/build/outputs/mapping/release/mapping.txt out/sample-nightly-mapping.txt

start_case 'the mapping file of a build with one flavor' foss
export ATTACH_MAPPING=true
leave_apk first.apk app-foss-release.apk
collects sample-nightly-mapping.txt sample-nightly.apk
same first.apk out/sample-nightly.apk
same app/build/outputs/mapping/fossRelease/mapping.txt out/sample-nightly-mapping.txt

start_case 'a missing mapping file'
export ATTACH_MAPPING=true
leave_apk first.apk app-release.apk
rm app/build/outputs/mapping/release/mapping.txt
refuses 'The build left no mapping file at app/build/outputs/mapping/release/mapping.txt'

start_case 'an app that sets its own version'
leave_apk other-version.apk app-release.apk
refuses "app-release.apk has versionName '0.0.7', expected '$version'"

start_case 'a debug build beside the release build'
leave_apk first.apk app-release.apk
mkdir app/build/outputs/apk/debug
cp unsigned.apk app/build/outputs/apk/debug/app-debug.apk
echo '{"variantName": "debug", "elements": []}' >app/build/outputs/apk/debug/output-metadata.json
collects sample-nightly.apk

start_case 'two flavors'
leave_apk first.apk app-release.apk
mkdir -p app/build/outputs/apk/foss/release
echo '{"variantName": "fossRelease", "elements": []}' >app/build/outputs/apk/foss/release/output-metadata.json
refuses 'Expected one release build in app/build/outputs/apk'

exit "$failed"
