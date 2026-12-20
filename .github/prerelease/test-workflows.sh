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

prepare=$(step release publish 'Create the download directory')
check_assets=$(step release publish 'Check the assets')
publish=$(step release publish 'Publish the GitHub release')
guard=$(step release gate 'Check the tag')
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
cd "$work"
export PATH="$work:$PATH"
ln -s /usr/bin/false gh
ln -sf /usr/bin/false "$SCRIPTS/version.sh"
ln -sf /usr/bin/true "$SCRIPTS/notes.sh"

failed=0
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
DRY_RUN=false bash -e -c "$check_assets"
remote=def5678 reject 'moved tag' "$publish"
[ ! -e published ] || { cat published; failed=1; }
bash -e -c "$publish"
grep -F "$ASSETS_DIR/apk-x86/app.apk" published
exit "$failed"
