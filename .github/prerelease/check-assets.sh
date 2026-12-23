#!/usr/bin/env bash
set -euo pipefail

inventory="$RUNNER_TEMP/assets.list"
find "$ASSETS_DIR" -type f -print0 >"$inventory"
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

assets=()
extra=''
while IFS= read -r -d '' file; do
  [[ $file != *'#'* && ${file##*/} != *[[:cntrl:]]* ]] || { echo 'Unsupported asset path' >&2; exit 1; }
  name=$(name_github_keeps "${file##*/}")
  for asset in ${assets[@]+"${assets[@]}"}; do
    [ "${asset##*/}" != "$name" ] || { echo "Duplicate asset: $name" >&2; exit 1; }
  done
  renamed=${file%/*}/$name
  [ "$file" = "$renamed" ] || mv "$file" "$renamed"
  assets+=("$renamed")
  relative=${file#"$ASSETS_DIR/"}
  if [ "${relative#*/}" = "${EXTRA_NOTES:-}" ]; then extra=$renamed; fi
done <"$inventory"

write_checksums() {
  local asset digest
  for asset in "${assets[@]}"; do
    digest=$(sha256sum <"$asset")
    printf '%s  %s\n' "${digest%% *}" "${asset##*/}"
  done | LC_ALL=C sort -k 2 >"$1"
}

if [ "${#assets[@]}" -gt 0 ]; then
  if ! printf '%s\n' "${assets[@]##*/}" | grep -xF SHA256SUMS >/dev/null; then
    checksums="$RUNNER_TEMP/SHA256SUMS"
    write_checksums "$checksums"
    assets+=("$checksums")
  fi
  printf '%s\0' "${assets[@]}" >"$inventory"
fi

[ -n "${EXTRA_NOTES:-}" ] || exit 0
[ -n "$extra" ] || { echo '::error::extra-notes must name a regular file in the download' >&2; exit 1; }
printf '\n' >>"$NOTES_FILE"
cat "$extra" >>"$NOTES_FILE"
