#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  case $1 in
    api) printf '%s\n' "$remote_commit" ;;
    release) printf '%s\n' "${*:1:$#-1}" >"$work/released"; printf '%s\n' "${@: -1}" >"$work/released-notes" ;;
    *) exit 2 ;;
  esac
  exit 0
fi

source_root=$(cd "$(dirname "$0")/../.." && pwd)
workflow=$source_root/.github/workflows/release-this-repo.yml
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export work

failed=0
fail() { echo "FAIL: $*" >&2; [ ! -e "$work/log" ] || cat "$work/log" >&2; failed=1; }

python3 -I -c '
import re, sys, yaml

def github_filter(pattern):
    special = {"*": "[^/]*", "?": "?", "+": "+"}
    tokens = re.findall(r"\*\*|\[[^]]*\]|.", pattern)
    return re.compile("".join(".*" if t == "**" else t if t.startswith("[") and len(t) > 1 else special.get(t, re.escape(t)) for t in tokens))

with open(sys.argv[1]) as file:
    triggers = yaml.safe_load(file)[True]
problems = []
if set(triggers) != {"push", "workflow_dispatch"}:
    problems.append(f"triggers are {sorted(triggers)}")
if set(triggers["push"]) != {"tags"}:
    problems.append("push filters are " + ", ".join(triggers["push"]))
patterns = [github_filter(p) for p in triggers["push"]["tags"]]
for tag, runs in {"100.0.0": True, "100.12.3": True, "1000.0.0": True, "99.0.0": False, "v100.0.0": False,
                  "100.0.0-rc.1": False, "100.0": False, "canary": False, "nightly": False}.items():
    if any(p.fullmatch(tag) for p in patterns) != runs:
        problems.append("a push of " + tag + (" does not run" if runs else " runs") + " the workflow")
tag_input = triggers["workflow_dispatch"]["inputs"]["tag"]
if tag_input.get("required") is not True or tag_input.get("type") != "string":
    problems.append(f"the dispatch input tag is {tag_input}")
sys.stdout.writelines(problem + "\n" for problem in problems)' "$workflow" >"$work/triggers"
[ ! -s "$work/triggers" ] || fail "the workflow triggers: $(<"$work/triggers")"

mkdir "$work/steps" "$work/bin"
python3 -I -c '
import sys, yaml
workflow_path, steps_dir = sys.argv[1:]
with open(workflow_path) as workflow:
    job = yaml.safe_load(workflow)["jobs"]["release"]
for index, step in enumerate(s for s in job["steps"] if "run" in s):
    with open(f"{steps_dir}/{index:02}.sh", "w") as script:
        script.write(step["run"])
for name, value in job["env"].items():
    if "${{" not in value:
        print(f"{name}={value}")' "$workflow" "$work/steps" >"$work/job.env"
while IFS= read -r setting; do export "${setting?}"; done <"$work/job.env"
ln -s "$source_root/.github/release-this-repo/test.sh" "$work/bin/gh"

repository=$work/repository
git init --quiet "$repository"
cd "$repository"
mkdir -p .github/prerelease
cp -R "$source_root/.github/release-this-repo" .github/
cp "$source_root/.github/prerelease/tag-unmoved.sh" .github/prerelease/
cp "$source_root/cliff.toml" .
fixtures=$source_root/.github/release-this-repo/fixtures
commit() { git -c user.name=test -c user.email=test@example.com commit --quiet --allow-empty -m "$1"; }
commit 'feat(gradle): first plugins'
git tag 100.0.0
commit 'feat(detekt): a new rule'
git tag canary
git tag 100.1.0
commit 'ci: a skipped change'
git tag 100.1.1
git checkout --quiet -b side
commit 'chore: a skipped change on a branch'
git checkout --quiet -
git -c user.name=test -c user.email=test@example.com merge --quiet --no-ff -m 'Merge branch side' side
git tag 100.1.2
commit "$(<"$fixtures/breaking-with-migration.txt")"
commit "$(<"$fixtures/breaking-without-migration.txt")"
commit "$(<"$fixtures/breaking-with-trailing-migration.txt")"
commit "$(<"$fixtures/non-breaking.txt")"
git tag 101.0.0

jitpack=$work/jitpack
export GITHUB_REPOSITORY=o/r JITPACK_URL="file://$jitpack" JITPACK_WAIT_SECONDS=0 JITPACK_INTERVAL_SECONDS=0
export PATH="$work/bin:$PATH"

jitpack_built() {
  local tag=$1 status=$2 built=${3:-$(git rev-parse "$1^{commit}")}
  rm -rf "$jitpack"
  mkdir -p "$jitpack/api/builds/com.github.o/r" "$jitpack/com/github/o/r/$tag"
  printf '{"status":"%s","commit":"%s"}\n' "$status" "$built" >"$jitpack/api/builds/com.github.o/r/$tag"
  : >"$jitpack/com/github/o/r/$tag/build.log"
  for module in catalog plugins rules testing; do
    pom_of "$module" "$tag" "<groupId>com.github.o.r</groupId><artifactId>$module</artifactId><version>$tag</version>"
  done
}
pom_of() {
  mkdir -p "$jitpack/com/github/o/r/$1/$2"
  printf '<project>%s</project>\n' "$3" >"$jitpack/com/github/o/r/$1/$2/$1-$2.pom"
}

