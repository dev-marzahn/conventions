tests=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
work=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$work"' EXIT

mkdir "$work/bin" "$work/temp"
for tool in sudo apt-get apt-cache bun; do ln -s "$tests/fake-tool.sh" "$work/bin/$tool"; done
export PATH="$work/bin:$PATH" CALLS="$work/calls" RUNNER_TEMP="$work/temp" GITHUB_WORKSPACE="$work/runner/repo" \
  GITHUB_STEP_SUMMARY="$work/summary" GITHUB_REPOSITORY=o/r RUNNER_OS=Linux RUNNER_ARCH=X64

failed=0
start_case() { case=$1; echo "case: $case"; }
complain() { echo "FAIL: $case: $*" >&2; failed=1; }

commit() {
  git add .
  git -c user.name=t -c user.email=t@example.com -c commit.gpgSign=false commit -q --allow-empty -m "$1"
  git rev-parse HEAD
}

job_failed=10
run_workflow() {
  local file=$1 event=$2 expected=$3 status=0
  start_case "$4"
  : >"$CALLS"
  : >"$GITHUB_STEP_SUMMARY"
  python3 -I "$tests/run-steps.py" "$tests/../../workflows/$file" "$GITHUB_WORKSPACE" \
    "$event" "${@:5}" >"$work/out" 2>&1 || status=$?
  case $expected in
    passes) [ "$status" -eq 0 ] || complain "exit $status: $(<"$work/out")" ;;
    fails) [ "$status" -eq "$job_failed" ] || complain "exit $status: $(<"$work/out")" ;;
  esac
}
log_has() { grep -qF -- "$1" "$work/out" || complain "no '$1' in the log: $(<"$work/out")"; }
log_lacks() { ! grep -qF -- "$1" "$work/out" || complain "'$1' in the log: $(<"$work/out")"; }
calls_are() { [ "$(<"$CALLS")" = "$1" ] || complain "expected the calls $1, got $(<"$CALLS")"; }
