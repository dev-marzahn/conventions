#!/usr/bin/env bash
set -euo pipefail

refuse() {
  echo "::error::$1"
  exit 1
}

[[ $APP_NAME =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] ||
  refuse "app-name may hold only letters, digits, dots, dashes and underscores, since it starts every file name, not '$APP_NAME'"
[[ $VERSION =~ ^v?([0-9]+\.[0-9]+\.[0-9]+(\+[0-9]+\.[0-9a-f]{7,40})?)$ ]] ||
  refuse "version must be X.Y.Z or X.Y.Z+<commits>.<sha>, not '$VERSION'"
version=${BASH_REMATCH[1]}
case $CHANNEL in
  canary | nightly) label=$CHANNEL ;;
  release)
    [[ $version != *+* ]] || refuse "a release needs a version X.Y.Z, not '$VERSION'"
    label=$version
    ;;
  *) refuse "channel must be canary, nightly or release, not '$CHANNEL'" ;;
esac
[[ $COMMIT =~ ^[0-9a-f]{40}$ ]] || refuse "commit must be a full commit SHA, not '$COMMIT'"

{
  echo "version=$version"
  echo "package-version=${version%%+*}"
  echo "label=$label"
} >>"$GITHUB_OUTPUT"
