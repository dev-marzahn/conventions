#!/usr/bin/env bash
set -euo pipefail

[ $# -gt 0 ] || { echo 'check: usage: check.sh <installer>...' >&2; exit 2; }

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

make_agent() {
  echo "Premain-Class: $2" >"$work/manifest"
  jar --create --file "$work/agents/$1" --manifest "$work/manifest" -C "$work/agents/classes" .
}

oldest_supported_java=17
javac --release "$oldest_supported_java" -d "$work/agents/classes" "$here"/*.java
make_agent every-class.jar EveryClass
make_agent first-screen.jar FirstScreen

failed=0
for installer in "$@"; do
  "$here/start.sh" "$installer" "$work/agents" || failed=1
done
exit "$failed"
