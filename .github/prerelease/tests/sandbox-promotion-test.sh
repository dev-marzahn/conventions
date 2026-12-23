#!/usr/bin/env bash
set -euo pipefail

. "$(dirname "$0")/../sandbox-release.sh"
app=$scripts/tests/sandbox-promotion

require_commit_argument "$@"
create_work_directory

delete_nightly_tag_without_release() {
  local state ref="repos/$sandbox/git/refs/tags/nightly"
  state=$("$scripts/snapshot.sh" "$sandbox" nightly)
  if [[ $state == :?* ]]; then call "DELETE $ref" api --method DELETE "$ref"; fi
}

change_a_workflow_file() {
  local nightly=$checkout/.github/workflows/nightly.yml
  sed 's/^name: Nightly$/name: Nightly build/' "$nightly" >"$work/nightly.yml"
  mv "$work/nightly.yml" "$nightly"
}

install_app() {
  local workflow
  cp -R "$app/." "$checkout/"
  for workflow in nightly promote-image promote-files; do
    sed "s/@TESTED_COMMIT$/@$tested/" "$app/.github/workflows/$workflow.yml" >"$checkout/.github/workflows/$workflow.yml"
  done
  rm -f "$checkout/planted-failure"
}

start_nightly() {
  local commit run_url built
  commit=$(newest_commit) || return
  run_url=$(start_run nightly.yml "$@") || return
  echo "The nightly of ${commit:0:7}: $run_url" >&2
  built=$(query_run "$run_url" headSha .headSha) || return
  [ "$built" = "$commit" ] || die "the nightly runs on $built, not on $commit: $run_url"
  echo "$run_url"
}

has_pushed_its_image() {
  local nightly=$1 status push
  status=$(query_run "$nightly" status .status) || return
  [ "$status" != completed ] || die "the nightly ended before it could be cancelled: $nightly"
  push=$(query_run "$nightly" jobs '.jobs[] | select(.name == "image") | .steps[] | select(.name == "Push the image") | .conclusion') || return
  [ "$push" = success ]
}

cancel_once_image_is_pushed() {
  local nightly=$1
  wait_until "the nightly pushes its image: $nightly" has_pushed_its_image "$nightly"
  call "cancelling $nightly" run cancel "${nightly##*/}" --repo "$sandbox"
  expect_conclusion cancelled "$nightly"
}

start_promotion() {
  local workflow=$1 version=$2 commit=$3 run_url
  run_url=$(start_run "$workflow" -f "version=$version" -f "nightly=$commit") || return
  echo "The promotion of ${commit:0:7} to $version: $run_url" >&2
  echo "$run_url"
}

expect_stopped_in() {
  local job=$1 promotion=$2 failed_jobs
  expect_conclusion failure "$promotion"
  failed_jobs=$(failed_jobs_of "$promotion")
  [ "$failed_jobs" = "$job" ] || die "the promotion should fail in its $job job alone, not in '$failed_jobs': $promotion"
}

failure_message() {
  local promotion=$1 job
  job=$(query_run "$promotion" jobs '.jobs[] | select(.conclusion == "failure") | .databaseId') || return
  call "reading the errors of $promotion" api "repos/$sandbox/check-runs/$job/annotations" \
    --jq '.[] | select(.annotation_level == "failure") | .message'
}

expect_release() {
  local version=$1 commit=$2 promotion=$3 unwanted=$4 tagged release notes wanted
  shift 4
  tagged=$(call "GET the tag v$version" api "repos/$sandbox/commits/refs/tags/v$version" --jq .sha)
  [ "$tagged" = "$commit" ] || die "the tag v$version is on $tagged, not on the nightly's commit $commit: $promotion"
  release=$(call 'GET the latest release' api "$releases/latest")
  jq -e --arg tag "v$version" '.tag_name == $tag and (.draft or .prerelease | not)' <<<"$release" >/dev/null ||
    die "v$version should be the latest release: $promotion"
  notes=$(jq -r .body <<<"$release")
  [[ $(grep '^## ' <<<"$notes") =~ ^'## '\[$version\]' - '[0-9-]+$ ]] ||
    die "the notes of v$version should have one section, headed with the version:"$'\n'"$notes"
  for wanted in "$@"; do
    grep -qiF -- "$wanted" <<<"$notes" || die "the notes of v$version lack '$wanted':"$'\n'"$notes"
  done
  if grep -qiF -- "$unwanted" <<<"$notes"; then die "the notes of v$version list '$unwanted', merged after the nightly"; fi
  echo "Released with its tag on ${commit:0:7}, without '$unwanted': $(jq -r .html_url <<<"$release")"
}

