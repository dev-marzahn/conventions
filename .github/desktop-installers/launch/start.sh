#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'start: usage: start.sh <installer> <directory-of-the-agents>' >&2; exit 2; }
installer=$(cd "$(dirname "$1")" && pwd)/${1##*/}
agents=$2
name=${installer##*/}
format=${name##*.}

first_screen_seconds=${FIRST_SCREEN_SECONDS:-90}
seconds_after_first_screen=${SECONDS_AFTER_FIRST_SCREEN:-5}
end_seconds=${END_SECONDS:-10}
pause_seconds=0.5

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
log=$work/app.log
home=$work/home
signals=$work/signals
mkdir "$home" "$signals" "$work/installed" "$work/tmp"
app=
failed=0

environment=(env -u XDG_CONFIG_HOME -u XDG_DATA_HOME -u XDG_CACHE_HOME -u XDG_STATE_HOME)
environment+=(HOME="$home" CFFIXED_USER_HOME="$home" TMPDIR="$work/tmp")

source "$here/classes.sh"
case $format in
  msi) source "$here/processes-windows.sh" ;;
  *) source "$here/processes-unix.sh" ;;
esac

stop_app() {
  [ -n "$app" ] || return 0
  kill_everything
  wait "$app" 2>/dev/null || true
  app=
}

clean_up() {
  stop_app
  rm -rf "$work" || echo "Could not remove $work"
}
trap clean_up EXIT

print_output() {
  local resume_commands=${work##*/}
  echo "::group::The output of $1"
  echo "::stop-commands::$resume_commands"
  cat "$log"
  echo
  echo "::$resume_commands::"
  echo '::endgroup::'
}

report_error() {
  echo "::error::$name: $1"
  failed=1
}

fail() {
  stop_app
  print_output "$name"
  report_error "$1"
  exit "$failed"
}

require_java_instrument() {
  if grep -qE 'Module java\.instrument (not found|may be missing)' "$log"; then
    fail "the app's runtime lacks the module java.instrument: add it to modules(...) in nativeDistributions"
  fi
}

require_healthy() {
  local state=running failure exit_status
  app_runs || state=ended
  failure=$(awk -f "$here/failure.awk" "$log")
  if [ -n "$failure" ]; then
    sleep "$pause_seconds"
    fail "$failure"
  fi
  if [ "$state" = ended ]; then
    read_exit_status
    fail "the app exited with status $exit_status before it was asked to end"
  fi
}

program=$("$here/install.sh" "$installer" "$work/installed" 2>"$log") || fail 'the app could not be installed'
print_output "installing $name"

command=("$program")
case $format in
  deb) command=(xvfb-run --auto-servernum "$program") ;;
  AppImage) command=(xvfb-run --auto-servernum "$program" --appimage-extract-and-run) ;;
esac

start_with_agent() {
  local java_options
  java_options="-javaagent:\"$(native_path "$agents/$1")\"=\"$(native_path "$2")\""
  java_options+=" -Duser.home=\"$(native_path "$home")\""
  start_app "$java_options" "${command[@]}" >"$log" 2>&1 </dev/null
}

check_classes

start_with_agent first-screen.jar "$signals"
started=$SECONDS
until [ -e "$signals/first-screen" ]; do
  require_healthy
  [ $((SECONDS - started)) -lt "$first_screen_seconds" ] ||
    fail "the app did not draw its first screen within $first_screen_seconds seconds"
  sleep "$pause_seconds"
done
drawn=$SECONDS

while [ $((SECONDS - drawn)) -lt "$seconds_after_first_screen" ]; do
  require_healthy
  sleep "$pause_seconds"
done
require_healthy

touch "$signals/end"
asked=$SECONDS
while anything_runs; do
  [ $((SECONDS - asked)) -lt "$end_seconds" ] ||
    fail "the app was still running $end_seconds seconds after it was asked to end"
  sleep "$pause_seconds"
done

echo "$name: the app drew its first screen after $((drawn - started)) seconds and ended when it was asked to"
exit "$failed"
