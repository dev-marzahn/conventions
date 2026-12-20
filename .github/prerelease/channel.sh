#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'usage: channel.sh <validate|stage-regex> <channel>' >&2; exit 2; }
mode=$1
channel=$2

[[ $channel =~ ^[a-z][a-z0-9-]*$ ]] || exit 2

case $mode in
  validate) ;;
  stage-regex) printf '^%s-stage-[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}(-old(-[0-9a-f]{40})?)?$\n' "$channel" ;;
  *) echo "channel: unknown mode: $mode" >&2; exit 2 ;;
esac
