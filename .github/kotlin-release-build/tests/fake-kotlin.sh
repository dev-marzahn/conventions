#!/usr/bin/env bash
set -euo pipefail

echo "ran $* in ${PWD#"$GITHUB_WORKSPACE"}/"
[ "$1" = build ] || exit 0
apk_folder=build/tasks/_app_buildAndroidRelease
mkdir -p "$apk_folder"
case $(<outcome-of-build) in
  fails) exit 1 ;;
  'leaves an APK') touch "$apk_folder/app-release.apk" ;;
  'leaves no APK') ;;
esac
