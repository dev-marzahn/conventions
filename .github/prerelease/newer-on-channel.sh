#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || {
  echo 'newer-on-channel: usage: newer-on-channel.sh <owner/repo> <channel> <commit>' >&2
  echo 'prints the commit the channel is on when the default branch has it and it is newer than <commit>, else nothing' >&2
  exit 2
}
repository=$1
channel=$2
commit=$3
scripts=$(dirname "$0")

query=$(cat <<'GRAPHQL'
query($owner: String!, $name: String!, $tag: String!, $commit: String!) {
  repository(owner: $owner, name: $name) {
    channel: ref(qualifiedName: $tag) {
      target { oid }
      toCommit: compare(headRef: $commit) { status }
      toDefaultBranch: compare(headRef: "HEAD") { status }
    }
  }
}
GRAPHQL
)

comparison=$("$scripts/gh-call.sh" newer-on-channel "POST graphql (compare with the $channel tag)" api graphql \
  -f "query=$query" -f "owner=${repository%/*}" -f "name=${repository#*/}" -f "tag=refs/tags/$channel" -f "commit=$commit")
jq -r '
  .data.repository.channel | values |
  if .toCommit.status == null or .toDefaultBranch.status == null then error("GitHub did not compare the channel")
  elif .toCommit.status == "BEHIND" and (.toDefaultBranch.status | IN("AHEAD", "IDENTICAL")) then .target.oid
  else empty end
' <<<"$comparison"
