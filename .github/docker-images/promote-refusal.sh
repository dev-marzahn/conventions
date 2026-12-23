#!/usr/bin/env bash

export another_nightly='Run the nightly again on the default branch and promote the commit it passes on.'

refuse() {
  echo "::error::$* No image is promoted." >&2
  exit 1
}
