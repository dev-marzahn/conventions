#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 4 ] || { echo 'plan: usage: plan.sh <registry>/<owner> <version> <channel> <images>' >&2; exit 2; }
repositories=$1
version=$2
channel=$3
images=$4
here=$(cd "$(dirname "$0")" && pwd)

refuse() {
  jq --null-input --raw-output --arg problems "$*" '
    $problems | gsub("%"; "%25") | gsub("\r"; "%0D") | split("\n")[] | "::error::\(.)"' >&2
  exit 1
}

[[ $channel =~ ^(canary|nightly)$ ]] || refuse "channel must be canary or nightly, not $channel"
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+(\+[0-9A-Za-z.-]+)?$ ]] ||
  refuse "version must look like 102.11.0+5.abc1234, not $version"
jq --null-input --argjson images "$images" '$images' >/dev/null 2>&1 || refuse 'images is not valid JSON'

problems=$(jq -L "$here" --raw-output 'include "images"; problems[]' <<<"$images")
[ -z "$problems" ] || refuse "$problems"
jq -L "$here" --compact-output --arg repositories "$repositories" 'include "images"; planned($repositories)' <<<"$images"
