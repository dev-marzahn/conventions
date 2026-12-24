#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)

answer_as_gh() {
  local tag
  case "$*" in
    'api --include repos/o/r/git/ref/tags/'*)
      if [ -z "$CHANNEL_COMMIT" ]; then
        printf 'HTTP/2 404 Not Found\n\n'
        exit 1
      fi
      printf 'HTTP/2 200 OK\n\n{"object":{"sha":"%s"}}\n' "$CHANNEL_COMMIT" ;;
    'api graphql '*)
      printf '{"data":{"repository":{"built":{"oid":"%s","file":{"oid":"built"}},"defaultBranchRef":{"target":{"oid":"%s","file":{"oid":"%s"}}}}}}\n' \
        "$GITHUB_SHA" "$NEWER" "$NEWEST_WORKFLOWS" ;;
    'api --paginate --slurp repos/o/r/releases?per_page=100') echo "$RELEASES" ;;
    'api repos/o/r/commits/refs/tags/'*' --jq .sha')
      tag=${2##*/}
      [ "$tag" = "$RELEASE_TAG" ] || exit 1
      echo "$RELEASE_COMMIT" ;;
    *)
      echo "unexpected gh: $*" >&2
      exit 2 ;;
  esac
}

if [[ ${0##*/} == gh ]]; then
  answer_as_gh "$@"
  exit 0
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
ln -s "$here/test-tag-names.sh" "$work/bin/gh"
BUILT=$(printf 'a%.0s' {1..40})
NEWER=$(printf 'b%.0s' {1..40})
export PATH="$work/bin:$PATH" NEWER GITHUB_REPOSITORY=o/r GITHUB_SHA=$BUILT GITHUB_STEP_SUMMARY="$work/summary"

failed=0
expect() {
  local case=$1 status=$2 names=$3 said=$4 actual=0
  shift 4
  "$here/tag-names.sh" "$work/record.json" "$@" >"$work/names" 2>"$work/said" || actual=$?
  if [ "$actual" = "$status" ] && [ "$(tr '\n' ' ' <"$work/names")" = "$names" ] && [[ $(<"$work/said") == *"$said"* ]]; then
    echo "ok: $case"
  else
    echo "FAIL: $case: exit $actual, tags '$(<"$work/names")', said $(<"$work/said")" >&2
    failed=1
  fi
}

record() {
  jq -n --arg channel "$1" --arg version "$2" --arg commit "$3" \
    '{commit: $commit, version: $version, channel: $channel, images: []}' >"$work/record.json"
}

releases() {
  jq -nc '[[$ARGS.positional[] | {tag_name: ., draft: false, prerelease: false}]]' --args "$@"
}

export CHANNEL_COMMIT NEWEST_WORKFLOWS RELEASES RELEASE_TAG RELEASE_COMMIT

record canary 1.2.3+4.aaaaaaa "$BUILT"
CHANNEL_COMMIT=$BUILT NEWEST_WORKFLOWS=built
expect 'a published canary' 0 'canary ' '' canary '' ''
expect 'the images of another channel' 1 '' 'The images of this run are canary' nightly '' ''
expect 'a channel with a version' 1 '' 'version and commit belong to a release' canary 1.2.3 ''
expect 'an unknown channel' 1 '' "not 'beta'" beta '' ''

NEWEST_WORKFLOWS=changed
expect 'a published canary, workflows changed since' 0 'canary ' '' canary '' ''
CHANNEL_COMMIT=$NEWER
expect 'a publish stopped by a newer workflow change' 0 '' '::notice::The canary release is not on' canary '' ''
grep -qF "$NEWER" "$GITHUB_STEP_SUMMARY" || { echo 'FAIL: the summary does not say why nothing moved' >&2; failed=1; }
CHANNEL_COMMIT=''
expect 'a stopped first publish' 0 '' '::notice::' canary '' ''
NEWEST_WORKFLOWS=built
expect 'a channel without a Git tag' 1 '' 'on no commit' canary '' ''
CHANNEL_COMMIT=$NEWER
expect 'a channel another run has moved' 1 '' "The Git tag canary is on $NEWER" canary '' ''

record nightly 1.2.3+4.aaaaaaa "$BUILT"
CHANNEL_COMMIT=$BUILT
expect 'a published nightly' 0 'nightly ' '' nightly '' ''
record nightly 1.2.3+4.aaaaaaa "$NEWER"
expect 'the images of another commit' 1 '' "of $NEWER" nightly '' ''

GITHUB_SHA=$NEWER
RELEASE_COMMIT=$BUILT
release() {
  local case=$1 version=$2 names=$3
  RELEASE_TAG=$4
  shift 3
  RELEASES=$(releases "$@")
  record release "$version" "$BUILT"
  expect "$case" 0 "$names" '' release "$version" "$BUILT"
}
release 'the first release' 1.0.0 '1.0.0 1.0 1 latest ' v1.0.0
release 'the highest release' 1.10.0 '1.10.0 1.10 1 latest ' v1.10.0 v1.9.9 1.2.0
release 'a tag without a v' 102.3.0 '102.3.0 102.3 102 latest ' 102.3.0 102.2.0
release 'an older major line' 1.9.1 '1.9.1 1.9 1 ' v1.9.1 v1.9.0 v2.0.0
release 'an older minor line' 2.0.1 '2.0.1 2.0 ' v2.0.1 v2.0.0 v2.1.0
release 'an older patch' 2.1.0 '2.1.0 ' v2.1.0 v2.1.1
release 'a lower line that sorts higher as text' 10.0.0 '10.0.0 10.0 10 latest ' v10.0.0 v9.9.9

record release 1.2.3 "$BUILT"
RELEASES='[[{"tag_name":"v1.2.3","draft":false,"prerelease":false}],[{"tag_name":"v9.0.0","draft":true,"prerelease":false},{"tag_name":"v8.0.0","draft":false,"prerelease":true},{"tag_name":"canary","draft":false,"prerelease":true}]]'
RELEASE_TAG=v1.2.3
expect 'drafts and prereleases do not count as higher' 0 '1.2.3 1.2 1 latest ' '' release 1.2.3 "$BUILT"
RELEASE_COMMIT=$NEWER
expect 'a release on another commit' 1 '' "The release v1.2.3 is on $NEWER" release 1.2.3 "$BUILT"
RELEASE_COMMIT=$BUILT
RELEASES=$(releases v1.2.2)
expect 'a version without a release' 1 '' '1.2.3 has no published GitHub release' release 1.2.3 "$BUILT"
RELEASES='[[{"tag_name":"v1.2.3","draft":true,"prerelease":false}]]'
expect 'a release that is still a draft' 1 '' '1.2.3 has no published GitHub release' release 1.2.3 "$BUILT"
expect 'the images of another version' 1 '' 'The images of this run are release 1.2.3' release 1.2.4 "$BUILT"
expect 'a version with a suffix' 1 '' 'version must be X.Y.Z' release 1.2.3-next.0 "$BUILT"
expect 'a short commit' 1 '' 'commit must be a full SHA' release 1.2.3 aaaaaaa

exit "$failed"
