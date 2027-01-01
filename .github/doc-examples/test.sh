#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
page=$here/../../docs/workflows.md
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failed=0
check() {
  local case=$1
  shift
  if "$@"; then
    printf 'ok: %s\n%s\n' "$case" "$said"
  else
    printf 'FAIL: %s\nexit %s, said:\n%s\n' "$case" "$status" "$said" >&2
    failed=1
  fi
}

read_environments() {
  status=0
  said=$(python3 -I "$here/environments.py" "$@" 2>"$work/log") || status=$?
  [ "$status" -eq 0 ] || said+=$(<"$work/log")
}

says() {
  [ "$status" -eq 0 ] && [ "$said" = "$1" ]
}

refuses() {
  [ "$status" -ne 0 ] && [[ $said == *"$1"* ]]
}

sandbox_environments='android-apk.yml, canary: signing
android-apk.yml, nightly: signing
android-apk.yml, promotion: signing'
page_environments="$sandbox_environments
android-apk.yml, pushed tag: release
kotlin-android-apk.yml, canary: signing
kotlin-android-apk.yml, nightly: signing
kotlin-android-apk.yml, promotion: signing
npm-publish.yml, nightly: publishing
npm-publish.yml, promotion: publishing"

read_environments "$page"
check 'each example on the page runs in its environment' says "$page_environments"
read_environments "$here"/../android-apk/tests/sandbox/.github/workflows/*.yml
check "the sandbox's sample callers sign in signing" says "$sandbox_environments"

read_changed_page() {
  python3 -I -c '
import sys

text = sys.stdin.read()
original, replacement = sys.argv[1:]
if original not in text:
    sys.exit(f"the page no longer contains: {original}")
print(text.replace(original, replacement, 1), end="")
' "$@" <"$page" >"$work/page.md"
  read_environments "$work/page.md"
}

promoted_commit="      commit: \${{ needs.check.outputs.commit }}"
read_changed_page "$promoted_commit"$'\n    secrets:' "$promoted_commit"$'\n      environment: canary\n    secrets:'
check 'a promotion that signs in canary is found' says \
  "${page_environments/promotion: signing/promotion: canary}"
read_changed_page $'channel: canary\n    secrets:' $'channel: nightly\n    secrets:'
check 'a page without an example of a canary is found' says "${page_environments#*$'\n'}"
read_changed_page $'```yaml\nname: Canary\n' $'```yml\nname: Canary\n'
check 'an example in another code fence is refused' refuses 'outside a yaml code block'
package_version="      version: \${{ needs.package.outputs.version }}"
read_changed_page $'channel: release\n'"$package_version" 'channel: release'
check 'an example without a required input is refused' refuses "inputs missing: {'version'}"

exit "$failed"
