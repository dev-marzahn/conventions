#!/usr/bin/env bash
set -euo pipefail

digest() { sha256sum | cut -c1-16; }

version=$(digest <kotlin)
dependencies=$(git ls-files --stage -- '*module.yaml' '*.module-template.yaml' '*project.yaml' '*libs.versions.toml' | digest)
project=$(git ls-files --stage | digest)

echo "version=$version"
echo "dependencies=$dependencies"
echo "project=$project"
