#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/linux" "$work/mac"
touch "$work/linux/app.zip" "$work/mac/app.zip" "$work/bad#name" "$work/notes"
old=1111111111111111111111111111111111111111
commit=2222222222222222222222222222222222222222
export FAKE_GH_DIR="$work" FAKE_GH_CHANNEL=nightly FAKE_GH_COMMIT="$commit" FAKE_GH_FAIL=none PATH="$work/bin:$PATH"
ln -s "$scripts/fake-gh.sh" "$work/bin/gh"
test -x "$work/bin/gh"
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
  echo nightly >"$work/live_tag"
  echo "$old" >"$work/tag"
  : >"$work/draft1_tag"
  : >"$work/draft1_sha"
  : >"$work/draft2_tag"
  : >"$work/draft2_sha"
}
failed=0
fail() { echo "$*" >&2; failed=1; }
reset_channel
: >"$work/live"
: >"$work/live_tag"
echo "$commit" >"$work/tag"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2_tag"
echo "$commit" >"$work/draft2_sha"
"$scripts/recover.sh" o/r nightly
previous=$("$scripts/previous.sh" o/r nightly)
[[ -z $previous && ! -s $work/draft2_tag && ! -s $work/tag ]] || fail 'interrupted first publish entered notes'

run "$work/linux/app.zip"
[[ $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" ]] || fail 'first publication retry failed'
reset_channel
if CHANNEL_SNAPSHOT="1:$commit" "$scripts/publish.sh" o/r nightly "$commit" title "$work/notes" "$work/linux/app.zip"; then
  fail 'published with stale notes'
fi
for initial_tag in '' "$commit"; do
  reset_channel
  : >"$work/live"
  : >"$work/live_tag"
  printf '%s' "$initial_tag" >"$work/tag"
  echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old >"$work/draft1_tag"
  echo "$old" >"$work/draft1_sha"
  echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2_tag"
  echo "$commit" >"$work/draft2_sha"
  "$scripts/recover.sh" o/r nightly >/dev/null
  [[ $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$old" && ! -s $work/draft1_tag && ! -s $work/draft2_tag ]] ||
    fail "recovery with starting tag '${initial_tag:-absent}' failed"
done

for FAKE_GH_FAIL in inventory upload first retire delete-tag promote lost restore none empty; do
  reset_channel
  assets=("$work/linux/app.zip")
  if [ "$FAKE_GH_FAIL" = empty ]; then assets=(); fi
  result=0
  run ${assets[@]+"${assets[@]}"} || result=$?
  case $FAKE_GH_FAIL in
    lost|none|empty)
      [[ $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" ]] || fail "$FAKE_GH_FAIL lost promotion"
      [[ $result == 0 && ! -s $work/draft1_tag ]] || fail "$FAKE_GH_FAIL did not finish promotion" ;;
    *)
      [ "$result" != 0 ] || fail "$FAKE_GH_FAIL did not stop"
      if [ "$FAKE_GH_FAIL" = restore ]; then FAKE_GH_FAIL=upload run "$work/linux/app.zip" && fail 'retry ignored upload error'; fi
      [[ $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$old" ]] || fail "$FAKE_GH_FAIL failed to restore" ;;
  esac
done
grep -Fq "app.zip#app.zip ($commit)" "$work/calls"
if [ -s "$work/unexpected" ]; then cat "$work/unexpected" >&2; exit 1; fi
exit "$failed"
