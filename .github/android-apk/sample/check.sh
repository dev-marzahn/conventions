#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 1 ] || { echo 'check: usage: check.sh <directory> <file>[=<version-code>]...' >&2; exit 2; }
: "${ANDROID_HOME:?}" "${CERTIFICATE_SHA256:?}" "${VERSION:?}" "${METADATA?}"
directory=$1
shift
build_tools=$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -n 1)

expect() {
  [ "$2" = "$3" ] || { echo "::error::$1 is '$2', not '$3'"; exit 1; }
}

expect 'The set of files' "$(ls "$directory" | sort | xargs)" "$(printf '%s\n' "${@%%=*}" | sort | xargs)"

for file in "$@"; do
  [[ $file == *=* ]] || continue
  name=${file%%=*}
  apk=$directory/$name
  expect "The signer of $name" \
    "$("$build_tools/apksigner" verify --print-certs "$apk" | sed -n 's/.*certificate SHA-256 digest: //p')" "$CERTIFICATE_SHA256"
  expect "The version of $name" \
    "$("$build_tools/aapt2" dump badging "$apk" | sed -n "s/^package: .* versionCode='\([^']*\)' versionName='\([^']*\)'.*/\1 \2/p")" \
    "${file#*=} $VERSION"
  manifest=$("$build_tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk")
  while read -r value; do
    [ -z "$value" ] || [[ $manifest == *"=\"$value\""* ]] ||
      { echo "::error::$name was not built with $value"; exit 1; }
  done <<<"$METADATA"
  echo "ok: $name, version ${file#*=} $VERSION"
done
