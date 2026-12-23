#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "npm-version: usage: npm-version.sh <version>" >&2; exit 2; }
version=$1

release='([0-9]+\.[0-9]+)\.([0-9]+)'
if [[ $version =~ ^$release$ ]]; then
  echo "$version"
  exit
fi
[[ $version =~ ^$release\+([0-9]+)\.([0-9a-f]{7,40})$ ]] ||
  { echo "::error::version must be X.Y.Z or X.Y.Z+N.<sha>, not '$version'" >&2; exit 1; }
line=${BASH_REMATCH[1]} patch=${BASH_REMATCH[2]} commits_since=${BASH_REMATCH[3]} commit=${BASH_REMATCH[4]}

whole_history=$(git rev-list --count "$commit")
if [ "$commits_since" -eq "$whole_history" ]; then
  next_release=$line.$patch
else
  next_release=$line.$((patch + 1))
fi
echo "$next_release-nightly.$commits_since"
