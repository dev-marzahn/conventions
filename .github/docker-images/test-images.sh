#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
port=$((20000 + RANDOM % 20000))
registry=$(docker run --detach --rm --env "REGISTRY_HTTP_ADDR=:$port" --publish "127.0.0.1:$port:$port" mirror.gcr.io/library/registry:3.0.0)
export BUILDX_BUILDER="docker-images-test-$port"
cleanup() {
  docker buildx rm "$BUILDX_BUILDER" >/dev/null 2>&1 || true
  docker stop "$registry" >/dev/null
  docker images --quiet "localhost:$port/*/*" | xargs docker image rm --force >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT
docker buildx create --bootstrap --name "$BUILDX_BUILDER" --driver docker-container --driver-opt "network=container:$registry" >/dev/null

"$here/install-regctl.sh" "$work/bin"
export PATH="$work/bin:$PATH" REGCTL_CONFIG="$work/regctl.json"
regctl registry set --skip-check --tls disabled "localhost:$port"
curl --silent --fail --output /dev/null --retry 30 --retry-delay 1 --retry-all-errors "http://localhost:$port/v2/"

unset BUILD_SECRET
cp -R "$here/fixture" "$work/repository"
cd "$work/repository"

version=102.11.0+5.abc1234
commit=0123456789abcdef0123456789abcdef01234567
url=https://github.com/o/r
case $(uname -m) in
  x86_64) native=amd64 ;;
  *) native=arm64 ;;
esac

failed=0
check() {
  if [ "$2" = "$3" ]; then
    echo "ok: $1"
  else
    printf 'FAIL: %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3" >&2
    failed=1
  fi
}

plan() { "$here/plan.sh" "localhost:$port/o" "$version" nightly "$1"; }
leave_only_the_layer_cache_of_earlier_builds() { docker buildx prune --all --force >/dev/null; }
build() {
  leave_only_the_layer_cache_of_earlier_builds || return 1
  "$here/build.sh" "$(jq --compact-output '.[0]' <<<"$1")" "$2" "type=registry,ref=localhost:$port/cache/" 2>"$work/build.log" ||
    { cat "$work/build.log" >&2; return 1; }
}
stamp() { "$here/stamp.sh" "$image" "$1" "$2" nightly "$commit" "$url"; }
manifest_of() { regctl manifest get --format raw-body "$image@$1"; }
config_of() { regctl blob get "$image" "$(manifest_of "$1" | jq --raw-output .config.digest)"; }
layers_of() { manifest_of "$1" | jq --compact-output '[.layers[].digest]'; }
run() { docker run --rm --quiet --platform "linux/$native" "$image@$1" "${@:2}"; }

image="localhost:$port/o/app"

planned=$(plan '[{"name": "app"}, {"name": "app", "tag-suffix": "-custom", "target": "customized"}]')
mkdir "$work/digests"
for id in 0 1; do
  for arch in amd64 arm64; do
    built=$(build "$(jq --compact-output --argjson id "$id" '[.[$id]]' <<<"$planned")" "$arch")
    stamp "$built" "$version" >"$work/digests/$id-$arch"
  done
done
record=$("$here/record.sh" "$planned" "$work/digests" "$commit" "$version" nightly)
check 'the record names the commit, version, channel and both images' \
  "[\"$commit\",\"$version\",\"nightly\",[[\"$image\",\"\"],[\"$image\",\"-custom\"]]]" \
  "$(jq --compact-output '[.commit, .version, .channel, [.images[] | [.image, ."tag-suffix"]]]' <<<"$record")"
for id in 0 1; do
  check "the digest of image $id holds its two platforms and nothing else" \
    "linux/amd64 $(<"$work/digests/$id-amd64") linux/arm64 $(<"$work/digests/$id-arm64")" \
    "$(manifest_of "$(jq --raw-output ".images[$id].digest" <<<"$record")" |
      jq --raw-output '[.manifests[] | "\(.platform.os)/\(.platform.architecture) \(.digest)"] | join(" ")')"
done
check 'recording again gives the same digests' "$record" \
  "$("$here/record.sh" "$planned" "$work/digests" "$commit" "$version" nightly)"
check 'the registry has no tag' null "$(curl --silent "http://localhost:$port/v2/o/app/tags/list" | jq .tags)"

plain=$(<"$work/digests/0-$native")
check 'a running image reports its version and channel, which its Dockerfile never names' \
  "APP_CHANNEL=nightly APP_VERSION=$version" "$(run "$plain" env | grep '^APP_' | sort | paste -sd ' ' -)"
check 'the labels name the version, the commit and the repository' "[\"$commit\",\"$url\",\"$version\"]" \
  "$(config_of "$plain" | jq --compact-output '.config.Labels | [
    ."org.opencontainers.image.revision", ."org.opencontainers.image.source", ."org.opencontainers.image.version"]')"

customized=$(build "$(plan '[{"name": "app", "target": "customized"}]')" "$native")
stamped=$(stamp "$customized" "$version")
check 'the version replaces the one in the Dockerfile and nothing else in the config changes' \
  "$(config_of "$customized" | jq --sort-keys --arg version "$version" --arg commit "$commit" --arg url "$url" '
    .config.Env = [.config.Env[0], "APP_VERSION=\($version)", "KEPT=yes", "APP_CHANNEL=nightly"]
    | .config.Labels = {
        kept: "yes", "org.opencontainers.image.version": $version,
        "org.opencontainers.image.revision": $commit, "org.opencontainers.image.source": $url
      }')" \
  "$(config_of "$stamped" | jq --sort-keys .)"
