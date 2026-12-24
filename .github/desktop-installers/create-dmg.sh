#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'create-dmg: usage: create-dmg.sh <app> <output-file>' >&2; exit 2; }
app=$1
dmg=$2
attempts=5
seconds_between_attempts=5

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/volume"
cp -a "$app" "$work/volume/"
ln -s /Applications "$work/volume/Applications"

for ((attempt = 1; ; attempt++)); do
  status=0
  hdiutil create -volname "$(basename "$app" .app)" -srcfolder "$work/volume" -ov -format ULMO "$dmg" \
    >"$work/log" 2>&1 || status=$?
  cat "$work/log"
  [ "$status" -ne 0 ] || break
  if [ "$attempt" -eq "$attempts" ] || ! grep -qF 'Resource busy' "$work/log"; then
    echo "::error::hdiutil could not create ${dmg##*/}: $(tail -n 1 "$work/log")"
    exit "$status"
  fi
  echo "hdiutil found the disk image busy (attempt $attempt of $attempts)"
  sleep "$seconds_between_attempts"
done

"$(dirname "$0")/verify-signature.sh" "$dmg"
