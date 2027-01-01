#!/usr/bin/env bash
set -euo pipefail

echo "ran $* in ${PWD#"$GITHUB_WORKSPACE"}/"
echo "compared with $(git merge-base HEAD refs/remotes/origin/HEAD)"
shopt -s nullglob
for file in src/* "$GITHUB_WORKSPACE"/shared/* \
  ${ANDROID_HOME:+"$ANDROID_HOME"/platforms/*/android.jar "$ANDROID_HOME"/build-tools/*/lib/d8.jar}; do
  echo "${file##*/} dated $(python3 -I -c 'import os, sys; print(os.lstat(sys.argv[1]).st_mtime_ns)' "$file")"
done

failures='[]'
case $(<src/main.kt) in
  'build fails') exit 1 ;;
  'test in reach fails') failures='[{"test": "app.PlayerTest", "reachable": true, "message": "plays: lost"}]' ;;
  'test out of reach fails') failures='[{"test": "app.PlayerTest", "reachable": false, "message": "plays: lost"}]' ;;
esac
mkdir -p build/flaky-tests
echo "{\"failures\": $failures}" >build/flaky-tests/verdict.json
