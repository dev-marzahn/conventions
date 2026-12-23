#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)

if [[ ${0##*/} == docker ]]; then
  [[ -z $WARNING ]] || echo "$WARNING" >&2
  if [[ -n $REFUSED && "$*" =~ $REFUSED ]]; then
    echo 'ERROR: simulated refusal' >&2
    exit 1
  fi
  if [[ -n $LANDS_BUT_FAILS && "$*" =~ $LANDS_BUT_FAILS ]]; then
    "$REAL_DOCKER" "$@"
    echo 'ERROR: simulated timeout' >&2
    exit 1
  fi
  exec "$REAL_DOCKER" "$@"
fi

work=$(mktemp -d)
REAL_DOCKER=$(command -v docker)
container=$("$REAL_DOCKER" run --detach --rm --publish 127.0.0.1::5000 mirror.gcr.io/library/registry:3.0.0)
trap '"$REAL_DOCKER" stop "$container" >/dev/null; rm -rf "$work"' EXIT
registry=$("$REAL_DOCKER" port "$container" 5000/tcp)
mkdir "$work/bin"
ln -s "$here/test-tag-images.sh" "$work/bin/docker"
export PATH="$work/bin:$PATH" REAL_DOCKER REFUSED='' LANDS_BUT_FAILS='' WARNING=''
curl --silent --fail --output /dev/null --retry 30 --retry-delay 1 --retry-all-errors "http://$registry/v2/"

digest_of_file() { echo "sha256:$(openssl dgst -sha256 -r "$1" | cut -d ' ' -f 1)"; }

push_manifest() {
  local type
  type=$(jq -r .mediaType "$2")
  curl --silent --show-error --fail --request PUT --header "Content-Type: $type" --data-binary "@$2" \
    "http://$registry/v2/$1/manifests/$(digest_of_file "$2")"
}

push_image() {
  local name=$1 content=$2 platform upload
  local entries=()
  for platform in amd64 arm64; do
    printf '{"architecture":"%s","os":"linux","config":{"Env":["CONTENT=%s"]},"rootfs":{"type":"layers","diff_ids":[]}}' \
      "$platform" "$content" >"$work/config"
    upload=$(curl --silent --show-error --fail --request POST --output /dev/null --write-out '%header{location}' \
      "http://$registry/v2/$name/blobs/uploads/")
    curl --silent --show-error --fail --request PUT --header 'Content-Type: application/octet-stream' \
      --data-binary "@$work/config" "$upload&digest=$(digest_of_file "$work/config")"
    jq -nc --arg digest "$(digest_of_file "$work/config")" --argjson size "$(wc -c <"$work/config")" '{
      schemaVersion: 2, mediaType: "application/vnd.oci.image.manifest.v1+json",
      config: {mediaType: "application/vnd.oci.image.config.v1+json", digest: $digest, size: $size}, layers: []
    }' >"$work/manifest"
    push_manifest "$name" "$work/manifest"
    entries+=("$(jq -nc --arg digest "$(digest_of_file "$work/manifest")" --arg platform "$platform" \
      --argjson size "$(wc -c <"$work/manifest")" '{
        mediaType: "application/vnd.oci.image.manifest.v1+json", digest: $digest, size: $size,
        platform: {architecture: $platform, os: "linux"}
      }')")
  done
  printf '%s\n' "${entries[@]}" | jq -sc '{
    schemaVersion: 2, mediaType: "application/vnd.oci.image.index.v1+json", manifests: .
  }' >"$work/index"
  push_manifest "$name" "$work/index"
  digest_of_file "$work/index"
}

tags_of() {
  local tag
  for tag in $(curl --silent --show-error --fail "http://$registry/v2/$1/tags/list" | jq -r '.tags // [] | sort | .[]'); do
    printf '%s@%s ' "$tag" "$(curl --silent --show-error --fail --head --write-out '%header{docker-content-digest}' \
      --output /dev/null --header 'Accept: application/vnd.oci.image.index.v1+json' "http://$registry/v2/$1/manifests/$tag")"
  done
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

says() {
  if grep -qF -- "$2" "$work/said"; then
    echo "ok: $1"
  else
    printf 'FAIL: %s: nothing says "%s" in: %s\n' "$1" "$2" "$(<"$work/said")" >&2
    failed=1
  fi
}

tag() {
  local status=0
  "$here/tag-images.sh" "$work/record.json" "$@" >"$work/said" 2>&1 || status=$?
  echo "$status"
}

record() {
  jq -n --arg app "$registry/app" --arg web "$registry/web" --arg app_digest "$1" --arg runtime_digest "$2" --arg web_digest "$3" '{
    images: [
      {image: $app, "tag-suffix": "", digest: $app_digest},
      {image: $app, "tag-suffix": "-runtime", digest: $runtime_digest},
      {image: $web, "tag-suffix": "", digest: $web_digest}
    ]
  }' >"$work/record.json"
}

app1=$(push_image app app-1)
app2=$(push_image app app-2)
runtime1=$(push_image app runtime-1)
runtime2=$(push_image app runtime-2)
web1=$(push_image web web-1)
web2=$(push_image web web-2)

record "$app1" "$runtime1" "$web1"
check 'a first release of three images' 0 "$(tag 1.0.0 1.0 1 latest)"
app_first="1@$app1 1-runtime@$runtime1 1.0@$app1 1.0-runtime@$runtime1 1.0.0@$app1 1.0.0-runtime@$runtime1 latest@$app1 latest-runtime@$runtime1 "
web_first="1@$web1 1.0@$web1 1.0.0@$web1 latest@$web1 "
check 'every tag is on its digest, with its suffix' "$app_first$web_first" "$(tags_of app)$(tags_of web)"

REFUSED='imagetools create'
check 'a repeated run needs no push' 0 "$(tag 1.0.0 1.0 1 latest)"
REFUSED=''

record "$app2" "$runtime1" "$web1"
check 'a version tag on another digest is refused' 1 "$(tag 1.0.0 1.0 1 latest)"
says 'the error names both digests' "app:1.0.0 is already on $app1 and is never moved to $app2"
record "$app1" "$runtime2" "$web1"
check 'a suffixed version tag on another digest is refused' 1 "$(tag latest 1.0.0)"
says 'the error names the suffixed tag' "app:1.0.0-runtime is already on $runtime1 and is never moved to $runtime2"

record "$app2" "$runtime2" "sha256:$(printf '0%.0s' {1..64})"
check 'a digest missing from the registry is refused' 1 "$(tag 1.1.0 latest)"
says 'the error names the missing digest' 'web@sha256:000'
record "$app2" "$runtime2" "$web2"
REFUSED='imagetools inspect .*web:latest'
check 'a failed lookup is no missing tag' 1 "$(tag latest)"
check 'no refusal moved a tag' "$app_first$web_first" "$(tags_of app)$(tags_of web)"

REFUSED='imagetools create .*web:latest'
check 'a push that fails halfway fails the run' 1 "$(tag latest)"
check 'the moved tags are back' "$app_first$web_first" "$(tags_of app)$(tags_of web)"

REFUSED='' LANDS_BUT_FAILS="imagetools create .*web:latest .*@$web2"
check 'a push that lands but reports a failure fails the run' 1 "$(tag latest)"
check 'its tag is back too' "$app_first$web_first" "$(tags_of app)$(tags_of web)"
LANDS_BUT_FAILS=''

REFUSED="imagetools create .*@$app1"
LANDS_BUT_FAILS="imagetools create .*web:latest .*@$web2"
check 'a tag that cannot go back fails the run' 1 "$(tag latest)"
says 'the error names the stranded tag' "app:latest could not be put back: it was on $app1 and is now on $app2"
check 'the other tags are back' "latest@$app2 latest-runtime@$runtime1 $web_first" \
  "$(tags_of app | tr ' ' '\n' | grep '^latest' | tr '\n' ' ')$(tags_of web)"
LANDS_BUT_FAILS=''

REFUSED='imagetools create .*web:1\.1\.0'
check 'a failed push of a new version fails the run' 1 "$(tag 1.1.0)"
says 'the error names the new tag that stays' "app:1.1.0 could not be put back: it was on no digest and is now on $app2"
REFUSED=''
check 'the next run finishes the release' 0 "$(tag 1.1.0 1.1 1 latest)"
check 'all its tags are on the new digests' \
  "1@$web2 1.0@$web1 1.0.0@$web1 1.1@$web2 1.1.0@$web2 latest@$web2 " "$(tags_of web)"

WARNING='WARNING: simulated warning'
check 'a warning from docker stops no release' 0 "$(tag 1.1.1 1.1 1 latest)"

exit "$failed"
