#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || {
  echo 'changed-workflows: usage: changed-workflows.sh <owner/repo> <commit> <newer commit>' >&2
  echo 'prints the workflow files of the commit that the newer one modified or removed' >&2
  exit 2
}
repository=$1
commit=$2
newer=$3

query=$(cat <<'GRAPHQL'
query($owner: String!, $name: String!, $commit: GitObjectID!, $newer: GitObjectID!) {
  repository(owner: $owner, name: $name) {
    commit: object(oid: $commit) { ...workflowFiles }
    newer: object(oid: $newer) { ...workflowFiles }
  }
}
fragment workflowFiles on Commit {
  file(path: ".github/workflows") { object { ... on Tree { entries { name oid } } } }
}
GRAPHQL
)

files=$("$(dirname "$0")/gh-call.sh" changed-workflows 'POST graphql (workflow files of two commits)' api graphql \
  -f "query=$query" -f "owner=${repository%/*}" -f "name=${repository#*/}" -f "commit=$commit" -f "newer=$newer")
jq -r '
  .data.repository |
  if .commit == null or .newer == null then error("GitHub did not return both commits") else . end |
  (.newer.file.object.entries // [] | map({(.name): .oid}) | add // {}) as $kept |
  .commit.file.object.entries // [] | .[] | select(.oid != $kept[.name]) | ".github/workflows/\(.name)"
' <<<"$files"
