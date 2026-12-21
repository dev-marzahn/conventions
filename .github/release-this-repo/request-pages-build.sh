#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::request-pages-build: $*" >&2; exit 1; }
usage() { echo 'request-pages-build: usage: request-pages-build.sh <owner/repo>' >&2; exit 2; }

[ $# -eq 1 ] || usage
repository=$1
err_file=$(mktemp)
trap 'rm -f "$err_file"' EXIT

if gh api "repos/$repository/pages" >/dev/null 2>"$err_file"; then
  gh api -X POST "repos/$repository/pages/builds" >/dev/null 2>"$err_file" \
    || die "failed to request GitHub Pages build for $repository: $(<"$err_file")"
elif grep -Fq 'HTTP 404' "$err_file"; then
  echo "::warning::GitHub Pages is not enabled for $repository; pushed gh-pages without requesting a Pages build" >&2
else
  die "failed to check GitHub Pages for $repository: $(<"$err_file")"
fi
