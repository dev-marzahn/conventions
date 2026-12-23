#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
unset DISPLAY
export TMPDIR=$work START_ONCE_INTERVAL_SECONDS=0.1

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

make_app() {
  rm -rf app dist
  mkdir -p app/bin app/lib
  echo 'bundled file' >app/lib/data.txt
  printf '#!/bin/sh\n%s\n' "$1" >'app/bin/Stand In'
  chmod +x 'app/bin/Stand In'
}

package() {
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

nothing_left_running() {
  status=0
  output=$(pgrep --list-full --full "$work/.*/bin/Stand In") || status=$?
  [ "$status" -eq 1 ]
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

working_app='cat "$(dirname "$0")/../lib/data.txt"
if [ "$#" -gt 0 ]; then printf "[%s]\n" "$@"; exit; fi
grep "/tmp/.X11-unix/X${DISPLAY#:}\$" /proc/net/unix || exit 1
exec sleep 600'

make_app "$working_app"
package
check 'an app that runs on the virtual display becomes one executable AppImage' only_an_executable_is_written
check 'the AppImage starts the app with its arguments' arguments_arrive

make_app 'echo "cannot open settings"; exit 7'
package
check 'an app that exits within 10 seconds fails with its status' refused_naming 'exited with status 7'
check 'the log of an app that exits is printed' refused_naming 'cannot open settings'

make_app 'trap "" TERM; echo "still saving"; while :; do sleep 1; done'
package
check 'an app that ignores SIGTERM fails' refused_naming 'still running 10 seconds after SIGTERM'
check 'the log of an app that ignores SIGTERM is printed' refused_naming 'still saving'
check 'an app that ignores SIGTERM is not left running' nothing_left_running

make_app "$working_app"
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
