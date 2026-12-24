#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
failed=0
for test in "$here"/test-*.sh; do
  echo "== ${test##*/}"
  "$test" || { echo "FAIL: ${test##*/}" >&2; failed=1; }
done
exit "$failed"
