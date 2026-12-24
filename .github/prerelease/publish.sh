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
read -r snapshot lost <<<"${CHANNEL_SNAPSHOT:?missing reconciled channel state}"
old_id=${snapshot%:*}
previous=${snapshot#*:}
superseded=${old_id:-${lost%:*}}

end_as_overtaken() {
  local newest=$1 notice channel_now="The $channel release is unchanged."
  if [ -z "$old_id" ]; then channel_now="The $channel channel has no release."; fi
  notice="No $channel published from $commit: the default branch is now at $newest, which has other workflow files, and GitHub refuses a release of the older commit. $channel_now The next $channel run on the default branch publishes the newer commit."
  echo "::notice::$notice"
  printf '\n%s\n' "$notice" >>"$GITHUB_STEP_SUMMARY"
  exit 0
}

create_draft() {
  "$script_dir/gh-call-at-commit.sh" "$repository" "$commit" publish "POST $releases (create draft)" \
    api --method POST "$releases" \
    -f "tag_name=$stage" -f "target_commitish=$commit" \
    -F draft=true -F prerelease=true -f "name=$title" -F "body=@$notes_file" --jq '.id'
}

newest=$("$script_dir/overtaken-by.sh" "$repository" "$commit")
if [ -n "$newest" ]; then end_as_overtaken "$newest"; fi
stage="$channel-stage-$(uuidgen)"
create_status=0
answer=$(create_draft) || create_status=$?
case $create_status in
  0) draft=$answer ;;
  3) end_as_overtaken "$answer" ;;
  *) exit "$create_status" ;;
esac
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
  [ "$actual" != ": $snapshot" ] || die "the $channel channel lost its release; the next $channel run publishes a new one"
  [ "$actual" != "$lost" ] || die "nothing published, but the $channel channel has its lost release of ${lost#*:} back; the next $channel run replaces it"
  [ "$actual" = "$CHANNEL_SNAPSHOT" ] || die 'unexpected channel state after recovery'
}
describe_channel() {
  local release=${1%:*} tagged=${1#*:}
  echo "${release:+release }${release:-no release} and ${tagged:+a tag on }${tagged:-no tag}"
}
confirm_channel() {
  local built="$draft:$commit" waits_left state last_read
  for ((waits_left = 12; ; waits_left--)); do
    if state=$("$script_dir/snapshot.sh" "$repository" "$channel"); then
      if [ "$state" = "$built" ]; then return; fi
      last_read="the last read returned $(describe_channel "$state")"
    else
      last_read='the last read failed'
    fi
    [ "$waits_left" -gt 0 ] ||
      die "published channel does not match the build: $last_read, expected $(describe_channel "$built")"
    sleep 5
  done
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
confirm_channel
if [ -n "$superseded" ]; then
  "$script_dir/gh-call.sh" publish "DELETE $releases/$superseded (cleanup)" api --method DELETE "$releases/$superseded" >/dev/null ||
    echo "::warning::Superseded draft $superseded remains"
fi
