#!/usr/bin/env bash
set -euo pipefail

die() { echo "publish: $*" >&2; exit 2; }
[ $# -ge 5 ] || die "usage: publish.sh <owner/repo> <channel> <commit> <title> <notes file> [asset...]"
repository=$1
channel=$2
commit=$3
title=$4
notes_file=$5
shift 5

script_dir=$(cd "$(dirname "$0")" && pwd)
"$script_dir/channel.sh" validate "$channel" || die "invalid channel: $channel"
[[ $commit =~ ^[0-9a-f]{40}$ ]] || die "invalid commit: $commit"
[ -f "$notes_file" ] || die "notes file not found: $notes_file"

labelled_assets=()
asset_names=()
for asset in "$@"; do
  [ -f "$asset" ] || die "asset not found: $asset"
  name=${asset##*/}
  [[ $asset != *'#'* && $name != *[[:cntrl:]]* ]] || die "unsupported asset path: $asset"
  for existing in ${asset_names[@]+"${asset_names[@]}"}; do
    [ "$existing" != "$name" ] || die "duplicate asset: $name"
  done
  asset_names+=("$name")
  labelled_assets+=("$asset#$name ($commit)")
done

releases="repos/$repository/releases"
refs="repos/$repository/git/refs"
snapshot=${CHANNEL_SNAPSHOT:?missing reconciled channel state}
old_id=${snapshot%:*}
previous=${snapshot#*:}

end_as_overtaken() {
  local newest=$1 notice
  notice="No $channel published from $commit: the default branch is now at $newest, which has other workflow files, and GitHub refuses a release of the older commit. The $channel release is unchanged. The next $channel run on the default branch publishes the newer commit."
  echo "::notice::$notice"
  printf '\n%s\n' "$notice" >>"$GITHUB_STEP_SUMMARY"
  exit 0
}

end_if_overtaken() {
  local newest
  newest=$("$script_dir/overtaken-by.sh" "$repository" "$commit")
  if [ -n "$newest" ]; then end_as_overtaken "$newest"; fi
}

create_draft() {
  "$script_dir/gh-call.sh" publish "POST $releases (create draft)" api --method POST "$releases" \
    -f "tag_name=$stage" -f "target_commitish=$commit" \
    -F draft=true -F prerelease=true -f "name=$title" -F "body=@$notes_file" --jq '.id'
}

end_if_overtaken
stage="$channel-stage-$(uuidgen)"
create_log=$(mktemp)
create_status=0
draft=$(create_draft 2>"$create_log") || create_status=$?
create_errors=$(<"$create_log")
rm "$create_log"
if [ -n "$create_errors" ]; then echo "$create_errors" >&2; fi
if [ "$create_status" -ne 0 ]; then
  if [[ $create_errors == *'(HTTP 403)'* ]]; then end_if_overtaken; fi
  exit "$create_status"
fi
[[ $draft =~ ^[0-9]+$ ]] || die 'missing draft id'

promote() {
  "$script_dir/gh-call.sh" publish "PATCH $releases/$1 (promote)" api --method PATCH "$releases/$1" \
    -f "tag_name=$channel" -f "target_commitish=$commit" \
    -F draft=false -f make_latest=false >/dev/null
}

if [ $# -gt 0 ]; then
  "$script_dir/gh-call.sh" publish "gh release upload $stage" release upload "$stage" --repo "$repository" -- "${labelled_assets[@]}"
fi
inventory=$("$script_dir/gh-call.sh" publish "GET $releases/$draft" api "$releases/$draft")
expected=$(printf '%s\n' ${asset_names[@]+"${asset_names[@]}"} | jq -Rsc 'split("\n") | map(select(length > 0)) | sort')
jq -e --argjson expected "$expected" --arg sha "$commit" '
  (.assets | map(.name) | sort) == $expected and
  all(.assets[]; .state == "uploaded" and .label == "\(.name) (\($sha))")
' <<<"$inventory" >/dev/null || die 'draft assets do not match the build'

current=$("$script_dir/snapshot.sh" "$repository" "$channel")
[ "$current" = "$snapshot" ] || die 'channel changed since notes were generated'
newest=$("$script_dir/overtaken-by.sh" "$repository" "$commit")
if [ -n "$newest" ]; then
  "$script_dir/gh-call.sh" publish "DELETE $releases/$draft (own draft)" api --method DELETE "$releases/$draft" >/dev/null
  end_as_overtaken "$newest"
fi
reconcile() {
  local actual
  actual=$("$script_dir/recover.sh" "$repository" "$channel" "$snapshot" "$draft:$commit") || die 'recovery incomplete; retry publication'
  if [ "$actual" = "$draft:$commit" ]; then exit 0; fi
  [ "$actual" = "$snapshot" ] || die 'unexpected channel state after recovery'
}
trap reconcile EXIT
if [ -n "$old_id" ]; then
  [[ $previous =~ ^[0-9a-f]{40}$ ]] || die 'published release has no channel tag'
  "$script_dir/gh-call.sh" publish "PATCH $releases/$old_id (retire)" api --method PATCH "$releases/$old_id" \
    -F draft=true -f "tag_name=$stage-old-$previous" >/dev/null
  "$script_dir/gh-call.sh" publish "DELETE $refs/tags/$channel" api --method DELETE "$refs/tags/$channel" >/dev/null
fi
promote "$draft"
trap - EXIT
actual=$("$script_dir/snapshot.sh" "$repository" "$channel")
[ "$actual" = "$draft:$commit" ] || die 'published channel does not match the build'
if [ -n "$old_id" ]; then
  "$script_dir/gh-call.sh" publish "DELETE $releases/$old_id (cleanup)" api --method DELETE "$releases/$old_id" >/dev/null ||
    echo "::warning::Superseded draft $old_id remains"
fi
