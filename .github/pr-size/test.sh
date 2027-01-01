#!/usr/bin/env bash
set -euo pipefail

count=$(cd "$(dirname "$0")" && pwd)/count.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

lines() {
  mkdir -p "$(dirname "$1")"
  seq "$2" >"$1"
}
commit() {
  git add --all
  git -c user.name=test -c user.email=test@example.com commit --quiet -m "$1"
}

git init --quiet
lines src/main/Old.kt 4
lines src/main/Moved.kt 6
commit base
base=$(git rev-parse HEAD)

printf '1\nx\n' >src/main/Old.kt
mkdir src/core
git mv src/main/Moved.kt src/core/Moved.kt
lines src/main/App.kt 5
lines web/docs.ts 3
printf '%s\n' 'gen/Marked.kt linguist-generated' 'gen/True.kt linguist-generated=true' \
  'gen/Kept.kt linguist-generated=false' >.gitattributes
lines gen/Kept.kt 2
mkdir assets
printf '\0\1\2\n\0' >assets/logo.png
for left_out in src/test/kotlin/T.kt tests/t.py app/src/commonTest/kotlin/C.kt web/__tests__/z.js web/a.test.ts \
  web/b.spec.ts go/x_test.go lib/generated/G.kt gen/Marked.kt gen/True.kt yarn.lock web/package-lock.json \
  web/pnpm-lock.yaml bun.lockb go.sum gradle.lockfile Cargo.lock ui/golden/a.txt ui/goldens/b.txt c.golden \
  web/__snapshots__/d.txt ui/snapshots/e.txt f.snap README.md web/README.md docs/logo.svg \
  web/docs/guide/example.ts db/schema.sql config/app.yaml; do
  lines "$left_out" 7
done
commit head
head=$(git rev-parse HEAD)
git checkout --quiet "$base"

failed=0
fail() { echo "FAIL: $*" >&2; failed=1; }
run() {
  status=0
  output=$(printf '*.sql\nconfig/**' | "$count" "$base" "$head" "$1" "$2") || status=$?
}

expected_table='| Lines | File |
| ---: | --- |
| 5 | `src/main/App.kt` |
| 4 | `src/main/Old.kt` |
| 3 | `.gitattributes` |
| 3 | `web/docs.ts` |
| 2 | `gen/Kept.kt` |'

run 17 false
[ "$status" -eq 0 ] || fail "17 lines against a limit of 17 exit $status"
[ "$(head -n 1 <<<"$output")" = '**17** changed lines of code, within the limit of 17.' ] ||
  fail "the verdict at the limit is: $(head -n 1 <<<"$output")"
[ "$(tail -n +3 <<<"$output")" = "$expected_table" ] || fail "the counted files are:
$(tail -n +3 <<<"$output")"

run 16 false
[ "$status" -eq 1 ] || fail "17 lines against a limit of 16 exit $status"
grep -qF '**17** changed lines of code, over the limit of 16. Split' <<<"$output" ||
  fail "the verdict over the limit is: $(head -n 1 <<<"$output")"
[ "$(tail -n +3 <<<"$output")" = "$expected_table" ] || fail 'a failing run does not list the counted files'

run 16 true
[ "$status" -eq 0 ] || fail "an oversize pull request over the limit exits $status"
grep -qF '**17** changed lines of code, over the limit of 16; passes because the pull request is labelled `oversize`.' \
  <<<"$output" || fail "the oversize verdict is: $(head -n 1 <<<"$output")"

status=0
output=$("$count" "$base" "$head" 17 false </dev/null) || status=$?
[ "$status" -eq 1 ] || fail "31 lines without the caller's globs exit $status"
{ grep -qF '| 7 | `db/schema.sql` |' <<<"$output" && grep -qF '| 7 | `config/app.yaml` |' <<<"$output"; } ||
  fail "without the caller's globs, the files they match are not counted"

for bad_limit in 1500.5 abc '' -1; do
  run "$bad_limit" false 2>/dev/null
  [ "$status" -eq 2 ] || fail "a limit of '$bad_limit' exits $status"
done

exit "$failed"
