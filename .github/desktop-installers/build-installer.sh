#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'build-installer: usage: build-installer.sh <dmg|msi|deb|AppImage> <gradle-task>' >&2; exit 2; }
format=$1
task=$2

scripts=$(cd "$(dirname "$0")" && pwd)
repository=$PWD
installers=$RUNNER_TEMP/desktop-installers
installer=$installers/$APP_NAME-$LABEL-$PLATFORM.$format
binaries=build/compose/binaries

case $format in
  dmg)
    wanted='.app directory'
    match=(-path "*/$binaries/*" -type d -name '*.app' -prune)
    ;;
  msi | deb)
    wanted=".$format file"
    match=(-path "*/$binaries/*" -type f -name "*.$format")
    ;;
  AppImage)
    wanted='app directory'
    match=(-path "*/$binaries/*/app/*" -type d -prune)
    ;;
  *)
    echo "build-installer: unknown format $format" >&2
    exit 2
    ;;
esac

cd "$WORKING_DIRECTORY"
./gradlew "$task"

outputs=()
while IFS= read -r output; do
  outputs+=("$output")
done < <(find . "${match[@]}" -print)
case ${#outputs[@]} in
  0)
    echo "::error::$task left no $wanted in $binaries"
    exit 1
    ;;
  1) output=${outputs[0]} ;;
  *)
    echo "::error::$task must leave one $wanted in $binaries, but left ${#outputs[@]}: ${outputs[*]}"
    exit 1
    ;;
esac

mkdir -p "$installers"
case $format in
  dmg) "$scripts/create-dmg.sh" "$output" "$installer" ;;
  msi | deb) cp "$output" "$installer" ;;
  AppImage)
    "$scripts/appimage.sh" "$output" "$repository/$APPIMAGE_DESKTOP_ENTRY" "$repository/$APPIMAGE_ICON" "$installer"
    ;;
esac

bytes=$(($(wc -c <"$installer")))
size="${installer##*/} is $bytes bytes"
if [ -n "$MAX_INSTALLER_MB" ] && [ "$bytes" -gt $((MAX_INSTALLER_MB * 1000000)) ]; then
  echo "::error::$size, over the limit of $MAX_INSTALLER_MB MB"
  exit 1
fi
echo "$size"
