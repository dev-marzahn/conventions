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
  export ASSETS_ARTIFACT=build
  mkdir "$ASSETS_DIR/build"
  echo built >"$ASSETS_DIR/build/$1"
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
    printf '%s: %s\n' "${file##*/}" "$(<"$file")"
  done < <(find "$ASSETS_DIR" -type f -print0) | LC_ALL=C sort
}
attaches() {
  [ "$status" -eq 0 ] || { fail 'stops'; return; }
  diff <(printf '%s\n' "$@") <(attached) || fail 'attaches other files'
}
stops_with() {
  [ "$status" -ne 0 ] || fail 'does not stop'
  grep -qxF -- "$1" "$work/log" || fail "does not say: $1"
}

export GITHUB_SHA=$published
for workflow in publish-prerelease release publish-promotion; do
  start "$workflow attaches the files of the commit it publishes, beside those of the artifact"
  if [ "$workflow" = publish-promotion ]; then
    export COMMIT=$published GITHUB_SHA=$later
  fi
  download app.apk
  attach $'compose.yml\n\n  \n.env.example\nthe docs/guide.md\n'
  attaches 'app.apk: built' 'compose.yml: published compose' 'env.example: published env' 'guide.md: a guide'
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

start 'two listed files with one name stop the publish'
attach $'compose.yml\nother/compose.yml'
stops_with 'Duplicate asset: compose.yml'

start 'a listed file with the name of an artifact file stops the publish'
download env.example
attach .env.example
stops_with 'Duplicate asset: env.example'

start 'an artifact pattern without files stops the publish although files are listed'
export ASSETS_ARTIFACT=build
attach compose.yml
stops_with '::error::No files downloaded for assets-artifact'

start 'a listed file does not stand in for extra notes missing from the artifact'
download app.apk
EXTRA_NOTES=compose.yml attach compose.yml
stops_with '::error::extra-notes must name a regular file in the download'

exit "$failed"
