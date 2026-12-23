#!/usr/bin/env bash
set -euo pipefail

has() {
  local flag=HAS_$1
  [ "${!flag}" = true ]
}

missing_signing=''
for name in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
  has "$name" || missing_signing+=" $name"
done

read -r first_name second_name <<<"$BUILD_SECRET_NAMES"
missing_build=''
check_build_secret() {
  local secret=$1 name=$2
  if [ -z "$name" ] && has "$secret"; then
    echo "::error::$secret has no name in build-secret-names, so the build would not see it"
    exit 1
  fi
  [ -z "$name" ] || has "$secret" || missing_build+=" $name"
}
check_build_secret BUILD_SECRET_1 "$first_name"
check_build_secret BUILD_SECRET_2 "$second_name"

remedy="Set them in the environment $ENVIRONMENT and pass them to the workflow."
if [ "$CHANNEL" = release ] && [ -n "$missing_signing$missing_build" ]; then
  echo "::error::A release needs these missing secrets:$missing_signing$missing_build. $remedy"
  exit 1
fi
if [ -n "$missing_signing" ]; then
  echo "::warning::Built no APK, since these signing secrets are missing:$missing_signing. $remedy"
  echo 'can-sign=false' >>"$GITHUB_OUTPUT"
  exit 0
fi
[ -z "$missing_build" ] ||
  echo "::warning::Building the APK without these missing secrets:$missing_build. $remedy"
echo 'can-sign=true' >>"$GITHUB_OUTPUT"
