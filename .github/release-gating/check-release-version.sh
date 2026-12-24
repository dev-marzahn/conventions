#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || {
  echo 'check-release-version: usage: check-release-version.sh <version, with or without a leading v>' >&2
  echo 'exits 1 when no release may have this version' >&2
  exit 2
}
version=${1#v}

refuse() {
  echo "::error::$1"
  exit 1
}

number='(0|[1-9][0-9]*)'
[[ $version =~ ^$number\.$number\.$number$ ]] || refuse "The version must be X.Y.Z, such as 100.0.0, not $1."
[ "${version%%.*}" -ge 100 ] ||
  refuse "The version must be 100.0.0 or higher, not $version: releases are numbered {EPOCH * 100 + MAJOR}.MINOR.PATCH, starting at 100.0.0."
