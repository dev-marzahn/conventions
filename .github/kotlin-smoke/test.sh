#!/usr/bin/env bash
set -euo pipefail

stand_in_for_kotlin() {
  echo "kotlin $*"
  case $KOTLIN in
    shrinks) mkdir -p "$(dirname "$MAPPING")" && echo 'a.b -> c:' >"$MAPPING" ;;
    *) exit "$KOTLIN" ;;
  esac
}

stand_in_for_timeout() {
  case $* in
    "--kill-after=60 $WALK_LIMIT_SECONDS ./kotlin "*)
      shift 2
      "$@" || exit
      exit "$TIMEOUT"
      ;;
    '30 adb '*)
      shift
      exec "$@"
      ;;
    *)
      echo "timeout got $*"
      exit 125
      ;;
  esac
}

stand_in_for_adb() {
  case $DEVICE in
    answers) printf 'TestRunner: line %d\n' 1 2 3 4 5 6 ;;
    is-gone) exit 1 ;;
  esac
}

case ${0##*/} in
  kotlin) stand_in_for_kotlin "$@"; exit ;;
  adb) stand_in_for_adb; exit ;;
  timeout) stand_in_for_timeout "$@" ;;
esac

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/project"
ln -s "$here/test.sh" "$work/bin/adb"
ln -s "$here/test.sh" "$work/bin/timeout"
ln -s "$here/test.sh" "$work/project/kotlin"
cd "$work/project"
export PATH="$work/bin:$PATH" GITHUB_ENV="$work/env" MODULE=app WALK_MODULE=walk VARIANT=smoke WALK_LIMIT_SECONDS=1200 \
  TIMEOUT=0 MAPPING=build/tasks/_app_codeAndroidSmoke/mapping.txt

failed=0
complain() {
  echo "FAIL: $1" >&2
  failed=1
}

run() {
  local script=$1 case=$2 expected_status=$3 expected_log=$4 status=0
  : >"$GITHUB_ENV"
  "$here/$script" >"$work/log" 2>&1 || status=$?
  [ "$status" -eq "$expected_status" ] || complain "$case: exit $status instead of $expected_status"
  [ "$(<"$work/log")" = "$expected_log" ] || complain "$case: the log is $(<"$work/log")"
}

builds='kotlin build -m app -m walk -v smoke'
not_shrunk="::error::The build did not shrink the variant smoke of the module app: there is no $MAPPING. Base the variant on release."
KOTLIN=0 run build.sh 'a build that does not shrink the app' 1 "$builds
$not_shrunk"
mkdir -p "$(dirname "$MAPPING")"
echo 'old.a -> b:' >"$MAPPING"
KOTLIN=0 run build.sh 'a build that does not shrink the app, after one that did' 1 "$builds
$not_shrunk"
KOTLIN=3 run build.sh 'a build that fails' 3 "$builds"
KOTLIN=shrinks run build.sh 'a build that shrinks the app' 0 "$builds"
[ "$(<"$GITHUB_ENV")" = "R8_MAPPINGS=./$MAPPING" ] || complain "the judge gets $(<"$GITHUB_ENV")"

walks='kotlin test -m walk -v smoke'
KOTLIN=0 run walk.sh 'a walk that passes' 0 "$walks"
KOTLIN=1 run walk.sh 'a walk that fails' 1 "$walks"
ended_at_limit='The walk was ended at its limit of 1200 seconds. Its last test lines on the device:'
last_lines=$(printf 'TestRunner: line %d\n' 2 3 4 5 6)
KOTLIN=0 TIMEOUT=124 DEVICE=answers run walk.sh 'a walk that hangs' 124 "$walks

$ended_at_limit
$last_lines"
KOTLIN=0 TIMEOUT=137 DEVICE=answers run walk.sh 'a walk that hangs and ignores the request to end' 137 "$walks

$ended_at_limit
$last_lines"
KOTLIN=0 TIMEOUT=124 DEVICE=is-gone run walk.sh 'a walk that hangs on a device that is gone' 124 "$walks

$ended_at_limit
The device did not answer."

exit "$failed"
