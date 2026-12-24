#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 3 ] || { echo 'usage: misplaced-jobs.sh <signing environment> <jobs of a run> <deployments>' >&2; exit 2; }

jq -r --arg signing_environment "$1" --slurpfile deployments "$3" '
  $deployments[0].data.repository.deployments.nodes as $nodes |
  [.jobs[] | .html_url as $url | {
    name: .name,
    url: $url,
    builds_apk: (.name | endswith(" / Build the APK")),
    environments: [$nodes[] | select(.latestStatus.logUrl == $url) | .environment]
  }] |
  if any(.[]; .builds_apk) then empty else "no job of the run builds the APK" end,
  (
    .[] |
    select(if .builds_apk then .environments != [$signing_environment] else any(.environments[]; . == "canary") end) |
    "\(.name) ran in \(if .environments == [] then "no environment" else .environments | join(" and ") end): \(.url)"
  )
' "$2"
