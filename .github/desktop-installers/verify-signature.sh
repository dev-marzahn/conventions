#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo 'verify-signature: usage: verify-signature.sh <dmg>' >&2; exit 2; }
dmg=$1

work=$(mktemp -d)
volume=$work/volume
clean_up() {
  hdiutil detach "$volume" -force >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

"$(dirname "$0")/retry-hdiutil.sh" attach "$dmg" -nobrowse -readonly -mountpoint "$volume" | tee "$work/log" || {
  status=$?
  echo "::error::hdiutil could not open ${dmg##*/}: $(tail -n 1 "$work/log")"
  exit "$status"
}
apps=("$volume"/*.app)
app=${apps[0]}

status=0
said=$(codesign --verify --deep --strict --verbose=1 "$app" 2>&1) || status=$?
echo "$said"
[ "$status" -ne 0 ] || exit 0

unsigned_intel_app="$app: code object is not signed at all"$'\n''In architecture: x86_64'
if [ "$said" = "$unsigned_intel_app" ]; then
  echo "${dmg##*/}: ${app##*/} is unsigned, which Intel Macs accept"
  exit 0
fi

first_line=${said%%$'\n'*}
echo "::error::${dmg##*/}: the signature of ${app##*/} is not valid: ${first_line#"$app: "}"
exit 1
