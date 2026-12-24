#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 0 ] || { echo 'check: usage: check.sh <installer>...' >&2; exit 2; }

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

oldest_supported_java=17
javac --release "$oldest_supported_java" -d "$work/classes" "$here/FirstScreen.java" "$here/ProcessTree.java"
echo 'Premain-Class: FirstScreen' >"$work/manifest"
jar --create --file "$work/first-screen.jar" --manifest "$work/manifest" -C "$work/classes" .

failed=0
for installer in "$@"; do
  "$here/start.sh" "$installer" "$work/first-screen.jar" || failed=1
done
exit "$failed"
