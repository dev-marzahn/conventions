#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 5 ] || { echo 'collect: usage: collect.sh <app-dir> <app-name> <version> <label> <out-dir>' >&2; exit 2; }
outputs=$1/build/outputs
name=$2-$4
version=$3
out_dir=$5
: "${ABIS?}" "${ATTACH_MAPPING:?}" "${ANDROID_HOME:?}"

refuse() {
  echo "::error::$1" >&2
  exit 1
}

one_line() {
  local lines=${1:-none}
  printf '%s' "${lines//$'\n'/, }"
}

metadata=$(find "$outputs/apk" -path '*/release/output-metadata.json' || true)
[ -n "$metadata" ] && [[ $metadata != *$'\n'* ]] ||
  refuse "Expected one release build in $outputs/apk, found: $(one_line "$metadata")"
release_dir=$(dirname "$metadata")

without_split=universal
read -r -d '' -a abis <<<"$ABIS" || true
[ ${#abis[@]} -gt 0 ] || abis=("$without_split")

apks=$(find "$release_dir" -maxdepth 1 -name '*.apk' -exec basename {} \; |
  jq -rR --slurpfile metadata "$metadata" --arg without_split "$without_split" '
    . as $file
    | [$metadata[0].elements[] | select(.outputFile == $file) | [.filters[].value] | join("-")] as $splits
    | [if $splits == [] then $file elif $splits == [""] then $without_split else $splits[0] end, $file]
    | @tsv')
expected=$(printf '%s\n' "${abis[@]}" | sort -u)
found=$(cut -f1 <<<"$apks" | sort)
[ "$found" = "$expected" ] ||
  refuse "Expected these APKs in $release_dir: $(one_line "$expected"). Found: $(one_line "$found")"

build_tools=$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -n 1)
while IFS=$'\t' read -r _ file; do
  "$build_tools/apksigner" verify "$release_dir/$file" >&2 ||
    refuse "$file is unsigned or its signature does not verify"
  version_name=$("$build_tools/aapt2" dump badging "$release_dir/$file" |
    sed -n "s/^package: .* versionName='\([^']*\)'.*/\1/p")
  [ "$version_name" = "$version" ] ||
    refuse "$file has versionName '$version_name', expected '$version'"
done <<<"$apks"

mapping=$outputs/mapping/$(jq -r .variantName "$metadata")/mapping.txt
[ "$ATTACH_MAPPING" = false ] || [ -f "$mapping" ] || refuse "The build left no mapping file at $mapping"

mkdir -p "$out_dir"
while IFS=$'\t' read -r split file; do
  suffix=-$split
  [ "$split" != "$without_split" ] || suffix=''
  cp "$release_dir/$file" "$out_dir/$name$suffix.apk"
done <<<"$apks"
[ "$ATTACH_MAPPING" = false ] || cp "$mapping" "$out_dir/$name-mapping.txt"
