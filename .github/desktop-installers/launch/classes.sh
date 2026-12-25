#!/usr/bin/env bash

class_check_seconds=${CLASS_CHECK_SECONDS:-300}

check_classes() {
  local report=$work/classes started=$SECONDS problem="the app's classes could not be checked" verdict finding
  start_with_agent every-class.jar "$report"
  while [ ! -e "$report" ] && anything_runs; do
    if [ $((SECONDS - started)) -ge "$class_check_seconds" ]; then
      problem+=" within $class_check_seconds seconds"
      break
    fi
    sleep "$pause_seconds"
  done
  stop_app
  require_java_instrument
  if [ ! -e "$report" ]; then
    print_output "$name"
    report_error "$problem"
    return
  fi
  while read -r verdict finding; do
    case $verdict in
      refused) report_error "$finding" ;;
      unchecked) echo "$name: $finding" ;;
    esac
  done <"$report"
  echo "$name: loading the app's classes took $((SECONDS - started)) seconds"
}
