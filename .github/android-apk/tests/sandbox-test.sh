#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
. "$here/../../prerelease/sandbox.sh"
. "$here/sample/read-apk.sh"
app=$here/sandbox
signing_environment=signing
signing_marker=signed-in-environment-$signing_environment

require_commit_argument "$@"
create_work_directory

install_app() {
  local workflow
  cp -R "$app/." "$checkout/"
  for workflow in android-canary android-nightly android-release; do
    sed "s/@TESTED_COMMIT$/@$tested/" "$app/.github/workflows/$workflow.yml" >"$checkout/.github/workflows/$workflow.yml"
  done
  cp "$scripts/tests/sandbox-promotion/cliff.toml" "$checkout/cliff.toml"
  echo "$tested" >"$checkout/android/conventions-commit"
}

open_to_main_without_review() {
  local environment=repos/$sandbox/environments/$1 policies
  call "PUT $environment" api --method PUT "$environment" --silent -F reviewers=null \
    -F 'deployment_branch_policy[protected_branches]=false' -F 'deployment_branch_policy[custom_branch_policies]=true'
  policies=$(call "GET the branches of $environment" api "$environment/deployment-branch-policies" --jq '.branch_policies[].name')
  if [ "$policies" = main ]; then return; fi
  [ -z "$policies" ] || die "the environment $1 should be open to main alone, not to: $policies"
  call "allowing main to deploy to $1" api --method POST "$environment/deployment-branch-policies" --silent \
    -f name=main -f type=branch
}

delete_secrets_of() {
  local environment=$1 names name
  names=$(call "listing the secrets of $environment" secret list --repo "$sandbox" --env "$environment" --json name --jq '.[].name')
  for name in $names; do
    call "deleting $name in $environment" secret delete "$name" --repo "$sandbox" --env "$environment"
  done
}

create_key() {
  keystore=$work/throwaway.keystore
  key_alias=throwaway
  key_password=$(openssl rand -hex 16)
  keytool -genkeypair -keystore "$keystore" -storepass "$key_password" -alias "$key_alias" \
    -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Conventions sandbox'
  certificate=$(keytool -exportcert -keystore "$keystore" -storepass "$key_password" -alias "$key_alias" |
    shasum -a 256 | cut -d ' ' -f 1)
}

set_signing_secret() {
  local name=$1
  call "setting $name in $signing_environment" secret set "$name" --repo "$sandbox" --env "$signing_environment"
}

store_key() {
  base64 <"$keystore" | set_signing_secret ANDROID_KEYSTORE_BASE64
  printf '%s' "$key_password" | set_signing_secret ANDROID_KEYSTORE_PASSWORD
  printf '%s' "$key_alias" | set_signing_secret ANDROID_KEY_ALIAS
  printf '%s' "$key_password" | set_signing_secret ANDROID_KEY_PASSWORD
  printf '%s' "$signing_marker" | set_signing_secret SIGNING_ENVIRONMENT
}

start_on_newest() {
  local workflow=$1 commit run_url built
  shift
  commit=$(newest_commit) || return
  run_url=$(start_run "$workflow" "$@") || return
  echo "$workflow on ${commit:0:7}: $run_url" >&2
  built=$(query_run "$run_url" headSha .headSha) || return
  [ "$built" = "$commit" ] || die "the run is on $built, not on $commit: $run_url"
  echo "$run_url"
}

is_on_attempt() {
  [ "$(query_run "$1" attempt .attempt)" = "$2" ]
}

start_again() {
  local run_url=$1
  call "starting $run_url again" run rerun "${run_url##*/}" --repo "$sandbox"
  wait_until "the second attempt starts: $run_url" is_on_attempt "$run_url" 2
}

canary_release() { "$scripts/snapshot.sh" "$sandbox" canary; }

expect_canary_unchanged() {
  local before=$1 run_url=$2 after
  after=$(canary_release)
  [ "$after" = "$before" ] || die "the canary channel moved from '$before' to '$after': $run_url"
}

expect_publish_skipped() {
  local run_url=$1 publish
  publish=$(query_run "$run_url" jobs '.jobs[] | select(.name | startswith("publish")) | .conclusion')
  [ "$publish" = skipped ] || die "the publish job should be skipped, but ended in '$publish': $run_url"
}

expect_older_commit_notice() {
  local run_url=$1 older=$2 newer=$3
  call "reading the log of $run_url" run view "${run_url##*/}" --repo "$sandbox" --log >"$work/log"
  grep -qF "No canary published from $older: the canary channel stays on the newer commit $newer." "$work/log" ||
    die "the run does not say that the channel stays on $newer: $run_url"
}

prerelease_version() { (cd "$checkout" && "$scripts/version.sh" "$1"); }

apk_of() { echo "$work/files/$1/conventions-sandbox-${1#v}.apk"; }

version_code_for() {
  local major minor patch
  IFS=. read -r major minor patch <<<"${1%%+*}"
  echo $((major * 1000000 + (minor + 1) * 10000 + patch * 100))
}

