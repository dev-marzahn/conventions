#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'create-dmg: usage: create-dmg.sh <app> <output-file>' >&2; exit 2; }
app=$1
dmg=$2
scripts=$(dirname "$0")

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/volume"
cp -a "$app" "$work/volume/"
ln -s /Applications "$work/volume/Applications"

"$scripts/retry-hdiutil.sh" create -volname "$(basename "$app" .app)" -srcfolder "$work/volume" -ov -format ULMO "$dmg" |
  tee "$work/log" || {
  status=$?
  echo "::error::hdiutil could not create ${dmg##*/}: $(tail -n 1 "$work/log")"
  exit "$status"
}

"$scripts/verify-signature.sh" "$dmg"
