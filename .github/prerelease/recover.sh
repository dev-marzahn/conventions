#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || [ $# -eq 4 ] || {
  echo 'recover: usage: recover.sh <owner/repo> <channel> [<state before> <state after>]' >&2
  echo 'prints the channel state:' >&2
  echo '  <release id>:<commit>   the channel has this release' >&2
  echo '  :                       the channel has no release, and none to restore' >&2
  echo '  : <draft id>:<commit>   the channel lost the release of <commit>, and GitHub refuses to restore it from this draft' >&2
  echo 'with both states given, exits 2 when the channel has a release that is neither' >&2
  exit 2
}
channel=$2
scripts=$(dirname "$0")
stage_regex=$("$scripts/channel.sh" stage-regex "$channel") || exit 2
releases="repos/$1/releases"
ref="repos/$1/git/refs/tags/$channel"
state=$("$scripts/snapshot.sh" "$1" "$channel")
live=${state%:*}
tag=${state#*:}
pages=$("$scripts/gh-call.sh" recover "GET $releases?per_page=100" api --paginate --slurp "$releases?per_page=100")
listed=$(jq -r --arg channel "$channel" '.[][] | select(.draft == false and .tag_name == $channel) | .id' <<<"$pages")
[ "$listed" = "$live" ] || { echo 'Inconsistent channel release inventory' >&2; exit 2; }
drafted=''
if [ -z "$live" ] && [ -n "$tag" ]; then
  drafted=$(jq -r --arg channel "$channel" '
    .[][] | select(.draft == true and .prerelease == true and .tag_name == $channel) | "\(.id):\(.target_commitish)"
  ' <<<"$pages")
  [[ -z $drafted || $drafted =~ ^[0-9]+:$tag$ ]] || { echo 'Channel tag without a single matching channel draft' >&2; exit 2; }
fi
state=${drafted:-$state}
if [ -n "${3:-}" ] && [ -n "${state%:*}" ] && [ "$state" != "$3" ] && [ "$state" != "$4" ]; then
  echo 'Unexpected channel release or tag; leaving drafts intact' >&2
  exit 2
fi
drafts=$(jq -r --arg stage_regex "$stage_regex" '
  .[][] | select(.draft == true and .prerelease == true and (.tag_name | test($stage_regex))) |
  [.id, .target_commitish, .tag_name] | @tsv
' <<<"$pages")
backup=${drafted%:*}
previous=$tag
ids=()
matched=false
while read -r id sha stage; do
  [ -n "$id" ] || continue
  [[ $id =~ ^[0-9]+$ && $id != "$live" ]] || exit 2
  retired_sha=''
  if [[ $stage =~ -old-([0-9a-f]{40})$ ]]; then
    retired_sha=${BASH_REMATCH[1]}
  elif [[ $stage == *-old ]]; then
    [[ $sha =~ ^[0-9a-f]{40}$ ]] || exit 2
    retired_sha=$sha
  else
    [[ $sha =~ ^[0-9a-f]{40}$ ]] || exit 2
  fi
  if [ -n "$retired_sha" ] && [ -z "$live$drafted" ]; then
    [ -z "$backup" ] || { echo 'Ambiguous retired releases' >&2; exit 2; }
    backup=$id
    previous=$retired_sha
  else
    ids+=("$id")
    if [ -z "$retired_sha" ] && [ "$tag" = "$sha" ]; then matched=true; fi
  fi
done <<<"$drafts"

if [ -n "$live" ]; then
  [ -n "$tag" ] || { echo 'Published release has no tag' >&2; exit 2; }
elif [ -n "$backup" ]; then
  restore_args=(-f "tag_name=$channel" -F draft=false -f make_latest=false)
  if [ "$tag" != "$previous" ]; then
    if [ -n "$tag" ]; then
      "$scripts/gh-call.sh" recover "DELETE $ref (stray tag)" api --method DELETE "$ref" >/dev/null
    fi
    restore_args+=(-f "target_commitish=$previous")
  fi
  restore_status=0
  "$scripts/gh-call-at-commit.sh" "$1" "$previous" recover "PATCH $releases/$backup (restore)" \
    api --method PATCH "$releases/$backup" "${restore_args[@]}" >/dev/null || restore_status=$?
  if [ "$restore_status" -eq 0 ]; then
    state="$backup:$previous"
  elif [ "$restore_status" -eq 3 ] && [ "$tag" != "$previous" ]; then
    echo "The $channel channel has no release: GitHub refuses to restore the release of $previous, because the default branch has other workflow files. Its draft $backup stays until the next $channel is published." >&2
    state=": $backup:$previous"
  else
    exit "$restore_status"
  fi
elif "$matched"; then
  "$scripts/gh-call.sh" recover "DELETE $ref (orphan tag)" api --method DELETE "$ref" >/dev/null
  state=:
elif [ -n "$tag" ]; then
  echo 'Channel tag without a matching release or draft' >&2
  exit 2
fi
for id in ${ids[@]+"${ids[@]}"}; do
  "$scripts/gh-call.sh" recover "DELETE $releases/$id (stale draft)" api --method DELETE "$releases/$id" >/dev/null
done
printf '%s\n' "$state"
