#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'install: usage: install.sh <dmg|msi|deb|AppImage> <empty-directory>' >&2; exit 2; }
installer=$1
directory=$2

only_settings_file() {
  local settings
  settings=$(grep -E '/app/[^/]+\.cfg$' || true)
  if [ -z "$settings" ] || [[ $settings == *$'\n'* ]]; then
    echo "The app must have one app/*.cfg, but has: ${settings:-none}" >&2
    return 1
  fi
  echo "$settings"
}

install_dmg() {
  local volume=$directory/volume app
  "$(dirname "$0")/../retry-hdiutil.sh" attach "$installer" -nobrowse -readonly -mountpoint "$volume" >&2
  trap 'hdiutil detach "$directory/volume" -force >&2' EXIT
  cp -a "$volume"/*.app "$directory/"
  app=$(echo "$directory"/*.app)
  echo "$app/Contents/MacOS/$(plutil -extract CFBundleExecutable raw "$app/Contents/Info.plist")"
}

install_msi() {
  local settings
  MSYS2_ARG_CONV_EXCL='*' msiexec.exe /a "$(cygpath -w "$installer")" /qn "TARGETDIR=$(cygpath -w "$directory")" >&2
  settings=$(find "$directory" -type f | only_settings_file)
  echo "${settings%/app/*}/$(basename "$settings" .cfg).exe"
}

install_deb() {
  local package settings menu_directory_of_a_desktop_system=/usr/share/desktop-directories
  sudo mkdir -p "$menu_directory_of_a_desktop_system"
  sudo apt-get update >&2
  sudo apt-get install --yes "$installer" >&2
  package=$(dpkg-deb --field "$installer" Package)
  settings=$(dpkg --listfiles "$package" | only_settings_file)
  echo "${settings%/lib/app/*}/bin/$(basename "$settings" .cfg)"
}

case $installer in
  *.dmg) install_dmg ;;
  *.msi) install_msi ;;
  *.deb) install_deb ;;
  *.AppImage) echo "$installer" ;;
  *) echo "Not a dmg, msi, deb or AppImage: $installer" >&2; exit 2 ;;
esac
