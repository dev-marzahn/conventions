#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'promote-record: usage: promote-record.sh <nightly run id> <commit>' >&2; exit 2; }
run=$1
commit=$2
prerelease=$(dirname "$0")/../prerelease
. "$(dirname "$0")/promote-refusal.sh"

[[ $run =~ ^[0-9]+$ ]] || refuse "nightly-run-id must be the number of a run, not '$run'."
[[ $commit =~ ^[0-9a-f]{40}$ ]] || refuse "commit must be a full SHA, not '$commit'."

listed=$("$prerelease/gh-call.sh" promote-record "GET the digest record of run $run" \
  api "repos/$GITHUB_REPOSITORY/actions/runs/$run/artifacts?name=docker-images")
newest=$(jq '.artifacts | max_by(.id)' <<<"$listed")
[ "$newest" != null ] ||
  refuse "Run $run left no digest record: it has no artifact named docker-images. Its nightly must build the images with docker-images.yml. $another_nightly"
[ "$(jq .expired <<<"$newest")" = false ] ||
  refuse "The digest record of run $run expired at $(jq --raw-output .expires_at <<<"$newest"). $another_nightly"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
"$prerelease/gh-call.sh" promote-record "Download the digest record of run $run" \
  api "repos/$GITHUB_REPOSITORY/actions/artifacts/$(jq .id <<<"$newest")/zip" >"$work/artifact.zip"
record=$work/docker-images.json
unzip -p "$work/artifact.zip" docker-images.json >"$record"

jq --exit-status --arg commit "$commit" '.channel == "nightly" and .commit == $commit' "$record" >/dev/null ||
  refuse "The digest record of run $run is $(jq --raw-output '"\(.channel) \(.version) of \(.commit)"' "$record"), not a nightly of $commit. Pass the nightly-run-id and the commit that promote-nightly.yml put out together."
cat "$record"
