#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)

case ${0##*/} in
  gh)
    case $* in
      'api repos/o/r/actions/runs/77/artifacts?name=docker-images')
        [ "$LISTED" != unreachable ] || { echo 'gh: simulated outage (HTTP 502)' >&2; exit 1; }
        printf '{"artifacts": %s}\n' "$LISTED" ;;
      'api repos/o/r/actions/artifacts/6/zip') cat "$NEWEST_ARTIFACT" ;;
      *) echo "unexpected gh: $*" >&2; exit 2 ;;
    esac
    exit 0 ;;
  regctl)
    [[ -n $LOSES_A_LAYER && "$*" == 'manifest put '* ]] || exec "$REAL_REGCTL" "$@"
    jq --compact-output 'if .layers then .layers |= .[1:] else . end' | "$REAL_REGCTL" "$@"
    exit 0 ;;
esac

work=$(mktemp -d)
container=$(docker run --detach --rm --publish 127.0.0.1::5000 mirror.gcr.io/library/registry:3.0.0)
trap 'docker stop "$container" >/dev/null; rm -rf "$work"' EXIT
registry=localhost:$(docker port "$container" 5000/tcp | sed 's/.*://')

"$here/install-regctl.sh" "$work/real"
mkdir "$work/bin"
ln -s "$here/test-promote.sh" "$work/bin/gh"
ln -s "$here/test-promote.sh" "$work/bin/regctl"
export PATH="$work/bin:$PATH" REAL_REGCTL="$work/real/regctl" REGCTL_CONFIG="$work/regctl.json"
export GITHUB_REPOSITORY=o/r LOSES_A_LAYER='' LISTED NEWEST_ARTIFACT="$work/artifact.zip"
regctl registry set --skip-check --tls disabled "$registry"
curl --silent --fail --output /dev/null --retry 30 --retry-delay 1 --retry-all-errors "http://$registry/v2/"

commit=0123456789abcdef0123456789abcdef01234567
other_commit=89abcdef0123456789abcdef0123456789abcdef
nightly_version=102.11.0+5.0123456
url=https://github.com/o/r
app=$registry/o/app
worker=$registry/o/worker
images=$(jq --null-input --compact-output --arg app "$app" --arg worker "$worker" \
  '[{id: 0, image: $app, "tag-suffix": ""}, {id: 1, image: $worker, "tag-suffix": "-runtime"}]')

digest_of_file() { echo "sha256:$(openssl dgst -sha256 -r "$1" | cut -d ' ' -f 1)"; }

push_layer() {
  openssl rand 32 >"$work/content"
  gzip -c "$work/content" >"$work/layer"
  regctl blob put "$1" <"$work/layer" >/dev/null
  jq --null-input --compact-output --arg digest "$(digest_of_file "$work/layer")" \
    --arg diff_id "$(digest_of_file "$work/content")" --argjson size "$(wc -c <"$work/layer")" \
    '{diff_id: $diff_id, layer: {mediaType: "application/vnd.oci.image.layer.v1.tar+gzip", digest: $digest, size: $size}}'
}

push_built() {
  local layers config_digest
  layers=$(push_layer "$1"; push_layer "$1")
  jq --slurp --compact-output --arg arch "$2" '{
    architecture: $arch, os: "linux", created: "2026-12-23T00:00:00Z",
    config: {
      User: "app", ExposedPorts: {"8080/tcp": {}}, Env: ["PATH=/bin", "APP_VERSION=dev", "KEPT=yes"],
      Entrypoint: ["/entrypoint"], Cmd: ["serve"], WorkingDir: "/app", Labels: {kept: "yes"},
      Healthcheck: {Test: ["CMD", "true"], Interval: 30000000000, StartInterval: 2000000000},
      OnBuild: ["RUN touch /triggered"]
    },
    history: [{created_by: "COPY one"}, {created_by: "COPY two"}],
    rootfs: {type: "layers", diff_ids: map(.diff_id)}
  }' <<<"$layers" >"$work/config"
  config_digest=$(regctl blob put "$1" <"$work/config")
  jq --slurp --compact-output --arg digest "$config_digest" --argjson size "$(wc -c <"$work/config")" '{
    schemaVersion: 2, mediaType: "application/vnd.oci.image.manifest.v1+json",
    config: {mediaType: "application/vnd.oci.image.config.v1+json", digest: $digest, size: $size},
    layers: map(.layer)
  }' <<<"$layers" >"$work/manifest"
  regctl manifest put --by-digest --content-type application/vnd.oci.image.manifest.v1+json \
    --format '{{println .Manifest.GetDescriptor.Digest}}' "$1" <"$work/manifest"
}

