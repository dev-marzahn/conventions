#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 5 ] || { echo 'check-health: usage: check-health.sh <image> <architecture> <port> <path> <seconds>' >&2; exit 2; }
image=$1
arch=$2
port=$3
path=$4
seconds=$5

container=$(docker create --platform "linux/$arch" --publish "127.0.0.1::$port" "$image")
trap 'docker rm --force --volumes "$container" >/dev/null' EXIT

fail() {
  echo "::group::The log of $image on linux/$arch" >&2
  docker logs "$container" >&2 2>&1
  echo '::endgroup::' >&2
  echo "::error::$image on linux/$arch $*" >&2
  exit 1
}

healthy() {
  local address status
  address=$(docker port "$container" "$port/tcp" 2>/dev/null) &&
    status=$(curl --silent --globoff --output /dev/null --max-time 5 --write-out '%{http_code}' "http://$address$path") &&
    [[ $status == 2?? ]]
}

docker start "$container" >/dev/null || fail 'did not start'
deadline=$((SECONDS + seconds))
while [ "$SECONDS" -lt "$deadline" ]; do
  [ "$(docker inspect --format '{{.State.Running}}' "$container")" = true ] ||
    fail "stopped with exit code $(docker inspect --format '{{.State.ExitCode}}' "$container") before $path answered on port $port"
  if healthy; then
    echo "$path answered on port $port of $image on linux/$arch"
    exit 0
  fi
  sleep 1
done
fail "did not answer $path on port $port with a 2xx status within $seconds seconds"
