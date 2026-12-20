#!/usr/bin/env bash
set -euo pipefail

version=2.14.2
os=$(uname -s)
arch=$(uname -m)
case "$os:$arch" in
  Linux:x86_64)
    target=x86_64-unknown-linux-gnu
    archive_sha256=24f397c733add5390fdceee3a2088588ab0d5f944ce00d34cb7029b888cf2db4
    bin_sha256=e7616441e0147240b76ecb3e0c68ddaa331fd82fd750bb5498c2baa28b8fc2eb ;;
  Linux:aarch64|Linux:arm64)
    target=aarch64-unknown-linux-gnu
    archive_sha256=69e208f6e4baef3a0f9b759d5f44223aa9336b86c691072a3d0c98d35a816e69
    bin_sha256=173c80abf73d5065ac0624d6eb548a73e15923714dbe40d6c783a30fd3f21109 ;;
  Darwin:arm64|Darwin:aarch64)
    target=aarch64-apple-darwin
    archive_sha256=a0be97e237d440d34c5e508ec21d070b2c85cbb8be48a46a56f9a4e8bd247f05
    bin_sha256=78f0d0b2d798ecb92ebdb7222c127f18dcca67ae3b3a03ba50599bb4f73b4511 ;;
  Darwin:x86_64)
    target=x86_64-apple-darwin
    archive_sha256=4e647d2deb152aca1e987f225cf42b080b991dd98f3bce4027ef95446d982ac3
    bin_sha256=f8dc394b3c5b8f769f2f34f19a6e29dd2ca8827200bf83a0979e60796c87452d ;;
  *)
    echo "git-cliff: unsupported platform $os/$arch" >&2
    exit 2 ;;
esac

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}

verify_sha256() {
  local actual
  actual=$(sha256_of "$1")
  [ "$actual" = "$2" ] || { echo "git-cliff: checksum mismatch: expected $2, got $actual" >&2; exit 2; }
}

bin=''
if [ -n "${RUNNER_TEMP:-}" ]; then
  cache_dir="${RUNNER_TEMP%/}/git-cliff-$version-$target"
  cached="$cache_dir/git-cliff"
  if [ -f "$cached" ] && [ -x "$cached" ] && [ "$(sha256_of "$cached")" = "$bin_sha256" ]; then
    bin="$cached"
  fi
fi

work=''
trap '[ -z "$work" ] || rm -rf "$work"' EXIT
if [ -z "$bin" ]; then
  work=$(mktemp -d)
  archive="git-cliff-$version-$target.tar.gz"
  url="https://github.com/orhun/git-cliff/releases/download/v$version/$archive"
  curl --fail --silent --show-error --location --retry 3 --output "$work/$archive" "$url"
  verify_sha256 "$work/$archive" "$archive_sha256"
  tar -xzf "$work/$archive" -C "$work" "git-cliff-$version/git-cliff"
  bin="$work/git-cliff-$version/git-cliff"
  verify_sha256 "$bin" "$bin_sha256"
  if [ -n "${RUNNER_TEMP:-}" ]; then
    mkdir -p "$cache_dir"
    chmod 0700 "$cache_dir"
    mv -f "$bin" "$cached.tmp.$$"
    mv -f "$cached.tmp.$$" "$cached"
    bin="$cached"
  fi
fi

"$bin" "$@"
