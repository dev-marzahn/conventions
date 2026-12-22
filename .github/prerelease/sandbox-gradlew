#!/usr/bin/env bash
set -euo pipefail

git clone --quiet --depth 1 --revision="$(<tested-commit)" https://github.com/dev-marzahn/conventions conventions
exec conventions/gradlew -p conventions/.github/smoke/fixture -PcrashingChannel="$(<crashing-channel)" "$@"
