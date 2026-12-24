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
sleep() {
  echo "$1" >>"$FAKE_GH_DIR/sleeps"
  if [ "$(wc -l <"$FAKE_GH_DIR/sleeps")" -eq "$LATE_FOR_SLEEPS" ]; then : >"$FAKE_GH_DIR/late_state"; fi
}
export -f sleep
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

stage=nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa
draft_channel_release() {
  reset_channel
  : >"$work/live"
  : >"$work/live_tag"
  echo nightly >"$work/draft1_tag"
  echo "$old" >"$work/draft1_sha"
  : >"$work/calls"
}
expect_untouched() {
  local label=$1 message=$2
  shift 2
  if "$scripts/recover.sh" o/r nightly "$@" >/dev/null 2>"$work/err"; then fail "$label did not stop"; fi
  grep -Fqx "$message" "$work/err" || fail "$label stopped with another message: $(<"$work/err")"
  if grep -Fq -- --method "$work/calls"; then fail "$label changed a release or tag: $(<"$work/calls")"; fi
}

for leftover in none unfinished; do
  draft_channel_release
  if [ "$leftover" = unfinished ]; then
    echo "$stage" >"$work/draft2_tag"
    echo "$old" >"$work/draft2_sha"
  fi
  state=$("$scripts/recover.sh" o/r nightly)
  [[ $state == "1:$old" && $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && ! -s $work/draft1_tag && ! -s $work/draft2_tag ]] ||
    fail "drafted channel release beside leftover '$leftover' was not republished"
  grep -Fqx 'api --method PATCH repos/o/r/releases/1 -f tag_name=nightly -F draft=false -f make_latest=false' "$work/calls" ||
    fail "drafted channel release beside leftover '$leftover' was republished with other settings"
  if [ "$(<"$work/tag")" != "$old" ] || grep -Fq 'DELETE repos/o/r/git/refs' "$work/calls"; then
    fail "recovery beside leftover '$leftover' touched the channel tag"
  fi
done

