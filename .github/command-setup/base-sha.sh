#!/usr/bin/env bash
set -euo pipefail

: "${GITHUB_EVENT_NAME:?}"

continues_the_branch() {
  [ -n "$1" ] && git merge-base --is-ancestor "$1" HEAD 2>/dev/null
}

start_of_branch() {
  local head fork
  head=$(git rev-parse HEAD)
  fork=$(git merge-base HEAD "refs/remotes/origin/$DEFAULT_BRANCH" 2>/dev/null) || fork=$head
  if [ "$fork" != "$head" ]; then
    echo "$fork"
  else
    git rev-parse --verify --quiet HEAD^1 || echo "$head"
  fi
}

case $GITHUB_EVENT_NAME in
  pull_request) git rev-parse --verify HEAD^1 ;;
  merge_group) git rev-parse --verify "$MERGE_GROUP_BASE^{commit}" ;;
  *) if continues_the_branch "$PUSHED_ONTO"; then echo "$PUSHED_ONTO"; else start_of_branch; fi ;;
esac
