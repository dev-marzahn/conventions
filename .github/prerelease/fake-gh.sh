#!/usr/bin/env bash
set -euo pipefail

cd "$FAKE_GH_DIR"
channel=${FAKE_GH_CHANNEL:?}
failure=${FAKE_GH_FAIL:-none}
echo "$*" >>calls

field() {
  local prefix="$1=" arg
  shift
  for arg in "$@"; do
    if [[ $arg == "$prefix"* ]]; then
      printf '%s\n' "${arg#"$prefix"}"
      return 0
    fi
  done
  return 1
}

read_tag() {
  if [ -n "${FAKE_GH_REMOTE:-}" ]; then
    git -C "$FAKE_GH_REMOTE" rev-parse --verify --quiet "refs/tags/$channel"
  elif [ -s tag ]; then
    cat tag
  else
    return 1
  fi
}

write_tag() {
  if [ -n "${FAKE_GH_REMOTE:-}" ]; then
    git -C "$FAKE_GH_REMOTE" update-ref "refs/tags/$channel" "$1"
  else
    printf '%s\n' "$1" >tag
  fi
}

delete_tag() {
  if [ -n "${FAKE_GH_REMOTE:-}" ]; then
    git -C "$FAKE_GH_REMOTE" update-ref -d "refs/tags/$channel"
  else
    : >tag
  fi
}

case "$*" in
  "api --include repos/o/r/git/ref/tags/$channel")
    if sha=$(read_tag); then
      printf 'HTTP/2 200 OK\n\n{"object":{"sha":"%s"}}\n' "$sha"
      exit 0
    fi ;;
  "api --include repos/o/r/releases/tags/$channel")
    if [ -s live ] && [ "$(<live_tag)" = "$channel" ]; then
      printf 'HTTP/2 200 OK\n\n{"id":%s}\n' "$(<live)"
      exit 0
    fi ;;
  'api --paginate --slurp repos/o/r/releases?per_page=100')
    printf '[[{"id":3,"tag_name":"%s-stage-other","draft":true,"prerelease":true}' "$channel"
    if [ -s live ]; then
      printf ',{"id":%s,"tag_name":"%s","draft":false}' "$(<live)" "$(<live_tag)"
    fi
    for id in 1 2; do
      if [ -s "draft${id}_tag" ]; then
        printf ',{"id":%s,"tag_name":"%s","draft":true,"prerelease":true,"target_commitish":"%s"}' \
          "$id" "$(<"draft${id}_tag")" "$(<"draft${id}_sha")"
      fi
    done
    printf ']]\n'
    exit 0 ;;
  'release upload '*)
    [ "$failure" != upload ]
    exit 0 ;;
  'api repos/o/r/releases/2')
    [ "$failure" != inventory ] || exit 1
    if [ "$failure" = empty ] || [ -z "${FAKE_GH_COMMIT:-}" ]; then
      printf '{"assets":[]}\n'
      exit 0
    fi
    printf '{"assets":[{"name":"app.zip","label":"app.zip (%s)","state":"uploaded"}]}\n' "$FAKE_GH_COMMIT"
    exit 0 ;;
  'api --method POST repos/o/r/releases '*)
    [ "$failure" != first ] || exit 1
    field tag_name "$@" >draft2_tag
    field target_commitish "$@" >draft2_sha
    if body=$(field body "$@") && [[ $body == @* ]]; then
      cp "${body#@}" published-body.md
    fi
    echo 2
    exit 0 ;;
  "api --method DELETE repos/o/r/git/refs/tags/$channel")
    [ "$failure" != delete-tag ] || exit 1
    delete_tag
    exit 0 ;;
  'api --method PATCH repos/o/r/releases/'[12]' '*)
    id=${4##*/}
    tag_name=$(field tag_name "$@")
    target_sha=$(field target_commitish "$@" || true)
    draft=$(field draft "$@")
    if [ "$id" = 1 ] && [ "$draft" = true ]; then
      if [ -n "$target_sha" ] && [ "${FAKE_GH_REJECT_RETIRE_TARGET:-false}" = true ]; then
        printf '{"message":"Resource not accessible by integration","status":"403"}\n'
        printf 'gh: Resource not accessible by integration (HTTP 403)\n' >&2
        exit 1
      fi
      [ "$failure" != retire ] || exit 1
      : >live
      : >live_tag
      printf '%s\n' "$tag_name" >draft1_tag
      printf '%s\n' "${target_sha:-main}" >draft1_sha
      exit 0
    elif [ "$draft" = false ]; then
      if [ "$id" = 1 ]; then
        [ "$failure" != restore ] || exit 1
      else
        [[ $failure != promote && $failure != restore ]] || exit 1
      fi
      if [ "$tag_name" = "$channel" ] && ! read_tag >/dev/null; then
        write_tag "${FAKE_GH_OVERRIDE_TAG_SHA:-$target_sha}"
      fi
      printf '%s\n' "$id" >live
      printf '%s\n' "$tag_name" >live_tag
      : >"draft${id}_tag"
      : >"draft${id}_sha"
      [ "$id" != 2 ] || [ "$failure" != lost ]
      exit 0
    fi
    echo "unexpected gh: $*" | tee -a unexpected >&2
    exit 2 ;;
  'api --method DELETE repos/o/r/releases/'[12])
    id=${4##*/}
    if [ -s live ] && [ "$(<live)" = "$id" ]; then
      echo 'deleted live release' >>unexpected
      : >live
      : >live_tag
    fi
    : >"draft${id}_tag"
    : >"draft${id}_sha"
    exit 0 ;;
  *)
    echo "unexpected gh: $*" | tee -a unexpected >&2
    exit 2 ;;
esac
printf 'HTTP/2 404 Not Found\n\n'
exit 1
