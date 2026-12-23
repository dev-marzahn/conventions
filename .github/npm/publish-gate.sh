#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 4 ] || {
  echo 'publish-gate: usage: publish-gate.sh <owner/repo> <nightly|release> <version> <commit>' >&2
  echo 'succeeds when the GitHub release of the channel is out on the commit' >&2
  echo 'also succeeds, and prints the newest commit of the default branch, when that one overtook the nightly' >&2
  exit 2
}
repository=$1
channel=$2
version=$3
commit=$4
prerelease=$(cd "$(dirname "$0")/../prerelease" && pwd)

refuse() { echo "::error::Nothing published to npm: $*" >&2; exit 1; }

check_nightly() {
  local snapshot release tagged newest
  snapshot=$("$prerelease/snapshot.sh" "$repository" nightly)
  release=${snapshot%%:*}
  tagged=${snapshot#*:}
  if [ -n "$release" ] && [ "$tagged" = "$commit" ]; then return; fi
  newest=$("$prerelease/overtaken-by.sh" "$repository" "$commit")
  if [ -n "$newest" ]; then
    echo "$newest"
    return
  fi
  [ "$tagged" != "$commit" ] || refuse "the nightly tag is on $commit, but it has no published prerelease"
  refuse "the nightly prerelease is on ${tagged:-no commit}, not on $commit"
}

check_release() {
  local tag release status tagged found=''
  for tag in "v$version" "$version"; do
    status=0
    release=$("$prerelease/gh-get.sh" "repos/$repository/releases/tags/$tag") || status=$?
    case $status in
      0) ;;
      1) continue ;;
      *) exit "$status" ;;
    esac
    jq -e '.draft == false and .prerelease == false' <<<"$release" >/dev/null || continue
    tagged=$("$prerelease/gh-call.sh" publish-gate "GET the commit of $tag" \
      api "repos/$repository/commits/refs/tags/$tag" --jq .sha)
    if [ "$tagged" = "$commit" ]; then return; fi
    found=" The release $tag is on $tagged."
  done
  refuse "$version has no published GitHub release on $commit.$found"
}

case $channel in
  nightly) check_nightly ;;
  release) check_release ;;
  *) echo "publish-gate: unknown channel: $channel" >&2; exit 2 ;;
esac
