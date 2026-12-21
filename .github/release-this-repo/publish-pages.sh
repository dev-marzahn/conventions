#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::publish-pages: $*" >&2; exit 1; }
usage() { echo 'publish-pages: usage: publish-pages.sh <owner/repo> <tag>' >&2; exit 2; }

[ $# -eq 2 ] || usage
repository=$1
tag=$2
scripts=$(cd "$(dirname "$0")" && pwd)
stable_tag='^[1-9][0-9]{2,}\.[0-9]+\.[0-9]+$'
. "$scripts/modules.sh"

[[ $tag =~ $stable_tag ]] || die "$tag is not a stable X.Y.Z tag"
commit=$(git rev-parse --verify --quiet "refs/tags/$tag^{commit}") || die "there is no tag $tag"
[ -n "${PGP_SIGNING_KEY:-}" ] || die 'PGP_SIGNING_KEY is not set'
[ -n "${PGP_SIGNING_PASSWORD:-}" ] || die 'PGP_SIGNING_PASSWORD is not set'
gh release view "$tag" --repo "$repository" >/dev/null 2>&1 || die "no GitHub release exists for $tag"

git_auth_args=()
if [ -n "${GH_TOKEN:-}" ]; then
  auth=$(printf 'x-access-token:%s' "$GH_TOKEN" | base64 | tr -d '\n')
  git_auth_args=(-c "http.https://github.com/.extraheader=AUTHORIZATION: basic $auth")
fi

remote_url=$(git remote get-url origin) || die 'origin remote is not configured'
group=$(git show "$commit:gradle.properties" | sed -n 's/^[[:space:]]*group[[:space:]]*=[[:space:]]*//p' | tr -d '\r' | sed 's/[[:space:]]*$//')
[ -n "$group" ] || die "gradle.properties at $tag does not set group"
repository_path=${group//./\/}
staging=$(mktemp -d)
cleanup() {
  if [ -d "$staging/tag" ]; then
    git worktree remove --force "$staging/tag" >/dev/null 2>&1 || true
  fi
  rm -rf "$staging"
}
trap cleanup EXIT

if git ${git_auth_args[@]+"${git_auth_args[@]}"} ls-remote --exit-code --heads origin gh-pages >/dev/null 2>&1; then
  git ${git_auth_args[@]+"${git_auth_args[@]}"} clone --quiet --branch gh-pages --single-branch --depth 1 "$remote_url" "$staging/pages"
else
  git init --quiet -b gh-pages "$staging/pages"
  git -C "$staging/pages" remote add origin "$remote_url"
fi

for module in "${modules[@]}"; do
  if [ -e "$staging/pages/maven/$repository_path/$module/$tag" ]; then
    die "$repository:$module:$tag is already published to gh-pages"
  fi
done

git worktree add --detach --quiet "$staging/tag" "$commit"

publish_tasks=()
for module in "${modules[@]}"; do
  publish_tasks+=(":$module:publishToPagesRepository")
done

(
  cd "$staging/tag"
  ./gradlew --no-daemon \
    --init-script "$scripts/publish-pages.init.gradle.kts" \
    -Pversion="$tag" \
    -PpagesRepoDir="$staging/pages/maven" \
    "${publish_tasks[@]}"
) >&2

for module in "${modules[@]}"; do
  module_dir="$staging/pages/maven/$repository_path/$module/$tag"
  [ -d "$module_dir" ] || die "missing published directory for $module:$tag"
  primary_ext=jar
  if [ "$module" = catalog ]; then primary_ext=toml; fi
  for ext in "$primary_ext" pom module; do
    artifact="$module_dir/$module-$tag.$ext"
    [ -s "$artifact" ] || die "missing artifact $artifact"
    [ -s "$artifact.asc" ] || die "missing signature $artifact.asc"
  done
done

if [ ! -e "$staging/pages/.nojekyll" ]; then
  : >"$staging/pages/.nojekyll"
fi

git -C "$staging/pages" add -A

modules_regex=$(IFS='|'; printf '%s' "${modules[*]}")
metadata_pattern="^maven/$repository_path/($modules_regex)/maven-metadata\.xml(\.(md5|sha1|sha256|sha512))?$"
while IFS= read -r changed_file; do
  [ -n "$changed_file" ] || continue
  if ! [[ $changed_file =~ $metadata_pattern ]]; then
    die "refusing to modify or delete existing file on gh-pages: $changed_file"
  fi
done < <(git -C "$staging/pages" diff --cached --name-only --diff-filter=MD)

git -C "$staging/pages" \
  -c user.name='github-actions[bot]' \
  -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
  commit --quiet -m "Publish $tag"

git -C "$staging/pages" ${git_auth_args[@]+"${git_auth_args[@]}"} push --quiet origin gh-pages:gh-pages

owner=${repository%%/*}
repo=${repository#*/}
printf '### Maven repository\n\nPublished signed artifacts for `%s` to `gh-pages`: `https://%s.github.io/%s/maven`\n' "$tag" "$owner" "$repo"
