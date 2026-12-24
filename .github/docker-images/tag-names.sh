#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 4 ] || {
  echo 'tag-names: usage: tag-names.sh <digest record> <canary|nightly|release> <version or empty> <commit or empty>' >&2
  echo 'prints the tags the images may take now, one per line; none when a newer workflow change stopped the publish' >&2
  exit 2
}
record=$1
channel=$2
version=$3
commit=$4
repository=$GITHUB_REPOSITORY
prerelease=$(dirname "$0")/../prerelease

refuse() {
  echo "::error::$*" >&2
  exit 1
}

require_images_of_this_publication() {
  jq -e --arg channel "$channel" --arg version "$version" --arg commit "$commit" '
    .channel == $channel and .commit == $commit and ($version == "" or .version == $version)
  ' "$record" >/dev/null ||
    refuse "The images of this run are $(jq -r '"\(.channel) \(.version) of \(.commit)"' "$record"), not $channel ${version:+$version }of $commit. No image tag moves."
}

channel_tag() {
  local published newest notice
  published=$("$prerelease/previous.sh" "$repository" "$channel")
  if [ "$published" = "$commit" ]; then
    echo "$channel"
    return
  fi
  newest=$("$prerelease/overtaken-by.sh" "$repository" "$commit")
  [ -n "$newest" ] ||
    refuse "The Git tag $channel is on ${published:-no commit}, not on this run's commit $commit. No image tag moves."
  notice="The $channel release is not on $commit: the default branch is now at $newest, which has other workflow files. No image tag moves. The next $channel run on the default branch tags its own images."
  echo "::notice::$notice" >&2
  printf '\n%s\n' "$notice" >>"$GITHUB_STEP_SUMMARY"
}

release_tags() {
  local releases stable tag tagged
  releases=$("$prerelease/gh-call.sh" tag-names 'GET the releases' \
    api --paginate --slurp "repos/$repository/releases?per_page=100")
  stable=$(jq '[
    .[][] | select((.draft or .prerelease) | not) | .tag_name |
    select(test("^v?[0-9]+\\.[0-9]+\\.[0-9]+$")) | {tag: ., version: ltrimstr("v")}
  ]' <<<"$releases")
  tag=$(jq -r --arg version "$version" 'map(select(.version == $version) | .tag) | first // empty' <<<"$stable")
  [ -n "$tag" ] || refuse "$version has no published GitHub release. No image tag moves."
  tagged=$("$prerelease/gh-call.sh" tag-names "GET the commit of $tag" \
    api "repos/$repository/commits/refs/tags/$tag" --jq .sha)
  [ "$tagged" = "$commit" ] || refuse "The release $tag is on $tagged, not on $commit. No image tag moves."

  jq -r --arg version "$version" '
    def parts: split(".") | map(tonumber);
    ($version | parts) as $own | map(.version | parts) as $released |
    def highest_sharing($count): ($released | map(select(.[:$count] == $own[:$count])) | max) == $own;
    $version,
    (if highest_sharing(2) then "\($own[0]).\($own[1])" else empty end),
    (if highest_sharing(1) then "\($own[0])" else empty end),
    (if highest_sharing(0) then "latest" else empty end)
  ' <<<"$stable"
}

case $channel in
  canary | nightly)
    [ -z "$version$commit" ] || refuse "version and commit belong to a release, not to $channel"
    commit=$GITHUB_SHA
    require_images_of_this_publication
    channel_tag
    ;;
  release)
    [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || refuse "version must be X.Y.Z, not '$version'"
    [[ $commit =~ ^[0-9a-f]{40}$ ]] || refuse "commit must be a full SHA, not '$commit'"
    require_images_of_this_publication
    release_tags
    ;;
  *) refuse "channel must be canary, nightly or release, not '$channel'" ;;
esac
