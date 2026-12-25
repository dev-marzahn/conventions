#!/usr/bin/env bash
set -euo pipefail

tool=${0##*/}
case $tool in
  sudo) exec "$@" ;;
  xvfb-run) exec "${@:2}" ;;
  apt-cache) printf '%s\n' unar ffmpeg g++ ;;
  apt-get | bun) echo "$tool $*" >>"$CALLS" ;;
  *) echo "unexpected tool: $tool" >&2; exit 2 ;;
esac