record_nightly() {
  local worker_arm64_commit=$1 image id arch built_from
  mkdir "$work/digests"
  while read -r id image; do
    for arch in amd64 arm64; do
      built_from=$commit
      [ "$id-$arch" != 1-arm64 ] || built_from=$worker_arm64_commit
      "$here/stamp.sh" "$image" "$(push_built "$image" "$arch")" "$nightly_version" nightly "$built_from" "$url" \
        >"$work/digests/$id-$arch"
    done
  done <<<"$(jq --raw-output '.[] | "\(.id) \(.image)"' <<<"$images")"
  "$here/record.sh" "$images" "$work/digests" "$commit" "$nightly_version" nightly
  rm -r "$work/digests"
}

failed=0
check() {
  if [ "$2" = "$3" ]; then
    echo "ok: $1"
  else
    printf 'FAIL: %s\n  expected: %s\n  actual:   %s\n  said: %s\n' "$1" "$2" "$3" "$(<"$work/said")" >&2
    failed=1
  fi
}

promote() {
  cp "$1" "$work/docker-images.json"
  rm -f "$NEWEST_ARTIFACT"
  zip --quiet --junk-paths "$NEWEST_ARTIFACT" "$work/docker-images.json"
  status=0
  : >"$work/release.json"
  {
    "$here/promote-record.sh" "$run" "$commit" >"$work/nightly.json" &&
      "$here/promote-images.sh" "$work/nightly.json" "$version" "$url" >"$work/release.json"
  } 2>"$work/said" || status=$?
}
refused() {
  check "$1 is refused" 1 "$status"
  check "$1: nothing is handed on" '' "$(cat "$work/release.json")"
  check "$1: the error" "::error::$2 No image is promoted." "$(grep '^::error::' "$work/said" || true)"
}

digest_in() { jq --raw-output --argjson id "$2" '.images[$id].digest' "$1"; }
layers_in() {
  regctl manifest get --platform "linux/$2" --format raw-body "$1" | jq --compact-output '[.layers[].digest]'
}
config_in() {
  local manifest
  manifest=$(regctl manifest get --platform "linux/$2" --format raw-body "$1")
  regctl blob get "${1%@*}" "$(jq --raw-output .config.digest <<<"$manifest")"
}

record_nightly "$commit" >"$work/recorded"
record_nightly "$commit" >"$work/newer"
regctl image copy "$app@$(digest_in "$work/newer" 0)" "$app:nightly" >/dev/null 2>&1
tagged=$(regctl manifest head "$app:nightly")
found='[{"id": 5, "expired": false, "expires_at": "2027-03-22T00:00:00Z"},{"id": 6, "expired": false, "expires_at": "2027-03-23T00:00:00Z"}]'
another='Run the nightly again on the default branch and promote the commit it passes on.'
run=77 version=102.12.0 LISTED=$found

promote "$work/recorded"
check 'a nightly whose tag has moved on is promoted' 0 "$status"
cp "$work/said" "$work/comparison"
cp "$work/release.json" "$work/first"
check 'the record has the format of a build, with the version and channel of the release' \
  "$(jq --arg version "$version" '.version = $version | .channel = "release" | .images[].digest = "new"' "$work/recorded")" \
  "$(jq '.images[].digest = "new"' "$work/first")"
