#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 3 ] || { echo 'check-dmgs: usage: check-dmgs.sh <directory> <version> <preview> <dmg-name>...' >&2; exit 2; }
directory=$1
version=$2
preview=$3
shift 3

scripts=$(cd "$(dirname "$0")/../../desktop-installers" && pwd)
volume=$(mktemp -d)
clean_up() {
  hdiutil detach "$volume" -force >/dev/null 2>&1 || true
  rmdir "$volume"
}
trap clean_up EXIT

failed=0
expect() {
  [ "$2" = "$3" ] || { echo "::error::$1 is '$2', not '$3'"; failed=1; }
}

expect 'The set of installers' "$(find "$directory" -type f -exec basename {} \; | sort | xargs)" \
  "$(printf '%s\n' "$@" | sort | xargs)"
for name in "$@"; do
  dmg=$(find "$directory" -type f -name "$name")
  "$scripts/retry-hdiutil.sh" attach "$dmg" -nobrowse -readonly -mountpoint "$volume"
  contents="$volume/Sample App.app/Contents"
  expect "The package version of $name" \
    "$(plutil -extract CFBundleShortVersionString raw "$contents/Info.plist")" "${version%%+*}"
  about=$(java -classpath "$contents/app/*" About)
  expect "What the app in $name says about itself" "$about" "version $version, preview $preview"
  hdiutil detach "$volume" -force >/dev/null
  echo "$name: package version ${version%%+*}, $about"
done
exit "$failed"
