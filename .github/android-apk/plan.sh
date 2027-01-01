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
    BUILD_SECRET_* | ANDROID_KEY* | SCRIPTS | WORKING_DIRECTORY) true ;;
    *) [[ $1 =~ ^($NAMES_THE_BUILD_USES)$ ]] || [ -n "${!1+set}" ] ;;
  esac
}

may_sign ||
  refuse "$WORKFLOW_FILE signs only on push, schedule or workflow_dispatch, not on $GITHUB_EVENT_NAME"

version_and_label=$("$(dirname "$0")/../app-build/check-inputs.sh")
read -r version label <<<"$version_and_label"

read -r -d '' -a build_secret_names <<<"$BUILD_SECRET_NAMES" || true
[ ${#build_secret_names[@]} -le 2 ] ||
  refuse "build-secret-names may hold two names, for BUILD_SECRET_1 and BUILD_SECRET_2, not ${#build_secret_names[@]}"
for name in ${build_secret_names[@]+"${build_secret_names[@]}"}; do
  [[ $name =~ ^[A-Z][A-Za-z0-9_]*$ ]] ||
    refuse "build-secret-names must hold names of environment variables that start with a capital letter, not '$name'"
  ! is_taken "$name" ||
    refuse "build-secret-names must hold names that the workflow, the runner and the build don't use themselves, not '$name'"
done
[ ${#build_secret_names[@]} -lt 2 ] || [ "${build_secret_names[0]}" != "${build_secret_names[1]}" ] ||
  refuse "build-secret-names holds ${build_secret_names[0]} twice"

{
  echo "version=$version"
  echo "label=$label"
  echo "environment=${ENVIRONMENT:-signing}"
  echo "build-secret-names=${build_secret_names[*]-}"
} >>"$GITHUB_OUTPUT"
