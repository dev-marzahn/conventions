#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
digest() { sha256sum | cut -c1-16; }
what_decides_file_times() {
  git ls-files --stage :/
  cat "$here/date-files.py"
  echo "$ImageVersion"
}

version=$(digest <kotlin)
dependencies=$(git ls-files --stage -- ':/*module.yaml' ':/*.module-template.yaml' ':/*project.yaml' ':/*libs.versions.toml' | digest)
inputs=$(what_decides_file_times | digest)

echo "version=$version"
echo "dependencies=$dependencies"
echo "inputs=$inputs"
