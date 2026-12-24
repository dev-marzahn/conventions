#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo 'install-regctl: usage: install-regctl.sh <directory>' >&2; exit 2; }
directory=$1

version=0.12.0
platform="$(uname -s)/$(uname -m)"
case $platform in
  Linux/x86_64)
    build=linux-amd64
    sha256=5d29de7d03b04b50e03d7504bf57430d0d0cb434ffa126989b09960f1b0180e4 ;;
  Linux/aarch64)
    build=linux-arm64
    sha256=e9fff169d2e659241f04d385306d1c2bf057d2e0de607367c9f7506c9787014d ;;
  Darwin/arm64)
    build=darwin-arm64
    sha256=6001ea1a5e34eaf55bb23be2814e5c051faba4d490398b0ccf87558256edaf94 ;;
  *)
    echo "install-regctl: unsupported platform $platform" >&2
    exit 2 ;;
esac

mkdir -p "$directory"
curl --fail --silent --show-error --location --retry 3 --output "$directory/regctl" \
  "https://github.com/regclient/regclient/releases/download/v$version/regctl-$build"
shasum --algorithm 256 --check --status <<<"$sha256  $directory/regctl" ||
  { echo "install-regctl: $build of $version does not have the checksum $sha256" >&2; exit 1; }
chmod +x "$directory/regctl"
