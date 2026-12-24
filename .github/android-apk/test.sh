#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failed=0
check() {
  local case=$1
  shift
  if "$@"; then
    echo "ok: $case"
  else
    printf 'FAIL: %s\nexit %s, said:\n%s\noutput:\n%s\n' "$case" "$status" "$said" "$(<"$work/output")" >&2
    failed=1
  fi
}

run() {
  : >"$work/output"
  status=0
  said=$(env GITHUB_OUTPUT="$work/output" "$@" 2>&1) || status=$?
}

gives() {
  [ "$status" -eq 0 ] && grep -qxF -- "$1" "$work/output"
}

refuses() {
  [ "$status" -ne 0 ] && [[ $said == *"::error::"*"$1"* ]] && [ ! -s "$work/output" ]
}

plan() {
  run GITHUB_EVENT_NAME=push GITHUB_REPOSITORY=o/app WORKFLOW_REPOSITORY=o/conventions APP_NAME=sample VERSION=1.2.3 \
    CHANNEL=release COMMIT=0123456789abcdef0123456789abcdef01234567 ENVIRONMENT='' BUILD_SECRET_NAMES='' "$@" "$here/plan.sh"
}

plan VERSION=v102.11.0+5.abcdef0 CHANNEL=nightly
check 'a version loses its leading v' gives 'version=102.11.0+5.abcdef0'
check 'a nightly is labelled with its channel' gives 'label=nightly'
check 'a nightly takes its secrets from canary' gives 'environment=canary'
plan
check 'a release is labelled with its version' gives 'label=1.2.3'
check 'a release takes its secrets from release' gives 'environment=release'
plan ENVIRONMENT=beta
check 'the environment the caller names wins' gives 'environment=beta'
plan BUILD_SECRET_NAMES=$'FIRST_KEY\nSECOND_KEY\n'
check 'two build secrets keep their order' gives 'build-secret-names=FIRST_KEY SECOND_KEY'

for version in '' 1.2 1.2.3-rc.1 1.2.3+5 1.2.3+5.xyz '1.2.3 ' vv1.2.3; do
  plan VERSION="$version"
  check "the version '$version' is refused" refuses "not '$version'"
done
plan VERSION=1.2.3+5.abcdef0 CHANNEL=release
check 'a prerelease version on a release is refused' refuses "not '1.2.3+5.abcdef0'"
for channel in '' beta Canary; do
  plan CHANNEL="$channel"
  check "the channel '$channel' is refused" refuses "not '$channel'"
done
plan COMMIT=main
check 'a branch in place of a commit is refused' refuses "not 'main'"
plan APP_NAME='../sample'
check 'an app name that is no file name is refused' refuses "not '../sample'"
plan BUILD_SECRET_NAMES='A B C'
check 'a third build secret is refused' refuses 'not 3'
plan BUILD_SECRET_NAMES='TRUD-API-KEY'
check 'a build secret name no variable can have is refused' refuses "not 'TRUD-API-KEY'"
for name in name value first_secret; do
  plan BUILD_SECRET_NAMES="$name"
  check "the build secret name '$name' is refused, since scripts name their own variables so" refuses "not '$name'"
done
plan BUILD_SECRET_NAMES='TRUD_API_KEY TRUD_API_KEY'
check 'two build secrets with one name are refused' refuses 'TRUD_API_KEY twice'

for event in schedule workflow_dispatch; do
  plan GITHUB_EVENT_NAME="$event"
  check "$event may sign" gives 'version=1.2.3'
done
for event in pull_request pull_request_target issue_comment workflow_run merge_group; do
  plan GITHUB_EVENT_NAME="$event"
  check "an app's $event never signs" refuses "not on $event"
done
plan GITHUB_EVENT_NAME=pull_request GITHUB_REPOSITORY=o/conventions
check "the workflow's own repository may test it on a pull request" gives 'version=1.2.3'
plan GITHUB_EVENT_NAME=pull_request_target GITHUB_REPOSITORY=o/conventions
check "the workflow's own repository never signs on pull_request_target" refuses 'not on pull_request_target'

check_secrets() {
  run CHANNEL=canary ENVIRONMENT=canary BUILD_SECRET_NAMES=TRUD_API_KEY HAS_ANDROID_KEYSTORE_BASE64=true \
    HAS_ANDROID_KEYSTORE_PASSWORD=true HAS_ANDROID_KEY_ALIAS=true HAS_ANDROID_KEY_PASSWORD=true \
    HAS_BUILD_SECRET_1=true HAS_BUILD_SECRET_2=false "$@" "$here/check-secrets.sh"
}

warns_and_gives() {
  [[ $said == "::warning::"*"$1"* ]] && gives "$2"
}

silently_gives() {
  [ -z "$said" ] && gives "$1"
}

for channel in canary nightly release; do
  check_secrets CHANNEL="$channel"
  check "a $channel with every secret builds without a warning" silently_gives can-sign=true
