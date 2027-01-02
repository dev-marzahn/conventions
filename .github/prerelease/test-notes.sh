#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

refuse_text() {
  if grep -Fi -- "$1" "$2" >&2; then
    echo "$2 contains '$1'" >&2
    exit 1
  fi
}

case "$(uname -s):$(uname -m)" in
  Linux:x86_64) target=x86_64-unknown-linux-gnu ;;
  Linux:aarch64|Linux:arm64) target=aarch64-unknown-linux-gnu ;;
  Darwin:arm64|Darwin:aarch64) target=aarch64-apple-darwin ;;
  Darwin:x86_64) target=x86_64-apple-darwin ;;
  *) echo "unsupported platform" >&2; exit 2 ;;
esac

tampered_cache="$work/tampered-cache"
tampered_bin="$tampered_cache/git-cliff-2.14.2-$target/git-cliff"
mkdir -p "$(dirname "$tampered_bin")"
printf '#!/bin/sh\necho TAMPERED\n' >"$tampered_bin"
chmod +x "$tampered_bin"
version_out=$(RUNNER_TEMP="$tampered_cache" "$scripts/git-cliff.sh" --version)
[[ $version_out == 'git-cliff 2.14.2' ]] || { echo "invalid cache entry was not rejected: $version_out" >&2; exit 1; }
cached_out=$(RUNNER_TEMP="$tampered_cache" "$scripts/git-cliff.sh" --version)
[[ $cached_out == 'git-cliff 2.14.2' ]] || { echo "verified cache hit failed: $cached_out" >&2; exit 1; }

repo="$work/consumer"
mkdir -p "$repo"
cp "$scripts/../../cliff.toml" "$repo/cliff.toml"
printf '{"name":"bun-consumer","devEngines":{"packageManager":{"name":"bun","version":"1.4.4"}}}\n' >"$repo/package.json"

git -C "$repo" init -q
git -C "$repo" config user.name test
git -C "$repo" config user.email test@example.com
git -C "$repo" config commit.gpgsign false
git -C "$repo" config tag.gpgsign false
git -C "$repo" add cliff.toml package.json
git -C "$repo" commit -q -m "chore: initial"
initial=$(git -C "$repo" rev-parse HEAD)

printf 'a\n' >"$repo/a.txt"
git -C "$repo" add a.txt
git -C "$repo" commit -q -m "feat(workflows): first change"
previous=$(git -C "$repo" rev-parse HEAD)

printf 'b\n' >"$repo/b.txt"
git -C "$repo" add b.txt
git -C "$repo" commit -q -m "fix(workflows): second change"
head=$(git -C "$repo" rev-parse HEAD)

(cd "$repo" && RUNNER_TEMP="$tampered_cache" "$scripts/notes.sh" canary "$head" "" \
  https://example.com/o/r https://example.com/o/r/actions/runs/1) >"$work/no-tag-notes.md"

grep -Fq '### New since the previous canary' "$work/no-tag-notes.md"
grep -Fq 'This is the first canary, so there is no previous one to compare with.' "$work/no-tag-notes.md"
grep -Fq '### Everything since the start' "$work/no-tag-notes.md"
grep -Fq 'First change' "$work/no-tag-notes.md"
grep -Fq 'Fix: Second change' "$work/no-tag-notes.md"
refuse_text 'initial' "$work/no-tag-notes.md"
refuse_text 'Compare:' "$work/no-tag-notes.md"
refuse_text 'Unreleased' "$work/no-tag-notes.md"

git -C "$repo" tag 100.0.0 "$initial"

(cd "$repo" && RUNNER_TEMP="$tampered_cache" "$scripts/notes.sh" canary "$head" "$previous" \
  https://example.com/o/r https://example.com/o/r/actions/runs/2) >"$work/notes.md"

grep -Fq '### New since the previous canary' "$work/notes.md"
grep -Fq 'Fix: Second change' "$work/notes.md"
grep -Fq '### Everything since 100.0.0' "$work/notes.md"
grep -Fq 'First change' "$work/notes.md"
refuse_text 'Unreleased' "$work/notes.md"

git -C "$repo" commit -q --allow-empty -m "ci: skipped change"
skipped=$(git -C "$repo" rev-parse HEAD)
(cd "$repo" && RUNNER_TEMP="$tampered_cache" "$scripts/notes.sh" nightly "$skipped" "$head" \
  https://example.com/o/r https://example.com/o/r/actions/runs/4) >"$work/nightly-notes.md"

grep -Fq '### New since the previous nightly' "$work/nightly-notes.md"
grep -Fxq 'Nothing new.' "$work/nightly-notes.md"
grep -Fq 'First change' "$work/nightly-notes.md"
refuse_text 'Unreleased' "$work/nightly-notes.md"

expect_group() {
  local title=$1 expected=$2 parent commit group
  parent=$(git -C "$repo" rev-parse HEAD)
  commit=$(git -C "$repo" commit-tree -p "$parent" -m "$title" 'HEAD^{tree}')
  group=$(cd "$repo" && RUNNER_TEMP="$tampered_cache" "$scripts/git-cliff.sh" --strip all "$parent..$commit" | sed -n 's/^### //p')
  [[ $group == "$expected" ]] || { echo "'$title' is listed under '$group', not '$expected'" >&2; exit 1; }
}
expect_group 'build(gradle): a change' 'Build'
expect_group 'build(workflows)!: a change' 'Build'
expect_group 'docs(workflows): a change' 'Documentation'
expect_group 'docs(catalog): a change' 'Documentation'
expect_group 'feat(gradle): a change' 'Gradle plugins'
expect_group 'fix(build): a change' 'Build'

if (cd "$repo" && GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=tag.sort GIT_CONFIG_VALUE_0=badfield \
  RUNNER_TEMP="$tampered_cache" "$scripts/notes.sh" canary "$head" "" \
  https://example.com/o/r https://example.com/o/r/actions/runs/3) >"$work/failed-notes.md" 2>/dev/null; then
  echo "expected notes.sh to fail on tag lookup error" >&2
  exit 1
fi
[ ! -s "$work/failed-notes.md" ]

fake_work="$work/publish"
mkdir -p "$fake_work/bin"
echo 1 >"$fake_work/live"
echo canary >"$fake_work/live_tag"
echo "$previous" >"$fake_work/tag"
ln -s "$scripts/fake-gh.sh" "$fake_work/bin/gh"
(
  export FAKE_GH_DIR="$fake_work" FAKE_GH_CHANNEL=canary PATH="$fake_work/bin:$PATH" CHANNEL_SNAPSHOT="1:$previous"
  "$scripts/publish.sh" o/r canary "$head" "Canary 100.1.0+1" "$work/notes.md"
)
cmp -s "$work/notes.md" "$fake_work/published-body.md"
[[ $(<"$fake_work/live") == 2 && $(<"$fake_work/tag") == "$head" ]]
