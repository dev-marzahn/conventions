#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/steps" "$work/runner" "$work/repo"
export SCRIPTS="$here" RUNNER_TEMP="$work/runner" GITHUB_ENV="$work/env"

python3 -I - "$here/../workflows" "$work/steps" <<'PYTHON'
import sys, yaml
from pathlib import Path

_, workflows, directory = sys.argv
restore_and_read_the_channel = {"previous", "newer"}
job_that_adds_the_files = {"publish-prerelease": "publish", "publish-promotion": "prepare", "release": "prepare"}
for name, job in job_that_adds_the_files.items():
    steps = yaml.safe_load((Path(workflows) / f"{name}.yml").read_text())["jobs"][job]["steps"]
    order = [step.get("name", step.get("uses", "").split("@")[0]) for step in steps]
    add = order.index("Add the repository's files")
    can_publish = [
        i
        for i, step in enumerate(steps)
        if "GH_TOKEN" in step.get("env", {}) and step.get("id") not in restore_and_read_the_channel
    ]
    if not order.index("actions/download-artifact") < add < min(can_publish, default=len(steps)):
        sys.exit(f"FAIL: {name} must add the files after the download and before any step that can publish")
    (Path(directory) / name).write_text(steps[add]["run"])
PYTHON

cd "$work/repo"
git init --quiet --initial-branch=main
git config user.name test
git config user.email test@example.com
git config commit.gpgsign false
mkdir -p 'the docs' other
echo 'published compose' >compose.yml
echo 'published env' >.env.example
echo 'a guide' >'the docs/guide.md'
echo 'another compose' >other/compose.yml
ln -s compose.yml link.yml
git add --all
git commit --quiet -m published
published=$(git rev-parse HEAD)
echo 'later compose' >compose.yml
echo 'later only' >later.yml
git add --all
git commit --quiet -m later
later=$(git rev-parse HEAD)
git checkout --quiet --detach "$published"
mkdir -p .release/workflows
echo script >.release/workflows/script.sh
echo untracked >untracked.yml
echo outside >"$work/outside.yml"

failed=0
start() {
  case=$1
  echo "case: $case"
  : >"$GITHUB_ENV"
  "$here/prepare.sh"
  while IFS= read -r setting; do export "${setting?}"; done <"$GITHUB_ENV"
  export ASSETS_ARTIFACT=''
}
download() {
  local path=$1 content=$2
  export ASSETS_ARTIFACT='build*'
  mkdir -p "$ASSETS_DIR/${path%/*}"
  echo "$content" >"$ASSETS_DIR/$path"
}
attach() {
  status=0
  {
    REPO_FILES=$1 bash --noprofile --norc -eo pipefail "$work/steps/$workflow" &&
      "$here/check-assets.sh"
  } >"$work/log" 2>&1 || status=$?
}
fail() {
  echo "FAIL: $case: $1: exit $status" >&2
  cat "$work/log" >&2
  failed=1
}
attached() {
  local file
  while IFS= read -r -d '' file; do
    [ "${file##*/}" = SHA256SUMS ] || printf '%s: %s\n' "${file##*/}" "$(<"$file")"
  done <"$RUNNER_TEMP/assets.list" | LC_ALL=C sort
}
names_in_checksums() {
  local file
  while IFS= read -r -d '' file; do
    [ "${file##*/}" != SHA256SUMS ] || cut -c 67- "$file"
  done <"$RUNNER_TEMP/assets.list"
}
attaches() {
  [ "$status" -eq 0 ] || { fail 'stops'; return; }
  diff <(printf '%s\n' "$@") <(attached) || fail 'attaches other files'
  diff <(printf '%s\n' "${@%%: *}") <(names_in_checksums) || fail 'lists other files in SHA256SUMS'
}
says() { grep -qxE -- "$1" "$work/log" || fail "does not say: $1"; }
stops_with() {
  [ "$status" -ne 0 ] || fail 'does not stop'
  grep -qxF -- "$1" "$work/log" || fail "does not say: $1"
}
stops_for_different_contents() {
  [ "$status" -ne 0 ] || fail 'does not stop'
  says "Duplicate asset: $1: the contents of $2 differ from those of another file with that name"
}

