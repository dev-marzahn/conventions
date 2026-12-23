#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'promote-images: usage: promote-images.sh <nightly digest record> <version> <repository url>' >&2; exit 2; }
nightly=$1
version=$2
repository_url=$3
here=$(cd "$(dirname "$0")" && pwd)
. "$(dirname "$0")/promote-refusal.sh"

[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || refuse "version must be X.Y.Z, not '$version'."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

layers_of() {
  regctl manifest get --format raw-body "$1" | jq --compact-output '[.layers[].digest]'
}

commit=$(jq --raw-output .commit "$nightly")
images=$(jq --compact-output '.images | to_entries | map({id: .key} + .value)' "$nightly")

mkdir "$work/digests"
jq --raw-output '.[] | "\(.id) \(.image) \(.digest)"' <<<"$images" >"$work/nightly"
while read -r id image digest; do
  for arch in amd64 arm64; do
    built=$(regctl manifest head --platform "linux/$arch" "$image@$digest") ||
      refuse "$image@$digest could not be read for linux/$arch. The registry may no longer have it. $another_nightly"
    built_from=$(regctl image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image@$built")
    [ "$built_from" = "$commit" ] ||
      refuse "$image@$digest for linux/$arch was built from ${built_from:-an unknown commit}, not from $commit. $another_nightly"
    stamped=$("$here/stamp.sh" "$image" "$built" "$version" release "$commit" "$repository_url")
    expected=$(layers_of "$image@$built")
    actual=$(layers_of "$image@$stamped")
    [ "$actual" = "$expected" ] ||
      refuse "$image@$stamped for linux/$arch has the layers $actual, not the layers $expected of the nightly's $built. Run the promotion again."
    echo "$image@$stamped for linux/$arch has the layers of the nightly's $built: $actual" >&2
    echo "$stamped" >"$work/digests/$id-$arch"
  done
done <"$work/nightly"

"$here/record.sh" "$images" "$work/digests" "$commit" "$version" release
