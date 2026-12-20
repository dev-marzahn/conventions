#!/usr/bin/env bash
set -euo pipefail

setup=$(cd "$(dirname "$0")" && pwd)/setup.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failed=0
fail() {
  printf 'FAIL: %s\n' "$*" >&2
  failed=1
}

read_env() {
  local file=$1 key=$2 line delim
  while IFS= read -r line; do
    if [[ $line == "$key<<"* ]]; then
      delim=${line#"$key<<"}
      local value='' first=1
      while IFS= read -r line && [ "$line" != "$delim" ]; do
        if [ "$first" -eq 1 ]; then
          value=$line
          first=0
        else
          value+=$'\n'"$line"
        fi
      done
      printf '%s' "$value"
      return 0
    fi
  done <"$file"
  return 1
}

payload='dummy-keystore-bytes-0123456789'
encoded=$(printf '%s' "$payload" | base64)
wrapped=$(printf '%s' "$payload" | base64 | fold -w 12)
wrapped_trailing_lf="${wrapped}"$'\n'

run_case() {
  local temp_dir=$work/temp_$1
  local env_file=$work/env_$1
  shift
  mkdir -p "$temp_dir"
  : >"$env_file"
  status=0
  output=$(env -i PATH="$PATH" RUNNER_TEMP="$temp_dir" GITHUB_ENV="$env_file" "$@" "$setup" 2>&1) || status=$?
  last_temp=$temp_dir
  last_env=$env_file
}

run_case ok \
  ANDROID_KEYSTORE_BASE64="$wrapped_trailing_lf" \
  ANDROID_KEYSTORE_PASSWORD='store=pass word' \
  ANDROID_KEY_ALIAS='release-key' \
  ANDROID_KEY_PASSWORD='key-secret-value'

[ "$status" -eq 0 ] || fail "valid secrets with trailing LF exited $status: $output"

for masked in 'store=pass word' 'release-key' 'key-secret-value'; do
  grep -qxF "::add-mask::$masked" <<<"$output" || fail "did not mask $masked"
done
while IFS= read -r chunk; do
  [ -n "$chunk" ] || continue
  grep -qxF "::add-mask::$chunk" <<<"$output" || fail "did not mask base64 line $chunk"
done <<<"$wrapped"

keystore_file=$(read_env "$last_env" ANDROID_KEYSTORE_FILE) || fail 'ANDROID_KEYSTORE_FILE not exported'
[[ $keystore_file == "$last_temp/"* ]] || fail "keystore outside RUNNER_TEMP: $keystore_file"
[ -f "$keystore_file" ] || fail "keystore file missing: $keystore_file"
[ "$(cat "$keystore_file")" = "$payload" ] || fail 'decoded keystore contents mismatch'
[ "$(read_env "$last_env" ANDROID_KEYSTORE_PASSWORD)" = 'store=pass word' ] || fail 'ANDROID_KEYSTORE_PASSWORD mismatch'
[ "$(read_env "$last_env" ANDROID_KEY_ALIAS)" = 'release-key' ] || fail 'ANDROID_KEY_ALIAS mismatch'
[ "$(read_env "$last_env" ANDROID_KEY_PASSWORD)" = 'key-secret-value' ] || fail 'ANDROID_KEY_PASSWORD mismatch'
if read_env "$last_env" ANDROID_KEYSTORE_BASE64 >/dev/null 2>&1; then
  fail 'ANDROID_KEYSTORE_BASE64 must not be exported to GITHUB_ENV'
fi

special_store_pass=$'p%25a%0Db%0Ac\rd'
special_key_pass=$'line1\nline2\r'
run_case mask_escaping \
  ANDROID_KEYSTORE_BASE64="$encoded" \
  ANDROID_KEYSTORE_PASSWORD="$special_store_pass" \
  ANDROID_KEY_ALIAS='alias%25value' \
  ANDROID_KEY_PASSWORD="$special_key_pass"

[ "$status" -eq 0 ] || fail "mask_escaping exited $status: $output"
grep -qxF '::add-mask::p%2525a%250Db%250Ac%0Dd' <<<"$output" || fail "did not escape %, %0D, %0A, CR in store password: $output"
grep -qxF '::add-mask::alias%2525value' <<<"$output" || fail "did not escape % in alias: $output"
grep -qxF '::add-mask::line1%0Aline2%0D' <<<"$output" || fail "did not escape LF and CR in key password: $output"
if grep -qxF '::add-mask::line1' <<<"$output"; then
  fail "should not mask individual lines of non-base64 secrets: $output"
fi
[ "$(read_env "$last_env" ANDROID_KEYSTORE_PASSWORD)" = "$special_store_pass" ] || fail 'special ANDROID_KEYSTORE_PASSWORD mismatch'
[ "$(read_env "$last_env" ANDROID_KEY_PASSWORD)" = "$special_key_pass" ] || fail 'special ANDROID_KEY_PASSWORD mismatch'

run_case missing_all
[ "$status" -ne 0 ] || fail 'all missing secrets should fail'
[ "$output" = 'Missing Android signing secrets: ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD' ] || fail "missing_all diagnostic mismatch: $output"
[ ! -s "$last_env" ] || fail 'missing_all wrote to GITHUB_ENV'
[ -z "$(ls -A "$last_temp")" ] || fail 'missing_all left files in RUNNER_TEMP'

run_case missing_base64_and_alias \
  ANDROID_KEYSTORE_PASSWORD='top-secret-store-pass' \
  ANDROID_KEY_PASSWORD='top-secret-key-pass'
[ "$status" -ne 0 ] || fail 'partially missing secrets should fail'
[ "$output" = 'Missing Android signing secrets: ANDROID_KEYSTORE_BASE64 ANDROID_KEY_ALIAS' ] || fail "missing_base64_and_alias diagnostic mismatch: $output"
[ ! -s "$last_env" ] || fail 'missing_base64_and_alias wrote to GITHUB_ENV'
[ -z "$(ls -A "$last_temp")" ] || fail 'missing_base64_and_alias left files in RUNNER_TEMP'

run_case empty_and_blank \
  ANDROID_KEYSTORE_BASE64="$encoded" \
  ANDROID_KEYSTORE_PASSWORD='top-secret-store-pass' \
  ANDROID_KEY_ALIAS=$' \t\n ' \
  ANDROID_KEY_PASSWORD=''
[ "$status" -ne 0 ] || fail 'empty and blank secrets should fail'
[ "$output" = 'Missing Android signing secrets: ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD' ] || fail "empty_and_blank diagnostic mismatch: $output"
[ ! -s "$last_env" ] || fail 'empty_and_blank wrote to GITHUB_ENV'
[ -z "$(ls -A "$last_temp")" ] || fail 'empty_and_blank left files in RUNNER_TEMP'

run_case bad_base64 \
  ANDROID_KEYSTORE_BASE64='!!!not-valid-base64!!!' \
  ANDROID_KEYSTORE_PASSWORD='store-password' \
  ANDROID_KEY_ALIAS='release-key' \
  ANDROID_KEY_PASSWORD='key-password'
[ "$status" -ne 0 ] || fail 'invalid base64 should fail'
grep -qF 'Failed to decode ANDROID_KEYSTORE_BASE64' <<<"$output" || fail "bad-base64 diagnostic mismatch: $output"
[ ! -s "$last_env" ] || fail 'bad-base64 wrote to GITHUB_ENV'
[ -z "$(ls -A "$last_temp")" ] || fail 'bad-base64 left files in RUNNER_TEMP'

unwritable_temp=$work/temp_unwritable_env
unwritable_env=$work/dir_as_env
mkdir -p "$unwritable_temp" "$unwritable_env"
status=0
output=$(env -i PATH="$PATH" RUNNER_TEMP="$unwritable_temp" GITHUB_ENV="$unwritable_env" \
  ANDROID_KEYSTORE_BASE64="$encoded" \
  ANDROID_KEYSTORE_PASSWORD='store-password' \
  ANDROID_KEY_ALIAS='release-key' \
  ANDROID_KEY_PASSWORD='key-password' \
  "$setup" 2>&1) || status=$?
[ "$status" -ne 0 ] || fail 'unwritable GITHUB_ENV should fail'
[ -z "$(ls -A "$unwritable_temp")" ] || fail 'unwritable GITHUB_ENV left decoded keystore in RUNNER_TEMP'

exit "$failed"
