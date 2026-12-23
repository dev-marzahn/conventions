#!/usr/bin/env bash
set -euo pipefail

appimage=$1
interval_seconds=${START_ONCE_INTERVAL_SECONDS:-1}
work=$(mktemp -d)
log="$work/app.log"
mkdir "$work/home" "$work/tmp"

env -u XDG_CONFIG_HOME -u XDG_DATA_HOME -u XDG_CACHE_HOME -u XDG_STATE_HOME HOME="$work/home" TMPDIR="$work/tmp" \
  setsid "$appimage" --appimage-extract-and-run >"$log" 2>&1 &
runtime=$!

signal_all() {
  kill "-$1" -- "-$runtime" 2>/dev/null
}

clean_up() {
  signal_all KILL || true
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "::error::$1" >&2
  cat "$log" >&2
  exit 1
}

require_running() {
  local status=0
  kill -0 "$runtime" 2>/dev/null && return
  wait "$runtime" || status=$?
  fail "The app exited with status $status within 10 seconds of its start"
}

until pgrep --parent "$runtime" >/dev/null; do
  require_running
  sleep 0.1
done
for _ in {1..10}; do
  sleep "$interval_seconds"
  require_running
done

signal_all TERM || require_running
for _ in {1..10}; do
  if ! signal_all 0; then
    echo 'The AppImage started, ran for 10 seconds and ended on SIGTERM'
    exit 0
  fi
  sleep "$interval_seconds"
done
fail 'The app was still running 10 seconds after SIGTERM'
