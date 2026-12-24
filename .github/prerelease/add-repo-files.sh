#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo 'add-repo-files: usage: REPO_FILES=<paths, one per line> add-repo-files.sh <commit>' >&2; exit 2; }
commit=$1

refuse() {
  echo "::error::${1//'%'/%25}"
  exit 1
}

downloaded=$(find "$ASSETS_DIR" -type f)
[ -z "$ASSETS_ARTIFACT" ] || [ -n "$downloaded" ] || refuse 'No files downloaded for assets-artifact'

tree=$(mktemp "$RUNNER_TEMP/tree.XXXXXXXX")
git ls-tree -r -z --full-tree --format='%(objectmode) %(objectname) %(path)' "$commit" >"$tree"

regular_file_blob() {
  local entry object
  while IFS= read -r -d '' entry; do
    if [[ $entry == 100* && ${entry#* * } == "$1" ]]; then
      object=${entry#* }
      echo "${object%% *}"
    fi
  done <"$tree"
}

repo_files="$ASSETS_DIR/repo-files"
mkdir -p "$repo_files"
refused=''
while read -r path; do
  [ -n "$path" ] || continue
  blob=$(regular_file_blob "$path")
  if [ -z "$blob" ]; then
    refused+=", $path"
    continue
  fi
  name=${path##*/}
  directory=$(mktemp -d "$repo_files/XXXXXXXX")
  git cat-file blob "$blob" >"$directory/${name#.}"
done <<<"$REPO_FILES"
[ -z "$refused" ] || refuse "repo-files takes paths of regular files in $commit, from the repository root. These are not: ${refused#, }"
