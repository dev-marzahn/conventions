#!/usr/bin/env bash
set -euo pipefail

inventory="$RUNNER_TEMP/assets.list"
find "$ASSETS_DIR" -type f -print0 >"$inventory"
if [ -n "$ASSETS_ARTIFACT" ] && [ ! -s "$inventory" ]; then
  echo '::error::No files downloaded for assets-artifact' >&2
  exit 1
fi

names=()
extra=''
while IFS= read -r -d '' file; do
  name=${file##*/}
  [[ $file != *'#'* && $name != *[[:cntrl:]]* ]] || { echo 'Unsupported asset path' >&2; exit 1; }
  for seen in ${names[@]+"${names[@]}"}; do
    [ "$seen" != "$name" ] || { echo "Duplicate asset: $name" >&2; exit 1; }
  done
  names+=("$name")
  relative=${file#"$ASSETS_DIR/"}
  if [ "${relative#*/}" = "${EXTRA_NOTES:-}" ]; then extra=$file; fi
done <"$inventory"

[ -n "${EXTRA_NOTES:-}" ] || exit 0
[ -n "$extra" ] || { echo '::error::extra-notes must name a regular file in the download' >&2; exit 1; }
printf '\n' >>"$NOTES_FILE"
cat "$extra" >>"$NOTES_FILE"
