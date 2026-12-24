#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
registry_container=''
cleanup() {
  if [ -n "$registry_container" ]; then docker rm --force "$registry_container" >/dev/null; fi
  rm -rf "$work"
}
trap cleanup EXIT

registry_container=$(docker run --detach --publish 127.0.0.1::4873 \
  --volume "$scripts/publish-fakes/registry:/verdaccio/conf:ro" verdaccio/verdaccio:6.11.5)
NPM_REGISTRY=http://$(docker port "$registry_container" 4873/tcp)
curl --silent --fail --retry 30 --retry-delay 1 --retry-all-errors --output /dev/null "$NPM_REGISTRY/-/ping"
token=$(curl --silent --fail --request PUT --header 'Content-Type: application/json' \
  --data '{"name":"publisher","password":"local-registry-only"}' \
  "$NPM_REGISTRY/-/user/org.couchdb.user:publisher" | jq -er .token)
echo "//${NPM_REGISTRY#http://}/:_authToken=$token" >"$work/logged-in"
: >"$work/logged-out"

commit=2222222222222222222222222222222222222222
other=3333333333333333333333333333333333333333
REAL_NPM=$(command -v npm)
export NPM_REGISTRY REAL_NPM
export NPM_CALLS="$work/npm-calls" FAKE_GITHUB="$work/github" SCRIPT_RAN="$work/script-ran"
export NPM_CONFIG_USERCONFIG="$work/logged-in" NPM_CONFIG_CACHE="$work/npm-cache" NPM_CONFIG_UPDATE_NOTIFIER=false
export GITHUB_REPOSITORY=o/r GITHUB_WORKFLOW_REF=o/r/.github/workflows/ship.yml@refs/heads/main
export GITHUB_STEP_SUMMARY="$work/summary" PACKAGE_DIR="$work/package-dir"
export COMMIT=$commit ENVIRONMENT=npm-release DRY_RUN=false
export PATH="$scripts/publish-fakes/bin:$PATH"

pack() {
  local name=$1 version=$2 content=${3:-content}
  rm -rf "$work/package" "$PACKAGE_DIR"
  mkdir -p "$work/package/dist" "$PACKAGE_DIR"
  jq -n --arg name "$name" --arg version "$version" '
    {name: $name, version: $version,
     scripts: (["prepack", "prepare", "prepublishOnly", "publish", "postpublish"] | map({(.): "touch \"$SCRIPT_RAN\""}) | add)}
  ' >"$work/package/package.json"
  echo "$content" >"$work/package/dist/index.js"
  COPYFILE_DISABLE=1 tar -czf "$PACKAGE_DIR/package.tgz" -C "$work" package
}

released='{"id":1,"draft":false,"prerelease":false}'
drafted='{"id":1,"draft":true,"prerelease":false}'
prereleased='{"id":1,"draft":false,"prerelease":true}'
github_release() {
  local tag=$1 on=$2 state=${3:-$released}
  jq -n --arg sha "$on" '{object: {sha: $sha}}' >"$FAKE_GITHUB/refs/$tag"
  echo "$state" >"$FAKE_GITHUB/releases/$tag"
}

run() {
  local version=$1
  local channel=release
  if [[ $version == *-nightly.* ]]; then channel=nightly; fi
  : >"$NPM_CALLS"
  : >"$GITHUB_STEP_SUMMARY"
  status=0
  CHANNEL=$channel VERSION=$version "$scripts/publish.sh" >"$work/output" 2>&1 || status=$?
}

on_npm() { curl --silent "$NPM_REGISTRY/${1/\//%2F}" | jq -c "$2"; }

