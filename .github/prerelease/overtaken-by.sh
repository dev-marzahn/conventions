#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'overtaken-by: usage: overtaken-by.sh <owner/repo> <commit>' >&2; exit 2; }
repository=$1
commit=$2
scripts=$(dirname "$0")

query=$(cat <<'GRAPHQL'
query($owner: String!, $name: String!, $commit: GitObjectID!) {
  repository(owner: $owner, name: $name) {
    built: object(oid: $commit) { ...workflowFiles }
    defaultBranchRef { target { ...workflowFiles } }
  }
}
fragment workflowFiles on Commit { oid file(path: ".github/workflows") { oid } }
GRAPHQL
)

commits=$("$scripts/gh-call.sh" overtaken-by 'POST graphql (workflow files of the default branch)' api graphql \
  -f "query=$query" -f "owner=${repository%/*}" -f "name=${repository#*/}" -f "commit=$commit")
jq -r '
  .data.repository | .built as $built | .defaultBranchRef.target as $newest |
  if $built.oid == null or $newest.oid == null then error("GitHub did not return both commits")
  elif $built.file == $newest.file then empty
  else $newest.oid end
' <<<"$commits"
