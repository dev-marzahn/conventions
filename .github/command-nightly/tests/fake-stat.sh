#!/usr/bin/env bash
set -euo pipefail

[ "$1" = --format=%Z ] || { echo "unexpected stat: $*" >&2; exit 2; }
python3 -I -c 'import os, sys; print(int(os.stat(sys.argv[1]).st_mtime))' "$2"
