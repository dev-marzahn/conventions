#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 1 ] || { echo 'check: usage: check.sh <directory> <installer-name>...' >&2; exit 2; }
directory=$1
shift

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "::error::$1"
  exit 1
}

expect() {
  [ "$2" = "$3" ] || fail "$1 is '$2', not '$3'"
}

check_dmg() {
  local volume=$work/volume
  "$(dirname "$0")/../retry-hdiutil.sh" attach "$1" -nobrowse -readonly -mountpoint "$volume"
  expect "The Applications link in $1" "$(readlink "$volume/Applications")" /Applications
  expect "The package version of $1" \
    "$(plutil -extract CFBundleShortVersionString raw "$volume/Sample.app/Contents/Info.plist")" "$PACKAGE_VERSION"
  cp -a "$volume/Sample.app" "$2/"
  hdiutil detach "$volume" -force >/dev/null
}

check_msi() {
  expect "The package version of $1" \
    "$(msiinfo export "$1" Property | tr -d '\r' | awk -F '\t' '$1 == "ProductVersion" { print $2 }')" "$PACKAGE_VERSION"
  msiextract --directory "$2" "$1" >/dev/null
}

check_deb() {
  expect "The package version of $1" "$(dpkg-deb --field "$1" Version)" "$PACKAGE_VERSION"
  dpkg-deb --extract "$1" "$2"
}

unpack_appimage() {
  chmod +x "$1"
  (cd "$2" && "$1" --appimage-extract >/dev/null)
}

directory=$(cd "$directory" && pwd)
extra_file='library source.txt'
expect "The set of installers" "$(find "$directory" -type f ! -name "$extra_file" -exec basename {} \; | sort | xargs)" \
  "$(printf '%s\n' "$@" | sort | xargs)"
for artifact in "$directory"/*; do
  [ -f "$artifact/$extra_file" ] || fail "${artifact##*/} holds no $extra_file"
  expect "$extra_file in ${artifact##*/}" "$(<"$artifact/$extra_file")" "The library source for $VERSION"
  echo "ok: ${artifact##*/} holds $extra_file"
done

for name in "$@"; do
  installer=$(find "$directory" -type f -name "$name")
  unpacked=$work/$name
  mkdir "$unpacked"
  case $name in
    *.dmg) check_dmg "$installer" "$unpacked" ;;
    *.msi) check_msi "$installer" "$unpacked" ;;
    *.deb) check_deb "$installer" "$unpacked" ;;
    *.AppImage) unpack_appimage "$installer" "$unpacked" ;;
    *) fail "$name is no installer" ;;
  esac
  settings=$(find "$unpacked" -path '*/app/Sample.cfg')
  [ -f "$settings" ] || fail "$name holds no app/Sample.cfg"
  for option in "jpackage.app-version=$PACKAGE_VERSION" "sample.version=$VERSION" "sample.channel=$CHANNEL" \
    "sample.commit=$COMMIT"; do
    tr -d '\r' <"$settings" | grep -qxF -- "java-options=-D$option" ||
      fail "$name was not built with $option but with $(grep '^java-options=' "$settings" | xargs)"
  done
  echo "ok: $name installs $PACKAGE_VERSION, built as $CHANNEL $VERSION from $COMMIT"
done
