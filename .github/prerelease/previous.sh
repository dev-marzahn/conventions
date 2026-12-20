#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'usage: previous.sh <owner/repo> <channel>' >&2; exit 2; }
channel=$2
script_dir=$(cd "$(dirname "$0")" && pwd)
"$script_dir/channel.sh" validate "$channel" || exit 2

status=0
ref=$("$script_dir/gh-get.sh" "repos/$1/git/ref/tags/$channel") || status=$?
case $status in
  0) jq -er '.object.sha | select(test("^[0-9a-f]{40}$"))' <<<"$ref" ;;
  1) ;;
  *) exit "$status" ;;
esac
