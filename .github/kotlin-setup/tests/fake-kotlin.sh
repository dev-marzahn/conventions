#!/usr/bin/env bash
set -euo pipefail

echo "ran $1 in ${PWD#"$GITHUB_WORKSPACE"}/"
for source in src/*; do
  echo "$source dated $(python3 -I -c 'import os, sys; print(os.lstat(sys.argv[1]).st_mtime_ns)' "$source")"
done
if grep -qx "$1 fails" src/main.kt; then exit 1; fi
