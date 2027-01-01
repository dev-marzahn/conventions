#!/usr/bin/env bash
set -euo pipefail

echo "ran $* for $CONVENTIONS_CHANNEL $CONVENTIONS_VERSION"

check_project() {
  case $* in
    '-- noDemo' | '-- licenses' | --help) ;;
    '-- broken') echo 'broken found a problem'; exit 1 ;;
    *) echo "ERROR: Unknown check '${*: -1}'"; exit 1 ;;
  esac
}
if [ "$1" = check ]; then
  check_project "${@:2}"
  exit 0
fi

leave_dmg() {
  local volume
  mkdir -p "build/tasks/$1"
  volume=$(mktemp -d)
  mkdir "$volume/My App.app"
  tar -cf "build/tasks/$1/My App-$CONVENTIONS_VERSION.dmg" -C "$volume" .
  rm -r "$volume"
}

case $(<outcome-of-build) in
  'leaves a DMG') leave_dmg _app_dmgJvm ;;
  'leaves two DMGs') leave_dmg _app_dmgJvm; leave_dmg _other_dmgJvm ;;
  'leaves no DMG') ;;
  'fails after the DMG') leave_dmg _app_dmgJvm; exit 1 ;;
esac
