#!/usr/bin/env bash
set -euo pipefail

: "${GITHUB_REPOSITORY:?}" "${GITHUB_WORKFLOW_REF:?}" "${GITHUB_STEP_SUMMARY:?}"
: "${CHANNEL:?}" "${VERSION:?}" "${COMMIT:?}" "${ENVIRONMENT:?}" "${DRY_RUN:?}" "${PACKAGE_DIR:?}"
registry=${NPM_REGISTRY:-https://registry.npmjs.org}
scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
packument=$work/packument.json

die() { echo "::error::$*" >&2; exit 1; }

case $CHANNEL in
  nightly)
    version_format='^[0-9]+\.[0-9]+\.[0-9]+-nightly\.[0-9]+$'
    publish_command=(npm publish)
    dist_tag_command=(echo next)
    availability='goes live at once, without an approval' ;;
  release)
    version_format='^[0-9]+\.[0-9]+\.[0-9]+$'
    publish_command=(npm stage publish)
    dist_tag_command=(release_dist_tag)
    availability='goes live when a maintainer approves it on npmjs.com' ;;
  *) die "channel must be nightly or release, not $CHANNEL" ;;
esac
[[ $VERSION =~ $version_format ]] || die "$VERSION is not the npm version of a $CHANNEL"
[[ $COMMIT =~ ^[0-9a-f]{40}$ ]] || die "commit must be a full SHA, not $COMMIT"

tarballs=("$PACKAGE_DIR"/*.tgz)
[[ ${#tarballs[@]} -eq 1 && -f ${tarballs[0]} ]] || die 'The npm-package artifact must hold one .tgz file'
tarball=${tarballs[0]}
manifest=$(tar -xzOf "$tarball" package/package.json)
name=$(jq -er .name <<<"$manifest")
packed_version=$(jq -er .version <<<"$manifest")
[ "$packed_version" = "$VERSION" ] || die "The packed file is $name@$packed_version, not $VERSION"
integrity="sha512-$(openssl dgst -sha512 -binary "$tarball" | base64 | tr -d '\n')"

summarize() { printf '%s\n' "$@" >>"$GITHUB_STEP_SUMMARY"; }

end_without_publishing() {
  echo "::notice::$1"
  summarize "$1"
  exit 0
}

fetch_packument() {
  local status
  status=$(curl --silent --show-error --retry 3 --header 'Accept: application/vnd.npm.install-v1+json' \
    --output "$packument" --write-out '%{http_code}' "$registry/${name/\//%2F}") || status=000
  case $status in
    200) ;;
    404) echo '{"versions":{}}' >"$packument" ;;
    *) die "Could not read $name from $registry (HTTP $status)" ;;
  esac
}

end_if_on_npm() {
  local published
  published=$(jq -r --arg version "$VERSION" '
    .versions[$version] | if . == null then empty else .dist.integrity // "no integrity" end
  ' "$packument") || die "$registry gave no readable answer for $name"
  case $published in
    '') ;;
    "$integrity") end_without_publishing "$name@$VERSION is already on npm with the same content." ;;
    *) die "$name@$VERSION is already on npm with other content" ;;
  esac
}

release_dist_tag() {
  jq -r --arg version "$VERSION" '
    def parts: split(".") | map(tonumber);
    ($version | parts) as $own |
    [.versions | keys[] | select(test("^[0-9]+\\.[0-9]+\\.[0-9]+$")) | parts] | max |
    if . == null or . <= $own then "latest" else "release-\($own[0]).\($own[1])" end
  ' "$packument"
}

send_to_npm() {
  "${publish_command[@]}" "$tarball" --registry "$registry/" --tag "$dist_tag" --access public \
    --provenance --ignore-scripts --loglevel verbose "$@"
}

end_refused() {
  local code workflow_path=${GITHUB_WORKFLOW_REF%%@*}
  if grep -Fiq 'previously staged version' "$1"; then
    end_without_publishing "$name@$VERSION is already staged on npm. It goes live once a maintainer has approved it on npmjs.com and npm has processed it. npm does not show a staged file to this job, so the run could not compare it with its own."
  fi
  if grep -Fiq 'publish over the previously published version' "$1"; then
    fetch_packument
    end_if_on_npm
    die "npm says that $name@$VERSION was already published, but does not list it. If it was just published, run this job again in a few minutes. If it was unpublished, npm never takes that version again: release a new one."
  fi
  code=$(sed -n 's/^npm error code //p' "$1")
  case $code in
    ENEEDAUTH | E401 | E403 | E404)
      die "npm refused $name@$VERSION ($code). The trusted publisher in the package's settings on npmjs.com must name the repository $GITHUB_REPOSITORY, the workflow file ${workflow_path##*/} and the environment $ENVIRONMENT, and allow ${publish_command[*]}." ;;
    *) die "${publish_command[*]} failed for $name@$VERSION" ;;
  esac
}

summarize_package() {
  summarize "$1" '' "- Package: \`$name\`" "- Version: \`$VERSION\`" "- Dist-tag: \`$dist_tag\`" '- Files:' ''
  tar -tzf "$tarball" | sed -e '/\/$/d' -e 's|^package/|      |' >>"$GITHUB_STEP_SUMMARY"
}

fetch_packument
end_if_on_npm

newest=$("$scripts/publish-gate.sh" "$GITHUB_REPOSITORY" "$CHANNEL" "$VERSION" "$COMMIT")
[ -z "$newest" ] ||
  end_without_publishing "Nothing published to npm: no nightly prerelease came out on $COMMIT, because the default branch is now at $newest, which has other workflow files. The next nightly publishes the newer commit."

dist_tag=$("${dist_tag_command[@]}")

if [ "$DRY_RUN" = true ]; then
  send_to_npm --dry-run
  summarize_package "Dry run: nothing was published to npm. A real run would use ${publish_command[*]}, and the version $availability:"
  exit 0
fi

npm_status=0
send_to_npm 2>"$work/errors" || npm_status=$?
cat "$work/errors" >&2
[ "$npm_status" -eq 0 ] || end_refused "$work/errors"
summarize_package "Sent to npm with ${publish_command[*]}. The version $availability:"
