#!/usr/bin/env bash
set -euo pipefail

refuse() {
  echo "::error::$1"
  exit 1
}

[[ $CHANNEL =~ ^(canary|nightly)$ ]] || refuse "channel must be canary or nightly, not $CHANNEL"
[[ $MONKEY_EVENTS =~ ^[0-9]+$ ]] || refuse "monkey-events must be a whole number, not $MONKEY_EVENTS"
[[ $MONKEY_SEED =~ ^[0-9]+$ ]] || refuse "monkey-seed must be a whole number, not $MONKEY_SEED"
