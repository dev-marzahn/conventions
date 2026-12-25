#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 0 ] || { echo 'add-extra-files: usage: EXTRA_FILES=<paths, one per line> add-extra-files.sh' >&2; exit 2; }

installers=$RUNNER_TEMP/desktop-installers

refuse() {
  echo "::error::${1//'%'/%25}"
  exit 1
}

is_regular_file() {
  [ -f "$1" ] && [ ! -L "$1" ]
}

has_parent_component() {
  [[ /${1//\\//}/ == */../* ]]
}

missing=''
name_taken=''
while read -r path; do
  [ -n "$path" ] || continue
  source=./$path
  target=$installers/${path##*/}
  if has_parent_component "$path" || ! is_regular_file "$source"; then
    missing+=", $path"
  elif [ -e "$target" ]; then
    name_taken+=", $path"
  else
    cp "$source" "$target"
  fi
done <<<"$EXTRA_FILES"
[ -z "$missing" ] ||
  refuse "extra-files takes paths of regular files that the build leaves, from the repository root. These are not: ${missing#, }"
[ -z "$name_taken" ] ||
  refuse "extra-files must each have a file name of their own. An installer or another extra file has the name of: ${name_taken#, }"
