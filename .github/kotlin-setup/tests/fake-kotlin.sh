#!/usr/bin/env bash
set -euo pipefail

echo "ran $1 in ${PWD#"$GITHUB_WORKSPACE"}/"
shopt -s nullglob
for file in src/* ${ANDROID_HOME:+"$ANDROID_HOME"/platforms/*/android.jar "$ANDROID_HOME"/build-tools/*/lib/d8.jar}; do
  echo "${file##*/} dated $(python3 -I -c 'import os, sys; print(os.lstat(sys.argv[1]).st_mtime_ns)' "$file")"
done
if grep -qx "$1 fails" src/main.kt; then exit 1; fi
