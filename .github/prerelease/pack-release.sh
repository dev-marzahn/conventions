#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || {
  echo 'pack-release: usage: pack-release.sh <new directory>' >&2
  echo 'moves the files that check-assets.sh listed to its assets/, which is missing without files, and copies the notes to its notes.md' >&2
  exit 2
}
release=$1

mkdir "$release"
cp "$NOTES_FILE" "$release/notes.md"

files=()
while IFS= read -r -d '' file; do files+=("$file"); done <"$RUNNER_TEMP/assets.list"
[ "${#files[@]}" -gt 0 ] || exit 0
mkdir "$release/assets"
mv -- "${files[@]}" "$release/assets/"
