#!/usr/bin/env bash
set -euo pipefail

answer() { printf 'HTTP/2.0 200 OK\r\n\r\n%s' "$1"; }
not_found() { printf 'HTTP/2.0 404 Not Found\r\n\r\n{}'; exit 1; }
break_if_down() {
  [ "$down" != "$1" ] || { printf 'HTTP/2.0 500 Internal Server Error\r\n\r\n{}'; exit 1; }
}

if [[ ${0##*/} == gh ]]; then
  endpoint=${!#}
  runs_pattern='^repos/o/r/actions/workflows/([^/]+)/runs\?head_sha=([0-9a-f]{40})&status=success&per_page=100&page=([0-9]+)$'
  jobs_pattern='^repos/o/r/actions/runs/([0-9]+)/jobs\?(filter=all&)?per_page=100$'
  if [ "$*" = 'api --include repos/o/r/git/ref/tags/nightly' ]; then
    break_if_down nightly-tag
    [ -n "$current_nightly" ] || not_found
    answer "{\"object\":{\"sha\":\"$current_nightly\"}}"
  elif [ "$*" = 'api --include repos/o/r/releases/tags/nightly' ]; then
    [ -n "$current_nightly" ] || not_found
    answer '{"id":7}'
  elif [[ $* == 'api --include repos/o/r/releases/tags/v'* ]]; then
    break_if_down release
    [ "${endpoint##*/}" = "$released" ] || not_found
    answer '{"id":8}'
  elif [[ "$1 $2" == 'api --include' && $endpoint =~ $runs_pattern ]]; then
    break_if_down runs
    [ "${BASH_REMATCH[1]}" = nightly.yml ] || not_found
    answer "$(jq -Rsc --arg commit "${BASH_REMATCH[2]}" --argjson page "${BASH_REMATCH[3]}" '
      split("\n") | map(select(length > 0) | split(" ")) |
      map(select(.[0] == $commit and .[3] != "failed") | {id: (.[1] | tonumber), event: .[2]}) |
      {workflow_runs: .[($page - 1) * 100:$page * 100]}
    ' <<<"$history")"
  elif [[ "$1 $2 $3" == 'api --paginate --slurp' && $endpoint =~ $jobs_pattern ]]; then
    break_if_down jobs
    every_attempt=${BASH_REMATCH[2]}
    kind=$(awk -v id="${BASH_REMATCH[1]}" '$2 == id { print $4 }' <<<"$history")
    published=$(printf '{"jobs":[{"name":"tests / gate","conclusion":"success"}]},{"jobs":[{"name":"publish / %s","conclusion":"success"}]}' "$publish_job")
    skipped='{"jobs":[{"name":"tests / gate","conclusion":"success"},{"name":"publish","conclusion":"skipped"}]}'
    case $kind in
      passed) echo "[$published]" ;;
      skipped) echo "[$skipped]" ;;
      passed-then-skipped) echo "[${every_attempt:+$published,}$skipped]" ;;
      *) exit 2 ;;
    esac
  else
    echo "unexpected gh: $*" >&2
    exit 2
  fi
  exit 0
