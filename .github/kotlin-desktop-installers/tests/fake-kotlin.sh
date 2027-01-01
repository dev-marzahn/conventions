#!/usr/bin/env bash
set -euo pipefail

echo "ran $* for $CONVENTIONS_CHANNEL $CONVENTIONS_VERSION"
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
