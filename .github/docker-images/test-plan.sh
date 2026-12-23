#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
version=102.11.0+5.abc1234
failed=0

plan() {
  "$here/plan.sh" ghcr.io/o "$version" "${channel:-nightly}" "$1" >"$work/planned" 2>"$work/said"
}

refuses() {
  local case=$1 images=$2 expected=$3
  if plan "$images" || [ -s "$work/planned" ] || [ "$(<"$work/said")" != "::error::$expected" ]; then
    printf 'FAIL: %s\n  expected: ::error::%s\n  said:     %s%s\n' "$case" "$expected" "$(<"$work/said")" "$(<"$work/planned")" >&2
    failed=1
  else
    echo "ok: refuses $case"
  fi
}

plans() {
  local case=$1 images=$2 query=$3
  if plan "$images" && jq --exit-status "$query" "$work/planned" >/dev/null; then
    echo "ok: plans $case"
  else
    printf 'FAIL: %s: planned %s%s\n' "$case" "$(<"$work/planned")" "$(<"$work/said")" >&2
    failed=1
  fi
}

name_rule='name must be lowercase letters and digits, with dots, underscores or dashes only between them'
refuses 'text that is no JSON' '[{"name": "app"}' 'images is not valid JSON'
refuses 'an object in place of the list' '{"name": "app"}' 'images must be a list of at least one image'
refuses 'an empty list' '[]' 'images must be a list of at least one image'
refuses 'an entry that is no object' '["app"]' 'images[0] must be an object, not "app"'
refuses 'an entry without a name' '[{"name": "app"}, {"target": "web"}]' 'images[1] has no name'
refuses 'a name in capitals' '[{"name": "App"}]' "images[0] (\"App\") $name_rule, not \"App\""
refuses 'a name with an owner' '[{"name": "o/app"}]' "images[0] (\"o/app\") $name_rule, not \"o/app\""
refuses 'a name with a line break after it' '[{"name": "app\n"}]' "images[0] (\"app\\n\") $name_rule, not \"app\\n\""
refuses 'a name with an escaped line break' '[{"name": "app%0A"}]' \
  "images[0] (\"app%250A\") $name_rule, not \"app%250A\""
refuses 'a duplicate name' '[{"name": "app"}, {"name": "web"}, {"name": "app", "tag-suffix": ""}]' \
  'images[2] ("app") has the same name and tag-suffix as images[0] ("app")'
refuses 'a duplicate name and suffix' '[{"name": "app", "tag-suffix": "-a"}, {"name": "app", "tag-suffix": "-a"}]' \
  'images[1] ("app-a") has the same name and tag-suffix as images[0] ("app-a")'
refuses 'an unknown key' '[{"name": "app", "healthpath": "/"}]' 'images[0] ("app") has the unknown key "healthpath"'
refuses 'a port without a path' '[{"name": "app", "port": 80}]' 'images[0] ("app") has a port but no health-path'
refuses 'a path without a port' '[{"name": "app", "health-path": "/"}]' 'images[0] ("app") has a health-path but no port'
refuses 'a port that is no number' '[{"name": "app", "port": "80", "health-path": "/"}]' \
  'images[0] ("app") port must be a number from 1 to 65535, not "80"'
refuses 'a port out of range' '[{"name": "app", "port": 65536, "health-path": "/"}]' \
  'images[0] ("app") port must be a number from 1 to 65535, not 65536'
refuses 'a health path without its slash' '[{"name": "app", "port": 80, "health-path": "health"}]' \
  'images[0] ("app") health-path must be a path that starts with a slash, not "health"'
refuses 'a suffix without its dash' '[{"name": "app", "tag-suffix": "runtime"}]' \
  'images[0] ("appruntime") tag-suffix must be a dash and up to 60 letters, digits, dots, underscores or dashes, not "runtime"'
refuses 'a build argument that is no string' '[{"name": "app", "build-args": {"DEBUG": true}}]' \
  'images[0] ("app") build-args must be an object of argument names and strings, not {"DEBUG":true}'
refuses 'a secret id that adds an option' '[{"name": "app", "build-secret-id": "a,src=/etc/passwd"}]' \
  'images[0] ("app") build-secret-id must be letters, digits, dots, underscores or dashes, not "a,src=/etc/passwd"'
refuses 'a context that is an option' '[{"name": "app", "context": "--push"}]' \
  'images[0] ("app") context must be a path, not "--push"'
refuses 'every wrong entry at once' '[{"name": "app", "port": 80}, {"name": "web", "tags": []}]' \
  'images[0] ("app") has a port but no health-path
::error::images[1] ("web") has the unknown key "tags"'
channel=release refuses 'a channel that is not built' '[{"name": "app"}]' 'channel must be canary or nightly, not release'
version='' refuses 'an empty version' '[{"name": "app"}]' 'version must look like 102.11.0+5.abc1234, not '

plans 'the defaults' '[{"name": "app"}]' '. == [{
  id: 0, name: "app", image: "ghcr.io/o/app", "tag-suffix": "", context: ".", dockerfile: "./Dockerfile", target: "",
  "build-args": {}, port: 0, "health-path": "", "build-secret-id": ""
}]'
plans 'one name under two suffixes' '[{"name": "app"}, {"name": "app", "tag-suffix": "-runtime"}]' \
  'map([.id, .image, ."tag-suffix"]) == [[0, "ghcr.io/o/app", ""], [1, "ghcr.io/o/app", "-runtime"]]'
plans "a context's own Dockerfile" '[{"name": "app", "context": "apps/web"}]' '.[0].dockerfile == "apps/web/Dockerfile"'

exit "$failed"
