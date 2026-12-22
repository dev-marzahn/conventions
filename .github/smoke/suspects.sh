#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'usage: suspects.sh <channel> <repository-url>' >&2; exit 2; }
channel=$1
url=$2

tested=$(git rev-parse HEAD)
echo '### Suspect commits'
echo
if ! passed=$(git rev-parse --verify --quiet "refs/tags/$channel^{commit}"); then
  echo "There is no \`$channel\` tag yet, so no build to compare with. Tested commit: [\`${tested:0:7}\`]($url/commit/$tested)"
  exit
fi

range="[\`${passed:0:7}...${tested:0:7}\`]($url/compare/$passed...$tested)"
commits=$(git log --format="- [\`%h\`]($url/commit/%H) %s" "$passed..$tested")
if [ -n "$commits" ]; then
  printf 'Since the last published %s: %s\n\n%s\n' "$channel" "$range" "$commits"
else
  echo "None: the last published $channel already has every commit of this build: $range"
fi
