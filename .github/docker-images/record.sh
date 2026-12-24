#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 5 ] || { echo 'record: usage: record.sh <planned images> <digests directory> <commit> <version> <channel>' >&2; exit 2; }
planned=$1
digests=$2
commit=$3
version=$4
channel=$5
here=$(cd "$(dirname "$0")" && pwd)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

jq --raw-output '.[] | "\(.id) \(.image)"' <<<"$planned" >"$work/planned"
while read -r id image; do
  amd64=$(<"$digests/$id-amd64")
  arm64=$(<"$digests/$id-arm64")
  "$here/index.sh" "$image" "$amd64" "$arm64" >>"$work/indexes"
done <"$work/planned"

jq --rawfile indexes "$work/indexes" --arg commit "$commit" --arg version "$version" --arg channel "$channel" '
  ($indexes | split("\n")) as $digests
  | {
      commit: $commit,
      version: $version,
      channel: $channel,
      images: map({image, "tag-suffix", digest: $digests[.id]})
    }
' <<<"$planned"
