#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::request-pages-build: $*" >&2; exit 1; }
usage() { echo 'request-pages-build: usage: request-pages-build.sh <owner/repo>' >&2; exit 2; }

[ $# -eq 1 ] || usage
repository=$1
scripts=$(cd "$(dirname "$0")" && pwd)

"$scripts/require-pages.sh" "$repository"
error=$(gh api -X POST "repos/$repository/pages/builds" 2>&1 >/dev/null) \
  || die "failed to request GitHub Pages build for $repository: $error"
