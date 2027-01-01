#!/usr/bin/env bash
set -euo pipefail

if [ $# -ne 4 ]; then
  echo "usage: ${0##*/} <base> <head> <limit> <oversize: true|false>, with more globs to leave out on stdin, one per line" >&2
  exit 2
fi
base=$1 head=$2 limit=$3 oversize=$4
if [[ ! $limit =~ ^[0-9]+$ ]]; then
  echo "the limit must be a whole number of lines, not $limit" >&2
  exit 2
fi

left_out=(
  '**/test/**' '**/tests/**' '**/*Test*/**' '**/__tests__/**' '*.test.*' '*_test.*' '*.spec.*'
  '*.md' '**/docs/**'
  '**/generated/**'
  '*.lock' '*.lockfile' '*.lockb' 'package-lock.json' 'pnpm-lock.yaml' 'go.sum'
  '**/golden/**' '**/goldens/**' '*.golden' '**/__snapshots__/**' '**/snapshots/**' '*.snap'
)
pathspecs=(. ':(exclude,attr:linguist-generated)' ':(exclude,attr:linguist-generated=true)')
add_glob() {
  [[ $1 == */* ]] || set -- "**/$1"
  pathspecs+=(":(exclude,glob)$1")
}
for glob in "${left_out[@]}"; do add_glob "$glob"; done
while read -r glob || [ -n "$glob" ]; do [ -z "$glob" ] || add_glob "$glob"; done

counted=$(git --attr-source="$head" diff --numstat -M "$base...$head" -- "${pathspecs[@]}" |
  awk -F'\t' '$1 + $2 > 0 { print $1 + $2 "\t" $3 }' | LC_ALL=C sort -t $'\t' -k1,1nr -k2,2)
total=$(awk -F'\t' '{ sum += $1 } END { print sum + 0 }' <<<"$counted")

if [ "$total" -le "$limit" ]; then
  verdict="**$total** changed lines of code, within the limit of $limit."
  status=0
elif [ "$oversize" = true ]; then
  verdict="**$total** changed lines of code, over the limit of $limit; passes because the pull request is labelled \`oversize\`."
  status=0
else
  verdict="**$total** changed lines of code, over the limit of $limit. Split the pull request, or label it \`oversize\`."
  status=1
fi

printf '%s\n' "$verdict"
if [ -n "$counted" ]; then
  printf '\n| Lines | File |\n| ---: | --- |\n'
  awk -F'\t' '{ printf "| %s | `%s` |\n", $1, $2 }' <<<"$counted"
fi
exit "$status"
