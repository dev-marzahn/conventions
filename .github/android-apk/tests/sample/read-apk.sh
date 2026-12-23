#!/usr/bin/env bash

build_tools=${ANDROID_HOME:?}/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -n 1)

signer_of() {
  "$build_tools/apksigner" verify --print-certs "$1" | sed -n 's/.*certificate SHA-256 digest: //p'
}

version_of() {
  "$build_tools/aapt2" dump badging "$1" | sed -n "s/^package: .* versionCode='\([^']*\)' versionName='\([^']*\)'.*/\1 \2/p"
}

manifest_of() {
  "$build_tools/aapt2" dump xmltree --file AndroidManifest.xml "$1"
}
