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

fail_gh() {
  printf '{"message":"simulated %s failure","status":"500"}' "$1"
  printf 'gh: simulated %s error (HTTP 500)\n' "$1" >&2
  exit 1
}

refuse() {
  local status=403 message='Resource not accessible by integration'
  case ${FAKE_GH_REFUSAL:-403} in
    404) status=404 message='Not Found' ;;
    rate-limit) message='API rate limit exceeded for installation' ;;
  esac
  printf '{"message":"%s","status":"%s"}' "$message" "$status"
  printf 'gh: %s (HTTP %s)\n' "$message" "$status" >&2
  exit 1
}

not_found() {
  printf 'HTTP/2 404 Not Found\n\n'
  exit 1
}

show_channel() {
  shown_id=''
  shown_sha=$(read_tag) || true
  if [ -s live ] && [ "$(<live_tag)" = "$channel" ]; then shown_id=$(<live); fi
  if [ -s late_state ]; then
    [ "$(<late_state)" != failing ] || fail_gh read
    IFS=: read -r shown_id shown_sha <late_state
  fi
}

push_to_default_branch() { printf '%s %s\n' "$1" "$2" >default_branch; }

compare() {
  local base=$1 head=$2 status=DIVERGED
  if [ "$base" = "$head" ]; then
    status=IDENTICAL
  elif git -C "$FAKE_GH_REMOTE" merge-base --is-ancestor "$base" "$head"; then
    status=AHEAD
  elif git -C "$FAKE_GH_REMOTE" merge-base --is-ancestor "$head" "$base"; then
    status=BEHIND
  fi
  printf '{"status":"%s"}' "$status"
}

