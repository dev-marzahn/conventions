#!/usr/bin/env bash
set -euo pipefail
shopt -s nullglob

[ $# -eq 2 ] || { echo 'build-dmg: usage: build-dmg.sh <module> <output-file>' >&2; exit 2; }
module=$1
dmg=$2
scripts=$(cd "$(dirname "$0")" && pwd)

rm -f build/tasks/*/*.dmg
./kotlin package -m "$module" --format=dmg

built=(build/tasks/*/*.dmg)
if [ ${#built[@]} -ne 1 ]; then
  echo "::error::./kotlin package must leave one DMG of the module $module in build/tasks, but left ${#built[@]}"
  exit 1
fi
mkdir -p "$(dirname "$dmg")"
mv "${built[0]}" "$dmg"
"$scripts/../desktop-installers/verify-signature.sh" "$dmg"
