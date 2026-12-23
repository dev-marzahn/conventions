#!/usr/bin/env bash
set -euo pipefail

refuse() {
  echo "::error::$1"
  exit 1
}

may_sign() {
  case $GITHUB_EVENT_NAME in
    push | schedule | workflow_dispatch) true ;;
    pull_request) [ "$GITHUB_REPOSITORY" = "$WORKFLOW_REPOSITORY" ] ;;
    *) false ;;
  esac
}

may_sign ||
  refuse "android-apk.yml signs only on push, schedule or workflow_dispatch, not on $GITHUB_EVENT_NAME; a pull request builds with release-build.yml"

[[ $APP_NAME =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] ||
  refuse "app-name may hold only letters, digits, dots, dashes and underscores, since it starts every file name, not '$APP_NAME'"
[[ $VERSION =~ ^v?(([0-9]+\.[0-9]+\.[0-9]+)(\+[0-9]+\.[0-9a-f]{7,40})?)$ ]] ||
  refuse "version must be X.Y.Z or X.Y.Z+<commits>.<sha>, not '$VERSION'"
version=${BASH_REMATCH[1]}
stable_version=${BASH_REMATCH[2]}
case $CHANNEL in
  canary | nightly)
    label=$CHANNEL
    channel_environment=canary
    ;;
  release)
    label=$stable_version
    channel_environment=release
    ;;
  *) refuse "channel must be canary, nightly or release, not '$CHANNEL'" ;;
esac
[[ $COMMIT =~ ^[0-9a-f]{40}$ ]] || refuse "commit must be a full commit SHA, not '$COMMIT'"

read -r -d '' -a build_secret_names <<<"$BUILD_SECRET_NAMES" || true
[ ${#build_secret_names[@]} -le 2 ] ||
  refuse "build-secret-names may hold two names, for BUILD_SECRET_1 and BUILD_SECRET_2, not ${#build_secret_names[@]}"
for name in ${build_secret_names[@]+"${build_secret_names[@]}"}; do
  [[ $name =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || refuse "build-secret-names must hold names of environment variables, not '$name'"
done

{
  echo "version=$version"
  echo "label=$label"
  echo "environment=${ENVIRONMENT:-$channel_environment}"
  echo "build-secret-names=${build_secret_names[*]-}"
} >>"$GITHUB_OUTPUT"
