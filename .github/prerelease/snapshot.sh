#!/usr/bin/env bash
set -euo pipefail

scripts=$(dirname "$0")
sha=$("$scripts/previous.sh" "$1" "$2")
status=0
release=$("$scripts/gh-get.sh" "repos/$1/releases/tags/$2") || status=$?
case $status in
  0) id=$(jq -er '.id | numbers' <<<"$release") ;;
  1) id='' ;;
  *) exit "$status" ;;
esac
printf '%s:%s\n' "$id" "$sha"