done
for channel in canary nightly; do
  for name in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
    check_secrets CHANNEL="$channel" "HAS_$name=false"
    check "a $channel without $name builds nothing" warns_and_gives "are missing: $name." can-sign=false
  done
  check_secrets CHANNEL="$channel" HAS_BUILD_SECRET_1=false
  check "a $channel without a build secret is still built" warns_and_gives 'missing secrets: TRUD_API_KEY.' can-sign=true
done
check_secrets CHANNEL=release HAS_ANDROID_KEY_ALIAS=false
check 'a release without a signing secret fails' refuses 'missing secrets: ANDROID_KEY_ALIAS.'
check_secrets CHANNEL=release HAS_BUILD_SECRET_1=false
check 'a release without a build secret fails' refuses 'missing secrets: TRUD_API_KEY.'
check_secrets CHANNEL=release BUILD_SECRET_NAMES='TRUD_API_KEY MAPS_KEY' HAS_ANDROID_KEY_ALIAS=false
check 'a release names every missing secret' refuses 'missing secrets: ANDROID_KEY_ALIAS MAPS_KEY.'
check_secrets BUILD_SECRET_NAMES=''
check 'a build secret without a name fails, even on a canary' refuses 'BUILD_SECRET_1 has no name'

mkdir "$work/app"
cat >"$work/app/gradlew" <<'SH'
echo "ran $* with ${TRUD_API_KEY-no key} and ${MAPS_KEY-no key}, slots ${BUILD_SECRET_1-unset} ${BUILD_SECRET_2-unset}"
SH
chmod +x "$work/app/gradlew"

build() {
  run WORKING_DIRECTORY="$work/app" APK_TASK=:app:assembleRelease BUILD_SECRET_NAMES='TRUD_API_KEY MAPS_KEY' \
    BUILD_SECRET_1='one two' BUILD_SECRET_2=$'three\nfour' "$@" "$here/build.sh"
}

says() {
  [ "$status" -eq 0 ] && [ "$said" = "$1" ]
}

build
check 'Gradle gets each build secret under its own name only' says \
  $'ran :app:assembleRelease with one two and three\nfour, slots unset unset'
build BUILD_SECRET_1=''
check 'Gradle sees no variable for a missing build secret' says \
  $'ran :app:assembleRelease with no key and three\nfour, slots unset unset'

build BUILD_SECRET_2=$' \n'
check 'Gradle sees no variable for a blank build secret' says \
  'ran :app:assembleRelease with one two and no key, slots unset unset'

workflow=$here/../workflows/android-apk.yml
build_variables=$(python3 -I -c '
import sys, yaml

job = yaml.safe_load(open(sys.argv[1]))["jobs"]["build"]
gradle_step = next(step for step in job["steps"] if step.get("name") == "Run the Gradle task")
print(*job["env"], *gradle_step["env"])
' "$workflow")
for name in $build_variables ANDROID_KEYSTORE_FILE PATH APP_HOME; do
  plan BUILD_SECRET_NAMES="OTHER_KEY $name"
  check "a build secret can't take the name $name, which the build already uses" refuses "not '$name'"
done

run python3 -I "$here/tests/secret-reads.py" "$workflow"
check 'only the signing and Gradle steps read a secret' says 'build, Prepare the signing key: secrets.ANDROID_KEYSTORE_BASE64
build, Prepare the signing key: secrets.ANDROID_KEYSTORE_PASSWORD
build, Prepare the signing key: secrets.ANDROID_KEY_ALIAS
build, Prepare the signing key: secrets.ANDROID_KEY_PASSWORD
build, Run the Gradle task: secrets.ANDROID_KEYSTORE_PASSWORD
build, Run the Gradle task: secrets.ANDROID_KEY_ALIAS
build, Run the Gradle task: secrets.ANDROID_KEY_PASSWORD
build, Run the Gradle task: secrets.BUILD_SECRET_1
build, Run the Gradle task: secrets.BUILD_SECRET_2'

finds_first() {
  [ "$status" -eq 0 ] && [[ $said == "$1"*": $2"$'\n'* ]]
}
first_checkout_ref="ref: \${{ inputs.commit || github.sha }}"
workflow_text=$(<"$workflow")
for expression in secrets.BUILD_SECRET_1 "secrets['BUILD_SECRET_1']" 'toJSON(secrets)'; do
  leaky_ref="ref: \${{ $expression }}"
  printf '%s\n' "${workflow_text/"$first_checkout_ref"/$leaky_ref}" >"$work/leaky.yml"
  run python3 -I "$here/tests/secret-reads.py" "$work/leaky.yml"
  check "$expression in the first of two checkouts is found" finds_first 'build, actions/checkout@' "$expression"
done
third_step='- name: Check that the secrets are there'
nameless_step="- run: echo \${{ secrets.BUILD_SECRET_1 }}"
printf '%s\n' "${workflow_text/"$third_step"/$nameless_step$'\n      '$third_step}" >"$work/leaky.yml"
run python3 -I "$here/tests/secret-reads.py" "$work/leaky.yml"
check 'a secret in a step without a name or an id is found' finds_first 'build, step 3' secrets.BUILD_SECRET_1

exit "$failed"
