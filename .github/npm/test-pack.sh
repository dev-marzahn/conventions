#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$work"' EXIT

failed=0
new_case() {
  case=$1
  echo "  $case"
  rm -rf "$work/repo" "$work/packed" "$work/unpacked"
  cp -R "$here/fixtures/workspace" "$work/repo"
  mkdir "$work/unpacked"
  cd "$work/repo"
}
complain() { echo "FAIL: $case: $*: $(<"$work/log")" >&2; failed=1; }

edit() {
  local edited
  edited=$(jq "$2" "$1")
  echo "$edited" >"$1"
}

passes() { "$@" >"$work/log" 2>&1 || complain "exit $?"; }
fails_with() {
  local message=$1
  shift
  if "$@" >"$work/log" 2>&1; then complain 'it passed'; fi
  grep -qF -- "$message" "$work/log" || complain "no '$message'"
}
pack() { "$here/pack.sh" packages/library "$1" "$2" "$work/packed"; }
check() { "$here/check-package.sh" "$1" fixture/library; }
expect() { [ "$2" = "$1" ] || complain "expected $1, got $2"; }

library=packages/library/package.json

new_case 'the Bun version comes from devEngines'
passes "$here/bun-version.sh"
expect 1.4.4 "$(<"$work/log")"

npm install --silent --no-audit --no-fund --prefix "$work/bun" "bun@$(<"$work/log")"
export PATH="$work/bun/node_modules/.bin:$PATH"

new_case 'the Bun version comes from packageManager'
edit package.json 'del(.devEngines) | .packageManager = "bun@1.4.3+sha512.abc"'
passes "$here/bun-version.sh"
expect 1.4.3 "$(<"$work/log")"

new_case 'a repo that names no Bun version is refused'
edit package.json 'del(.devEngines) | .packageManager = "npm@11.0.0"'
fails_with 'names no Bun version' "$here/bun-version.sh"

new_case 'a package is packed once, with the version it is given and real dependency ranges'
passes pack 100.2.2-nightly.5 'bun run build'
packed=("$work/packed"/*)
expect 1 "${#packed[@]}"
tar -xzf "${packed[0]}" -C "$work/unpacked"
expect 100.2.2-nightly.5 "$(jq -r .version "$work/unpacked/package/package.json")"
expect 100.2.2-nightly.5 "$(node "$work/unpacked/package/dist/cli.js")"
expect '{"@fixture/helper":"^1.2.3","semver":"^7.7.0"}' \
  "$(jq -c .dependencies "$work/unpacked/package/package.json")"

new_case 'a failed build packs nothing, also when a later command passes'
fails_with 'the build broke' pack 100.2.2 $'echo the build broke; false\ntrue'
[ ! -e "$work/packed" ] || complain 'it left files to upload'

new_case 'a public package of the calling repository is accepted'
passes check packages/library

new_case 'a repository.url without git+ and .git is accepted'
edit "$library" '.repository.url = "https://github.com/fixture/library"'
passes check packages/library

new_case 'a missing package is refused'
fails_with 'packages/missing/package.json does not exist' check packages/missing

new_case 'a private package is refused'
edit "$library" '.private = true'
fails_with "$library is private" check packages/library

new_case 'a package without a repository is refused'
edit "$library" 'del(.repository)'
fails_with "$library must have the repository.url git+https://github.com/fixture/library.git, not ''" \
  check packages/library

new_case 'a repository written as a string is refused'
edit "$library" '.repository = "fixture/library"'
fails_with "$library must have the repository.url" check packages/library

new_case 'a package of another repository is refused'
edit "$library" '.repository.url = "git+https://github.com/fixture/library-fork.git"'
fails_with "not 'git+https://github.com/fixture/library-fork.git'" check packages/library

exit "$failed"