record_upload() {
  local asset path
  while [ "$1" != -- ]; do shift; done
  shift
  for asset in "$@"; do
    path=${asset%%#*}
    jq -n --arg name "${path##*/}" --arg label "${asset#*#}" '{$name, $label, state: "uploaded"}'
  done | jq -s '{assets: .}' >inventory
}

case "$*" in
  'api graphql '*" -f tag=refs/tags/$channel -f commit="*)
    [ "$failure" != comparison ] || fail_gh comparison
    if sha=$(read_tag); then
      default_branch=$(git -C "$FAKE_GH_REMOTE" rev-parse HEAD)
      printf '{"data":{"repository":{"channel":{"target":{"oid":"%s"},"toCommit":%s,"toDefaultBranch":%s}}}}\n' \
        "$sha" "$(compare "$sha" "$(field commit "$@")")" "$(compare "$sha" "$default_branch")"
    else
      echo '{"data":{"repository":{"channel":null}}}'
    fi
    exit 0 ;;
  'api graphql '*'owner=o -f name=r -f commit='*)
    [ "$failure" != lookup ] || fail_gh lookup
    built=$(field commit "$@")
    workflows='built-workflows'
    if [ "$built" = "${FAKE_GH_LOST_COMMIT:-}" ]; then workflows='lost-workflows'; fi
    newest="$built built-workflows"
    if [ -s default_branch ]; then newest=$(<default_branch); fi
    printf '{"data":{"repository":{"built":{"oid":"%s","file":{"oid":"%s"}},"defaultBranchRef":{"target":{"oid":"%s","file":{"oid":"%s"}}}}}}\n' \
      "$built" "$workflows" "${newest% *}" "${newest#* }"
    exit 0 ;;
  "api --include repos/o/r/git/ref/tags/$channel")
    show_channel
    [ -n "$shown_sha" ] || not_found
    printf 'HTTP/2 200 OK\n\n{"object":{"sha":"%s"}}\n' "$shown_sha"
    exit 0 ;;
  "api --include repos/o/r/releases/tags/$channel")
    show_channel
    [ -n "$shown_id" ] || not_found
    printf 'HTTP/2 200 OK\n\n{"id":%s}\n' "$shown_id"
    exit 0 ;;
  'api --paginate --slurp repos/o/r/releases?per_page=100')
    [ "$failure" != list ] || fail_gh list
    printf '[[{"id":3,"tag_name":"%s-stage-other","draft":true,"prerelease":true},{"id":4,"tag_name":"100.1.0","draft":false,"prerelease":false}' "$channel"
    if [ -s live ]; then
      printf ',{"id":%s,"tag_name":"%s","draft":false,"prerelease":true}' "$(<live)" "$(<live_tag)"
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
    [ "$failure" != upload ] || fail_gh upload
    record_upload "$@"
    [ "$failure" != overtaken-at-upload ] || push_to_default_branch "$FAKE_GH_NEWEST" changed-workflows
    exit 0 ;;
  'api repos/o/r/releases/2')
    [ "$failure" != inventory ] || fail_gh inventory
    cat inventory
    exit 0 ;;
  'api --method POST repos/o/r/releases '*)
    [ "$failure" != first ] || fail_gh first
    [ "$failure" != refused ] || refuse
    if [ "$failure" = overtaken-at-create ]; then
      push_to_default_branch "$FAKE_GH_NEWEST" changed-workflows
      refuse
    fi
    field tag_name "$@" >draft2_tag
    field target_commitish "$@" >draft2_sha
    echo '{"assets":[]}' >inventory
    if body=$(field body "$@") && [[ $body == @* ]]; then
      cp "${body#@}" published-body.md
    fi
    echo 2
    exit 0 ;;
  "api --method DELETE repos/o/r/git/refs/tags/$channel")
    [ "$failure" != delete-tag ] || fail_gh delete-tag
    delete_tag
    exit 0 ;;
  'api --method PATCH repos/o/r/releases/'[12]' '*)
    id=${4##*/}
    tag_name=$(field tag_name "$@")
    has_target=false
    target_sha=''
    if target_sha=$(field target_commitish "$@"); then
      has_target=true
    fi
    draft=$(field draft "$@")
    if [ "$id" = 1 ] && [ "$draft" = true ]; then
      if [ "$has_target" = true ] && [ "${FAKE_GH_REJECT_OLD_TARGET:-false}" = true ]; then
        refuse
      fi
      [ "$failure" != retire ] || fail_gh retire
      : >live
      : >live_tag
      printf '%s\n' "$tag_name" >draft1_tag
      printf '%s\n' "${target_sha:-main}" >draft1_sha
      exit 0
    elif [ "$draft" = false ]; then
      if [ "$id" = 1 ]; then
        if [ "$has_target" = true ] && [ "${FAKE_GH_REJECT_OLD_TARGET:-false}" = true ] && read_tag >/dev/null; then
          refuse
        fi
        if [ "$has_target" = true ] && [ "${FAKE_GH_REJECT_RESTORE_TAG:-false}" = true ] && ! read_tag >/dev/null; then
          refuse
        fi
        [ "$failure" != restore ] || fail_gh restore
        [ "$failure" != restore-refused ] || refuse
      else
        [[ $failure != promote && $failure != restore ]] || fail_gh promote
        if [ "$failure" = drafted ] && [ "$(<draft2_tag)" != "$channel" ]; then
          write_tag "$target_sha"
          printf '%s\n' "$channel" >draft2_tag
          printf '%s\n' "$target_sha" >draft2_sha
          fail_gh drafted
        fi
      fi
      if [ "$tag_name" = "$channel" ] && ! read_tag >/dev/null; then
        write_tag "${FAKE_GH_OVERRIDE_TAG_SHA:-$target_sha}"
      fi
      printf '%s\n' "$id" >live
      printf '%s\n' "$tag_name" >live_tag
      : >"draft${id}_tag"
      : >"draft${id}_sha"
      if [ -n "${FAKE_GH_LATE_STATE:-}" ]; then echo "$FAKE_GH_LATE_STATE" >late_state; fi
      [ "$id" != 2 ] || [ "$failure" != lost ] || fail_gh lost
      exit 0
    fi
    echo "unexpected gh: $*" | tee -a unexpected >&2
    exit 2 ;;
  'api --method DELETE repos/o/r/releases/'[12])
    [ "$failure" != delete-draft ] || fail_gh delete-draft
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
