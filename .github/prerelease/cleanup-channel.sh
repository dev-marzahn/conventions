#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'usage: cleanup-channel.sh <owner/repo> <channel>' >&2; exit 2; }
repository=$1
channel=$2
script_dir=$(cd "$(dirname "$0")" && pwd)
stage_regex=$("$script_dir/channel.sh" stage-regex "$channel") || exit 2
releases="repos/$repository/releases"

pages=$("$script_dir/gh-call.sh" cleanup "GET $releases?per_page=100" api --paginate --slurp "$releases?per_page=100")
ids=$(jq -r --arg channel "$channel" --arg stage_regex "$stage_regex" '
  .[][] | select(
    (.draft == false and .prerelease == true and .tag_name == $channel) or
    (.draft == true and .prerelease == true and (.tag_name | test($stage_regex)))
  ) | .id
' <<<"$pages")
while IFS= read -r id; do
  [ -n "$id" ] || continue
  "$script_dir/gh-call.sh" cleanup "DELETE $releases/$id" api --method DELETE "$releases/$id" >/dev/null
done <<<"$ids"

status=0
"$script_dir/gh-get.sh" "repos/$repository/git/ref/tags/$channel" >/dev/null || status=$?
case $status in
  0) "$script_dir/gh-call.sh" cleanup "DELETE repos/$repository/git/refs/tags/$channel" api --method DELETE "repos/$repository/git/refs/tags/$channel" >/dev/null ;;
  1) ;;
  *) exit "$status" ;;
esac
