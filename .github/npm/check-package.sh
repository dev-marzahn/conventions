#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo "check-package: usage: check-package.sh <package directory> <owner/repo>" >&2; exit 2; }
package=$1 repository=$2
manifest=$package/package.json

refuse() { echo "::error::$1"; exit 1; }

[ -f "$manifest" ] || refuse "$manifest does not exist"
jq -e type "$manifest" >/dev/null || refuse "$manifest is not valid JSON"
! jq -e .private "$manifest" >/dev/null || refuse "$manifest is private, so npm would not publish it"

url=$(jq -r '.repository.url? // empty' "$manifest")
address=${url#git+}
address=${address%.git}
[ "$address" = "https://github.com/$repository" ] ||
  refuse "$manifest must have the repository.url git+https://github.com/$repository.git, not '$url'"
