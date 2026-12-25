#!/usr/bin/env bash
set -euo pipefail

field() {
  local prefix="$1=" arg
  shift
  for arg in "$@"; do
    if [[ $arg == "$prefix"* ]]; then printf '%s\n' "${arg#"$prefix"}"; fi
  done
}
http_error() {
  printf '{"message":"%s"}' "$1"
  printf 'gh: %s (HTTP %s)\n' "$1" "$2" >&2
  exit 1
}
break_if_down() { [ "${down:-}" != "$1" ] || http_error "simulated $1 failure" 500; }
origin() { git -C "$work/origin" "$@"; }
add_release() {
  local state=${2:-'{}'}
  jq --arg tag "$1" --argjson state "$state" '. + [{tag_name: $tag, draft: false, prerelease: false} + $state]' \
    "$work/releases.json" >"$work/releases.new"
  mv "$work/releases.new" "$work/releases.json"
}
workflow_files() {
  origin ls-tree "$1:.github/workflows" | jq -Rn --arg oid "$1" '
    [inputs | split("\t") | {name: .[1], oid: (.[0] | split(" ")[2])}] |
    {oid: $oid, file: {oid: (map(.oid) | join("-")), object: {entries: .}}}'
}

if [[ ${0##*/} == gh ]]; then
  case "$*" in
    'api --paginate --slurp repos/o/r/releases?per_page=100')
      break_if_down releases
      jq '[[], .]' "$work/releases.json" ;;
    'api --include repos/o/r/git/ref/tags/'*)
      break_if_down tag-lookup
      if origin rev-parse --verify --quiet "refs/tags/${3##*/}" >/dev/null; then
        printf 'HTTP/2.0 200 OK\r\n\r\n{}'
      else
        printf 'HTTP/2.0 404 Not Found\r\n\r\n{}'
        exit 1
      fi ;;
    'api repos/o/r/commits/refs/tags/'*' --jq .sha')
      origin rev-parse "refs/tags/${2##*/}^{commit}" ;;
    'api graphql '*)
      commit=$(field commit "$@")
      newer=$(field newer "$@")
      if [ -n "$newer" ]; then
        jq -n --argjson commit "$(workflow_files "$commit")" --argjson newer "$(workflow_files "$newer")" \
          '{data: {repository: {commit: $commit, newer: $newer}}}'
      else
        jq -n --argjson built "$(workflow_files "$commit")" --argjson newest "$(workflow_files "$(origin rev-parse main)")" \
          '{data: {repository: {built: $built, defaultBranchRef: {target: $newest}}}}'
      fi ;;
    'api --method POST repos/o/r/git/refs '* | 'api repos/o/r/git/refs '*)
      sha=$(field sha "$@")
      echo "$*" >>"$work/tag-calls"
      break_if_down tag
      [ "${token:-allowed}" = allowed ] || http_error 'Resource not accessible by integration' 403
      if [ "$2" = --method ] &&
        [ -n "$(origin diff --name-only --no-renames --diff-filter=MD "$sha" main -- .github/workflows)" ]; then
        http_error 'Resource not accessible by integration' 403
      fi
      origin update-ref "$(field ref "$@")" "$sha" '' ;;
    'release create '*)
      echo "$*" >>"$work/release-calls"
      break_if_down release
      [[ " $* " == *' --verify-tag '* && " $* " != *' --target'* ]] || exit 2
      origin rev-parse --verify --quiet "refs/tags/$3" >/dev/null || exit 2
      tag=$3
      while [ "$1" != -- ]; do
        if [ "$1" = --notes-file ]; then cp "$2" "$work/released-notes"; fi
        shift
      done
      shift
      for asset in "$@"; do
        [ -f "$asset" ] || { echo "no such file: $asset" >&2; exit 1; }
        digest=$(sha256sum <"$asset")
        printf '%s  %s\n' "${digest%% *}" "${asset##*/}" >>"$work/released"
      done
      add_release "$tag" ;;
    *)
      echo "unexpected gh: $*" >&2
      exit 2 ;;
  esac
  exit 0