check 'the ONBUILD trigger stays on the image' '["RUN touch /triggered"]' \
  "$(config_of "$stamped" | jq --compact-output .config.OnBuild)"
check 'the ONBUILD trigger did not run' "$(layers_of "$customized")" "$(layers_of "$stamped")"

random=$(plan '[{"name": "app", "target": "random"}]')
first=$(stamp "$(build "$random" "$native")" "$version")
next=$(stamp "$(build "$random" "$native")" 102.11.0+6.def5678)
check 'another version keeps every layer' "$(layers_of "$first")" "$(layers_of "$next")"
check 'another version is another image' different "$([ "$first" = "$next" ] || echo different)"

suffixed=$(plan '[{"name": "app", "tag-suffix": "-web", "target": "random"}]')
before=$(build "$suffixed" "$native")
build "$(plan '[{"name": "app-web"}]')" "$native" >/dev/null
check 'an image whose name reads like another name and suffix leaves its layers cached' \
  "$(layers_of "$before")" "$(layers_of "$(build "$suffixed" "$native")")"

greeting='two words, a comma
and "a second line"'
mkdir docker
mv Dockerfile docker/app.Dockerfile
arguments=$(jq --null-input --arg greeting "$greeting" \
  '[{name: "app", dockerfile: "docker/app.Dockerfile", target: "arguments", "build-args": {GREETING: $greeting}}]')
check 'an image takes its Dockerfile, target and build arguments' "$greeting" \
  "$(run "$(build "$(plan "$arguments")" "$native")" cat /greeting)"
mv docker/app.Dockerfile Dockerfile

secret_image=$(plan '[{"name": "app", "target": "secret", "build-secret-id": "token"}]')
md5_of() { printf '%s' "$1" | openssl dgst -md5 -r | cut -d ' ' -f 1; }
check 'a call without the secret builds' 'no secret' "$(run "$(build "$secret_image" "$native")" cat /secret-seen)"
export BUILD_SECRET='the first t0ken'
check 'an image that names no secret gets none' 'no secret' \
  "$(run "$(build "$(plan '[{"name": "app", "target": "secret"}]')" "$native")" cat /secret-seen)"
check 'a secret under another id is not read' 'no secret' \
  "$(run "$(build "$(plan '[{"name": "app", "target": "secret", "build-secret-id": "tokn"}]')" "$native")" cat /secret-seen)"
check 'a secret added after a build without it is read' "$(md5_of "$BUILD_SECRET")  -" \
  "$(run "$(build "$secret_image" "$native")" cat /secret-seen)"
export BUILD_SECRET='t0ken with, a comma'
seen=$(md5_of "$BUILD_SECRET")
with_secret=$(build "$secret_image" "$native")
check 'a changed secret is read' "$seen  -" "$(run "$with_secret" cat /secret-seen)"
{
  cat "$work/build.log"
  manifest_of "$with_secret"
  config_of "$with_secret"
  for layer in $(manifest_of "$with_secret" | jq --raw-output '.layers[].digest'); do
    regctl blob get "$image" "$layer" | gunzip
  done
} >"$work/everything"
check 'the search reaches the layers' found "$(grep -aqF "$seen" "$work/everything" && echo found)"
check 'the secret is in no layer, history or log' absent "$(grep -aqF "$BUILD_SECRET" "$work/everything" || echo absent)"
unset BUILD_SECRET
check 'a removed secret is gone from the image' 'no secret' "$(run "$(build "$secret_image" "$native")" cat /secret-seen)"

health() {
  local status=0
  "$here/check-health.sh" "$image@$1" "$native" 8080 "$2" "$3" >"$work/said" 2>&1 || status=$?
  echo "$status"
}
says() { check "$1" "$2" "$(grep -oF -- "$2" "$work/said" | head -n 1)"; }

health_on_a_virtual_clock() (
  sleep() {
    local server
    server=$(docker ps --quiet --filter "ancestor=$served")
    until docker exec "$server" wget -q -O /dev/null http://localhost:8080/health; do command sleep 0.1; done
    SECONDS=$((SECONDS + $1))
  }
  export served="$image@$1"
  export -f sleep
  health "$@"
)

check 'an image that answers passes' 0 "$(health "$plain" /health 30)"
check 'a health path is asked for as it is written' 0 "$(health "$plain" '/ready[1]' 30)"
check 'an image that answers with an error fails' 1 "$(health_on_a_virtual_clock "$plain" /missing 3)"
says 'the error says what did not answer' \
  "on linux/$native did not answer /missing on port 8080 with a 2xx status within 3 seconds"
says 'the log of the container is shown' 'response:404'
check 'an image that answers with a redirect fails' 1 "$(health_on_a_virtual_clock "$plain" /moved 3)"
says 'the log shows the redirect' 'response:302'
unstartable=$(build "$(plan '[{"name": "app", "target": "unstartable"}]')" "$native")
check 'an image that cannot start fails' 1 "$(health "$unstartable" /health 30)"
says 'the error says that it did not start' "::error::$image@$unstartable on linux/$native did not start"
check 'no container of it is left' '' "$(docker ps --all --quiet --filter "ancestor=$image@$unstartable")"
crashing=$(build "$(plan '[{"name": "app", "target": "crashing"}]')" "$native")
check 'an image that stops fails' 1 "$(health "$crashing" /health 30)"
says 'the error says that it stopped' "on linux/$native stopped with exit code 3 before /health answered on port 8080"
says 'the log of the stopped container is shown' 'the database is missing'

exit "$failed"
