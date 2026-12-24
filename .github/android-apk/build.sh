#!/usr/bin/env bash
set -euo pipefail

. "$(dirname "$0")/../android-signing/is-blank.sh"

read -r first_name second_name <<<"$BUILD_SECRET_NAMES"
first_secret=$BUILD_SECRET_1
second_secret=$BUILD_SECRET_2
unset BUILD_SECRET_1 BUILD_SECRET_2
is_blank "$first_secret" || export "$first_name=$first_secret"
is_blank "$second_secret" || export "$second_name=$second_secret"

cd "$WORKING_DIRECTORY"
./gradlew "$APK_TASK"