nightly_image_tag() { echo "nightly-${1##*/}"; }

expect_different_images() {
  local first second
  first=$(platform_layers "$(nightly_image_tag "$1")")
  second=$(platform_layers "$(nightly_image_tag "$2")")
  [ "$first" != "$second" ] || die "both nightlies built the same layers, so a promotion cannot show which one it took: $1 and $2"
}

expect_image() {
  local version=$1 nightly=$2 promotion=$3 digest tag tagged nightly_tag nightly_digest nightly_layers release_layers published moved
  digest=$(digest_of "$version")
  [ "$digest" != none ] || die "there is no image tag $version: $promotion"
  for tag in $(version_tags "$version"); do
    tagged=$(digest_of "$tag")
    [ "$tagged" = "$digest" ] || die "the image tag $tag is on $tagged, not on $version's $digest: $promotion"
  done

  nightly_tag=$(nightly_image_tag "$nightly")
  nightly_digest=$(digest_of "$nightly_tag")
  nightly_layers=$(platform_layers "$nightly_tag")
  release_layers=$(platform_layers "$digest")
  [ "$release_layers" = "$nightly_layers" ] ||
    die "the image $version should have the platforms and layers of $nightly_tag"$'\n'"$nightly_layers"$'\n'"but has"$'\n'"$release_layers"
  printf 'Layers of %s (%s):\n%s\nLayers of %s (%s):\n%s\n' \
    "$nightly_tag" "$nightly_digest" "$nightly_layers" "$version" "$digest" "$release_layers"

  call "reading the log of $promotion" run view "${promotion##*/}" --repo "$sandbox" --log >"$work/log"
  grep -Eo "The image reports: conventions-sandbox ${version//./\\.}\$" "$work/log" ||
    die "the image did not report the version $version: $promotion"
  grep -qF "DIGEST: $digest" "$work/log" || die "the image tag $version is on $digest, which the promotion did not build: $promotion"

  published=$(call "GET the release v$version" api "$releases/tags/v$version" --jq .published_at)
  moved=$(query_run "$promotion" jobs '.jobs[] | select(.name == "image-tags") | .startedAt')
  [[ ! $moved < $published ]] || die "the image tags moved at $moved, before the release at $published: $promotion"
  echo "The release was published at $published, the job that moves the image tags started at $moved"
}

expect_files() {
  local version=$1 commit=$2 promotion=$3 file=conventions-sandbox.txt
  call "downloading the files of v$version" release download "v$version" --repo "$sandbox" --pattern "$file" --dir "$work/release"
  call "downloading the files of $promotion" run download "${promotion##*/}" --repo "$sandbox" --name release-files --dir "$work/run"
  cmp "$work/release/$file" "$work/run/$file" || die "the release's $file is not the one the promotion built: $promotion"
  [ "$(<"$work/release/$file")" = "version $version"$'\n'"commit $commit" ] ||
    die "$file is not built for $version from $commit:"$'\n'"$(<"$work/release/$file")"
  echo "$file of v$version, built by this promotion, holds:"
  cat "$work/release/$file"
}

run_printed_command() {
  local version=$1 commit=$2 promotion=$3 command message
  command="gh api repos/$sandbox/git/refs -f ref=refs/tags/v$version -f sha=$commit"
  message=$(failure_message "$promotion")
  grep -qxF -- "$command" <<<"$message" ||
    die "the promotion should print"$'\n'"$command"$'\n'"but says"$'\n'"$message"
  echo "Running the printed command: $command"
  call 'reading the token scopes' api --include user | tr -d '\r' | grep -i '^x-oauth-scopes:'
  bash -c "$command" >/dev/null || die "the printed command did not create the tag v$version"
}

