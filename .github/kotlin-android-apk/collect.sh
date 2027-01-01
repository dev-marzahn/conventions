#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 5 ] || { echo 'collect: usage: collect.sh <apk> <mapping> <version> <name> <out-dir>' >&2; exit 2; }
apk=$1
mapping=$2
version=$3
name=$4
out_dir=$5
: "${ATTACH_MAPPING:?}"
. "$(dirname "$0")/../android-apk/apk-checks.sh"

[ -f "$apk" ] || refuse "The build left no release APK at $apk"
check_apk "$apk" "$version"
[ "$ATTACH_MAPPING" = false ] || check_mapping "$mapping"

mkdir -p "$out_dir"
cp "$apk" "$out_dir/$name.apk"
[ "$ATTACH_MAPPING" = false ] || cp "$mapping" "$out_dir/$name-mapping.txt"