expect_release() {
  local tag=$1 version=$2 commit=$3 apk tagged
  shift 3
  tagged=$(call "GET the tag $tag" api "repos/$sandbox/commits/refs/tags/$tag" --jq .sha)
  [ "$tagged" = "$commit" ] || die "the tag $tag is on $tagged, not on $commit"
  call "GET the release $tag" api "$releases/tags/$tag" --jq '"\(.name): \(.html_url)"'

  apk=$(apk_of "$tag")
  call "downloading the files of $tag" release download "$tag" --clobber --repo "$sandbox" --dir "$(dirname "$apk")"
  CERTIFICATE_SHA256=$certificate VERSION=$version METADATA=$commit$'\n'$signing_marker \
    "$here/sample/check.sh" "$(dirname "$apk")" "$(basename "$apk")=$(version_code_for "$version")" SHA256SUMS "$@"
  echo "Built from $commit, signed in the environment $signing_environment with the certificate $certificate"
  ls "$(dirname "$apk")"
}

expect_installs_over() {
  local newer=$1 older=$2 newer_version older_version
  newer_version=$(version_of "$(apk_of "$newer")")
  older_version=$(version_of "$(apk_of "$older")")
  [ "${newer_version% *}" -gt "${older_version% *}" ] ||
    die "$newer has the versionCode ${newer_version% *}, not above ${older_version% *} of $older"
  echo "$newer (${newer_version% *}) installs over $older (${older_version% *}): both have the certificate $certificate"
}

expect_signed_in_signing_environment() {
  local run_url jobs=$work/jobs.json deployments=$work/deployments.json misplaced
  call 'listing the deployments' api graphql -f query="{
    repository(owner: \"${sandbox%/*}\", name: \"${sandbox#*/}\") {
      deployments(first: 100, orderBy: {field: CREATED_AT, direction: DESC}) {
        nodes { environment latestStatus { logUrl } }
      }
    }
  }" >"$deployments"
  for run_url in "$@"; do
    call "listing the jobs of $run_url" \
      api "repos/$sandbox/actions/runs/${run_url##*/}/jobs?filter=all&per_page=100" >"$jobs"
    misplaced=$("$here/misplaced-jobs.sh" "$signing_environment" "$jobs" "$deployments")
    [ -z "$misplaced" ] ||
      die "every APK should be built in $signing_environment, and nothing in canary: $run_url"$'\n'"$misplaced"
    echo "Built its APK in $signing_environment and nothing in canary: $run_url"
  done
}

tested=$(find_tested_commit "$1")
echo "Testing the Android workflows of $source_repository@$tested in $sandbox"

wait_for_unfinished_runs
clone_sandbox
major=$(next_major)
version=$major.0.0

for environment in canary release "$signing_environment"; do
  open_to_main_without_review "$environment"
  delete_secrets_of "$environment"
done
install_app
merge_change "test: Android workflows from $tested"
wait_until_installed android-canary.yml android-nightly.yml android-release.yml

before=$(canary_release)
unsigned_canary=$(start_on_newest android-canary.yml)
expect_conclusion success "$unsigned_canary"
expect_publish_skipped "$unsigned_canary"
expect_canary_unchanged "$before" "$unsigned_canary"
echo 'The canary without signing secrets ended green and published nothing'

create_key
store_key

merge_change "feat: something for the older canary"
older_commit=$(newest_commit)
older_canary=$(start_on_newest android-canary.yml)
expect_conclusion success "$older_canary"
older_version=$(prerelease_version "$older_commit")
expect_release canary "$older_version" "$older_commit"

merge_change "feat: something for the Android release $version"
newer_commit=$(newest_commit)
newer_canary=$(start_on_newest android-canary.yml)
nightly=$(start_on_newest android-nightly.yml)
expect_conclusion success "$newer_canary"
expect_conclusion success "$nightly"
newer_version=$(prerelease_version "$newer_commit")
expect_release canary "$newer_version" "$newer_commit"
expect_release nightly "$newer_version" "$newer_commit" conventions-sandbox-nightly-linux-x64.txt

merge_change "feat: merged after the nightly of $version"
before=$(canary_release)
start_again "$older_canary"
promotion=$(start_on_newest android-release.yml -f "version=$version" -f "nightly=$newer_commit")
expect_conclusion success "$older_canary"
expect_older_commit_notice "$older_canary" "$older_commit" "$newer_commit"
expect_canary_unchanged "$before" "$older_canary"
echo 'The older canary started again ended green and left the channel where it was'

expect_conclusion success "$promotion"
expect_release "v$version" "$version" "$newer_commit"
expect_installs_over "v$version" nightly
expect_signed_in_signing_environment "$unsigned_canary" "$older_canary" "$newer_canary" "$nightly" "$promotion"

echo "Passed: a canary, a nightly and the release $version each carry an APK signed in $signing_environment: https://github.com/$sandbox/releases"
