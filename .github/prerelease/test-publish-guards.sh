#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
workflow=$scripts/../workflows/publish-prerelease.yml
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

remote=$work/remote.git
checkout=$work/checkout
in_checkout() { git -C "$checkout" "$@"; }
git init --bare -q -b main "$remote"
git init -q -b main "$checkout"
in_checkout config user.name test
in_checkout config user.email test@example.com
in_checkout config commit.gpgsign false
in_checkout config tag.gpgsign false
in_checkout remote add origin "$remote"

commit_change() {
  in_checkout commit -q --allow-empty -m "feat: $1"
  in_checkout rev-parse HEAD
}
echo 'KEY=' >"$checkout/.env.example"
in_checkout add .env.example
in_checkout commit -q -m 'chore: initial'
in_checkout tag 100.0.0
older=$(commit_change older)
channel_commit=$(commit_change channel)
newest=$(commit_change newest)
in_checkout push -q origin main 100.0.0
in_checkout checkout -q --orphan rewritten
rewritten=$(commit_change rewritten)
in_checkout push -q origin rewritten

installed=$checkout/.prerelease/workflows/.github/prerelease
mkdir -p "$installed" "$work/bin" "$work/state"
cp "$scripts"/*.sh "$installed/"
printf '#!/usr/bin/env bash\necho "- a change"\n' >"$installed/git-cliff.sh"

ln -s "$scripts/fake-gh.sh" "$work/bin/gh"

export PATH="$work/bin:$PATH"
export FAKE_GH_DIR="$work/state" FAKE_GH_CHANNEL=canary FAKE_GH_REMOTE="$remote"
export GITHUB_REPOSITORY=o/r GITHUB_SERVER_URL=https://example.com GITHUB_RUN_ID=1 GITHUB_STEP_SUMMARY="$work/summary"

failures=0
fail() {
  printf '  %s\n' "$*" >&2
  sed 's/^/    /' "$work/log" >&2
  failures=$((failures + 1))
}
scenario() { echo "- $1"; }

channel_on() {
  git -C "$remote" update-ref refs/heads/main "$newest"
  git -C "$remote" update-ref refs/tags/canary "$1"
  rm -rf "$work/state" "$work/download"
  mkdir -p "$work/state" "$work/download/android-apk"
  echo 1 >"$work/state/live"
  echo canary >"$work/state/live_tag"
  touch "$work/state/"{draft1_tag,draft1_sha,draft2_tag,draft2_sha,calls}
}
retire_release_of() {
  : >"$work/state/live"
  : >"$work/state/live_tag"
  echo "canary-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old-$1" >"$work/state/draft1_tag"
  echo main >"$work/state/draft1_sha"
  git -C "$remote" update-ref -d refs/tags/canary
}
download() {
  local name
  for name in "$@"; do echo "$name" >"$work/download/android-apk/$name"; done
}
run_from() {
  export GITHUB_SHA=$1
  shift
  in_checkout checkout -q "$GITHUB_SHA"
  rm -rf "${work:?}/run"
  mkdir "$work/run"
  : >"$GITHUB_STEP_SUMMARY"
  result=0
  (cd "$checkout" && python3 -I "$scripts/tests/run-publish-job.py" "$workflow" "$work/download" "$work/run" channel=canary "$@") \
    >"$work/log" 2>&1 || result=$?
  [ ! -s "$work/state/unexpected" ] || fail 'the run made calls the fake GitHub does not know'
}

expect_published() {
  [ "$result" = 0 ] || fail 'the run failed'
  [ "$(<"$work/state/live")" = 2 ] || fail 'the channel has no new release'
  [ "$(git -C "$remote" rev-parse refs/tags/canary)" = "$GITHUB_SHA" ] || fail 'the tag is not on the published commit'
}
expect_attached() {
  local name
  for name in "$@"; do
    jq -e --arg name "$name" 'any(.assets[]; .name == $name)' "$work/state/inventory" >/dev/null || fail "$name is not attached"
  done
}
expect_channel_on() {
  [ "$(<"$work/state/live")" = 1 ] || fail 'the channel has another release'
  [ "$(git -C "$remote" rev-parse refs/tags/canary)" = "$1" ] || fail 'the channel tag moved'
}
expect_nothing_changed() {
  if grep -F -e --method -e 'release upload' "$work/state/calls"; then fail 'the run changed releases or tags'; fi
}
expect_ended_for_newer() {
  local notice
  notice="No canary published from $GITHUB_SHA: the canary channel stays on the newer commit $1."
  [ "$result" = 0 ] || fail 'the run failed'
  grep -Fqx "::notice::$notice" "$work/log" || fail 'the log has no notice'
  [ "$(<"$GITHUB_STEP_SUMMARY")" = "$notice" ] || fail "the summary is not the notice: $(<"$GITHUB_STEP_SUMMARY")"
}
expect_missing() {
  [ "$result" != 0 ] || fail 'the run passed'
  [ "$(grep '^::error::Required file missing: ' "$work/log" | sed 's/.*: //')" = "$1" ] || fail "the run did not name exactly: $1"
}

scenario 'a publish without required files attaches whatever was built'
channel_on "$channel_commit"
download app-canary.apk
run_from "$newest" assets-artifact=android-apk
expect_published
expect_attached app-canary.apk

scenario 'a publish without files needs none'
channel_on "$channel_commit"
run_from "$newest"
expect_published

scenario 'a publish with every required file attaches the extra ones too'
channel_on "$channel_commit"
download app-canary-arm64-v8a.apk app-canary-x86_64.apk app-canary-mapping.txt
run_from "$newest" assets-artifact=android-apk required-assets=$'app-canary-arm64-v8a.apk\n\n  app-canary-x86_64.apk\n'
expect_published
expect_attached app-canary-arm64-v8a.apk app-canary-x86_64.apk app-canary-mapping.txt

scenario 'a publish names each missing file and changes nothing'
channel_on "$channel_commit"
download app-canary-arm64-v8a.apk app-canary-x86_64.apk.idsig
run_from "$newest" assets-artifact=android-apk \
  required-assets=$'app-canary-arm64-v8a.apk\napp-canary-x86_64.apk\napp?canary-arm64-v8a.apk'
expect_missing $'app-canary-x86_64.apk\napp?canary-arm64-v8a.apk'
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'required files without a download are all missing'
channel_on "$channel_commit"
run_from "$newest" required-assets=app-canary.apk
expect_missing app-canary.apk
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'a file from the repository counts as a required file under its attached name'
channel_on "$channel_commit"
download app-canary.apk
run_from "$newest" assets-artifact=android-apk repo-files=.env.example required-assets=$'app-canary.apk\nenv.example'
expect_published
expect_attached app-canary.apk env.example

scenario 'an empty download names every required file'
channel_on "$channel_commit"
run_from "$newest" assets-artifact=android-apk required-assets=$'app-canary-arm64-v8a.apk\napp-canary-x86_64.apk'
expect_missing $'app-canary-arm64-v8a.apk\napp-canary-x86_64.apk'
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'a download without its extra notes still names each missing file'
channel_on "$channel_commit"
download app-canary-arm64-v8a.apk
run_from "$newest" assets-artifact=android-apk extra-notes=notes.md \
  required-assets=$'app-canary-arm64-v8a.apk\napp-canary-x86_64.apk'
expect_missing app-canary-x86_64.apk
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'a download without its extra notes is refused although every required file is there'
channel_on "$channel_commit"
download app-canary.apk
run_from "$newest" assets-artifact=android-apk extra-notes=notes.md required-assets=app-canary.apk
[ "$result" != 0 ] || fail 'the run passed'
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'an older commit leaves the channel on the newer one'
channel_on "$channel_commit"
download app-canary.apk
run_from "$older" assets-artifact=android-apk
expect_ended_for_newer "$channel_commit"
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'an older commit with files from the repository leaves the channel on the newer one'
channel_on "$channel_commit"
run_from "$older" repo-files=.env.example
expect_ended_for_newer "$channel_commit"
expect_channel_on "$channel_commit"
expect_nothing_changed

scenario 'an older commit leaves a channel on the newest commit alone'
channel_on "$newest"
run_from "$older"
expect_ended_for_newer "$newest"
expect_channel_on "$newest"
expect_nothing_changed

scenario 'a rerun of an old run ends green with expired files and another stable version'
channel_on "$channel_commit"
run_from "$older" assets-artifact=android-apk required-assets=app-canary.apk built-version=99.0.0+1.abc1234
expect_ended_for_newer "$channel_commit"
expect_nothing_changed

scenario 'the commit of the channel publishes again'
channel_on "$channel_commit"
run_from "$channel_commit"
expect_published

scenario 'an older commit publishes when the default branch was reset behind the channel'
channel_on "$channel_commit"
git -C "$remote" update-ref refs/heads/main "$older"
run_from "$older"
expect_published

scenario 'a rewritten default branch publishes over the old history'
channel_on "$channel_commit"
git -C "$remote" update-ref refs/heads/main "$rewritten"
run_from "$rewritten"
expect_published

scenario 'a channel that lost its release and tag for good takes even an older commit'
channel_on "$channel_commit"
retire_release_of "$channel_commit"
FAKE_GH_LOST_COMMIT="$channel_commit" FAKE_GH_REJECT_RESTORE_TAG=true run_from "$older"
expect_published

scenario 'a channel whose release and tag come back is not moved to an older commit'
channel_on "$channel_commit"
retire_release_of "$channel_commit"
run_from "$older"
expect_ended_for_newer "$channel_commit"
expect_channel_on "$channel_commit"

scenario 'a channel without a release or a tag publishes'
channel_on "$channel_commit"
: >"$work/state/live"
: >"$work/state/live_tag"
git -C "$remote" update-ref -d refs/tags/canary
run_from "$newest"
expect_published

scenario 'a failed comparison fails the run'
channel_on "$channel_commit"
FAKE_GH_FAIL=comparison run_from "$newest"
[ "$result" != 0 ] || fail 'the run passed'
grep -Fq 'newer-on-channel: POST graphql (compare with the canary tag) failed' "$work/log" || fail 'the log does not name the call'
expect_channel_on "$channel_commit"
expect_nothing_changed

[ "$failures" = 0 ]
