#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "version: usage: version.sh <commit>" >&2; exit 2; }
commit=$1

script_dir=$(cd "$(dirname "$0")" && pwd)
stable_tag=$("$script_dir/last-stable.sh" "$commit")
if [ -n "$stable_tag" ]; then
  base_version=${stable_tag#v}
  commits_since=$(git rev-list --count "$stable_tag..$commit")
else
  base_version=100.0.0
  commits_since=$(git rev-list --count "$commit")
fi
full_sha=$(git rev-parse --verify "$commit^{commit}")
echo "$base_version+$commits_since.${full_sha:0:7}"
