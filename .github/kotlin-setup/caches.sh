#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
digest() { shasum -a 256 | cut -c1-16; }
what_decides_file_times() {
  git ls-files --stage :/
  cat "$here/date-files.py"
  echo "$ImageVersion"
}

case $RUNNER_OS in
  macOS) user_caches='~/Library/Caches' ;;
  Linux) user_caches='~/.cache' ;;
  *)
    echo "::error::The setup of the Kotlin Toolchain caches nothing on $RUNNER_OS: it knows the toolchain's folder only on Linux and macOS" >&2
    exit 1
    ;;
esac
version=$(digest <kotlin)
dependencies=$(git ls-files --stage -- ':/*module.yaml' ':/*.module-template.yaml' ':/*project.yaml' ':/*libs.versions.toml' | digest)
inputs=$(what_decides_file_times | digest)

echo "folder=$user_caches/JetBrains/Kotlin"
echo "toolchain=$RUNNER_OS-$RUNNER_ARCH-$version"
echo "dependencies=$dependencies"
echo "inputs=$inputs"