failed=0
case_name=''
begin() {
  case_name=$1
  rm -rf "$FAKE_GITHUB"
  mkdir -p "$FAKE_GITHUB/refs" "$FAKE_GITHUB/releases"
  echo "$other" >"$FAKE_GITHUB/default-branch"
  echo built-workflows >"$FAKE_GITHUB/default-branch-workflows"
  echo "case: $case_name"
}
fail() {
  echo "FAIL: $case_name: $*" >&2
  cat "$work/output" >&2
  failed=1
}
expect_success() { [ "$status" -eq 0 ] || fail "exit $status"; }
expect_failure() { [ "$status" -ne 0 ] || fail 'passed'; }
expect_output() { grep -Fq -- "$1" "$work/output" || fail "did not say '$1'"; }
expect_summary() { grep -Fq -- "$1" "$GITHUB_STEP_SUMMARY" || fail "summary lacks '$1': $(<"$GITHUB_STEP_SUMMARY")"; }
expect_no_npm_call() { [ ! -s "$NPM_CALLS" ] || fail "ran npm $(<"$NPM_CALLS")"; }
expect_dist_tags() {
  local actual
  actual=$(on_npm "$1" '."dist-tags"')
  [ "$(jq -cS . <<<"$actual")" = "$(jq -cS . <<<"$2")" ] || fail "dist-tags are $actual, not $2"
}
expect_not_on_npm() { [ "$(on_npm "$1" ".versions[\"$2\"]")" = null ] || fail "$1@$2 is on npm"; }

expect_npm_command() { grep -q "^$1 .* --provenance " "$NPM_CALLS" || fail "did not run npm $1 with provenance: $(<"$NPM_CALLS")"; }
expect_unchanged_on_npm() {
  curl --silent --fail --output "$work/published.tgz" "$(on_npm "$1" ".versions[\"$2\"].dist.tarball" | jq -r .)"
  cmp "$work/published.tgz" "$PACKAGE_DIR/package.tgz" || fail 'the published file differs'
  [ ! -e "$SCRIPT_RAN" ] || fail 'ran a package script'
}

begin 'a first release is staged for latest, unchanged, with provenance and without running a package script'
github_release v1.9.0 "$commit"
pack @o/lib 1.9.0
run 1.9.0
expect_success
expect_npm_command 'stage publish'
expect_dist_tags @o/lib '{"latest":"1.9.0"}'
expect_unchanged_on_npm @o/lib 1.9.0
expect_summary 'The version goes live when a maintainer approves it on npmjs.com'

begin 'a nightly is published at once to next, unchanged and with provenance, and leaves latest alone'
github_release nightly "$commit" "$prereleased"
pack @o/lib 1.9.1-nightly.5
run 1.9.1-nightly.5
expect_success
expect_npm_command publish
expect_unchanged_on_npm @o/lib 1.9.1-nightly.5
expect_summary 'The version goes live at once, without an approval'
expect_dist_tags @o/lib '{"latest":"1.9.0","next":"1.9.1-nightly.5"}'

begin 'a repeated nightly passes after a newer nightly has moved the tag'
github_release nightly "$other" "$prereleased"
run 1.9.1-nightly.5
expect_success
expect_output '@o/lib@1.9.1-nightly.5 is already on npm with the same content'
expect_no_npm_call

begin 'the highest stable version goes to latest, with a tag that has no v'
github_release 1.10.0 "$commit"
pack @o/lib 1.10.0
run 1.10.0
expect_success
expect_dist_tags @o/lib '{"latest":"1.10.0","next":"1.9.1-nightly.5"}'

begin 'a release of an older line goes to its own dist-tag and leaves latest alone'
github_release v1.9.1 "$commit"
pack @o/lib 1.9.1
run 1.9.1
expect_success
expect_dist_tags @o/lib '{"latest":"1.10.0","next":"1.9.1-nightly.5","release-1.9":"1.9.1"}'

begin 'a repeated run passes and publishes nothing'
github_release v1.9.1 "$commit"
run 1.9.1
expect_success
expect_output '@o/lib@1.9.1 is already on npm with the same content'
expect_no_npm_call

begin 'a version that is staged and not yet approved passes and says what it waits for'
github_release v1.9.2 "$commit"
pack @o/lib 1.9.2
NPM_REFUSAL='npm error code E409
npm error 409 Conflict - POST https://registry.npmjs.org/-/stage/package/@o%2flib - Cannot publish over previously staged version' run 1.9.2
expect_success
expect_summary '@o/lib@1.9.2 is already staged on npm. It goes live once a maintainer has approved it on npmjs.com and npm has processed it.'

already_published='npm error code E403
npm error 403 Forbidden - POST https://registry.npmjs.org/-/stage/package/@o%2flib - You cannot publish over the previously published versions'

begin 'a version that npm calls published but does not list fails and is named'
github_release v1.9.2 "$commit"
NPM_REFUSAL="$already_published: 1.9.2." run 1.9.2
expect_failure
expect_output 'npm says that @o/lib@1.9.2 was already published, but does not list it'

begin 'a version that goes live with the same content while the run stages it passes'
github_release v1.9.3 "$commit"
pack @o/lib 1.9.3
LIVE_DESPITE_REFUSAL=true NPM_REFUSAL="$already_published: 1.9.3." run 1.9.3
expect_success
expect_summary '@o/lib@1.9.3 is already on npm with the same content'

begin 'any other npm failure fails the run and shows what npm said'
github_release v1.9.2 "$commit"
pack @o/lib 1.9.2
NPM_REFUSAL='npm error code E500' run 1.9.2
expect_failure
expect_output 'npm error code E500'
expect_output 'npm stage publish failed for @o/lib@1.9.2'

begin 'a version that is on npm with other content fails'
github_release v1.9.1 "$commit"
pack @o/lib 1.9.1 'other content'
run 1.9.1
expect_failure
expect_output '@o/lib@1.9.1 is already on npm with other content'
expect_no_npm_call

pack @o/lib 1.11.1-nightly.2
begin 'a nightly that a newer workflow change stopped ends green and publishes nothing'
github_release nightly "$other" "$prereleased"
echo changed-workflows >"$FAKE_GITHUB/default-branch-workflows"
run 1.11.1-nightly.2
expect_success
expect_output "the default branch is now at $other"
expect_summary "the default branch is now at $other"
expect_no_npm_call

begin 'a nightly whose tag is on another commit for no known reason is refused'
github_release nightly "$other" "$prereleased"
run 1.11.1-nightly.2
expect_failure
expect_output "the nightly prerelease is on $other, not on $commit"
expect_no_npm_call

begin 'a nightly whose tag lost its prerelease is refused'
github_release nightly "$commit" "$prereleased"
rm "$FAKE_GITHUB/releases/nightly"
run 1.11.1-nightly.2
expect_failure
expect_output "the nightly tag is on $commit, but it has no published prerelease"
expect_no_npm_call

begin 'a nightly without a prerelease is refused'
run 1.11.1-nightly.2
expect_failure
expect_output 'the nightly prerelease is on no commit'
expect_no_npm_call

pack @o/lib 2.0.0
begin 'a release without a GitHub release is refused'
run 2.0.0
expect_failure
expect_output "2.0.0 has no published GitHub release on $commit"
expect_no_npm_call

for state in "$drafted" "$prereleased"; do
  begin "a release is refused when GitHub only has $state"
  github_release v2.0.0 "$commit" "$state"
  run 2.0.0
  expect_failure
  expect_output "2.0.0 has no published GitHub release on $commit"
  expect_no_npm_call
done

begin 'a release whose GitHub release is on another commit is refused'
github_release v2.0.0 "$other"
run 2.0.0
expect_failure
expect_output "The release v2.0.0 is on $other"
expect_no_npm_call

begin 'a packed file of another version is refused'
github_release v2.0.1 "$commit"
run 2.0.1
expect_failure
expect_output 'The packed file is @o/lib@2.0.0, not 2.0.1'
expect_no_npm_call

begin 'a registry that does not answer publishes nothing'
github_release v2.0.0 "$commit"
NPM_REGISTRY=http://127.0.0.1:9 run 2.0.0
expect_failure
expect_output 'Could not read @o/lib'
expect_no_npm_call

expect_publisher_settings() {
  expect_failure
  expect_output "($1)"
  expect_output "must name the repository o/r, the workflow file ship.yml and the environment npm-release, and allow $2."
}

begin 'npm knows no publisher: the error names the settings and the log holds the refused token exchange'
github_release v2.0.0 "$commit"
GITHUB_ACTIONS=true NPM_ID_TOKEN=unknown-publisher NPM_CONFIG_USERCONFIG="$work/logged-out" run 2.0.0
expect_publisher_settings ENEEDAUTH 'npm stage publish'
expect_output 'Failed token exchange request with body message'
expect_not_on_npm @o/lib 2.0.0

begin 'npm refuses the publisher: the error names the settings'
github_release v2.0.0 "$commit"
pack @o/locked 2.0.0
run 2.0.0
expect_publisher_settings E403 'npm stage publish'

begin 'npm refuses the publisher of a nightly: the error names npm publish'
github_release nightly "$commit" "$prereleased"
pack @o/locked 2.0.1-nightly.1
run 2.0.1-nightly.1
expect_publisher_settings E403 'npm publish'

begin 'a dry run of a package npm does not know reports it and publishes nothing'
github_release v2.0.0 "$commit"
pack @o/unknown 2.0.0
DRY_RUN=true NPM_CONFIG_USERCONFIG="$work/logged-out" run 2.0.0
expect_success
expect_summary 'nothing was published'
expect_summary 'the version goes live when a maintainer approves it on npmjs.com'
expect_summary '- Package: `@o/unknown`'
expect_summary '- Version: `2.0.0`'
expect_summary '- Dist-tag: `latest`'
expect_summary '      package.json'
expect_summary '      dist/index.js'
expect_not_on_npm @o/unknown 2.0.0

begin 'a dry run on an older line reports its dist-tag and publishes nothing'
github_release v1.9.2 "$commit"
pack @o/lib 1.9.2
DRY_RUN=true run 1.9.2
expect_success
expect_summary '- Dist-tag: `release-1.9`'
expect_not_on_npm @o/lib 1.9.2

begin 'a dry run of a nightly reports that it goes live at once and publishes nothing'
github_release nightly "$commit" "$prereleased"
pack @o/lib 1.11.1-nightly.2
DRY_RUN=true run 1.11.1-nightly.2
expect_success
expect_summary 'the version goes live at once, without an approval'
expect_summary '- Dist-tag: `next`'
expect_not_on_npm @o/lib 1.11.1-nightly.2

begin 'a dry run refuses what a real run refuses'
pack @o/lib 1.9.2
DRY_RUN=true run 1.9.2
expect_failure
expect_output '1.9.2 has no published GitHub release'

workflow=$scripts/../workflows/npm-publish.yml

begin 'the job runs in publishing unless the caller names an environment, and the script is told the same one'
environment_or_publishing="\${{ inputs.environment || 'publishing' }}"
grep -qxF "    environment: $environment_or_publishing" "$workflow" || fail 'the job runs in another environment'
grep -qxF "          ENVIRONMENT: $environment_or_publishing" "$workflow" || fail 'the script is told another environment'

begin 'the workflow may ask for an identity token, holds no npm token and checks out only its own scripts'
grep -Eq '^      id-token: write$' "$workflow" || fail 'lacks id-token: write'
! grep -Eiq 'secrets\.|NODE_AUTH_TOKEN|NPM_TOKEN|registry-url' "$workflow" || fail 'takes a token'
[ "$(grep -c 'actions/checkout@' "$workflow")" = "$(grep -Fc 'repository: ${{ job.workflow_repository }}' "$workflow")" ] ||
  fail 'checks out the caller'

[ "$failed" -eq 0 ] && echo 'every case passed'
exit "$failed"
