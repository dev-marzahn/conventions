#!/usr/bin/env bash

build_tools=${ANDROID_HOME:?}/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -n 1)

refuse() {
  echo "::error::$1" >&2
  exit 1
}

check_apk() {
  local apk=$1 version=$2 file version_name
  file=$(basename "$apk")
  "$build_tools/apksigner" verify "$apk" >&2 ||
    refuse "$file is unsigned or its signature does not verify"
  version_name=$("$build_tools/aapt2" dump badging "$apk" |
    sed -n "s/^package: .* versionName='\([^']*\)'.*/\1/p")
  [ "$version_name" = "$version" ] ||
    refuse "$file has versionName '$version_name', expected '$version'"
}

check_mapping() {
  [ -f "$1" ] || refuse "The build left no mapping file at $1"
}