is_on_attempt() {
  [ "$(query_run "$1" attempt .attempt)" = "$2" ]
}

rerun_failed_job() {
  local promotion=$1
  call "rerunning the failed job of $promotion" run rerun "${promotion##*/}" --repo "$sandbox" --failed
  wait_until "the second attempt starts: $promotion" is_on_attempt "$promotion" 2
}

tested=$(find_tested_commit "$1")
echo "Testing the promotion workflows of $source_repository@$tested in $sandbox"

wait_for_unfinished_runs
delete_nightly_tag_without_release
clone_sandbox
major=$(next_major)
image_version=$major.0.0
files_version=$major.1.0
stopped_version=$major.2.0

install_app
merge_change "test: promotion workflows from $tested"
wait_until_installed nightly.yml promote-image.yml promote-files.yml

merge_change "feat: something for the image $image_version"
image_commit=$(newest_commit)
image_nightly=$(start_nightly)
expect_conclusion success "$image_nightly"
cancelled_nightly=$(start_nightly -f hold-after-image=true)
cancel_once_image_is_pushed "$cancelled_nightly"
expect_different_images "$image_nightly" "$cancelled_nightly"
merge_change "feat: merged after the nightly of $image_version"
image_promotion=$(start_promotion promote-image.yml "$image_version" "$image_commit")
expect_conclusion success "$image_promotion"
expect_release "$image_version" "$image_commit" "$image_promotion" \
  "merged after the nightly of $image_version" "something for the image $image_version"
expect_image "$image_version" "$image_nightly" "$image_promotion"

merge_change "feat: something for the files $files_version"
files_commit=$(newest_commit)
files_nightly=$(start_nightly)
expect_conclusion success "$files_nightly"
merge_change "feat: merged after the nightly of $files_version"
files_promotion=$(start_promotion promote-files.yml "$files_version" "$files_commit")
expect_conclusion success "$files_promotion"
expect_release "$files_version" "$files_commit" "$files_promotion" "merged after the nightly of $files_version" \
  "merged after the nightly of $image_version" "something for the files $files_version"
expect_files "$files_version" "$files_commit" "$files_promotion"

touch "$checkout/planted-failure"
merge_change "feat: something broken"
failed_nightly=$(start_nightly)
expect_conclusion failure "$failed_nightly"
before=$(public_state "$stopped_version")
refused_promotion=$(start_promotion promote-image.yml "$stopped_version" "$(newest_commit)")
expect_stopped_in check "$refused_promotion"
failure_message "$refused_promotion" | grep -F 'No nightly passed on' ||
  die "the failed nightly was refused for another reason: $refused_promotion"
expect_nothing_public "$before" "$stopped_version" "$refused_promotion"

rm "$checkout/planted-failure"
merge_change "fix: something broken for $stopped_version"
stopped_commit=$(newest_commit)
stopped_nightly=$(start_nightly)
expect_conclusion success "$stopped_nightly"
change_a_workflow_file
merge_change "ci: a workflow file changed after the nightly of $stopped_version"
before=$(public_state "$stopped_version")
stopped_promotion=$(start_promotion promote-image.yml "$stopped_version" "$stopped_commit")
expect_stopped_in release "$stopped_promotion"
expect_nothing_public "$before" "$stopped_version" "$stopped_promotion"
run_printed_command "$stopped_version" "$stopped_commit" "$stopped_promotion"
rerun_failed_job "$stopped_promotion"
expect_conclusion success "$stopped_promotion"
expect_release "$stopped_version" "$stopped_commit" "$stopped_promotion" "a workflow file changed" "something broken for $stopped_version"
expect_image "$stopped_version" "$stopped_nightly" "$stopped_promotion"

echo "Passed: an image and files were promoted, a failed nightly was refused, and a promotion that GitHub refused the tag was finished: https://github.com/$sandbox/releases"
