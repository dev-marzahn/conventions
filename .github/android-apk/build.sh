#!/usr/bin/env bash
set -euo pipefail

export_under() {
  local name=$1 value=$2
  [ -z "$name" ] || [ -z "$value" ] || export "$name=$value"
}

read -r first_name second_name <<<"$BUILD_SECRET_NAMES"
export_under "$first_name" "$BUILD_SECRET_1"
export_under "$second_name" "$BUILD_SECRET_2"
unset BUILD_SECRET_1 BUILD_SECRET_2

cd "$WORKING_DIRECTORY"
./gradlew "$APK_TASK"
