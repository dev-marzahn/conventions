#!/usr/bin/env bash
set -euo pipefail

case ${0##*/} in
  gh)
    case $1 in
      api) printf '%s\n' "$remote" ;;
      release) printf '%s\n' "$*" >>"$work/published" ;;
      *) exit 2 ;;
    esac
    exit 0 ;;
  find) /usr/bin/find "$@"; exit 1 ;;
esac

step() {
  python3 -I -c '
import sys, yaml
path, job, key = sys.argv[1:]
with open(path) as workflow:
    steps = yaml.safe_load(workflow)["jobs"][job]["steps"]
body, = [s["run"] for s in steps if key in (s.get("id"), s.get("name"))]
print(body)' ".github/workflows/$1.yml" "$2" "$3"
}

prepare=$(step release prepare 'Create the download directory')
leave_out_checked=$(step release prepare 'Leave out the release that an earlier attempt checked')
release_notes=$(step release prepare 'Write the notes')
check_assets=$(step release prepare 'Check the assets')
pack=$(step release prepare 'Pack the checked release')
publish=$(step release publish 'Publish the GitHub release')
guard=$(step release gate 'Check the tag')
version_guard=$(step release gate 'Check the version')
for workflow in release publish-prerelease; do
  if grep -q 'merge-multiple: true' ".github/workflows/$workflow.yml"; then
    printf '%s merges artifacts before validation\n' "$workflow" >&2
    merged=true
  fi