for id in 0 1; do
  image=$(jq --raw-output --argjson id "$id" '.images[$id].image' "$work/recorded")
  before=$image@$(digest_in "$work/recorded" "$id")
  after=$image@$(digest_in "$work/first" "$id")
  check "image $id is a new image" different "$([ "$before" = "$after" ] || echo different)"
  check "image $id holds its two platforms and nothing else" linux/amd64,linux/arm64 \
    "$(regctl manifest get --format raw-body "$after" |
      jq --raw-output '[.manifests[].platform | "\(.os)/\(.architecture)"] | join(",")')"
  for arch in amd64 arm64; do
    check "image $id on linux/$arch has the layers of the nightly" "$(layers_in "$before" "$arch")" "$(layers_in "$after" "$arch")"
    check "image $id on linux/$arch reports the release, and the rest of its config is the nightly's, ONBUILD included" \
      "$(config_in "$before" "$arch" | jq --sort-keys '
        .config.Env = ["PATH=/bin", "APP_VERSION=102.12.0", "KEPT=yes", "APP_CHANNEL=release"]
        | .config.Labels."org.opencontainers.image.version" = "102.12.0"')" \
      "$(config_in "$after" "$arch" | jq --sort-keys .)"
  done
done
check 'the nightly tag stays where it is and no tag is added' "nightly $tagged" \
  "$(regctl tag ls "$app") $(regctl manifest head "$app:nightly")"

promote "$work/recorded"
check 'a second promotion gives the same digests' "$(<"$work/first")" "$(<"$work/release.json")"

LISTED='[]' promote "$work/recorded"
refused 'a run without a digest record' \
  "Run 77 left no digest record: it has no artifact named docker-images. Its nightly must build the images with docker-images.yml. $another"
LISTED='[{"id": 5, "expired": true, "expires_at": "2026-12-01T00:00:00Z"}]' promote "$work/recorded"
refused 'an expired digest record' "The digest record of run 77 expired at 2026-12-01T00:00:00Z. $another"
LISTED=unreachable promote "$work/recorded"
check 'a failed lookup is not taken for a missing record' \
  '1 promote-record: GET the digest record of run 77 failed (exit 1)' "$status $(grep '^promote-record' "$work/said")"
check 'a failed lookup: nothing is handed on' '' "$(cat "$work/release.json")"

for difference in ".commit = \"$other_commit\"" '.channel = "canary"'; do
  jq "$difference" "$work/recorded" >"$work/different"
  promote "$work/different"
  refused "a record with $difference" \
    "The digest record of run 77 is $(jq --raw-output '"\(.channel) \(.version) of \(.commit)"' "$work/different"), not a nightly of $commit. Pass the nightly-run-id and the commit that promote-nightly.yml put out together."
done

record_nightly "$other_commit" >"$work/mixed"
promote "$work/mixed"
refused 'an image of another commit' \
  "$worker@$(digest_in "$work/mixed" 1) for linux/arm64 was built from $other_commit, not from $commit. $another"

absent=sha256:$(printf '0%.0s' {1..64})
jq --arg absent "$absent" '.images[1].digest = $absent' "$work/recorded" >"$work/gone"
promote "$work/gone"
refused 'an image the registry no longer has' \
  "$worker@$absent could not be read for linux/amd64. The registry may no longer have it. $another"

LOSES_A_LAYER=yes promote "$work/recorded"
first=$app@$(digest_in "$work/recorded" 0)
check 'an image that lost a layer is refused' 1 "$status"
check 'an image that lost a layer: nothing is handed on' '' "$(cat "$work/release.json")"
check 'an image that lost a layer: the error names both lists' \
  "not the layers $(layers_in "$first" amd64) of the nightly's $(regctl manifest head --platform linux/amd64 "$first")" \
  "$(grep '^::error::' "$work/said" | grep -o "not the layers .* of the nightly's sha256:[0-9a-f]*" || true)"

version=v102.12.0 promote "$work/recorded"
refused 'a version that is not X.Y.Z' "version must be X.Y.Z, not 'v102.12.0'."
run='' promote "$work/recorded"
refused 'an empty run id' "nightly-run-id must be the number of a run, not ''."
commit=0123456 promote "$work/recorded"
refused 'a short commit' "commit must be a full SHA, not '0123456'."

echo 'The layer comparison of the promotion:'
cat "$work/comparison"
exit "$failed"
