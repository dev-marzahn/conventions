#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 4 ] && [ -n "$3" ] && [ -n "$4" ] || {
  echo 'promote: usage: promote.sh <version> <nightly commit, empty for the current nightly> <nightly workflow file> <default branch>' >&2
  echo 'runs in a checkout with the whole history and every tag' >&2
  echo 'exits 1 when the nightly may not become this release, 2 or more when that could not be checked' >&2
  exit 2
}
version=${1#v}
tag=v$version
nightly=$2
workflow=$3
default_branch=$4
here=$(dirname "$0")
prerelease=$here/../prerelease

refuse() {
  echo "::error::$1"
  exit 1
}

number='(0|[1-9][0-9]*)'
[[ $version =~ ^$number\.$number\.$number$ ]] || refuse "The version must be X.Y.Z, such as 1.2.3, not $1."

if [ -z "$nightly" ]; then
  channel=$("$prerelease/snapshot.sh" "$GITHUB_REPOSITORY" nightly)
  [ -n "${channel%:*}" ] || refuse 'There is no nightly prerelease. Run the nightly, or name a commit a nightly passed on.'
  nightly=${channel#*:}
fi
[[ $nightly =~ ^[0-9a-f]{7,40}$ ]] ||
  refuse "The nightly must be a commit SHA of 7 to 40 lowercase hex digits, not '$nightly'."

off_branch="$nightly is not a commit on the default branch $default_branch. Name a commit of $default_branch that a nightly passed on."
commit=$(git rev-parse --verify --quiet "$nightly^{commit}") || refuse "$off_branch"
[[ $commit == "$nightly"* ]] || refuse "$off_branch"
ancestry=0
git merge-base --is-ancestor "$commit" "refs/remotes/origin/$default_branch" || ancestry=$?
case $ancestry in
  0) ;;
  1) refuse "$off_branch" ;;
  *) exit "$ancestry" ;;
esac

for spelling in "$tag" "$version"; do
  tagged=$(git rev-parse --verify --quiet "refs/tags/$spelling^{commit}") || continue
  [ "$tagged" = "$commit" ] ||
    refuse "The tag $spelling already exists on $tagged, not on $commit. Choose a higher version."
done

last_stable=$("$prerelease/last-stable.sh" "$commit")
if [ -n "$last_stable" ] && [ "$last_stable" != "$tag" ]; then
  highest=$(printf '%s\n' "$version" "${last_stable#v}" | sort -V | tail -n 1)
  [ "$version" != "${last_stable#v}" ] && [ "$version" = "$highest" ] ||
    refuse "The version $version is not higher than $last_stable, the last stable release in $commit. Choose a higher version."
fi

release=0
"$prerelease/gh-get.sh" "repos/$GITHUB_REPOSITORY/releases/tags/$tag" >/dev/null || release=$?
case $release in
  0) refuse "$tag is already released. Choose a higher version." ;;
  1) ;;
  *) exit "$release" ;;
esac

lookup=0
green_runs=$("$here/green-nightlies.sh" "$workflow" "$commit") || lookup=$?
[ "$lookup" -le 1 ] || exit "$lookup"
candidates=$(jq -r 'select(.event == "schedule" or .event == "workflow_dispatch") | .id' <<<"$green_runs")

nightly_run=''
for run in $candidates; do
  jobs=$("$prerelease/gh-call.sh" promote "GET the jobs of run $run" \
    api --paginate --slurp "repos/$GITHUB_REPOSITORY/actions/runs/$run/jobs?filter=all&per_page=100") || exit 2
  reached_publication=$(jq '
    any(.[].jobs[]; .conclusion == "success" and (.name | endswith(" / Publish the nightly prerelease")))
  ' <<<"$jobs")
  if [ "$reached_publication" = true ]; then
    nightly_run=$run
    break
  fi
done
[ -n "$nightly_run" ] ||
  refuse "No nightly passed on $commit: no green run of $workflow there, scheduled or started by hand, got as far as its publish job. Name a commit a nightly passed on, or run the nightly on $default_branch and promote the commit it passes on."

{
  echo "commit=$commit"
  echo "version=$version"
  echo "tag=$tag"
  echo "nightly-run-id=$nightly_run"
} >>"$GITHUB_OUTPUT"
