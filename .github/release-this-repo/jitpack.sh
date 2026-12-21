#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::jitpack: $*" >&2; exit 1; }
[ $# -eq 3 ] || { echo 'jitpack: usage: jitpack.sh <owner/repo> <tag> <commit>' >&2; exit 2; }
repository=$1
tag=$2
commit=$3
jitpack=${JITPACK_URL:-https://jitpack.io}
wait_seconds=${JITPACK_WAIT_SECONDS:-1800}
interval_seconds=${JITPACK_INTERVAL_SECONDS:-20}
request_seconds=30
scripts=$(cd "$(dirname "$0")" && pwd)
. "$scripts/modules.sh"

group="com.github.${repository/\//.}"
repository_path="com/github/$repository"
build_log="$jitpack/$repository_path/$tag/build.log"

fetch() { curl --silent --show-error --fail --location --max-time "$request_seconds" "$1"; }

request_build() { curl --silent --output /dev/null --max-time "$request_seconds" "$build_log" || true; }

wait_for_build() {
  local deadline=$((SECONDS + wait_seconds)) build status=none
  while true; do
    if build=$(fetch "$jitpack/api/builds/com.github.$repository/$tag"); then
      status=$(jq -r '.status' <<<"$build" 2>/dev/null) || status='not JSON'
      case $status in
        ok) jq -r '.commit' <<<"$build"; return 0 ;;
        [Ee]rror*) die "JitPack failed to build $tag: $build_log" ;;
      esac
    fi
    ((SECONDS + interval_seconds < deadline)) || die "JitPack did not finish building $tag in $wait_seconds s (last status: $status): $build_log"
    echo "jitpack: $tag is $status after $SECONDS s" >&2
    sleep "$interval_seconds"
  done
}

resolve() {
  local module=$1 pom element
  local coordinates="$group:$module:$tag"
  pom=$(fetch "$jitpack/$repository_path/$module/$tag/$module-$tag.pom") || die "$coordinates does not resolve"
  for element in "<groupId>$group</groupId>" "<artifactId>$module</artifactId>" "<version>$tag</version>"; do
    grep -Fq "$element" <<<"$pom" || die "the POM of $coordinates lacks $element"
  done
  printf -- '- `%s`\n' "$coordinates"
}

request_build
built=$(wait_for_build)
[ "$built" = "$commit" ] || die "JitPack built $tag from $built, but the tag is $commit"

resolved=$(for module in "${modules[@]}"; do resolve "$module"; done)

printf '### JitPack\n\n'
printf 'Built from `%s`: [JitPack page](%s/#%s/%s), [build log](%s)\n\n' "$commit" "$jitpack" "$repository" "$tag" "$build_log"
printf 'Resolves:\n\n%s\n' "$resolved"
