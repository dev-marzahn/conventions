#!/usr/bin/env bash
set -euo pipefail

refuse() {
  echo "::error::$1"
  exit 1
}

[[ $APP_NAME =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] ||
  refuse "app-name may hold only letters, digits, dots, dashes and underscores, since it starts every file name, not '$APP_NAME'"
[[ $VERSION =~ ^v?([0-9]+\.[0-9]+\.[0-9]+(\+[0-9]+\.[0-9a-f]{7,40})?)$ ]] ||
  refuse "version must be X.Y.Z or X.Y.Z+<commits>.<sha>, not '$VERSION'"
version=${BASH_REMATCH[1]}
case $CHANNEL in
  canary | nightly) label=$CHANNEL ;;
  release)
    [[ $version != *+* ]] || refuse "a release needs a version X.Y.Z, not '$VERSION'"
    label=$version
    ;;
  *) refuse "channel must be canary, nightly or release, not '$CHANNEL'" ;;
esac
[[ $COMMIT =~ ^[0-9a-f]{40}$ ]] || refuse "commit must be a full commit SHA, not '$COMMIT'"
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
