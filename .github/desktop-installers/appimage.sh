#!/usr/bin/env bash
set -euo pipefail

appimagetool_version=1.9.1
appimagetool_sha256=ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0
runtime_version=20251108
runtime_sha256=2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d

fail() {
  echo "::error::$*" >&2
  exit 1
}

[ "$#" -eq 4 ] || fail "Usage: $0 <app-dir> <desktop-entry> <icon> <output-file>"
app_dir=$1 desktop_entry=$2 icon=$3 output=$4
here=$(cd "$(dirname "$0")" && pwd)

entry_value() {
  sed -n "/^$1 *=/{s/^[^=]*= *//p;q;}" "$desktop_entry"
}

program_of() {
  case $1 in
    '"'*) local unquoted=${1#\"}; echo "${unquoted%%\"*}" ;;
    *) echo "${1%% *}" ;;
  esac
}

download() {
  local url=$1 sha256=$2 file=$3 actual
  curl --fail --silent --show-error --location --retry 3 --output "$file" "$url"
  actual=$(sha256sum "$file" | cut -d ' ' -f 1)
  [ "$actual" = "$sha256" ] || fail "Checksum mismatch for $url: expected $sha256, got $actual"
  chmod +x "$file"
}

[ -f "$desktop_entry" ] || fail "Desktop entry not found: $desktop_entry"
[ -f "$icon" ] || fail "Icon not found: $icon"
program=$(program_of "$(entry_value Exec)")
[ -n "$program" ] || fail "No Exec in the desktop entry: $desktop_entry"
icon_name=$(entry_value Icon)
[ -n "$icon_name" ] || fail "No Icon in the desktop entry: $desktop_entry"
launcher="$app_dir/bin/$program"
[ -f "$launcher" ] && [ -x "$launcher" ] || fail "Launcher not found or not executable: $launcher"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

releases=https://github.com/AppImage
download "$releases/appimagetool/releases/download/$appimagetool_version/appimagetool-x86_64.AppImage" \
  "$appimagetool_sha256" "$work/appimagetool"
download "$releases/type2-runtime/releases/download/$runtime_version/runtime-x86_64" \
  "$runtime_sha256" "$work/runtime"

contents="$work/AppDir"
mkdir -p "$contents/usr"
cp -a "$app_dir/." "$contents/usr/"
ln -s "usr/bin/$program" "$contents/launcher"
install -m 755 "$here/appimage/AppRun" "$contents/AppRun"
install -m 644 "$desktop_entry" "$contents/$(basename "$desktop_entry")"
install -m 644 "$icon" "$contents/$icon_name.${icon##*.}"

ARCH=x86_64 "$work/appimagetool" --appimage-extract-and-run --runtime-file "$work/runtime" \
  "$contents" "$work/built.AppImage"
xvfb-run --auto-servernum "$here/appimage/start-once.sh" "$work/built.AppImage"

mkdir -p "$(dirname "$output")"
mv "$work/built.AppImage" "$output"
