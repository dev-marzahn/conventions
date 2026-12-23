#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

echo '  the four claims are printed, and neither the token nor another claim'
claims='{"sub":"repo:o/r:environment:release","repository":"o/r","workflow_ref":"o/r/.github/workflows/ship.yml@refs/heads/main","job_workflow_ref":"o/shared/.github/workflows/npm-publish.yml@abc","environment":"release","note":"~~~???"}'
payload=$(printf '%s' "$claims" | base64 | tr -d '\n=' | tr '+/' '-_')
jq -n --arg token "header.$payload.signature" '{value: $token}' >"$work/token?api-version=2&audience=npm:registry.npmjs.org"

printed=$(ACTIONS_ID_TOKEN_REQUEST_URL="file://$work/token%3Fapi-version=2" ACTIONS_ID_TOKEN_REQUEST_TOKEN=request-token \
  "$here/identity-claims.sh")
expected='- repository: `o/r`
- workflow_ref: `o/r/.github/workflows/ship.yml@refs/heads/main`
- job_workflow_ref: `o/shared/.github/workflows/npm-publish.yml@abc`
- environment: `release`'
[ "$printed" = "$expected" ] || { echo "FAIL: printed"$'\n'"$printed" >&2; exit 1; }
