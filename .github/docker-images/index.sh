#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'index: usage: index.sh <image> <amd64 digest> <arm64 digest>' >&2; exit 2; }
image=$1

digest=$(regctl index create --by-digest --digest "$2" --digest "$3" \
  --format '{{println .Manifest.GetDescriptor.Digest}}' "$image")
platforms=$(regctl manifest get --format raw-body "$image@$digest" |
  jq --raw-output '[.manifests[].platform | "\(.os)/\(.architecture)"] | join(" ")')
[ "$platforms" = 'linux/amd64 linux/arm64' ] ||
  { echo "::error::$image@$digest holds $platforms, not linux/amd64 linux/arm64" >&2; exit 1; }
echo "$digest"
