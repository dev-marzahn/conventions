#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
export TMPDIR=$work

failed=0
check() {
  local name=$1
  shift
  if "$@"; then
    echo "ok: $name"
  else
    printf 'FAIL: %s\nexit %s, output:\n%s\n' "$name" "$status" "$output" >&2
    failed=1
  fi
}

package() {
  rm -rf dist
  status=0
  output=$("$here/appimage.sh" "${1:-app}" "${2:-stand-in.desktop}" "${3:-logo.svg}" dist/stand-in.AppImage 2>&1) || status=$?
}

refused_naming() {
  [ "$status" -ne 0 ] && [[ $output == *"$1"* ]] && [ ! -e dist ]
}

only_an_executable_is_written() {
  [ "$status" -eq 0 ] && [ "$(ls -A dist)" = stand-in.AppImage ] && [ -x dist/stand-in.AppImage ]
}

arguments_arrive() {
  status=0
  output=$(dist/stand-in.AppImage --appimage-extract-and-run 'two words' '' --flag='$x' 2>&1) || status=$?
  [ "$status" -eq 0 ] && [ "$output" = $'bundled file\n[two words]\n[]\n[--flag=$x]' ]
}

cat >stand-in.desktop <<'ENTRY'
[Desktop Entry]
Type=Application
Name=Stand In
Exec="Stand In" %U
Icon=stand-in
Categories=Utility;
ENTRY
echo '<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64"/>' >logo.svg

mkdir -p app/bin app/lib
echo 'bundled file' >app/lib/data.txt
printf '#!/bin/sh\n%s\n' 'cat "$(dirname "$0")/../lib/data.txt"; printf "[%s]\n" "$@"' >'app/bin/Stand In'
chmod +x 'app/bin/Stand In'

package
check 'an app directory becomes one executable AppImage' only_an_executable_is_written
check 'the AppImage starts the app with its arguments' arguments_arrive

for download in appimagetool-x86_64.AppImage runtime-x86_64; do
  TAMPERED=$download PATH="$here/appimage/tampered-download:$PATH" package
  check "another checksum for $download stops the build" refused_naming "$download: expected"
done

package app missing.desktop
check 'a missing desktop entry is named' refused_naming 'not found: missing.desktop'
package app stand-in.desktop missing.svg
check 'a missing icon is named' refused_naming 'not found: missing.svg'
rm 'app/bin/Stand In'
package
check 'a missing launcher is named' refused_naming 'app/bin/Stand In'
for key in Exec Icon; do
  grep -v "^$key=" stand-in.desktop >"no-$key.desktop"
done
package app no-Exec.desktop
check 'a desktop entry without Exec is named' refused_naming 'No Exec in the desktop entry: no-Exec.desktop'
package app no-Icon.desktop
check 'a desktop entry without Icon is named' refused_naming 'No Icon in the desktop entry: no-Icon.desktop'

exit "$failed"
