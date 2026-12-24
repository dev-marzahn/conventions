#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 1 ] || { echo 'check: usage: check.sh <directory> <file>[=<version-code>]...' >&2; exit 2; }
: "${CERTIFICATE_SHA256:?}" "${VERSION:?}" "${METADATA?}"
. "$(dirname "$0")/read-apk.sh"
directory=$1
shift

expect() {
  [ "$2" = "$3" ] || { echo "::error::$1 is '$2', not '$3'"; exit 1; }
}

expect 'The set of files' "$(ls "$directory" | sort | xargs)" "$(printf '%s\n' "${@%%=*}" | sort | xargs)"

for file in "$@"; do
  [[ $file == *=* ]] || continue
  name=${file%%=*}
  apk=$directory/$name
  expect "The signer of $name" "$(signer_of "$apk")" "$CERTIFICATE_SHA256"
  expect "The version of $name" "$(version_of "$apk")" "${file#*=} $VERSION"
  manifest=$(manifest_of "$apk")
  while read -r value; do
    [ -z "$value" ] || [[ $manifest == *"=\"$value\""* ]] ||
      { echo "::error::$name was not built with $value"; exit 1; }
  done <<<"$METADATA"
  echo "ok: $name, version ${file#*=} $VERSION"
done
