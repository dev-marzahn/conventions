#!/usr/bin/env bash
set -euo pipefail

exec python3 -I -X utf8 "$(dirname "$0")/test_report.py" --verbose