fi

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/bin" "$work/steps" "$work/runner" "$work/artifacts" "$work/origin/.github/workflows"
ln -s "$here/test-publish-promotion.sh" "$work/bin/gh"
export work PATH="$work/bin:$PATH" GITHUB_REPOSITORY=o/r RUNNER_TEMP="$work/runner" SCRIPTS="$here"
export GITHUB_ENV="$work/env" GITHUB_OUTPUT="$work/output" GITHUB_STEP_SUMMARY="$work/summary"

python3 -I - "$here/../workflows/publish-promotion.yml" "$work/steps" <<'PYTHON'
import sys, yaml
from pathlib import Path

_, workflow, directory = sys.argv
guards = {
    None: "true",
    "inputs.assets-artifact != ''": '[ -n "$ASSETS_ARTIFACT" ]',
    "inputs.repo-files != ''": '[ -n "${REPO_FILES:-}" ]',
    "${{ !inputs.dry-run }}": '[ "${dry_run:-false}" = false ]',
    "steps.checksums.outputs.any == 'true'": 'grep -qx any=true "$GITHUB_OUTPUT"',
}
fake_actions = {
    "actions/checkout": "true",
    "actions/upload-artifact": '''
        rm -rf "$work/checked"
        cp -R "$RUNNER_TEMP/checked-release" "$work/checked"
        find "$work/checked" -type d -empty -delete
    ''',
    "actions/attest": '''
        [ "${down:-}" != attest ] || { echo 'simulated attest failure' >&2; exit 1; }
        [ -s "$SUBJECT_CHECKSUMS" ] || { echo 'nothing to attest' >&2; exit 1; }
        cp "$SUBJECT_CHECKSUMS" "$work/attested"
    ''',
}


def script_of(step):
    if "run" in step:
        return step["run"]
    action = step["uses"].split("@")[0]
    if action == "actions/download-artifact":
        if step["with"].get("artifact-ids") == "${{ needs.prepare.outputs.artifact-id }}":
            return 'cp -R "$work/checked" "$RUNNER_TEMP/checked-release"'
        return 'cp -R "$work/artifacts/." "$ASSETS_DIR/"'
    inputs = "".join(
        f'{name.upper().replace("-", "_")}="{value.replace("${{ runner.temp }}", "$RUNNER_TEMP")}"\n'
        for name, value in step["with"].items()
        if name.startswith("subject-")
    )
    return inputs + fake_actions[action]


jobs = yaml.safe_load(Path(workflow).read_text())["jobs"]
(Path(directory) / "checked-artifact").write_text(jobs["prepare"]["env"]["CHECKED_ARTIFACT"])
for name in ("prepare", "publish"):
    job_directory = Path(directory) / name
    job_directory.mkdir()
    for index, step in enumerate(jobs[name]["steps"]):
        writes = "GH_TOKEN" in step.get("env", {}) or step.get("uses", "").startswith("actions/attest@")
        if writes and name != "publish":
            sys.exit(f"FAIL: only the publish job may write to GitHub: {step}")
        (job_directory / f"{index:02}.sh").write_text(f"{guards[step.get('if')]} || exit 0\n{script_of(step)}")
PYTHON
CHECKED_ARTIFACT=$(<"$work/steps/checked-artifact")
export CHECKED_ARTIFACT

cd "$work/origin"
git init --quiet --initial-branch=main
git config user.name test
git config user.email test@example.com
git config commit.gpgsign false
git config tag.gpgsign false
commit() {
  git add --all
  git commit --quiet --allow-empty -m "$1"
  git rev-parse HEAD
}
sed 's/^tag_pattern = .*/tag_pattern = "^v[0-9]+[.][0-9]+[.][0-9]+$"/' "$here/../../cliff.toml" >cliff.toml
for workflow in check release nightly; do echo "name: $workflow" >".github/workflows/$workflow.yml"; done
commit 'feat: long released' >/dev/null
released=$(commit 'feat: last released')
git tag v1.9.0
before_workflow_change=$(commit 'feat: before the workflow change')
echo 'name: changed' >.github/workflows/check.yml
git rm --quiet .github/workflows/release.yml
workflow_change=$(commit 'ci: change the workflows')
nightly=$(commit 'fix: in the nightly')
echo 'name: added' >.github/workflows/added.yml
newest=$(commit 'feat: after the nightly')
cd "$work"
export GITHUB_SHA=$newest

