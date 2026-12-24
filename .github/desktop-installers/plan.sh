#!/usr/bin/env bash
set -euo pipefail

refuse() {
  echo "::error::$1"
  exit 1
}

version_and_label=$("$(dirname "$0")/../app-build/check-inputs.sh")
read -r version label <<<"$version_and_label"
[[ -z $MAX_INSTALLER_MB || $MAX_INSTALLER_MB =~ ^[1-9][0-9]*$ ]] ||
  refuse "max-installer-mb must be a whole number above 0, not '$MAX_INSTALLER_MB'"
[[ -z $LINUX_APP_TASK || (-n $APPIMAGE_DESKTOP_ENTRY && -n $APPIMAGE_ICON) ]] ||
  refuse 'linux-app-task needs appimage-desktop-entry and appimage-icon'

platforms=()
add_platform() {
  platforms+=("{\"name\":\"$1\",\"runner\":\"$2\"}")
}
if [ -n "$MACOS_APP_TASK" ]; then
  add_platform macos-arm64 macos-15
  add_platform macos-x64 macos-15-intel
fi
if [ -n "$MSI_TASK" ]; then add_platform windows-x64 windows-latest; fi
if [ -n "$DEB_TASK$LINUX_APP_TASK" ]; then add_platform linux-x64 ubuntu-latest; fi
[ ${#platforms[@]} -gt 0 ] ||
  refuse 'Nothing to build: set macos-app-task, msi-task, deb-task or linux-app-task'

{
  echo "version=$version"
  echo "package-version=${version%%+*}"
  echo "label=$label"
  (IFS=, && echo "platforms=[${platforms[*]}]")
} >>"$GITHUB_OUTPUT"
