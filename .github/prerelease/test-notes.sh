#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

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

notes=$(cd "$repo" && "$scripts/notes.sh" canary "$head" "$previous" https://example.com/o/r https://example.com/o/r/actions/runs/1)

grep -Fq '### New since the previous canary' <<<"$notes"
grep -Fq 'Fix: Second change' <<<"$notes"
grep -Fq '### Everything since 100.0.0' <<<"$notes"
grep -Fq 'First change' <<<"$notes"
