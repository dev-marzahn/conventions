#!/usr/bin/env bash
set -euo pipefail

[ $# -ge 3 ] || {
  echo 'publish-promotion: usage: publish-promotion.sh <commit> <version> <notes file> [<asset>...]' >&2
  exit 2
}
commit=$1
version=$2
tag=v$version
notes_file=$3
shift 3
repository=$GITHUB_REPOSITORY
scripts=$(dirname "$0")

refuse() {
  local message=${1//'%'/%25}
  echo "::error::${message//$'\n'/%0A}"
  exit 1
}

explain_refused_tag() {
  refuse "GitHub does not let this run create the tag $tag on $commit, because the default branch has changed or removed these workflow files since that commit:
$1

Nothing is published. Create the tag with this command, then re-run the failed job, which publishes the release:

gh api repos/$repository/git/refs -f ref=refs/tags/$tag -f sha=$commit

A tag made by hand starts the workflow that runs on a tag push, if the tagged commit still has one. That run may end red in its version check, which is expected. If it gets further, cancel it: this job publishes the release."
}

create_tag() {
  local status=0 newest changed
  newest=$("$scripts/gh-call-at-commit.sh" "$repository" "$commit" publish-promotion "POST the tag $tag" \
    api --method POST "repos/$repository/git/refs" -f "ref=refs/tags/$tag" -f "sha=$commit" --silent) || status=$?
  if [ "$status" -eq 3 ]; then
    changed=$("$scripts/changed-workflows.sh" "$repository" "$commit" "$newest")
    [ -z "$changed" ] || explain_refused_tag "$changed"
  fi
  [ "$status" -eq 0 ] || refuse "The tag $tag could not be created on $commit, and nothing is published. GitHub's own error is in this step's log."
}

releases=$("$scripts/gh-call.sh" publish-promotion 'GET the releases' \
  api --paginate --slurp "repos/$repository/releases?per_page=100")
published=$(jq 'map(.[] | select(.draft | not))' <<<"$releases")
if jq -e --arg tag "$tag" 'any(.[]; .tag_name == $tag)' <<<"$published" >/dev/null; then
  refuse "$tag is already released, and that release stays as it is. Choose a higher version."
fi
stable=$(jq -r '.[] | select(.prerelease | not) | .tag_name' <<<"$published")
latest=false
[ "$("$scripts/highest-stable.sh" <<<"$stable"$'\n'"$tag")" != "$tag" ] || latest=true

tag_lookup=0
"$scripts/gh-get.sh" "repos/$repository/git/ref/tags/$tag" >/dev/null || tag_lookup=$?
case $tag_lookup in
  0) "$scripts/tag-unmoved.sh" "$tag" "$commit" 'A tag is never moved: choose a higher version.' ;;
  1) create_tag ;;
  *) exit "$tag_lookup" ;;
esac

gh release create "$tag" --repo "$repository" --verify-tag --latest="$latest" \
  --title "$version" --notes-file "$notes_file" -- "$@" ||
  refuse "The tag $tag is on $commit, but its release could not be published. GitHub's own error is in this step's log. Re-run the failed job to finish the release.

Before you promote another version instead, delete the tag $tag. The notes of a later release start at the last stable tag, so with $tag still there no release would list the commits before it."