fi

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/repo"
ln -s "$here/test-promote.sh" "$work/bin/gh"
export PATH="$work/bin:$PATH" GITHUB_REPOSITORY=o/r GITHUB_OUTPUT="$work/output"
publish_job=$(python3 -I -c '
import sys, yaml
with open(sys.argv[1]) as workflow:
    print(yaml.safe_load(workflow)["jobs"]["publish"]["name"].replace("${{ inputs.channel }}", "nightly"))
' "$here/../workflows/publish-prerelease.yml")
export publish_job

cd "$work/repo"
git init --quiet
commit() {
  git -c user.name=test -c user.email=test@example.com commit --quiet --allow-empty -m "$1"
  git rev-parse HEAD
}
released_commit=$(commit released)
git tag v101.9.0
older=$(commit older)
current=$(commit current)
newer_release=$(commit 'a release after the nightly')
git tag v101.11.0
git tag 101.12.0
git update-ref refs/remotes/origin/main HEAD
git checkout --quiet --detach "$older"
off_branch=$(commit 'off the default branch')

failed=0
fail() {
  echo "FAIL: $1: exit $status, output $(<"$GITHUB_OUTPUT") $(<"$work/out") $(<"$work/err")" >&2
  failed=1
}
promote() {
  : >"$GITHUB_OUTPUT"
  status=0
  history=${history-$green} current_nightly=${current_nightly-$current} released=${released:-} down=${down:-} \
    "$here/promote.sh" "$1" "$2" "${workflow:-nightly.yml}" main >"$work/out" 2>"$work/err" || status=$?
}
passes() {
  local case=$1 commit=$4 version=$5 run=$6
  promote "$2" "$3"
  [ "$status" -eq 0 ] &&
    [ "$(<"$GITHUB_OUTPUT")" = "$(printf 'commit=%s\nversion=%s\ntag=v%s\nnightly-run-id=%s' "$commit" "$version" "$version" "$run")" ] ||
    fail "$case"
}
refuses() {
  local case=$1 message=$4
  promote "$2" "$3"
  [ "$status" -eq 1 ] && [ ! -s "$GITHUB_OUTPUT" ] && grep -q '^::error::' "$work/out" && grep -qF -- "$message" "$work/out" ||
    fail "$case"
}
stops() {
  local case=$1
  promote "$2" "$3"
  [ "$status" -ge 2 ] && [ ! -s "$GITHUB_OUTPUT" ] || fail "$case"
}

green="$current 20 schedule passed
$older 10 workflow_dispatch passed"

passes 'an empty nightly is the current prerelease' 101.10.0 '' "$current" 101.10.0 20
passes 'a named commit older than the current nightly' 101.10.0 "$older" "$older" 101.10.0 10
passes 'a short SHA gives the full one' 101.10.0 "${older:0:9}" "$older" 101.10.0 10
passes 'a version with a leading v' v101.10.0 "$older" "$older" 101.10.0 10
current_nightly='' passes 'a named commit without a current nightly' 101.10.0 "$older" "$older" 101.10.0 10
current_nightly='' refuses 'an empty nightly without a current one' 101.10.0 '' 'There is no nightly prerelease'

history='' refuses 'a commit without a nightly' 101.10.0 "$older" "No nightly passed on $older"
grep -qF 'run the nightly on main' "$work/out" || fail 'a refusal says what to do'
history="$older 10 schedule failed" refuses 'a commit whose nightly failed' 101.10.0 "$older" "No nightly passed on $older"
history="$current 20 schedule passed" refuses 'a green nightly on another commit' 101.10.0 "$older" "No nightly passed on $older"
history="$older 10 pull_request passed" refuses 'a green pull request run' 101.10.0 "$older" "No nightly passed on $older"
workflow=other.yml refuses 'a nightly workflow that does not exist' 101.10.0 "$older" 'no green run of other.yml'

history="$older 11 schedule skipped" refuses 'a green nightly that skipped' 101.10.0 "$older" "No nightly passed on $older"
history="$older 11 schedule skipped
$older 10 schedule passed" passes 'a skipped nightly after one that passed gives the one that passed' \
  101.10.0 "$older" "$older" 101.10.0 10
history="$older 10 schedule passed-then-skipped" passes 'a nightly that passed and skipped when run again' \
  101.10.0 "$older" "$older" 101.10.0 10
history="$older 11 workflow_dispatch passed
$older 10 schedule passed" passes 'of two nightlies that passed, the newest counts' 101.10.0 "$older" "$older" 101.10.0 11
history="$(for run in $(seq 210 -1 110); do echo "$older $run schedule skipped"; done)
$older 10 schedule passed" passes 'a nightly that passed before a hundred skipped ones' 101.10.0 "$older" "$older" 101.10.0 10

refuses 'a commit off the default branch' 101.10.0 "$off_branch" "$off_branch is not a commit on the default branch main"
refuses 'an unknown commit' 101.10.0 0123456789 '0123456789 is not a commit on the default branch main'
refuses 'a branch name for a commit' 101.10.0 main "not 'main'"
git tag abcdef1 "$older"
refuses 'a tag that looks like a commit' 101.10.0 abcdef1 'abcdef1 is not a commit on the default branch main'

for version in 101.10 101.10.0-rc.1 101.10.0+5 0101.10.0 vv101.10.0 ''; do
  refuses "the version '$version'" "$version" "$older" 'The version must be X.Y.Z, such as 100.0.0, not'
done
for version in 0.1.0 v0.1.0 99.9.9; do
  down=nightly-tag refuses "the version $version, before the nightly is looked up" "$version" '' \
    "The version must be 100.0.0 or higher, not ${version#v}: releases are numbered {EPOCH * 100 + MAJOR}.MINOR.PATCH, starting at 100.0.0."
done
refuses 'a version below the last stable release' 101.8.9 "$older" 'not higher than v101.9.0'
refuses 'the version of the last stable release' 101.9.0 "$older" "The tag v101.9.0 already exists on $released_commit"
refuses 'a tag on a later commit' 101.11.0 "$older" "The tag v101.11.0 already exists on $newer_release"
refuses 'a later tag without a v' 101.12.0 "$older" "The tag 101.12.0 already exists on $newer_release"

git tag v101.10.0 "$older"
passes 'a tag on the same commit without a release' 101.10.0 "$older" "$older" 101.10.0 10
released=v101.10.0 refuses 'a tag on the same commit with a release' 101.10.0 "$older" 'v101.10.0 is already released'
git tag v101.10.1 "$older"
refuses 'an unreleased tag below another on the same commit' 101.10.0 "$older" 'not higher than v101.10.1'
git tag -d v101.10.0 v101.10.1 >/dev/null

down=nightly-tag stops 'a failed lookup of the current nightly' 101.10.0 ''
for lookup in release runs jobs; do
  down=$lookup stops "a failed lookup of the $lookup" 101.10.0 "$older"
done
git tag -d v101.9.0 v101.11.0 101.12.0 >/dev/null
passes 'the first release of a repo without a stable tag' 100.0.0 "$older" "$older" 100.0.0 10
git tag 0.0.0 "$released_commit"
passes 'the first release of a repo whose only stable tag is 0.0.0' 100.0.0 "$older" "$older" 100.0.0 10
git update-ref -d refs/remotes/origin/main
stops 'a checkout without the default branch' 101.10.0 "$older"

exit "$failed"
