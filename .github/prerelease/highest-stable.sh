#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 0 ] || { echo 'highest-stable: usage: highest-stable.sh <<<"<tags, one per line>"' >&2; exit 2; }

awk '/^v?[0-9]+\.[0-9]+\.[0-9]+$/ { version = $0; sub(/^v/, "", version); print version, $0 }' |
  sort -V -k 1,1 | tail -n 1 | cut -d ' ' -f 2