run_job() {
  export TAG=$1 remote_commit=${moved_to:-$(git rev-parse --verify --quiet "$1^{commit}" || true)}
  export GITHUB_STEP_SUMMARY="$work/summary"
  rm -f "$GITHUB_STEP_SUMMARY" "$work/released" "$work/released-notes"
  local step
  for step in "$work"/steps/*.sh; do
    bash --noprofile --norc -eo pipefail "$step" >"$work/log" 2>&1 || return 1
  done
}

releases() {
  local case=$1 tag=$2
  shift 2
  run_job "$tag" || { fail "$case: the run failed"; return; }
  grep -Fxq -- "release create $tag --repo o/r --verify-tag --title $tag --notes" "$work/released" || fail "$case: wrong release: $(<"$work/released")"
  local expected
  for expected in "$@"; do
    grep -Fq -- "$expected" "$work/released-notes" || fail "$case: the notes lack $expected"
  done
  [ "$(<"$work/summary")" = "# $tag"$'\n\n'"$(<"$work/released-notes")" ] || fail "$case: the run summary is not the title and the notes"
}

releases_nothing() {
  local case=$1 tag=$2 reason=$3
  if (run_job "$tag"); then fail "$case: the run passed"; fi
  [ ! -e "$work/released" ] || fail "$case: released $(<"$work/released")"
  grep -Fq -- "$reason" "$work/log" || fail "$case: the run did not say $reason"
}

coordinates() { for module in catalog plugins rules testing; do printf -- '- `com.github.o.r:%s:%s`\n' "$module" "$1"; done; }

jitpack_built 100.1.0 ok
releases 'a built tag' 100.1.0 '## 100.1.0 (' '### Detekt rules' '- A new rule' "$(coordinates 100.1.0)" \
  "Built from \`$(git rev-parse 100.1.0)\`" "[build log](file://$jitpack/com/github/o/r/100.1.0/build.log)"
grep -Fq 'First plugins' "$work/released-notes" && fail 'the notes reach past the previous stable tag'

jitpack_built 100.0.0 ok
releases 'the first stable tag' 100.0.0 '## 100.0.0 (' '- First plugins'

jitpack_built 100.1.1 ok
releases 'a tag with only skipped commits' 100.1.1 '## 100.1.1 (' "$(coordinates 100.1.1)"

jitpack_built 100.1.2 ok
releases 'a tag with only a merge commit' 100.1.2 '## 100.1.2 (' "$(coordinates 100.1.2)"

jitpack_built 101.0.0 ok
releases 'a breaking release' 101.0.0 '## 101.0.0 (' "$(coordinates 101.0.0)"
notes=$(<"$work/released-notes")
changelog=${notes#*$'\n\n'}
changelog=${changelog%%$'\n\n### JitPack'*}
printf '%s\n' "$changelog" | awk '
  /^$/ { blank = 1; next }
  blank && !/^  / { print "" }
  { blank = 0; print }
' >"$work/actual-notes"
diff -u "$fixtures/expected-notes.md" "$work/actual-notes" >"$work/log" || fail 'a breaking release: unexpected changelog'

jitpack_built 100.1.0 ok
rm -f "$work/released"
.github/release-this-repo/release.sh o/r 100.1.0 >"$work/dry-run" 2>"$work/log" || fail 'the dry run failed'
[ "$(head -n 1 "$work/dry-run")" = '# 100.1.0' ] || fail "the dry run's title is $(head -n 1 "$work/dry-run")"
grep -Fq -- "$(coordinates 100.1.0)" "$work/dry-run" || fail 'the dry run lacks the coordinates'
[ ! -e "$work/released" ] || fail "the dry run released $(<"$work/released")"

jitpack_built 100.1.0 Error
releases_nothing 'a failed JitPack build' 100.1.0 'JitPack failed to build 100.1.0'

jitpack_built 100.1.0 building
releases_nothing 'a JitPack build that never finishes' 100.1.0 'JitPack did not finish building 100.1.0 in 0 s (last status: building)'

jitpack_built 100.1.0 ok
echo '<html>Building</html>' >"$jitpack/api/builds/com.github.o/r/100.1.0"
releases_nothing 'a JitPack answer that is not JSON' 100.1.0 'JitPack did not finish building 100.1.0 in 0 s (last status: not JSON)'
grep -q 'jq: ' "$work/log" && fail 'a JitPack answer that is not JSON: the log shows a jq error'

jitpack_built 100.1.0 ok "$(git rev-parse 100.0.0)"
releases_nothing 'JitPack built another commit' 100.1.0 "JitPack built 100.1.0 from $(git rev-parse 100.0.0)"

jitpack_built 100.1.0 ok
rm "$jitpack/com/github/o/r/rules/100.1.0/rules-100.1.0.pom"
releases_nothing 'a POM that does not resolve' 100.1.0 'com.github.o.r:rules:100.1.0 does not resolve'

jitpack_built 100.1.0 ok
pom_of plugins 100.1.0 '<groupId>com.github.o.r</groupId><artifactId>plugins</artifactId><version>100.0.0</version>'
releases_nothing 'a POM of another version' 100.1.0 'the POM of com.github.o.r:plugins:100.1.0 lacks <version>100.1.0</version>'

jitpack_built 100.1.0 ok
moved_to=$(git rev-parse 100.0.0) releases_nothing 'a tag moved after the JitPack build' 100.1.0 \
  'Release tag moved since the JitPack build'

for tag in canary v100.1.0 100.1.0-rc.1 99.0.0; do
  git tag --force "$tag" 100.1.0 >/dev/null
  jitpack_built "$tag" ok
  releases_nothing "the tag $tag" "$tag" "$tag is not a stable X.Y.Z tag"
done
releases_nothing 'a tag that does not exist' 100.2.0 'there is no tag 100.2.0'

exit "$failed"
