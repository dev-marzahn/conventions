#!/usr/bin/env bash
set -euo pipefail

channel=$2
[[ $channel =~ ^[a-z][a-z0-9-]*$ ]] || exit 2
scripts=$(dirname "$0")
releases="repos/$1/releases"
ref="repos/$1/git/refs/tags/$channel"
state=$("$scripts/snapshot.sh" "$1" "$channel")
live=${state%:*}
tag=${state#*:}
if [ -n "${3:-}" ] && [ -n "$live" ] && [ "$state" != "$3" ] && [ "$state" != "$4" ]; then
  echo 'Unexpected published release or tag; leaving drafts intact' >&2
  exit 2
fi
pages=$("$scripts/gh-call.sh" recover "GET $releases?per_page=100" api --paginate --slurp "$releases?per_page=100")
listed=$(jq -r --arg channel "$channel" '.[][] | select(.draft == false and .tag_name == $channel) | .id' <<<"$pages")
[ "$listed" = "$live" ] || { echo 'Inconsistent channel release inventory' >&2; exit 2; }
drafts=$(jq -r --arg channel "$channel" '
  .[][] | select(.draft == true and .prerelease == true and
    (.tag_name | test("^" + $channel + "-stage-[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}(-old(-[0-9a-f]{40})?)?$"))) |
  [.id, .target_commitish, .tag_name] | @tsv
' <<<"$pages")
backup=''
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
  if [ -n "$retired_sha" ] && [ -z "$live" ]; then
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
  "$scripts/gh-call.sh" recover "PATCH $releases/$backup (restore)" api --method PATCH "$releases/$backup" \
    "${restore_args[@]}" >/dev/null
  state="$backup:$previous"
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
