#!/usr/bin/env bash
set -euo pipefail

[ $# -ge 2 ] || { echo 'tag-images: usage: tag-images.sh <digest record> <tag>...' >&2; exit 2; }
record=$1
shift

refuse() {
  echo "::error::$*" >&2
  exit 1
}

digest_of() {
  local digest error error_file
  error_file=$(mktemp)
  digest=$(docker buildx imagetools inspect "$1" --format '{{.Manifest.Digest}}' 2>"$error_file") || digest=''
  error=$(<"$error_file")
  rm -f "$error_file"
  if [[ $digest =~ ^sha256:[0-9a-f]{64}$ ]]; then
    echo "$digest"
  elif [[ -n $digest || $error != *': not found' ]]; then
    printf 'tag-images: could not look up %s: %s\n' "$1" "$digest $error" >&2
    return 1
  fi
}

point() {
  local attempt
  for attempt in 1 2 3; do
    if docker buildx imagetools create --prefer-index=false --tag "$1" "$2"; then return 0; fi
    echo "tag-images: attempt $attempt to point $1 at $2 failed" >&2
  done
  return 1
}

put_back() {
  local move tag pin previous now
  for move in "${started[@]}"; do
    read -r tag pin previous <<<"$move"
    now=$(digest_of "$tag") || now='an unknown digest'
    [ "$now" != "$previous" ] || continue
    if [ -n "$previous" ] && point "$tag" "${pin%@*}@$previous"; then continue; fi
    echo "::error::$tag could not be put back: it was on ${previous:-no digest} and is now on ${now:-no digest}" >&2
  done
  echo '::error::Not every image tag could be moved. Those already moved are back where they were, except any named above.' >&2
}

pins=$(jq -r '.images[] | "\(.image)@\(.digest)"' "$record")
while read -r pin; do
  found=$(digest_of "$pin")
  [ -n "$found" ] || refuse "$pin is not in the registry. No image tag moves."
done <<<"$pins"

targets=$(jq -r '
  .images[] | "\(.image):\($ARGS.positional[])\(."tag-suffix") \(.image)@\(.digest)"
' "$record" --args "$@")
version_tag=':[0-9]+\.[0-9]+\.[0-9]+[^/]*$'
moves=()
while read -r tag pin; do
  digest=${pin#*@}
  current=$(digest_of "$tag")
  [ "$current" != "$digest" ] || continue
  [[ -z $current || ! $tag =~ $version_tag ]] ||
    refuse "$tag is already on $current and is never moved to $digest. No image tag moves."
  moves+=("$tag $pin $current")
done <<<"$targets"

started=()
trap put_back EXIT
for move in ${moves[@]+"${moves[@]}"}; do
  started+=("$move")
  read -r tag pin _ <<<"$move"
  point "$tag" "$pin"
done
trap - EXIT
printf '%s\n' "$targets"
