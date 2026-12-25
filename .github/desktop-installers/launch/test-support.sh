#!/usr/bin/env bash

[ -n "${DISPLAY:-}" ] || exec xvfb-run --auto-servernum "$here/${0##*/}"

work=$(mktemp -d)
clean_up() {
  if dpkg --status launch-stand-in >/dev/null 2>&1; then sudo dpkg --purge launch-stand-in >/dev/null; fi
  rm -rf "$work"
}
trap clean_up EXIT
mkdir "$work/temp"
export TMPDIR=$work/temp LEFT_SECONDS=86399
export SECONDS_AFTER_FIRST_SCREEN=3 END_SECONDS=5
export PATH=$here/fakes:$PATH

javac -d "$work/classes" "$here/stand-in/StandIn.java" "$here/stand-in/org/jetbrains/skiko/SkiaLayer.java"
jar --create --file "$work/stand-in.jar" -C "$work/classes" .
class_path=$work/stand-in.jar

failed=0
check() {
  local case=$1
  shift
  if "$@"; then
    echo "ok: $case"
  else
    printf 'FAIL: %s\nexit %s, said:\n%s\n' "$case" "$status" "$said" >&2
    failed=1
  fi
}

write_launcher() {
  local java=${3:-java}
  mkdir -p "$(dirname "$1")"
  printf '#!/bin/sh\nexec "%s" -cp "%s" StandIn %s "$0"\n' "$java" "$class_path" "$2" >"$1"
  chmod +x "$1"
}

make_dmg() {
  local contents="$work/volume/Stand In.app/Contents"
  rm -rf "$work/volume" "$work/stand-in.dmg.attempts"
  write_launcher "$contents/MacOS/Stand In" "$@"
  echo '<key>CFBundleExecutable</key><string>Stand In</string>' >"$contents/Info.plist"
  tar -cf "$work/stand-in.dmg" -C "$work/volume" .
}

make_msi() {
  rm -rf "$work/stand-in.msi"
  write_launcher "$work/stand-in.msi/Stand In/Stand In.exe" "$@"
  mkdir "$work/stand-in.msi/Stand In/app"
  touch "$work/stand-in.msi/Stand In/app/Stand In.cfg"
}

make_deb() {
  local package=$work/package installed=/opt/launch-stand-in
  rm -rf "$package"
  write_launcher "$package$installed/bin/Stand In" "$@"
  mkdir -p "$package$installed/lib/app" "$package/DEBIAN"
  touch "$package$installed/lib/app/Stand In.cfg"
  printf '[Desktop Entry]\nType=Application\nName=Stand In\nExec=true\nCategories=Utility;\n' \
    >"$package$installed/lib/launch-stand-in.desktop"
  printf '%s\n' 'Package: launch-stand-in' 'Version: 1.0' 'Architecture: all' 'Depends: xdg-utils' \
    'Maintainer: nobody <nobody@example.com>' 'Description: stand-in' >"$package/DEBIAN/control"
  printf '#!/bin/sh\nset -e\nxdg-desktop-menu install %s/lib/launch-stand-in.desktop\n' "$installed" \
    >"$package/DEBIAN/postinst"
  printf '#!/bin/sh\nset -e\nxdg-desktop-menu uninstall %s/lib/launch-stand-in.desktop\n' "$installed" \
    >"$package/DEBIAN/prerm"
  chmod +x "$package/DEBIAN/postinst" "$package/DEBIAN/prerm"
  dpkg-deb --root-owner-group --build "$package" "$work/stand-in.deb" >/dev/null
}

make_appimage() {
  write_launcher "$work/unpacked-app" "$@"
  printf '#!/bin/sh\n[ "$1" = --appimage-extract-and-run ] || exit 9\n"%s"\n' "$work/unpacked-app" >"$work/stand-in.AppImage"
  chmod +x "$work/stand-in.AppImage"
}

start() {
  status=0
  said=$("$here/check.sh" "$@" 2>&1) || status=$?
}

nothing_left() {
  ! pgrep -f "$work/stand-in.jar|$work/.*/Stand In|^sleep $LEFT_SECONDS" && [ -z "$(ls -A "$work/temp")" ]
}

passed() {
  [ "$status" -eq 0 ] && [[ $said == *"$1: the app drew its first screen after "* ]] && nothing_left
}

failed_with() {
  [ "$status" -eq 1 ] && [[ $said == *"::error::$1"* ]] && [[ $said == *"$2"* ]] && nothing_left
}
