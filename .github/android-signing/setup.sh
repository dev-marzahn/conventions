#!/usr/bin/env bash
set -euo pipefail

secret_names=(
  ANDROID_KEYSTORE_BASE64
  ANDROID_KEYSTORE_PASSWORD
  ANDROID_KEY_ALIAS
  ANDROID_KEY_PASSWORD
)

is_blank() {
  [[ -z ${1//[[:space:]]/} ]]
}

missing=()
for name in "${secret_names[@]}"; do
  if is_blank "${!name:-}"; then
    missing+=("$name")
  fi
done

if [ "${#missing[@]}" -gt 0 ]; then
  printf 'Missing Android signing secrets: %s\n' "${missing[*]}" >&2
  exit 1
fi

: "${RUNNER_TEMP:?RUNNER_TEMP must be set}"
: "${GITHUB_ENV:?GITHUB_ENV must be set}"

escape_command_data() {
  local value=$1
  value=${value//%/%25}
  value=${value//$'\r'/%0D}
  value=${value//$'\n'/%0A}
  printf '%s' "$value"
}

mask() {
  printf '::add-mask::%s\n' "$(escape_command_data "$1")"
}

mask_base64_lines() {
  local value=$1 line
  if [[ $value == *$'\n'* ]]; then
    while IFS= read -r line; do
      if [ -n "$line" ]; then
        mask "$line"
      fi
    done <<<"$value"
  fi
}

for name in "${secret_names[@]}"; do
  mask "${!name}"
done
mask_base64_lines "$ANDROID_KEYSTORE_BASE64"

umask 077
dir=$(mktemp -d "$RUNNER_TEMP/android-signing.XXXXXX")
cleanup_dir() {
  rm -rf "$dir"
}
trap cleanup_dir EXIT
keystore="$dir/release.keystore"

if ! printf '%s' "$ANDROID_KEYSTORE_BASE64" | tr -d '[:space:]' | base64 -d >"$keystore" 2>/dev/null || [ ! -s "$keystore" ]; then
  printf 'Failed to decode ANDROID_KEYSTORE_BASE64\n' >&2
  exit 1
fi

write_env() {
  local name=$1 value=$2 delimiter
  delimiter="ghadelim_$(od -An -tx1 -N12 /dev/urandom | tr -d ' \n')"
  printf '%s<<%s\n%s\n%s\n' "$name" "$delimiter" "$value" "$delimiter"
}

write_all_env() {
  write_env ANDROID_KEYSTORE_FILE "$keystore"
  write_env ANDROID_KEYSTORE_PASSWORD "$ANDROID_KEYSTORE_PASSWORD"
  write_env ANDROID_KEY_ALIAS "$ANDROID_KEY_ALIAS"
  write_env ANDROID_KEY_PASSWORD "$ANDROID_KEY_PASSWORD"
}

write_all_env >>"$GITHUB_ENV"

trap - EXIT
