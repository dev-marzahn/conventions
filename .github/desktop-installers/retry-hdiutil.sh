#!/usr/bin/env bash
set -euo pipefail

case ${1:-} in
  create) busy='Resource busy' ;;
  attach) busy='Resource temporarily unavailable' ;;
  *) echo 'retry-hdiutil: usage: retry-hdiutil.sh <create|attach> <hdiutil-argument>...' >&2; exit 2 ;;
esac
attempts=5
seconds_between_attempts=5

for ((attempt = 1; ; attempt++)); do
  status=0
  said=$(hdiutil "$@" 2>&1) || status=$?
  echo "$said"
  if [ "$status" -eq 0 ] || [ "$attempt" -eq "$attempts" ] || [[ $said != *"$busy"* ]]; then
    exit "$status"
  fi
  echo "hdiutil found the disk image busy (attempt $attempt of $attempts)"
  sleep "$seconds_between_attempts"
done
