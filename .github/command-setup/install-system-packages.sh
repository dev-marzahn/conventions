#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

read -rd '' -a names <<<"$SYSTEM_PACKAGES" || true
[ "${#names[@]}" -gt 0 ] || { echo 'No system packages to install.'; exit 0; }

sudo apt-get update -qq
unknown=$(comm -23 <(printf '%s\n' "${names[@]}" | sort -u) <(apt-cache pkgnames | sort -u))
if [ -n "$unknown" ]; then
  echo "::error::system-packages names what is no Ubuntu package: ${unknown//$'\n'/ }"
  exit 1
fi
sudo env DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends "${names[@]}"