done
version=$(step prerelease-version version version)
previous=$(step publish-prerelease publish previous)
notes=$(step publish-prerelease publish 'Write the notes')
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export SCRIPTS="$work/.prerelease/workflows/.github/prerelease"
export GITHUB_OUTPUT="$work/output" GITHUB_STEP_SUMMARY="$work/summary"
export RUNNER_TEMP="$work" NOTES_FILE="$work/notes" ASSETS_DIR="$work/assets"
export CHANNEL=nightly GITHUB_SHA=abc1234 GITHUB_REPOSITORY=o/r ASSETS_ARTIFACT=build EXTRA_NOTES=''
mkdir -p "$SCRIPTS" "$ASSETS_DIR"
cp .github/prerelease/*.sh "$SCRIPTS/"
mkdir -p "$work/.release-gating/.github"
cp -R .github/release-gating "$work/.release-gating/.github/"
mkdir "$work/tagged"
cp cliff.toml "$work/tagged/"
cd "$work"
export PATH="$work:$PATH"
ln -s /usr/bin/false gh
ln -sf /usr/bin/false "$SCRIPTS/version.sh"
ln -sf /usr/bin/true "$SCRIPTS/notes.sh"

failed=0
fail() { printf '%s\n' "$1" >&2; failed=1; }
reject() {
  if bash -e -c "$2" >log 2>&1 || [ -s "$GITHUB_OUTPUT" ] || [ -s "$GITHUB_STEP_SUMMARY" ]; then
    cat log >&2
    printf 'Expected failure without output: %s\n' "$1" >&2
    failed=1
  fi
  : >"$GITHUB_OUTPUT"
  : >"$GITHUB_STEP_SUMMARY"
}

reject 'failed version' "$version"
reject 'failed previous tag lookup' "$previous"
reject 'empty download' "$notes"
printf 'outside\n' >outside
ln -s "$work/outside" assets/link
mkdir -p assets/build/docs
printf 'inside\n' >assets/build/docs/extra.md
EXTRA_NOTES=../outside reject 'traversal' "$notes"
EXTRA_NOTES='link' reject 'symlink' "$notes"
EXTRA_NOTES=docs/extra.md bash -e -c "$notes"
grep -qx inside "$GITHUB_STEP_SUMMARY"
: >"$GITHUB_STEP_SUMMARY"
rm assets/link assets/build/docs/extra.md
ln -s /usr/bin/false find
ASSETS_ARTIFACT='' reject 'failed asset scan even when assets optional' "$notes"
[ "${merged:-false}" = false ] || failed=1
rm find
mkdir assets/apk-arm assets/apk-x86
touch assets/apk-{arm,x86}/app.apk
reject 'duplicate prerelease assets' "$notes"
export GITHUB_ENV="$work/env" TAG=100.0.0 REF_TYPE=tag GITHUB_EVENT_NAME=push DELETED=false DEFAULT_BRANCH=main
DELETED=true reject 'deleted tag' "$guard"
GITHUB_EVENT_NAME=workflow_dispatch reject 'not a push' "$guard"
DEFAULT_BRANCH='' reject 'missing default branch' "$guard"
bash -e -c "$guard"
for tag in 0.1.0 v0.1.0 99.9.9; do
  TAG=$tag reject "the tag $tag" "$version_guard"
  grep -qxF "::error::The version must be 100.0.0 or higher, not ${tag#v}: releases are numbered {EPOCH * 100 + MAJOR}.MINOR.PATCH, starting at 100.0.0." log ||
    fail "the tag $tag was refused for another reason: $(<log)"
done
TAG=v100.0 reject 'a tag that is not X.Y.Z' "$version_guard"
for tag in 100.0.0 v100.0.0; do
  TAG=$tag bash -e -c "$version_guard" || fail "the tag $tag was refused"
done
mkdir -p .release/assets runner
export RUNNER_TEMP="$work/runner" ASSETS_DIR="$work/.release/assets"
touch "$GITHUB_ENV"
bash -e -c "$prepare"
touch "$ASSETS_DIR/tracked.apk"
while IFS= read -r setting; do export "${setting?}"; done <"$GITHUB_ENV"
[[ $ASSETS_DIR == "$RUNNER_TEMP/"* ]] || { echo 'download in checkout'; failed=1; }
rm gh
ln -s "$SCRIPTS/test-workflows.sh" gh
export work remote="$GITHUB_SHA"
DRY_RUN=false reject 'checkout file with empty download' "$check_assets"
cp -R assets/apk-* "$ASSETS_DIR/"
DRY_RUN=false reject 'duplicate release assets' "$check_assets"
rm "$ASSETS_DIR/apk-arm/app.apk"
ln -s "$SCRIPTS/test-workflows.sh" find
DRY_RUN=false reject 'partial scan' "$check_assets"
rm find
DRY_RUN=true bash -e -c "$check_assets" | grep -qxF "$ASSETS_DIR/apk-x86/app.apk"
mkdir "$ASSETS_DIR/.checked"
touch "$ASSETS_DIR/.checked/app.apk"
CHECKED_ARTIFACT=.checked bash -e -c "$leave_out_checked"
DRY_RUN=false bash -e -c "$check_assets"
checked_release="$RUNNER_TEMP/checked-release"
pack_release() {
  rm -rf "$checked_release"
  printf 'the notes\n' >"$NOTES_FILE"
  bash -e -c "$pack"
}
pack_release
remote=def5678 reject 'moved tag' "$publish"
[ ! -e published ] || { cat published; failed=1; }
bash -e -c "$publish"
grep -F -- "--notes-file $checked_release/notes.md -- " published
for asset in app.apk SHA256SUMS; do grep -F " $checked_release/assets/$asset" published; done
grep -qx 'the notes' "$checked_release/notes.md"

listed_checksums() { tr '\0' '\n' <"$RUNNER_TEMP/assets.list" | grep '/SHA256SUMS$' || true; }
check_assets_of() {
  case $1 in
    release) DRY_RUN=false bash -e -c "$check_assets" ;;
    prerelease) bash -e -c "$notes" ;;
  esac
}

build_assets() {
  rm -rf "${ASSETS_DIR:?}"/*
  mkdir "$ASSETS_DIR/mac" "$ASSETS_DIR/linux"
  printf 'spaces\n' >"$ASSETS_DIR/mac/My App (arm64).dmg"
  printf 'accent\n' >"$ASSETS_DIR/mac/Café.dmg"
  printf 'end\n' >"$ASSETS_DIR/mac/App (arm64)"
  printf 'hidden\n' >"$ASSETS_DIR/linux/.hidden.txt"
  printf 'no letters\n' >"$ASSETS_DIR/linux/दुनिया"
  printf 'plain\n' >"$ASSETS_DIR/linux/app.deb"
}
mkdir downloaded
printf 'spaces\n' >downloaded/My.App.arm64.dmg
printf 'accent\n' >downloaded/Cafe.dmg
printf 'end\n' >downloaded/App.arm64
printf 'hidden\n' >downloaded/default.hidden.txt
printf 'no letters\n' >downloaded/default
printf 'plain\n' >downloaded/app.deb
stored_names=$'App.arm64\nCafe.dmg\nMy.App.arm64.dmg\napp.deb\ndefault\ndefault.hidden.txt'
for kind in release prerelease; do
  build_assets
  check_assets_of "$kind"
  cp "$(listed_checksums)" downloaded/SHA256SUMS
  (cd downloaded && sha256sum -c SHA256SUMS) || fail "the checksums of a $kind do not match its downloaded files"
  [ "$(cut -c 67- downloaded/SHA256SUMS)" = "$stored_names" ] ||
    fail "the checksums of a $kind do not list its sorted file names: $(<downloaded/SHA256SUMS)"
  uploaded_names=$(tr '\0' '\n' <"$RUNNER_TEMP/assets.list" | grep -v '/SHA256SUMS$' | sed 's|.*/||' | LC_ALL=C sort)
  [ "$uploaded_names" = "$stored_names" ] || fail "a $kind uploads names GitHub changes: $uploaded_names"
