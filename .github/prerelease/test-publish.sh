#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/linux" "$work/mac"
touch "$work/linux/app.zip" "$work/mac/app.zip" "$work/bad#name" "$work/notes"
old=1111111111111111111111111111111111111111
commit=2222222222222222222222222222222222222222
export FAKE_GH_DIR="$work" FAKE_GH_CHANNEL=nightly FAKE_GH_COMMIT="$commit" FAKE_GH_FAIL=none FAKE_GH_REJECT_OLD_TARGET=true PATH="$work/bin:$PATH"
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
for format in new legacy; do
  for initial_tag in '' "$commit" "$old"; do
    reset_channel
    : >"$work/live"
    : >"$work/live_tag"
    printf '%s' "$initial_tag" >"$work/tag"
    if [ "$format" = new ]; then
      echo "nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old-$old" >"$work/draft1_tag"
      echo main >"$work/draft1_sha"
    else
      echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old >"$work/draft1_tag"
      echo "$old" >"$work/draft1_sha"
    fi
    echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2_tag"
    echo "$commit" >"$work/draft2_sha"
    "$scripts/recover.sh" o/r nightly >/dev/null
    [[ $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$old" && ! -s $work/draft1_tag && ! -s $work/draft2_tag ]] ||
      fail "$format retired draft recovery with starting tag '${initial_tag:-absent}' failed"
  done
done

assert_err() {
  local label=$1 needle=$2 body=$3 file=$4
  grep -Fq "$needle" "$file" || fail "$label stderr missing call name '$needle': $(<"$file")"
  grep -Fq "$body" "$file" || fail "$label stderr missing response body '$body': $(<"$file")"
}

for FAKE_GH_FAIL in inventory upload first retire delete-tag promote lost restore none empty; do
  reset_channel
  assets=("$work/linux/app.zip")
  if [ "$FAKE_GH_FAIL" = empty ]; then assets=(); fi
  result=0
  run ${assets[@]+"${assets[@]}"} 2>"$work/err" || result=$?
  case $FAKE_GH_FAIL in
    lost|none|empty)
      [[ $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" ]] || fail "$FAKE_GH_FAIL lost promotion"
      [[ $result == 0 && ! -s $work/draft1_tag ]] || fail "$FAKE_GH_FAIL did not finish promotion"
      if [ "$FAKE_GH_FAIL" = lost ]; then
        assert_err lost 'publish: PATCH repos/o/r/releases/2 (promote) failed' 'simulated lost failure' "$work/err"
      fi ;;
    *)
      [ "$result" != 0 ] || fail "$FAKE_GH_FAIL did not stop"
      case $FAKE_GH_FAIL in
        inventory) assert_err inventory 'publish: GET repos/o/r/releases/2 failed' 'simulated inventory failure' "$work/err" ;;
        upload) assert_err upload 'publish: gh release upload nightly-stage-' 'simulated upload failure' "$work/err" ;;
        first) assert_err first 'publish: POST repos/o/r/releases (create draft) failed' 'simulated first failure' "$work/err" ;;
        retire) assert_err retire 'publish: PATCH repos/o/r/releases/1 (retire) failed' 'simulated retire failure' "$work/err" ;;
        delete-tag) assert_err delete-tag 'publish: DELETE repos/o/r/git/refs/tags/nightly failed' 'simulated delete-tag failure' "$work/err" ;;
        promote) assert_err promote 'publish: PATCH repos/o/r/releases/2 (promote) failed' 'simulated promote failure' "$work/err" ;;
        restore)
          assert_err restore 'publish: PATCH repos/o/r/releases/2 (promote) failed' 'simulated promote failure' "$work/err"
          assert_err restore 'recover: PATCH repos/o/r/releases/1 (restore) failed' 'simulated restore failure' "$work/err"
          FAKE_GH_FAIL=upload run "$work/linux/app.zip" 2>/dev/null && fail 'retry ignored upload error' ;;
      esac
      [[ $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$old" ]] || fail "$FAKE_GH_FAIL failed to restore" ;;
  esac
done

reset_channel
FAKE_GH_FAIL=list "$scripts/recover.sh" o/r nightly >/dev/null 2>"$work/err" && fail 'recover list failure did not stop'
assert_err recover-list 'recover: GET repos/o/r/releases?per_page=100 failed' 'simulated list failure' "$work/err"

reset_channel
: >"$work/live"
: >"$work/live_tag"
echo "$commit" >"$work/tag"
echo "nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old-$old" >"$work/draft1_tag"
echo main >"$work/draft1_sha"
FAKE_GH_FAIL=delete-tag "$scripts/recover.sh" o/r nightly >/dev/null 2>"$work/err" && fail 'recover stray tag failure did not stop'
assert_err recover-stray 'recover: DELETE repos/o/r/git/refs/tags/nightly (stray tag) failed' 'simulated delete-tag failure' "$work/err"

reset_channel
: >"$work/live"
: >"$work/live_tag"
echo "$commit" >"$work/tag"
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2_tag"
echo "$commit" >"$work/draft2_sha"
FAKE_GH_FAIL=delete-tag "$scripts/recover.sh" o/r nightly >/dev/null 2>"$work/err" && fail 'recover orphan tag failure did not stop'
assert_err recover-orphan 'recover: DELETE repos/o/r/git/refs/tags/nightly (orphan tag) failed' 'simulated delete-tag failure' "$work/err"

reset_channel
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2_tag"
echo "$commit" >"$work/draft2_sha"
FAKE_GH_FAIL=delete-draft "$scripts/recover.sh" o/r nightly >/dev/null 2>"$work/err" && fail 'recover stale draft failure did not stop'
assert_err recover-draft 'recover: DELETE repos/o/r/releases/2 (stale draft) failed' 'simulated delete-draft failure' "$work/err"

reset_channel
result=0
FAKE_GH_FAIL=delete-draft run "$work/linux/app.zip" >"$work/out" 2>"$work/err" || result=$?
[[ $result == 0 && $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" && -s $work/draft1_tag ]] ||
  fail 'publish cleanup failure did not keep promoted release and retired draft'
grep -Fq '::warning::Superseded draft 1 remains' "$work/out" ||
  fail "publish cleanup failure missing warning: $(<"$work/out")"
assert_err publish-cleanup 'publish: DELETE repos/o/r/releases/1 (cleanup) failed' 'simulated delete-draft failure' "$work/err"

reset_channel
FAKE_GH_FAIL=promote FAKE_GH_REJECT_RESTORE_TAG=true run "$work/linux/app.zip" >/dev/null 2>"$work/err" &&
  fail 'restore tag creation 403 did not fail recovery'
assert_err restore-403 'recover: PATCH repos/o/r/releases/1 (restore) failed' 'Resource not accessible by integration' "$work/err"
[[ ! -s $work/live && -s $work/draft1_tag ]] || fail 'failed restore did not leave retired draft intact'
"$scripts/recover.sh" o/r nightly >/dev/null
[[ $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$old" && ! -s $work/draft1_tag && ! -s $work/draft2_tag ]] ||
  fail 'recovery from actual retired draft after interrupted publish failed'

reset_channel
echo nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa >"$work/draft2_tag"
echo "$commit" >"$work/draft2_sha"
FAKE_GH_ALLOW_DELETE_LIVE=true "$scripts/cleanup-channel.sh" o/r nightly ||
  fail 'cleanup-channel failed on live prerelease, stage draft, and tag'
[[ ! -s $work/live && ! -s $work/live_tag && ! -s $work/tag && ! -s $work/draft2_tag ]] ||
  fail 'cleanup-channel did not delete live prerelease, stage draft, and tag'

reset_channel
: >"$work/live"
: >"$work/live_tag"
: >"$work/tag"
echo "nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old-$old" >"$work/draft1_tag"
echo main >"$work/draft1_sha"
FAKE_GH_ALLOW_DELETE_LIVE=true "$scripts/cleanup-channel.sh" o/r nightly ||
  fail 'cleanup-channel failed when tag was absent (404)'
[[ ! -s $work/draft1_tag && ! -s $work/tag ]] ||
  fail 'cleanup-channel did not delete retired draft when tag was absent'

reset_channel
FAKE_GH_ALLOW_DELETE_LIVE=true FAKE_GH_FAIL=tag-403 "$scripts/cleanup-channel.sh" o/r nightly 2>"$work/err" &&
  fail 'cleanup-channel ignored 403 on tag lookup'
grep -Fq 'HTTP 403' "$work/err" || fail "cleanup-channel 403 missing error: $(<"$work/err")"

reset_channel
FAKE_GH_ALLOW_DELETE_LIVE=true FAKE_GH_FAIL=tag-500 "$scripts/cleanup-channel.sh" o/r nightly 2>"$work/err" &&
  fail 'cleanup-channel ignored 500 on tag lookup'
grep -Fq 'HTTP 500' "$work/err" || fail "cleanup-channel 500 missing error: $(<"$work/err")"

"$scripts/cleanup-channel.sh" o/r BAD_CHANNEL 2>/dev/null && fail 'cleanup-channel accepted invalid channel'

grep -Fq "app.zip#app.zip ($commit)" "$work/calls"
if [ -s "$work/unexpected" ]; then cat "$work/unexpected" >&2; exit 1; fi
exit "$failed"