export GITHUB_SHA=$published
for workflow in publish-prerelease release publish-promotion; do
  start "$workflow attaches the files of the commit it publishes, beside those of the artifact"
  if [ "$workflow" = publish-promotion ]; then
    export COMMIT=$published GITHUB_SHA=$later
  fi
  download build/app.apk built
  attach $'compose.yml\n\n  \n.env.example\nthe docs/guide.md\n'
  attaches 'app.apk: built' 'compose.yml: published compose' 'env.example: published env' 'guide.md: a guide'

  start "$workflow attaches a file once that two artifacts and the commit have with the same content"
  download build-arm64/compose.yml 'published compose'
  download build-x64/compose.yml 'published compose'
  attach compose.yml
  attaches 'compose.yml: published compose'
  says 'Left out build-x64/compose\.yml: another file named compose\.yml has the same content'
  says 'Left out repo-files/[^/]+/compose\.yml: another file named compose\.yml has the same content'
done
workflow=release
export GITHUB_SHA=$published

start 'files are attached without an artifact'
attach compose.yml
attaches 'compose.yml: published compose'

start 'the published commit counts, not a changed working tree'
echo 'changed by a step' >compose.yml
attach compose.yml
attaches 'compose.yml: published compose'
git checkout --quiet -- compose.yml

start 'every path that is no regular file of the commit is named at once'
attach "missing.yml
compose.yml
later.yml
untracked.yml
the docs
the docs/
link.yml
../outside.yml
$work/outside.yml
.release/workflows/script.sh
100%.yml"
stops_with "::error::repo-files takes paths of regular files in $published, from the repository root. These are not: missing.yml, later.yml, untracked.yml, the docs, the docs/, link.yml, ../outside.yml, $work/outside.yml, .release/workflows/script.sh, 100%25.yml"

start 'two listed files with one name and different content stop the publish'
attach $'compose.yml\nother/compose.yml'
stops_for_different_contents 'compose\.yml' 'repo-files/[^/]+/compose\.yml'

start 'a listed file with the name of an artifact file and different content stops the publish'
download build/env.example built
attach .env.example
stops_for_different_contents 'env\.example' 'repo-files/[^/]+/env\.example'

start 'files of one folder with one name on GitHub and the same content are attached once'
download 'build/My App.dmg' built
download build/My.App.dmg built
attach ''
attaches 'My.App.dmg: built'
says 'Left out build/My\.App\.dmg: another file named My\.App\.dmg has the same content'

start 'files of one folder with one name on GitHub and different content stop the publish'
download 'build/My App.dmg' built
download build/My.App.dmg 'built otherwise'
attach ''
stops_for_different_contents 'My\.App\.dmg' 'build/My\.App\.dmg'

start 'extra notes are found when they are the copy that is left out'
download build-arm64/notes.md 'extra notes'
download build-x64/docs/notes.md 'extra notes'
echo 'the notes' >"$NOTES_FILE"
EXTRA_NOTES=docs/notes.md attach ''
attaches 'notes.md: extra notes'
says 'Left out build-x64/docs/notes\.md: another file named notes\.md has the same content'
diff <(printf 'the notes\n\nextra notes\n') "$NOTES_FILE" || fail 'writes other notes'

start 'an artifact pattern without files stops the publish although files are listed'
export ASSETS_ARTIFACT=build
attach compose.yml
stops_with '::error::No files downloaded for assets-artifact'

start 'a listed file does not stand in for extra notes missing from the artifact'
download build/app.apk built
EXTRA_NOTES=compose.yml attach compose.yml
stops_with '::error::extra-notes must name a regular file in the download'

exit "$failed"