done

printf 'notes of the mac build\n' >"$ASSETS_DIR/mac/Read me.md"
EXTRA_NOTES='Read me.md' check_assets_of prerelease
grep -qx 'notes of the mac build' "$NOTES_FILE" || fail 'the notes of a renamed file were not appended'

touch "$ASSETS_DIR/linux/same name.zip" "$ASSETS_DIR/linux/same.name.zip"
: >"$GITHUB_STEP_SUMMARY"
DRY_RUN=false reject 'two files with one name on GitHub' "$check_assets"
rm "$ASSETS_DIR"/linux/same*.zip

printf 'from the caller\n' >"$ASSETS_DIR/linux/SHA256SUMS"
for kind in release prerelease; do
  check_assets_of "$kind"
  [ "$(listed_checksums)" = "$ASSETS_DIR/linux/SHA256SUMS" ] || fail "a $kind replaced the caller's checksums: $(listed_checksums)"
done
grep -qx 'from the caller' "$ASSETS_DIR/linux/SHA256SUMS" || fail "the caller's checksums were changed"

rm -rf "${ASSETS_DIR:?}"/*
for kind in release prerelease; do
  ASSETS_ARTIFACT='' check_assets_of "$kind"
  [ ! -s "$RUNNER_TEMP/assets.list" ] || fail "a $kind without files got: $(listed_checksums)"
done
: >published
pack_release
bash -e -c "$publish"
grep -q -- '/notes\.md --$' published || fail "a release without files attached some: $(<published)"

cd tagged
git init --quiet --initial-branch=main
git config user.name test
git config user.email test@example.com
git config commit.gpgsign false
git config tag.gpgsign false
git add cliff.toml
commit() { git commit --quiet --allow-empty -m "$1"; }
write_release_notes() {
  : >"$GITHUB_STEP_SUMMARY"
  CLIFF_RANGE=--current bash -e -c "$release_notes" || fail "the notes of $1 failed"
}
commit 'feat: first'
git tag 100.0.0
commit 'feat: listed'
commit 'ci: skipped'
git tag 100.1.0
write_release_notes 100.1.0
grep -qx -- '- Listed' "$NOTES_FILE" || fail "the notes do not list the commit: $(<"$NOTES_FILE")"
cmp "$NOTES_FILE" "$GITHUB_STEP_SUMMARY" || fail 'the summary of a release with a listed commit is not its notes'
commit 'ci: also skipped'
git tag 100.2.0
write_release_notes 100.2.0
grep -q '^## 100\.2\.0 (' "$NOTES_FILE" || fail "the notes do not name the version: $(<"$NOTES_FILE")"
! grep -q 'list no commit' "$NOTES_FILE" || fail 'the warning is in the published notes'
warning='> **Warning:** the release notes list no commit. If this release changes something users notice, approve it, then add the change to the notes of the GitHub release.'
cmp <(printf '%s\n\n' "$warning"; cat "$NOTES_FILE") "$GITHUB_STEP_SUMMARY" ||
  fail "the summary of a release without a listed commit has no warning above its notes: $(<"$GITHUB_STEP_SUMMARY")"
exit "$failed"