draft_channel_release
FAKE_GH_FAIL=none run "$work/linux/app.zip"
[[ $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" && ! -s $work/draft1_tag ]] ||
  fail 'publication after a drafted channel release did not replace it'

draft_channel_release
echo "$commit" >"$work/tag"
expect_untouched 'channel draft at another commit' 'Channel tag without a single matching channel draft'
echo "$stage-old-$commit" >"$work/draft2_tag"
echo main >"$work/draft2_sha"
expect_untouched 'channel draft at another commit beside a retired draft' 'Channel tag without a single matching channel draft'
for second_sha in "$old" "$commit"; do
  draft_channel_release
  echo nightly >"$work/draft2_tag"
  echo "$second_sha" >"$work/draft2_sha"
  expect_untouched "second channel draft at $second_sha" 'Channel tag without a single matching channel draft'
done
draft_channel_release
expect_untouched "another run's channel draft" 'Unexpected channel release or tag; leaving drafts intact' "8:$commit" "9:$commit"

draft_channel_release
echo "$stage-old-$commit" >"$work/draft2_tag"
echo main >"$work/draft2_sha"
state=$("$scripts/recover.sh" o/r nightly)
[[ $state == "1:$old" && $(<"$work/live") == 1 && $(<"$work/tag") == "$old" && ! -s $work/draft2_tag ]] ||
  fail 'retired draft was restored over the drafted channel release'

draft_channel_release
: >"$work/tag"
state=$("$scripts/recover.sh" o/r nightly) || fail 'channel draft without a channel tag stopped recovery'
[ "$state" = : ] || fail "channel draft without a channel tag was reported as '$state'"
if grep -Fq -- --method "$work/calls"; then
  fail "channel draft without a channel tag led to a change: $(<"$work/calls")"
fi

draft_channel_release
FAKE_GH_FAIL=restore "$scripts/recover.sh" o/r nightly >/dev/null 2>"$work/err" && fail 'refused republish did not stop'
assert_err republish 'recover: PATCH repos/o/r/releases/1 (restore) failed' 'simulated restore failure' "$work/err"

reset_channel
FAKE_GH_FAIL=drafted run "$work/linux/app.zip" 2>"$work/err" || fail 'release drafted during promotion was not recovered'
assert_err drafted 'publish: PATCH repos/o/r/releases/2 (promote) failed' 'simulated drafted failure' "$work/err"
[[ $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" && ! -s $work/draft1_tag ]] ||
  fail 'release drafted during promotion did not replace the previous one'

grep -Fq "app.zip#app.zip ($commit)" "$work/calls"

newest=3333333333333333333333333333333333333333
export FAKE_GH_NEWEST="$newest" GITHUB_STEP_SUMMARY="$work/summary"
run_with_default_branch_at() {
  echo "$1" >"$work/default_branch"
  : >"$work/calls"
  : >"$GITHUB_STEP_SUMMARY"
  result=0
  run "$work/linux/app.zip" >"$work/out" 2>"$work/err" || result=$?
}
publish_with_default_branch_at() {
  reset_channel
  run_with_default_branch_at "$1"
}
expect_channel_kept() {
  [[ $(<"$work/live") == 1 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$old" && ! -s $work/draft1_tag && ! -s $work/draft2_tag ]] ||
    fail "$1 changed the channel"
}
expect_ended_as_overtaken() {
  local label=$1 file
  [ "$result" = 0 ] || fail "$label failed the run: $(<"$work/err")"
  expect_channel_kept "$label"
  for file in "$work/out" "$GITHUB_STEP_SUMMARY"; do
    grep -F "$commit" "$file" | grep -Fq "$newest" || fail "$label did not name both commits in ${file##*/}: $(<"$file")"
  done
}
changing_calls() { grep -F -e --method -e 'release upload' "$work/calls" || true; }

FAKE_GH_FAIL=none publish_with_default_branch_at "$newest changed-workflows"
expect_ended_as_overtaken 'a run overtaken by a workflow change'
[ -z "$(changing_calls)" ] || fail "a run overtaken by a workflow change called: $(changing_calls)"

FAKE_GH_FAIL=overtaken-at-create publish_with_default_branch_at "$commit built-workflows"
expect_ended_as_overtaken 'a run overtaken as it creates the draft'
[[ $(changing_calls) == 'api --method POST repos/o/r/releases '* && $(changing_calls | wc -l) -eq 1 ]] ||
  fail "a run overtaken as it creates the draft called: $(changing_calls)"

FAKE_GH_FAIL=overtaken-at-upload publish_with_default_branch_at "$commit built-workflows"
expect_ended_as_overtaken 'a run overtaken during the upload'
if changing_calls | grep -Eq 'releases/1( |$)|git/refs'; then
  fail "a run overtaken during the upload touched the channel: $(changing_calls)"
fi
grep -Fqx 'api --method DELETE repos/o/r/releases/2' "$work/calls" || fail 'a run overtaken during the upload kept its draft'

FAKE_GH_FAIL=none publish_with_default_branch_at "$newest built-workflows"
[[ $result == 0 && $(<"$work/live") == 2 && $(<"$work/tag") == "$commit" && ! -s $GITHUB_STEP_SUMMARY ]] ||
  fail "a run overtaken without a workflow change did not publish: $(<"$work/err")"

FAKE_GH_FAIL=refused publish_with_default_branch_at "$newest built-workflows"
[ "$result" != 0 ] || fail 'a 403 with the same workflow files did not fail the run'
expect_channel_kept 'a 403 with the same workflow files'
assert_err refused 'publish: POST repos/o/r/releases (create draft) failed' 'Resource not accessible by integration' "$work/err"

FAKE_GH_FAIL=lookup publish_with_default_branch_at "$newest changed-workflows"
[ "$result" != 0 ] || fail 'a failed lookup of the default branch did not fail the run'
expect_channel_kept 'a failed lookup of the default branch'
assert_err lookup 'overtaken-by: POST graphql (workflow files of the default branch) failed' 'simulated lookup failure' "$work/err"

FAKE_GH_REFUSAL=404 FAKE_GH_FAIL=overtaken-at-create publish_with_default_branch_at "$commit built-workflows"
expect_ended_as_overtaken 'a run overtaken as it creates the draft, told by a 404'

FAKE_GH_REFUSAL=404 FAKE_GH_FAIL=refused publish_with_default_branch_at "$newest built-workflows"
[ "$result" != 0 ] || fail 'a 404 with the same workflow files did not fail the run'
expect_channel_kept 'a 404 with the same workflow files'
assert_err refused-404 'publish: POST repos/o/r/releases (create draft) failed' 'Not Found' "$work/err"

export FAKE_GH_LOST_COMMIT="$old" FAKE_GH_REJECT_RESTORE_TAG=true
lose_release() {
  reset_channel
  : >"$work/live"
  : >"$work/live_tag"
  : >"$work/tag"
  echo "$stage-old-$old" >"$work/draft1_tag"
  echo main >"$work/draft1_sha"
}
expect_published_without_restore() {
  [[ $result == 0 && $(<"$work/live") == 2 && $(<"$work/live_tag") == nightly && $(<"$work/tag") == "$commit" && ! -s $work/draft1_tag ]] ||
    fail "$1 did not publish the build: $(<"$work/err")"
  grep -Fq "app.zip#app.zip ($commit)" "$work/calls" || fail "$1 published without its files"
}
expect_release_still_lost() {
  [[ ! -s $work/live && ! -s $work/tag && $(<"$work/draft1_tag") == *"-old-$old" ]] || fail "$1 did not leave the lost release's draft in place"
  FAKE_GH_FAIL=none run_with_default_branch_at "$commit built-workflows"
  expect_published_without_restore "the run after $1"
}

for FAKE_GH_REFUSAL in 403 404; do
  export FAKE_GH_REFUSAL
  lose_release
  FAKE_GH_FAIL=none run_with_default_branch_at "$commit built-workflows"
  expect_published_without_restore "a run whose restore was refused with a $FAKE_GH_REFUSAL"
  grep -q '^The nightly channel has no release: ' "$work/err" ||
    fail "a restore refused with a $FAKE_GH_REFUSAL was not explained on its own line: $(<"$work/err")"
done
unset FAKE_GH_REFUSAL

lose_release
echo "$commit" >"$work/tag"
echo "$stage" >"$work/draft2_tag"
echo "$commit" >"$work/draft2_sha"
FAKE_GH_FAIL=none run_with_default_branch_at "$commit built-workflows"
expect_published_without_restore 'a run after an interrupted promotion'

expect_restore_failure() {
  local label=$1 call=$2 body=$3
  [ "$result" != 0 ] || fail "$label did not fail the run"
  [ -s "$work/draft1_tag" ] || fail "$label lost the retired draft"
  assert_err "$label" "$call" "$body" "$work/err"
  if grep -Fq 'api --method POST' "$work/calls"; then fail "$label went on to publish"; fi
}
restore_call='recover: PATCH repos/o/r/releases/1 (restore) failed'

lose_release
FAKE_GH_REJECT_RESTORE_TAG=false FAKE_GH_FAIL=restore run_with_default_branch_at "$commit built-workflows"
expect_restore_failure 'a restore that hit a server error' "$restore_call" 'simulated restore failure'

lose_release
FAKE_GH_LOST_COMMIT='' FAKE_GH_FAIL=none run_with_default_branch_at "$commit built-workflows"
expect_restore_failure 'a refused restore with the same workflow files' "$restore_call" 'Resource not accessible by integration'

lose_release
FAKE_GH_REFUSAL=rate-limit FAKE_GH_FAIL=none run_with_default_branch_at "$commit built-workflows"
expect_restore_failure 'a rate-limited restore' "$restore_call" 'API rate limit exceeded'

lose_release
echo "$old" >"$work/tag"
FAKE_GH_FAIL=restore-refused run_with_default_branch_at "$commit built-workflows"
expect_restore_failure 'a refused restore whose tag still exists' "$restore_call" 'Resource not accessible by integration'

lose_release
FAKE_GH_FAIL=lookup run_with_default_branch_at "$commit built-workflows"
expect_restore_failure 'a refused restore with a failed lookup' \
  'overtaken-by: POST graphql (workflow files of the default branch) failed' 'simulated lookup failure'

for moment in none overtaken-at-create overtaken-at-upload; do
  lose_release
  default_branch="$commit built-workflows"
  if [ "$moment" = none ]; then default_branch="$newest changed-workflows"; fi
  FAKE_GH_FAIL=$moment run_with_default_branch_at "$default_branch"
  label="a run without a release to restore, overtaken at '$moment'"
  [ "$result" = 0 ] || fail "$label failed: $(<"$work/err")"
  for file in "$work/out" "$GITHUB_STEP_SUMMARY"; do
    grep -Fq 'The nightly channel has no release.' "$file" || fail "$label did not say so in ${file##*/}: $(<"$file")"
    if grep -Fq unchanged "$file"; then fail "$label called the missing release unchanged"; fi
  done
  [ ! -s "$work/draft2_tag" ] || fail "$label left its own draft"
  expect_release_still_lost "$label"
done

for moment in first upload inventory promote; do
  lose_release
  FAKE_GH_FAIL=$moment run_with_default_branch_at "$commit built-workflows"
  [ "$result" != 0 ] || fail "a run without a release to restore passed despite a failure at '$moment'"
  expect_release_still_lost "a run without a release to restore, failed at '$moment'"
done

lose_release
state=$("$scripts/recover.sh" o/r nightly 2>/dev/null)
CHANNEL_SNAPSHOT="$state" FAKE_GH_REJECT_RESTORE_TAG=false FAKE_GH_FAIL=promote \
  "$scripts/publish.sh" o/r nightly "$commit" title "$work/notes" "$work/linux/app.zip" >/dev/null 2>"$work/err" &&
  fail 'a run that restored the lost release after a failed promotion passed'
expect_channel_kept 'a run that restored the lost release after a failed promotion'
grep -Fqx "publish: nothing published, but the nightly channel has its lost release of $old back; the next nightly run replaces it" "$work/err" ||
  fail "a run that restored the lost release did not say so: $(<"$work/err")"

FAKE_GH_FAIL=promote publish_with_default_branch_at "$commit built-workflows"
[ "$result" != 0 ] || fail 'a run that lost the release passed'
grep -Fqx 'publish: the nightly channel lost its release; the next nightly run publishes a new one' "$work/err" ||
  fail "a run that lost the release did not say so: $(<"$work/err")"
expect_release_still_lost 'the run that lost the release'

[ ! -e "$work/sleeps" ] || fail 'a publish waited although no read after the move was late'

publish_with_late_reads() {
  : >"$work/late_state"
  : >"$work/sleeps"
  FAKE_GH_LATE_STATE=$1 LATE_FOR_SLEEPS=$2 FAKE_GH_FAIL=none publish_with_default_branch_at "$commit built-workflows"
  [[ $(<"$work/live") == 2 && $(<"$work/tag") == "$commit" ]] || fail "a publish that read '$1' after the move left the channel elsewhere"
}
for late in "1:$old" "1:$commit" "2:$old" ":$commit" 2: : failing; do
  publish_with_late_reads "$late" 2
  [[ $result == 0 && ! -s $work/draft1_tag && $(wc -l <"$work/sleeps") -eq 2 ]] ||
    fail "a publish that read '$late' twice did not finish on the third read: $(<"$work/err")"
  echo "late answer '$late': green after $(wc -l <"$work/sleeps" | tr -d ' ') waits"
done

expect_lasting_mismatch() {
  local late=$1 last_read=$2
  publish_with_late_reads "$late" 0
  [ "$result" = 2 ] || fail "a channel that kept answering '$late' ended with exit $result"
  [ -s "$work/draft1_tag" ] || fail "a channel that kept answering '$late' lost the superseded draft"
  grep -Fqx "publish: published channel does not match the build: $last_read, expected release 2 and a tag on $commit" "$work/err" ||
    fail "a channel that kept answering '$late' was not explained: $(<"$work/err")"
  echo "lasting mismatch '$late': exit $result, $(tail -n 1 "$work/err")"
}
expect_lasting_mismatch "1:$old" "the last read returned release 1 and a tag on $old"
expect_lasting_mismatch ":$commit" "the last read returned no release and a tag on $commit"
expect_lasting_mismatch 2: 'the last read returned release 2 and no tag'
expect_lasting_mismatch failing 'the last read failed'

if [ -s "$work/unexpected" ]; then cat "$work/unexpected" >&2; exit 1; fi
exit "$failed"
