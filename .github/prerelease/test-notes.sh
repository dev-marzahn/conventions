#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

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
git -C "$repo" tag 100.0.0

printf 'a\n' >"$repo/a.txt"
git -C "$repo" add a.txt
git -C "$repo" commit -q -m "feat(workflows): first change"
previous=$(git -C "$repo" rev-parse HEAD)

printf 'b\n' >"$repo/b.txt"
git -C "$repo" add b.txt
git -C "$repo" commit -q -m "fix(workflows): second change"
head=$(git -C "$repo" rev-parse HEAD)

(cd "$repo" && RUNNER_TEMP="$tampered_cache" "$scripts/notes.sh" canary "$head" "$previous" \
  https://example.com/o/r https://example.com/o/r/actions/runs/1) >"$work/notes.md"

grep -Fq '### New since the previous canary' "$work/notes.md"
grep -Fq 'Fix: Second change' "$work/notes.md"
grep -Fq '### Everything since 100.0.0' "$work/notes.md"
grep -Fq 'First change' "$work/notes.md"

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
