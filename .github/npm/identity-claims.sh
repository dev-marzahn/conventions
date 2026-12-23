#!/usr/bin/env bash
set -euo pipefail

: "${ACTIONS_ID_TOKEN_REQUEST_URL:?}" "${ACTIONS_ID_TOKEN_REQUEST_TOKEN:?}"

curl --silent --show-error --fail --retry 3 \
  --header "Authorization: Bearer $ACTIONS_ID_TOKEN_REQUEST_TOKEN" \
  "$ACTIONS_ID_TOKEN_REQUEST_URL&audience=npm:registry.npmjs.org" |
  jq -er '
    .value | split(".")[1] | gsub("-"; "+") | gsub("_"; "/") | @base64d | fromjson |
    to_entries[] | select(.key | IN("repository", "workflow_ref", "job_workflow_ref", "environment")) |
    "- \(.key): `\(.value)`"
  '
