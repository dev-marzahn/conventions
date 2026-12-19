#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'tag-unmoved: usage: tag-unmoved.sh <tag> <checked commit> <what checked it>' >&2; exit 2; }
tag=$1
checked=$2
checker=$3

remote=$(gh api "repos/$GITHUB_REPOSITORY/commits/refs/tags/$tag" --jq '.sha')
[ "$remote" = "$checked" ] || { echo "::error::Release tag moved since $checker"; exit 1; }
