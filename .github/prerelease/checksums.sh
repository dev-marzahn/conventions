#!/usr/bin/env bash
set -euo pipefail

file_list=$1

while IFS= read -r -d '' file; do
  digest=$(sha256sum <"$file")
  printf '%s  %s\n' "${digest%% *}" "${file##*/}"
done <"$file_list"
