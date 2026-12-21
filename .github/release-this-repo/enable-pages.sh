#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::enable-pages: $*" >&2; exit 1; }
usage() { echo 'enable-pages: usage: enable-pages.sh <owner/repo>' >&2; exit 2; }

[ $# -eq 1 ] || usage
repository=$1
scripts=$(cd "$(dirname "$0")" && pwd)

create_gh_pages() {
  local tree commit
  tree=$(gh api -X POST "repos/$repository/git/trees" --jq .sha \
    -f 'tree[][path]=.nojekyll' -f 'tree[][mode]=100644' -f 'tree[][type]=blob' -f 'tree[][content]=')
  commit=$(gh api -X POST "repos/$repository/git/commits" --jq .sha -f 'message=Create gh-pages' -f "tree=$tree")
  gh api -X POST "repos/$repository/git/refs" -f 'ref=refs/heads/gh-pages' -f "sha=$commit" >/dev/null
  echo "Created the branch gh-pages in $repository"
}

deploy_from_gh_pages() {
  local method=$1 api_error state_after
  api_error=$(gh api -X "$method" "repos/$repository/pages" \
    -f 'build_type=legacy' -f 'source[branch]=gh-pages' -f 'source[path]=/' 2>&1 >/dev/null) || true
  state_after=$("$scripts/pages-state.sh" "$repository")
  [ "$state_after" = ready ] || die "GitHub Pages for $repository is still $state_after: $api_error"
}

state=$("$scripts/pages-state.sh" "$repository")
branch_exists=$(gh api "repos/$repository/git/matching-refs/heads/gh-pages" --jq 'any(.[]; .ref == "refs/heads/gh-pages")')

"$branch_exists" || create_gh_pages
case $state in
  ready) ;;
  off) deploy_from_gh_pages POST ;;
  elsewhere) deploy_from_gh_pages PUT ;;
esac
echo "GitHub Pages for $repository deploys from the branch gh-pages, folder /"
