#!/usr/bin/env bash

native_path() {
  cygpath -m "$1"
}

roaming=$home/AppData/Roaming
local_data=$home/AppData/Local
mkdir -p "$roaming" "$local_data"
environment+=(USERPROFILE="$(native_path "$home")")
environment+=(APPDATA="$(native_path "$roaming")" LOCALAPPDATA="$(native_path "$local_data")")
process_tree=(java -cp "$(native_path "$agents/classes")" ProcessTree "$(native_path "$work/processes")")

start_app() {
  local java_options=$1 program=$2
  rm -rf "$work/processes"
  mkdir "$work/processes"
  "${environment[@]}" APP_JAVA_TOOL_OPTIONS="$java_options" "${process_tree[@]}" "$(native_path "$program")" &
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
