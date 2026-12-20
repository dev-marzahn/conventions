#!/usr/bin/env bash
set -euo pipefail

version=2.14.2
os=$(uname -s)
arch=$(uname -m)
case "$os:$arch" in
  Linux:x86_64)
    target=x86_64-unknown-linux-gnu
    sha256=24f397c733add5390fdceee3a2088588ab0d5f944ce00d34cb7029b888cf2db4 ;;
  Linux:aarch64|Linux:arm64)
    target=aarch64-unknown-linux-gnu
    sha256=69e208f6e4baef3a0f9b759d5f44223aa9336b86c691072a3d0c98d35a816e69 ;;
  Darwin:arm64|Darwin:aarch64)
    target=aarch64-apple-darwin
    sha256=a0be97e237d440d34c5e508ec21d070b2c85cbb8be48a46a56f9a4e8bd247f05 ;;
  Darwin:x86_64)
    target=x86_64-apple-darwin
    sha256=4e647d2deb152aca1e987f225cf42b080b991dd98f3bce4027ef95446d982ac3 ;;
  *)
    echo "git-cliff: unsupported platform $os/$arch" >&2
    exit 2 ;;
esac

cache_root=${RUNNER_TEMP:-${TMPDIR:-/tmp}}
cached="${cache_root%/}/git-cliff-$version-$target/git-cliff"

verify_sha256() {
  local actual
  if command -v sha256sum >/dev/null 2>&1; then
    actual=$(sha256sum "$1" | awk '{print $1}')
  else
    actual=$(shasum -a 256 "$1" | awk '{print $1}')
  fi
  [ "$actual" = "$sha256" ] || { echo "git-cliff: checksum mismatch: expected $sha256, got $actual" >&2; exit 2; }
}

if [ ! -x "$cached" ]; then
  work=$(mktemp -d "${cache_root%/}/git-cliff.XXXXXXXX")
  trap 'rm -rf "$work"' EXIT
  archive="git-cliff-$version-$target.tar.gz"
  url="https://github.com/orhun/git-cliff/releases/download/v$version/$archive"
  curl --fail --silent --show-error --location --retry 3 --output "$work/$archive" "$url"
  verify_sha256 "$work/$archive"
  tar -xzf "$work/$archive" -C "$work" "git-cliff-$version/git-cliff"
  mkdir -p "$(dirname "$cached")"
  mv -f "$work/git-cliff-$version/git-cliff" "$cached.tmp.$$"
  mv -f "$cached.tmp.$$" "$cached"
  rm -rf "$work"
  trap - EXIT
fi

exec "$cached" "$@"
