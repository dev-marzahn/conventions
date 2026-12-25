#!/usr/bin/env bash
set -euo pipefail

inventory="$RUNNER_TEMP/assets.list"
find "$ASSETS_DIR" -type f -print0 | LC_ALL=C sort -z >"$inventory"
if [ -n "$ASSETS_ARTIFACT" ] && [ ! -s "$inventory" ]; then
  echo '::error::No files downloaded for assets-artifact' >&2
  exit 1
fi

name_github_keeps() {
  python3 -I -c '
import re, sys, unicodedata
name = sys.argv[1]
kept = "".join(c for c in unicodedata.normalize("NFD", name) if unicodedata.category(c) != "Mn")
if kept.startswith("."):
    kept = "default" + kept
kept = re.sub("[^A-Za-z0-9_+@-]+", ".", kept).strip(".")
if kept != name and "." not in kept:
    kept = ("default." + kept).strip(".")
print(kept)' "$1"
}

attached=$(mktemp -d "$RUNNER_TEMP/attached.XXXXXXXX")
assets=()
extra=''
while IFS= read -r -d '' file; do
  [[ $file != *'#'* && ${file##*/} != *[[:cntrl:]]* ]] || { echo 'Unsupported asset path' >&2; exit 1; }
  name=$(name_github_keeps "${file##*/}")
  asset=$attached/$name
  relative=${file#"$ASSETS_DIR/"}
  if [ ! -e "$asset" ]; then
    ln "$file" "$asset"
    assets+=("$asset")
  elif cmp -s "$file" "$asset"; then
    echo "Left out $relative: another file named $name has the same content"
  else
    echo "Duplicate asset: $name: the contents of $relative differ from those of another file with that name" >&2
    exit 1
  fi
  if [ "${relative#*/}" = "${EXTRA_NOTES:-}" ]; then extra=$asset; fi
done <"$inventory"

if [ "${#assets[@]}" -gt 0 ]; then
  printf '%s\0' "${assets[@]}" >"$inventory"
  checksums="$attached/SHA256SUMS"
  if [ ! -e "$checksums" ]; then
    "${BASH_SOURCE[0]%/*}/checksums.sh" "$inventory" | LC_ALL=C sort -k 2 >"$checksums"
    printf '%s\0' "$checksums" >>"$inventory"
  fi
fi

[ -n "${EXTRA_NOTES:-}" ] || exit 0
[ -n "$extra" ] || { echo '::error::extra-notes must name a regular file in the download' >&2; exit 1; }
printf '\n' >>"$NOTES_FILE"
cat "$extra" >>"$NOTES_FILE"
