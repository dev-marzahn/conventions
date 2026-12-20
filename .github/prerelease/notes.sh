#!/usr/bin/env bash
set -euo pipefail

die() { echo "notes: $*" >&2; exit 2; }
[ $# -eq 5 ] || die "usage: notes.sh <canary|nightly> <commit> <previous commit, or empty for a first publish> <repository url> <run url>"
channel=$1
commit=$(git rev-parse --verify "$2^{commit}")
previous=$3
repository_url=$4
run_url=$5

case $channel in
  canary) built_when="Built before the heavy suites ran." ;;
  nightly) built_when="Published after the heavy suites passed." ;;
  *) die "channel must be canary or nightly, not $channel" ;;
esac

script_dir=$(cd "$(dirname "$0")" && pwd)
stable_tag=$("$script_dir/last-stable.sh" "$commit")

short() { git rev-parse --verify "$1^{commit}" | cut -c 1-7; }

changes() {
  local listed
  listed=$("$script_dir/git-cliff.sh" --strip all "$1")
  if [ -n "${listed//[[:space:]]/}" ]; then
    printf '%s\n' "$listed" | sed -e '/./,$!d' -e 's/^\(#\{1,5\}\) /#\1 /'
  else
    echo "Nothing new."
  fi
}

compare() {
  printf 'Compare: [%s...%s](%s/compare/%s...%s)\n' "$1" "$(short "$commit")" "$repository_url" "$2" "$commit"
}

printf '%s build of [%s](%s/commit/%s) on %s. %s Build: %s\n\n' \
  "$(tr '[:lower:]' '[:upper:]' <<<"${channel:0:1}")${channel:1}" "$(short "$commit")" "$repository_url" "$commit" \
  "$(date -u +%Y-%m-%d)" "$built_when" "$run_url"

printf '### New since the previous %s\n\n' "$channel"
if [ -n "$previous" ]; then
  previous=$(git rev-parse --verify "$previous^{commit}")
  changes "$previous..$commit"
  echo
  compare "$(short "$previous")" "$previous"
else
  printf 'This is the first %s, so there is no previous one to compare with.\n' "$channel"
fi

if [ -n "$stable_tag" ]; then
  printf '\n### Everything since %s\n\n' "$stable_tag"
  changes "$stable_tag..$commit"
  echo
  compare "$stable_tag" "$stable_tag"
else
  printf '\n### Everything since the start\n\n'
  changes "$commit"
fi
