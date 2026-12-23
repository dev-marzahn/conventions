#!/usr/bin/env bash
set -euo pipefail

cd "$GITHUB_WORKSPACE"
failed=0
complain() { echo "::error::$1" >&2; failed=1; }

[ "$(git rev-parse --is-shallow-repository)" = false ] || complain 'The checkout lacks a part of the history'
if [ "$(git rev-parse "$BASE_SHA^{commit}")" != "$BASE_SHA" ] || ! git merge-base --is-ancestor "$BASE_SHA" HEAD; then
  complain "BASE_SHA is no commit the change builds on: $BASE_SHA"
fi

added=$(git status --porcelain --ignored | grep -v '/node_modules/$' || true)
[ -z "$added" ] || complain "The checkout has files that are not the repo's: $added"

readable=$(env; git config --list)
if grep -qiE 'ghs_|authorization' <<<"$readable"; then
  complain "The job's token is in the environment or the git config"
fi

exit "$failed"
