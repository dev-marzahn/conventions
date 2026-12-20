#!/usr/bin/env bash
set -euo pipefail

channel=$2
[[ $channel =~ ^(canary|nightly)$ ]] || exit 2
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
  if [[ $stage =~ -old-([0-9a-f]{40})$ ]]; then
    if [ -z "$live" ]; then
      [ -z "$backup" ] || { echo 'Ambiguous retired releases' >&2; exit 2; }
      backup=$id
      previous=${BASH_REMATCH[1]}
    else
      ids+=("$id")
    fi
  elif [[ $stage == *-old ]]; then
    [[ $sha =~ ^[0-9a-f]{40}$ ]] || exit 2
    if [ -z "$live" ]; then
      [ -z "$backup" ] || { echo 'Ambiguous retired releases' >&2; exit 2; }
      backup=$id
      previous=$sha
    else
      ids+=("$id")
    fi
  else
    [[ $sha =~ ^[0-9a-f]{40}$ ]] || exit 2
    ids+=("$id")
    if [ "$tag" = "$sha" ]; then matched=true; fi
  fi
done <<<"$drafts"

if [ -n "$live" ]; then
  [ -n "$tag" ] || { echo 'Published release has no tag' >&2; exit 2; }
elif [ -n "$backup" ]; then
  if [ -n "$tag" ] && [ "$tag" != "$previous" ]; then
    "$scripts/gh-call.sh" recover "DELETE $ref (stray tag)" api --method DELETE "$ref" >/dev/null
  fi
  "$scripts/gh-call.sh" recover "PATCH $releases/$backup (restore)" api --method PATCH "$releases/$backup" \
    -f "tag_name=$channel" -f "target_commitish=$previous" \
    -F draft=false -f make_latest=false >/dev/null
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
