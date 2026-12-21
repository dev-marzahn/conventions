#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::require-pages: $*" >&2; exit 1; }
usage() { echo 'require-pages: usage: require-pages.sh <owner/repo>' >&2; exit 2; }

[ $# -eq 1 ] || usage
repository=$1
scripts=$(cd "$(dirname "$0")" && pwd)
remedy="run .github/release-this-repo/enable-pages.sh $repository, then re-run the failed jobs"

state=$("$scripts/pages-state.sh" "$repository")
case $state in
  ready) ;;
  off) die "GitHub Pages is off for $repository: $remedy" ;;
  elsewhere) die "GitHub Pages for $repository does not deploy from the branch gh-pages, folder /: $remedy" ;;
esac
