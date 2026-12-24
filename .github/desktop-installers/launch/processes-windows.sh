#!/usr/bin/env bash

native_path() {
  cygpath -m "$1"
}

start_app() {
  local roaming=$home/AppData/Roaming local_data=$home/AppData/Local
  mkdir -p "$roaming" "$local_data" "$work/processes"
  environment+=(USERPROFILE="$(native_path "$home")")
  environment+=(APPDATA="$(native_path "$roaming")" LOCALAPPDATA="$(native_path "$local_data")")
  "${environment[@]}" APP_JAVA_TOOL_OPTIONS="$java_options" \
    java -cp "$(native_path "$agent")" ProcessTree "$(native_path "$work/processes")" "$(native_path "$1")" &
  app=$!
}

app_runs() {
  anything_runs && [ ! -e "$work/processes/exit-status" ]
}

anything_runs() {
  kill -0 "$app" 2>/dev/null
}

read_exit_status() {
  exit_status=0
  if [ -e "$work/processes/exit-status" ]; then
    exit_status=$(<"$work/processes/exit-status")
  else
    wait "$app" || exit_status=$?
  fi
}

kill_everything() {
  touch "$work/processes/kill"
}
