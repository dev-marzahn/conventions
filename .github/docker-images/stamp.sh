#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 6 ] ||
  { echo 'stamp: usage: stamp.sh <image> <platform digest> <version> <channel> <commit> <repository url>' >&2; exit 2; }
image=$1
digest=$2
version=$3
channel=$4
commit=$5
repository_url=$6

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

regctl manifest get --format raw-body "$image@$digest" >"$work/manifest.json"
regctl blob get "$image" "$(jq --raw-output .config.digest "$work/manifest.json")" >"$work/config.json"

jq --compact-output --arg version "$version" --arg channel "$channel" --arg commit "$commit" --arg url "$repository_url" '
  def set_variable($name; $value):
    if any(.[]; startswith("\($name)="))
    then map(if startswith("\($name)=") then "\($name)=\($value)" else . end)
    else . + ["\($name)=\($value)"]
    end;
  .config.Env = ((.config.Env // []) | set_variable("APP_VERSION"; $version) | set_variable("APP_CHANNEL"; $channel))
  | .config.Labels += {
      "org.opencontainers.image.version": $version,
      "org.opencontainers.image.revision": $commit,
      "org.opencontainers.image.source": $url
    }
' "$work/config.json" >"$work/stamped-config.json"

config_digest=$(regctl blob put "$image" <"$work/stamped-config.json")
jq --compact-output --arg digest "$config_digest" --argjson size "$(wc -c <"$work/stamped-config.json")" \
  '.config += {digest: $digest, size: $size}' "$work/manifest.json" >"$work/stamped-manifest.json"
regctl manifest put --by-digest --content-type "$(jq --raw-output .mediaType "$work/manifest.json")" \
  --format '{{println .Manifest.GetDescriptor.Digest}}' "$image" <"$work/stamped-manifest.json"