failed=0
fail() {
  echo "FAIL: $case: $1: exit $status" >&2
  cat "$work/log" >&2
  failed=1
}
expect() {
  local what=$1
  shift
  "$@" || fail "$what"
}

start() {
  case=$1
  echo "case: $case"
  origin for-each-ref --format='delete %(refname)' refs/tags | origin update-ref --stdin
  origin tag v1.9.0 "$released"
  echo '[]' >"$work/releases.json"
  add_release v1.9.0
  add_release nightly '{"prerelease": true}'
  rm -rf "$work/artifacts"
  mkdir "$work/artifacts"
  : >"$work/release-calls"
  : >"$work/tag-calls"
  : >"$work/released"
  : >"$work/released-notes"
  : >"$work/attested"
}

run_step() { bash --noprofile --norc -eo pipefail "$1" >>"$work/log" 2>&1; }

run_job() {
  local step setting
  job=$1
  status=0
  : >"$work/log"
  : >"$GITHUB_ENV"
  : >"$GITHUB_OUTPUT"
  unset ASSETS_DIR NOTES_FILE
  find "$RUNNER_TEMP" -mindepth 1 -maxdepth 1 ! -name 'git-cliff-*' -exec rm -rf {} +
  for step in "$work/steps/$job"/*.sh; do
    run_step "$step" || { status=$?; break; }
    while IFS= read -r setting; do export "${setting?}"; done <"$GITHUB_ENV"
    : >"$GITHUB_ENV"
  done
}

prepare() {
  : >"$GITHUB_STEP_SUMMARY"
  rm -rf "$work/checkout" "$work/checked"
  git clone --quiet "$work/origin" "$work/checkout"
  cd "$work/checkout"
  git checkout --quiet --detach "$1"
  export COMMIT=$1 VERSION=$2 ASSETS_ARTIFACT=${3:-}
  run_job prepare
  cd "$work"
}

promote() {
  prepare "$@"
  if [ "$status" -eq 0 ] && [ "${dry_run:-false}" = false ]; then run_job publish; fi
}

no_tag() { ! origin rev-parse --verify --quiet "refs/tags/$1" >/dev/null; }
tag_is_on() { [ "$(origin rev-parse "refs/tags/$1^{commit}")" = "$2" ]; }
shown_log() { awk '{ gsub(/%0A/, "\n"); print }' "$work/log"; }
says() { shown_log | grep -F -- "$1" >/dev/null; }
never_says() { ! says "$1"; }
notes_have() { grep -qF -- "$1" "$GITHUB_STEP_SUMMARY"; }
notes_lack() { ! notes_have "$1"; }
created() { grep -qF -- "$1" "$work/release-calls"; }
not_created() { [ ! -s "$work/release-calls" ]; }
no_tag_call() { [ ! -s "$work/tag-calls" ]; }
released_file() { grep -qF -- "$(sha256sum <"$1" | cut -d ' ' -f 1)" "$work/released"; }
attested_all_released() { [ -s "$work/released" ] && cmp "$work/attested" "$work/released"; }
attested_nothing() { [ ! -s "$work/attested" ]; }
passed() { [ "$status" -eq 0 ]; }
stopped() { [ "$status" -ne 0 ]; }
publishes_release() {
  expect 'passes' passed
  expect 'the tag is on the commit' tag_is_on "v$2" "$1"
  expect 'the release has the tag and the version as its title' created "release create v$2 --repo o/r --verify-tag --latest=${3:-true} --title $2 "
}
publishes() {
  publishes_release "$@"
  expect 'the release has the notes of the summary' cmp "$work/released-notes" "$GITHUB_STEP_SUMMARY"
}
warning='> **Warning:** the release notes list no commit. If this release changes something users notice, approve it, then add the change to the notes of the GitHub release.'
released_notes_lack_the_warning() { ! grep -qF 'list no commit' "$work/released-notes"; }
publishes_after_a_warning() {
  publishes_release "$@"
  expect 'the summary has the warning above the notes of the release' \
    cmp <(printf '%s\n\n' "$warning"; cat "$work/released-notes") "$GITHUB_STEP_SUMMARY"
  expect 'the release has no warning' released_notes_lack_the_warning
}
publishes_nothing() {
  expect 'stops' stopped
  expect 'creates no release' not_created
}
is_refused_before_the_review() {
  publishes_nothing
  expect 'stops before the review' [ "$job" = prepare ]
}

start 'the tag is on the given commit, not on the one the run started from'
promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0
expect 'names the version' notes_have '## v1.10.0 ('
expect 'has the commits since the last release' notes_have 'Before the workflow change'
expect 'has the promoted commit' notes_have 'Fix: In the nightly'
expect 'leaves out later commits' notes_lack 'After the nightly'
expect 'leaves out released commits' notes_lack 'released'
expect 'attaches nothing' created 'notes.md --'
expect 'attests nothing' attested_nothing

start 'notes that list no commit bring a warning in the summary, not in the release'
origin tag v1.9.5 "$before_workflow_change"
promote "$workflow_change" 1.10.0
publishes_after_a_warning "$workflow_change" 1.10.0
expect 'names the version' notes_have '## v1.10.0 ('

mkdir "$work/layouts"
cat >"$work/layouts/star bullets, a footer and no heading.toml" <<'TOML'
[changelog]
body = """
{% for commit in commits %}
* {{ commit.message }}\
{% endfor %}
"""
footer = "* Installation: see the README"
[git]
commit_parsers = [{ message = "^ci", skip = true }, { message = ".*", group = "Changes" }]
TOML
cat >"$work/layouts/a template that leaves out a type and names the newest commit.toml" <<'TOML'
[changelog]
body = """
{% set newest = commits | last %}Built from {{ newest.id }}
{% for commit in commits %}
{% if commit.raw_message is starting_with("ci:") %}{% continue %}{% endif %}
- {{ commit.message | truncate(length=14) }}
{% endfor %}
"""
[git]
commit_parsers = [{ message = ".*", group = "Changes" }]
TOML
cat >"$work/layouts/a template that leaves out a group and counts the commits.toml" <<'TOML'
[changelog]
body = """
{% set groups = commits | group_by(attribute="group") -%}
{{ commits | length }} commits
{% if not groups.Changes %}- No new features or fixes.{% endif %}
{% for group, commits in groups %}
{% if group == "Unlisted" %}{% continue %}{% endif %}
**{{ group }}**
{% for commit in commits %}
- {{ commit.message }}
{% endfor %}
{% endfor %}
"""
trim = false
[git]
commit_parsers = [{ message = "^ci", group = "Unlisted" }, { message = ".*", group = "Changes" }]
TOML
for layout in "$work/layouts"/*.toml; do
  name=$(basename "$layout" .toml)

  start "the warning with $name"
  origin tag v1.9.5 "$before_workflow_change"
  GIT_CLIFF_CONFIG=$layout promote "$workflow_change" 1.10.0
  publishes_after_a_warning "$workflow_change" 1.10.0

  start "no warning when one of the commits is listed with $name"
  origin tag v1.9.5 "$before_workflow_change"
  GIT_CLIFF_CONFIG=$layout promote "$nightly" 1.10.0
  publishes "$nightly" 1.10.0
  expect 'lists the commit' notes_have 'in the nightly'
  expect 'leaves out the skipped commit' notes_lack 'change the workflows'
done

start 'a check for listed commits that fails neither warns nor stops the promotion'
cat >"$work/ascii-only.toml" <<'TOML'
[changelog]
body = """
{% for commit in commits %}
{% if commit.message is not matching("^[ -~]*$") %}{{ throw(message="not ASCII") }}{% endif %}
- {{ commit.message }}
{% endfor %}
"""
[git]
commit_parsers = [{ message = ".*", group = "Changes" }]
TOML
GIT_CLIFF_CONFIG=$work/ascii-only.toml prepare "$nightly" 1.10.0
expect 'the check failed' says 'not ASCII'
run_job publish
publishes "$nightly" 1.10.0
expect 'lists the commit' notes_have 'in the nightly'

start 'a version below the highest stable release is not the latest'
add_release v1.20.0
promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0 false

start 'higher prereleases and drafts do not count for the latest'
add_release v2.0.0 '{"prerelease": true}'
add_release v3.0.0 '{"draft": true}'
promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0 true

build_two_files() {
  mkdir -p "$work/artifacts/apk" "$work/artifacts/desktop"
  echo apk >"$work/artifacts/apk/app.apk"
  echo zip >"$work/artifacts/desktop/the app, [arm64].zip"
}
publishes_two_attested_files() {
  publishes "$nightly" 1.10.0
  expect 'the first file' released_file "$work/artifacts/apk/app.apk"
  expect 'the second file' released_file "$work/artifacts/desktop/the app, [arm64].zip"
  expect 'the attestation has each attached file under its name' attested_all_released
}

start 'every file is attached and attested'
build_two_files
promote "$nightly" 1.10.0 'build-*'
publishes_two_attested_files
expect 'the second file has the name GitHub keeps' created /the.app.arm64.zip
expect 'their checksums' created /SHA256SUMS

start 'files of the commit are attached and attested without an artifact'
REPO_FILES=.github/workflows/check.yml promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0
expect 'the file' released_file "$work/checkout/.github/workflows/check.yml"
expect 'the attestation has it' attested_all_released
expect 'their checksums' created /SHA256SUMS
expect 'the checksums list the file' grep -qF '  check.yml' "$work/checked/assets/SHA256SUMS"

start 'a blank list of files attaches and attests nothing'
REPO_FILES=$'\n' promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0
expect 'attaches nothing' created 'notes.md --'
expect 'attests nothing' attested_nothing

start 'a failed attestation publishes nothing, and a second run finishes the promotion'
build_two_files
down=attest promote "$nightly" 1.10.0 'build-*'
publishes_nothing
expect 'no tag' no_tag_call
expect 'shows the error' says 'simulated attest failure'
run_job publish
publishes_two_attested_files

start 'a rerun of all jobs leaves out what an earlier attempt checked, whatever the artifact pattern'
build_two_files
down=release promote "$nightly" 1.10.0 '!images'
cp -R "$work/checked" "$work/artifacts/$CHECKED_ARTIFACT"
promote "$nightly" 1.10.0 '!images'
publishes_two_attested_files

start 'an artifact pattern without files is refused before the review'
promote "$nightly" 1.10.0 'build-*'
is_refused_before_the_review
expect 'says why' says 'No files downloaded for assets-artifact'

start 'a listed file that the commit does not have is refused before the review'
REPO_FILES=missing.yml promote "$nightly" 1.10.0
is_refused_before_the_review
expect 'says why' says 'These are not: missing.yml'

start 'two files with one name and different content are refused before the review'
mkdir -p "$work/artifacts/arm" "$work/artifacts/x86"
echo arm >"$work/artifacts/arm/app.apk"
echo x86 >"$work/artifacts/x86/app.apk"
promote "$nightly" 1.10.0 'build-*'
is_refused_before_the_review
expect 'says why' says 'Duplicate asset: app.apk: the contents of x86/app.apk differ from those of another file with that name'

start 'a file that two artifacts have with the same content is attached and attested once'
mkdir -p "$work/artifacts/arm" "$work/artifacts/x86"
echo source | tee "$work/artifacts/arm/source.zip" >"$work/artifacts/x86/source.zip"
prepare "$nightly" 1.10.0 'build-*'
expect 'names the file left out' says 'Left out x86/source.zip: another file named source.zip has the same content'
run_job publish
publishes "$nightly" 1.10.0
expect 'attaches the file and its checksums' [ "$(cut -c 67- "$work/released")" = $'SHA256SUMS\nsource.zip' ]
expect 'the attestation has each attached file' attested_all_released

start 'a second run finishes a release that stopped after the tag'
down=release promote "$nightly" 1.10.0
expect 'the first run stops' stopped
expect 'the tag is there' tag_is_on v1.10.0 "$nightly"
expect 'shows the error' says 'simulated release failure (HTTP 500)'
expect 'says to finish the release' says 'Re-run the failed job to finish the release.'
expect 'says what to do before another version' says 'Before you promote another version instead, delete the tag v1.10.0'
: >"$work/release-calls"
promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0
expect 'the notes still start at the last release' notes_have 'Before the workflow change'
expect 'the notes still end at the commit' notes_lack 'After the nightly'

start 'an annotated tag on the commit counts as the tag'
git -C "$work/origin" tag -a -m annotated v1.10.0 "$nightly"
promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0
expect 'creates no second tag' no_tag_call

start 'a tag put on another commit during the review is never moved'
prepare "$nightly" 1.10.0
expect 'passes the checks before the review' passed
git -C "$work/origin" tag v1.10.0 "$newest"
run_job publish
publishes_nothing
expect 'the tag stays' tag_is_on v1.10.0 "$newest"
expect 'names both commits' says "The tag v1.10.0 is on $newest, not on $nightly. A tag is never moved: choose a higher version."

start 'a tag refused for changed workflow files is made by hand, then a rerun of the failed job finishes'
promote "$before_workflow_change" 1.10.0
publishes_nothing
expect 'no tag' no_tag v1.10.0
expect 'names the modified file' says .github/workflows/check.yml
expect 'names the removed file' says .github/workflows/release.yml
expect 'leaves out the kept file' never_says .github/workflows/nightly.yml
expect 'leaves out the added file' never_says .github/workflows/added.yml
expect 'warns of the tag-push workflow' says 'A tag made by hand starts the workflow that runs on a tag push, if the tagged commit still has one.'
expect 'expects a red version check' says 'may end red in its version check'
expect 'says to cancel a run that gets further' says 'If it gets further, cancel it: this job publishes the release.'
command=$(shown_log | grep '^gh api ')
expect 'gives one command' [ "$(wc -l <<<"$command")" -eq 1 ]
bash -c "$command"
run_job publish
publishes "$before_workflow_change" 1.10.0

start 'a run without the permission shows the error of GitHub and blames no workflow file'
token=read-only promote "$nightly" 1.10.0
publishes_nothing
expect 'no tag' no_tag v1.10.0
expect 'shows the error' says 'Resource not accessible by integration (HTTP 403)'
expect 'gives no command' never_says 'gh api repos'

start 'a server error on a commit with changed workflow files blames no workflow file'
down=tag promote "$before_workflow_change" 1.10.0
publishes_nothing
expect 'no tag' no_tag v1.10.0
expect 'shows the error' says 'simulated tag failure (HTTP 500)'
expect 'gives no command' never_says 'gh api repos'

for lookup in releases tag-lookup; do
  start "a failed lookup ($lookup) stops before the tag"
  down=$lookup promote "$nightly" 1.10.0
  publishes_nothing
  expect 'no tag' no_tag_call
done

start 'a version released during the review is refused and its release stays'
prepare "$nightly" 1.10.0
expect 'passes the checks before the review' passed
git -C "$work/origin" tag v1.10.0 "$nightly"
add_release v1.10.0
cp "$work/releases.json" "$work/releases.before"
run_job publish
publishes_nothing
expect 'says why' says 'v1.10.0 is already released, and that release stays as it is'
expect 'the release stays' cmp -s "$work/releases.json" "$work/releases.before"

start 'a dry run writes the notes and creates nothing'
build_two_files
dry_run=true promote "$nightly" 1.10.0 'build-*'
expect 'passes' passed
expect 'attests nothing' attested_nothing
expect 'writes the notes' notes_have 'Fix: In the nightly'
expect 'no tag' no_tag_call
expect 'no release' not_created

start 'inputs that are no full SHA and no X.Y.Z are refused before the review'
for inputs in "${nightly:0:9} 1.10.0" "main 1.10.0" "$nightly v1.10.0" "$nightly 1.10" "$nightly 1.10.0-rc.1"; do
  promote "${inputs% *}" "${inputs#* }"
  is_refused_before_the_review
done

start 'a first release has every commit up to the promoted one'
origin tag -d v1.9.0 >/dev/null
promote "$nightly" 1.10.0
publishes "$nightly" 1.10.0
expect 'has the first commit' notes_have 'Long released'
expect 'leaves out later commits' notes_lack 'After the nightly'

exit "$failed"
