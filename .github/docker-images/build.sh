#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'build: usage: build.sh <planned image> <architecture> <layer cache, up to its scope>' >&2; exit 2; }
planned=$1
arch=$2
layer_cache=$3

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

jq --raw-output0 '
  "--file", .dockerfile,
  (select(.target != "") | "--target", .target),
  (."build-args" | to_entries[] | "--build-arg", "\(.key)=\(.value)")
' <<<"$planned" >"$work/options"
options=()
while IFS= read -r -d '' option; do options+=("$option"); done <"$work/options"

secret_id=$(jq --raw-output '."build-secret-id"' <<<"$planned")
secret_fingerprint=none
if [ -n "$secret_id" ] && [ -n "${BUILD_SECRET:-}" ]; then
  options+=(--secret "id=$secret_id,env=BUILD_SECRET")
  secret_fingerprint=$(printf '%s' "$secret_id=$BUILD_SECRET" | openssl dgst -sha256 -r | cut -c 1-8)
elif [ -n "$secret_id" ]; then
  echo "::warning::The caller passed no build-secret, so this build has no secret $secret_id" >&2
fi

scope=$(jq --raw-output --arg arch "$arch" --arg secret "$secret_fingerprint" \
  '"docker-images/\($arch)/\(.name)/tag\(."tag-suffix")/secret-\($secret)"' <<<"$planned")

image=$(jq --raw-output .image <<<"$planned")
docker buildx build "${options[@]}" \
  --cache-from "$layer_cache$scope" \
  --cache-to "$layer_cache$scope,mode=max,ignore-error=true" \
  --platform "linux/$arch" \
  --provenance=false --sbom=false \
  --output "type=image,name=$image,push-by-digest=true,name-canonical=true,push=true,oci-mediatypes=true" \
  --metadata-file "$work/metadata.json" \
  "$(jq --raw-output .context <<<"$planned")" >&2
jq --exit-status --raw-output '."containerimage.digest"' "$work/metadata.json"
