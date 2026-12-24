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

is_taken() {
  case $1 in
    BUILD_SECRET_* | ANDROID_KEY* | ORG_GRADLE_PROJECT_conventions* | SCRIPTS | WORKING_DIRECTORY | APK_TASK) true ;;
    APP_HOME | APP_BASE_NAME | CLASSPATH | DEFAULT_JVM_OPTS | JAVACMD | MAX_FD) true ;;
    *) [ -n "${!1+set}" ] ;;
  esac
}

may_sign ||
  refuse "android-apk.yml signs only on push, schedule or workflow_dispatch, not on $GITHUB_EVENT_NAME; a pull request builds with release-build.yml"

[[ $APP_NAME =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] ||
  refuse "app-name may hold only letters, digits, dots, dashes and underscores, since it starts every file name, not '$APP_NAME'"
[[ $VERSION =~ ^v?([0-9]+\.[0-9]+\.[0-9]+(\+[0-9]+\.[0-9a-f]{7,40})?)$ ]] ||
  refuse "version must be X.Y.Z or X.Y.Z+<commits>.<sha>, not '$VERSION'"
version=${BASH_REMATCH[1]}
case $CHANNEL in
  canary | nightly)
    label=$CHANNEL
    channel_environment=canary
    ;;
  release)
    [[ $version != *+* ]] || refuse "a release needs a version X.Y.Z, not '$VERSION'"
    label=$version
    channel_environment=release
    ;;
  *) refuse "channel must be canary, nightly or release, not '$CHANNEL'" ;;
esac
[[ $COMMIT =~ ^[0-9a-f]{40}$ ]] || refuse "commit must be a full commit SHA, not '$COMMIT'"

read -r -d '' -a build_secret_names <<<"$BUILD_SECRET_NAMES" || true
[ ${#build_secret_names[@]} -le 2 ] ||
  refuse "build-secret-names may hold two names, for BUILD_SECRET_1 and BUILD_SECRET_2, not ${#build_secret_names[@]}"
for name in ${build_secret_names[@]+"${build_secret_names[@]}"}; do
  [[ $name =~ ^[A-Z][A-Za-z0-9_]*$ ]] ||
    refuse "build-secret-names must hold names of environment variables that start with a capital letter, not '$name'"
  ! is_taken "$name" ||
    refuse "build-secret-names must hold names that the workflow, the runner and Gradle's wrapper don't use themselves, not '$name'"
done
[ ${#build_secret_names[@]} -lt 2 ] || [ "${build_secret_names[0]}" != "${build_secret_names[1]}" ] ||
  refuse "build-secret-names holds ${build_secret_names[0]} twice"

{
  echo "version=$version"
  echo "label=$label"
  echo "environment=${ENVIRONMENT:-$channel_environment}"
  echo "build-secret-names=${build_secret_names[*]-}"
} >>"$GITHUB_OUTPUT"
