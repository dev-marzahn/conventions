#!/usr/bin/env bash
set -euo pipefail

vite_plus_install=$1
repo=$2

cp -R "$(dirname "$0")/fixture/." "$repo"
ln -s "$vite_plus_install/node_modules" "$repo/node_modules"
mkdir -p "$repo/packages/app/node_modules/@fixture"
ln -s ../../../lib "$repo/packages/app/node_modules/@fixture/lib"
