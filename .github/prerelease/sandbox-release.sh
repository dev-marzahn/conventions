#!/usr/bin/env bash

. "$(dirname "${BASH_SOURCE[0]}")/sandbox.sh"
registry=https://ghcr.io/v2/$sandbox
manifest_types='application/vnd.oci.image.manifest.v1+json, application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.v2+json, application/vnd.docker.distribution.manifest.list.v2+json'

registry_get() {
  local path=$1 token
  shift
  token=$(curl -fsS "https://ghcr.io/token?service=ghcr.io&scope=repository:$sandbox:pull" | jq -er .token) || return
  curl -sS --header "Authorization: Bearer $token" --header "Accept: $manifest_types" "$@" "$registry/$path"
}

digest_of() {
  local answer
  answer=$(registry_get "manifests/$1" --output /dev/null --write-out '%{http_code} %header{docker-content-digest}') || return
  case $answer in
    '200 sha256:'*) echo "${answer#200 }" ;;
    '404 '*) echo none ;;
    *) die "the registry answered '$answer' for the image tag $1" ;;
  esac
}

platform_digests() {
  registry_get "manifests/$1" --fail |
    jq -er '.manifests | sort_by(.platform.architecture)[] | "\(.platform.os)/\(.platform.architecture) \(.digest)"' ||
    die "could not read a list of platforms from the image $1"
}

platform_layers() {
  local platforms platform digest
  platforms=$(platform_digests "$1") || return
  while read -r platform digest; do
    registry_get "manifests/$digest" --fail | jq -er --arg platform "$platform" '.layers[] | "\($platform) \(.digest)"' || return
  done <<<"$platforms"
}

version_tags() {
  local version=$1
  printf '%s\n' "$version" "${version%.*}" "${version%%.*}" latest
}

public_state() {
  local tag digest
  call 'listing the tags' api --paginate "repos/$sandbox/git/matching-refs/tags/v" --jq '.[] | "\(.ref) \(.object.sha)"' || return
  list_releases | jq -r '.[][] | "release \(.id) \(.tag_name) draft: \(.draft)"' || return
  for tag in $(version_tags "$1"); do
    digest=$(digest_of "$tag") || return
    echo "image $tag $digest"
  done
}

expect_nothing_public() {
  local before=$1 version=$2 promotion=$3 after
  after=$(public_state "$version")
  [ "$after" = "$before" ] ||
    die "the stopped promotion left something behind: $promotion"$'\n'"$(diff <(echo "$before") <(echo "$after") || true)"
  echo "Stopped with no tag, release or image tag of $version left behind"
}
