#!/usr/bin/env bash

native_path() {
  echo "$1"
}

start_app() {
  set -m
  "${environment[@]}" JAVA_TOOL_OPTIONS="$java_options" "$@" &
  app=$!
  set +m
}

app_runs() {
  kill -0 "$app" 2>/dev/null
}

anything_runs() {
  kill -0 -- "-$app" 2>/dev/null
}

read_exit_status() {
  exit_status=0
  wait "$app" || exit_status=$?
}

kill_everything() {
  kill -KILL -- "-$app" 2>/dev/null || true
}
