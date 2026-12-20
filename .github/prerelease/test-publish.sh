#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  cd "$work"
  echo "$*" >>calls
  case "$*" in
    'api --include repos/o/r/git/ref/tags/nightly')
      if [ -s tag ]; then printf 'HTTP/2 200 OK\n\n{"object":{"sha":"%s"}}\n' "$(<tag)"; exit 0; fi ;;
    'api --include repos/o/r/releases/tags/nightly')
      if [ -s live ]; then printf 'HTTP/2 200 OK\n\n{"id":%s}\n' "$(<live)"; exit 0; fi ;;
    'api --paginate --slurp repos/o/r/releases?per_page=100')
      printf '[[{"id":3,"tag_name":"nightly-stage-other","draft":true,"prerelease":true}'
      if [ -s live ]; then printf ',{"id":%s,"tag_name":"nightly","draft":false}' "$(<live)"; fi
      for id in 1 2; do
        if [ -s "draft$id" ]; then
          sha=$old; if [ "$id" = 2 ]; then sha=$commit; fi
          printf ',{"id":%s,"tag_name":"%s","draft":true,"prerelease":true,"target_commitish":"%s"}' "$id" "$(<"draft$id")" "$sha"
        fi
      done
      printf ']]\n'; exit 0 ;;
    'release upload '*) [ "$failure" != upload ]; exit 0 ;;
    'api repos/o/r/releases/2')
      [ "$failure" != inventory ] || exit 1
      if [ "$failure" = empty ]; then printf '{"assets":[]}\n'; exit 0; fi
      printf '{"assets":[{"name":"app.zip","label":"app.zip (%s)","state":"uploaded"}]}\n' "$commit"; exit 0 ;;
    'api --method POST repos/o/r/releases '*)
      [ "$failure" != first ] || exit 1
      echo "${6#tag_name=}" >draft2; echo 2; exit 0 ;;
    'api --method DELETE repos/o/r/git/refs/tags/nightly')
      [ "$failure" != delete-tag ] || exit 1
      : >tag; exit 0 ;;
    *'releases/1 '*draft=true*)
      [ "$failure" != retire ] || exit 1
      : >live; echo "$(<draft2)-old" >draft1; exit 0 ;;
    *'releases/1 '*"target_commitish=$old"*draft=false*)
      [ "$failure" != restore ] || exit 1
      if [ ! -s tag ]; then echo "$old" >tag; fi
      echo 1 >live; : >draft1; exit 0 ;;
    *'releases/2 '*"target_commitish=$commit"*draft=false*)
      [[ $failure != promote && $failure != restore ]] || exit 1
      if [ ! -s tag ]; then echo "$commit" >tag; fi
      echo 2 >live; : >draft2; [ "$failure" != lost ]; exit 0 ;;
    'api --method DELETE repos/o/r/releases/'[12])
      id=${4##*/}; if [ "$(<live)" = "$id" ]; then echo 'deleted live release' >>unexpected; : >live; fi
      : >"draft$id"; exit 0 ;;
    *) echo "unexpected gh: $*" >>unexpected; exit 2 ;;
  esac
  printf 'HTTP/2 404 Not Found\n\n'; exit 1
fi

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export work PATH="$work:$PATH"
mkdir "$work/linux" "$work/mac"
touch "$work/linux/app.zip" "$work/mac/app.zip" "$work/bad#name" "$work/notes"
export old=1111111111111111111111111111111111111111
export commit=2222222222222222222222222222222222222222
export failure=none
ln -s "$scripts/test-publish.sh" "$work/gh"
test -x "$work/gh"
run() {
  local state
  state=$("$scripts/recover.sh" o/r nightly) || return 1
  CHANNEL_SNAPSHOT="$state" "$scripts/publish.sh" o/r nightly "$commit" title "$work/notes" "$@"
}
for invalid in "$work/mac/app.zip" "$work/bad#name"; do
  if "$scripts/publish.sh" o/r nightly "$commit" title "$work/notes" "$work/linux/app.zip" "$invalid" || [ -e "$work/calls" ]; then exit 1; fi
done

reset_channel() {
  echo 1 >"$work/live"
  echo "$old" >"$work/tag"
  : >"$work/draft1"
  : >"$work/draft2"
}
failed=0
fail() { echo "$*" >&2; failed=1; }
reset_channel
: >"$work/live"
echo "$commit" >"$work/tag"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2"
"$scripts/recover.sh" o/r nightly
previous=$("$scripts/previous.sh" o/r nightly)
[[ -z $previous && ! -s $work/draft2 && ! -s $work/tag ]] || fail 'interrupted first publish entered notes'

run "$work/linux/app.zip"
[[ $(<"$work/live") == 2 && $(<"$work/tag") == "$commit" ]] || fail 'first publication retry failed'
reset_channel
if CHANNEL_SNAPSHOT="1:$commit" "$scripts/publish.sh" o/r nightly "$commit" title "$work/notes" "$work/linux/app.zip"; then
  fail 'published with stale notes'
fi
reset_channel
: >"$work/live"
: >"$work/tag"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old >"$work/draft1"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2"
"$scripts/recover.sh" o/r nightly >/dev/null
[[ $(<"$work/live") == 1 && $(<"$work/tag") == "$old" && ! -s $work/draft1 && ! -s $work/draft2 ]] || fail 'recovery after tag deletion failed'

reset_channel
: >"$work/live"
echo "$commit" >"$work/tag"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old >"$work/draft1"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2"
"$scripts/recover.sh" o/r nightly >/dev/null
[[ $(<"$work/live") == 1 && $(<"$work/tag") == "$old" && ! -s $work/draft1 && ! -s $work/draft2 ]] || fail 'recovery with mismatched tag failed'

for failure in inventory upload first retire delete-tag promote lost restore none empty; do
  reset_channel
  assets=("$work/linux/app.zip")
  if [ "$failure" = empty ]; then assets=(); fi
  result=0
  run ${assets[@]+"${assets[@]}"} || result=$?
  case $failure in
    lost|none|empty)
      [[ $(<"$work/live") == 2 && $(<"$work/tag") == "$commit" ]] || fail "$failure lost promotion"
      [[ $result == 0 && ! -s $work/draft1 ]] || fail "$failure did not finish promotion" ;;
    *)
      [ "$result" != 0 ] || fail "$failure did not stop"
      if [ "$failure" = restore ]; then failure=upload run "$work/linux/app.zip" && fail 'retry ignored upload error'; fi
      [[ $(<"$work/live") == 1 && $(<"$work/tag") == "$old" ]] || fail "$failure failed to restore" ;;
  esac
done
grep -Fq "app.zip#app.zip ($commit)" "$work/calls"
if [ -s "$work/unexpected" ]; then cat "$work/unexpected" >&2; exit 1; fi
exit "$failed"
