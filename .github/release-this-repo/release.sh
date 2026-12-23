#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::release: $*" >&2; exit 1; }
usage() { echo 'release: usage: release.sh [--publish] <owner/repo> <tag>' >&2; exit 2; }

publish=false
if [ "${1-}" = --publish ]; then publish=true; shift; fi
[ $# -eq 2 ] || usage
repository=$1
tag=$2
title=$tag
scripts=$(cd "$(dirname "$0")" && pwd)
stable_tag='^[1-9][0-9]{2,}\.[0-9]+\.[0-9]+$'

[[ $tag =~ $stable_tag ]] || die "$tag is not a stable X.Y.Z tag"
commit=$(git rev-parse --verify --quiet "refs/tags/$tag^{commit}") || die "there is no tag $tag"
previous=$(git tag --list --merged "$commit" --no-contains "$commit" --sort=-version:refname | grep -E -m1 "$stable_tag" || true)

jitpack=$("$scripts/jitpack.sh" "$repository" "$tag" "$commit")
changes=$(npx --yes git-cliff@2.14.2 --config "$scripts/../../cliff.toml" --strip header "${previous:+$previous..}$commit")
notes=$(printf '%s\n\n%s\n' "$changes" "$jitpack")

printf '# %s\n\n%s\n' "$title" "$notes"
"$publish" || exit 0

"$scripts/../prerelease/tag-unmoved.sh" "$tag" "$commit" 'Release tag moved since the JitPack build.' >&2
if gh release view "$tag" --repo "$repository" >/dev/null 2>&1; then
  exit 0
fi
gh release create "$tag" --repo "$repository" --verify-tag --title "$title" --notes "$notes"
