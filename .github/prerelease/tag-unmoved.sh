#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'tag-unmoved: usage: tag-unmoved.sh <tag> <expected commit> <explanation when it is elsewhere>' >&2; exit 2; }
tag=$1
expected=$2
explanation=$3

remote=$(gh api "repos/$GITHUB_REPOSITORY/commits/refs/tags/$tag" --jq '.sha')
[ "$remote" = "$expected" ] || { echo "::error::The tag $tag is on $remote, not on $expected. $explanation"; exit 1; }
