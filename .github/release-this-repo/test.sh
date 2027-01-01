#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  http_error() { echo "gh: $1" >&2; exit 1; }
  field() { printf '%s\n' "${fields[@]}" | sed -n "s/^$1=//p"; }
  expect_fields() { [ "${fields[*]}" = "$*" ] || { echo "gh stub: $method $endpoint got ${fields[*]}" >&2; exit 2; }; }
  answer() { jq -r "$filter"; }
  case $1 in
    api)
      shift
      method=GET filter=. fields=()
      while [ $# -gt 0 ]; do
        case $1 in
          -X) method=$2; shift 2 ;;
          -f) fields+=("$2"); shift 2 ;;
          --jq) filter=$2; shift 2 ;;
          *) endpoint=$1; shift ;;
        esac
      done
      case "$method $endpoint" in
        'GET repos/o/r/pages')
          [ "${pages_api_mode:-ok}" = ok ] || http_error 'Internal Server Error (HTTP 500)'
          [ -e "$work/pages.json" ] || http_error 'Not Found (HTTP 404)'
          answer <"$work/pages.json"
          ;;
        'POST repos/o/r/pages' | 'PUT repos/o/r/pages')
          expect_fields 'build_type=legacy' 'source[branch]=gh-pages' 'source[path]=/'
          git -C "$work/origin.git" rev-parse --verify --quiet refs/heads/gh-pages >/dev/null || http_error 'Validation Failed (HTTP 422)'
          if [ -e "$work/pages.json" ]; then expected_method=PUT; else expected_method=POST; fi
          [ "$method" = "$expected_method" ] || http_error 'Conflict (HTTP 409)'
          [ "${pages_change_mode:-ok}" != refused ] || http_error 'Internal Server Error (HTTP 500)'
          echo '{"build_type":"legacy","source":{"branch":"gh-pages","path":"/"}}' >"$work/pages.json"
          [ "${pages_change_mode:-ok}" != applied-with-empty-error ] || { echo 'unexpected end of JSON input' >&2; exit 1; }
          ;;
        'POST repos/o/r/pages/builds')
          [ "${pages_build_mode:-ok}" = ok ] || http_error 'Internal Server Error (HTTP 500)'
          ;;
        'GET repos/o/r/git/matching-refs/heads/gh-pages')
          git -C "$work/origin.git" for-each-ref --format='{"ref":"%(refname)"}' 'refs/heads/gh-pages*' | jq -s . | answer
          ;;
        'POST repos/o/r/git/trees')
          expect_fields 'tree[][path]=.nojekyll' 'tree[][mode]=100644' 'tree[][type]=blob' 'tree[][content]='
          blob=$(git -C "$work/origin.git" hash-object -w --stdin </dev/null)
          tree=$(printf '100644 blob %s\t.nojekyll\n' "$blob" | git -C "$work/origin.git" mktree)
          printf '{"sha":"%s"}' "$tree" | answer
          ;;
        'POST repos/o/r/git/commits')
          commit=$(git -C "$work/origin.git" -c user.name=test -c user.email=test@example.com commit-tree "$(field tree)" -m "$(field message)")
          printf '{"sha":"%s"}' "$commit" | answer
          ;;
        'POST repos/o/r/git/refs')
          git -C "$work/origin.git" update-ref "$(field ref)" "$(field sha)" 0000000000000000000000000000000000000000
          ;;
        'GET repos/o/r/commits/refs/tags/'*) printf '%s\n' "$remote_commit" ;;
        *) exit 2 ;;
      esac
      [ "$method" = GET ] || printf '%s %s\n' "$method" "$endpoint" >>"$work/api-writes"
      ;;
    release)
      case ${2-} in
        view)
          [ -e "$work/releases/$3" ] || exit 1
          exit 0
          ;;
        create)
          mkdir -p "$work/releases"
          : >"$work/releases/$3"
          printf '%s\n' "${*:1:$#-1}" >"$work/released"
          printf '%s\n' "${@: -1}" >"$work/released-notes"
          ;;
        *) exit 2 ;;
      esac
      ;;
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

python3 -I - "$workflow" >"$work/triggers" <<'EOF'
import re, sys, yaml

def github_filter(pattern):
    special = {"*": "[^/]*", "?": "?", "+": "+"}
    tokens = re.findall(r"\*\*|\[[^]]*\]|.", pattern)
    return re.compile("".join(".*" if t == "**" else t if t.startswith("[") and len(t) > 1 else special.get(t, re.escape(t)) for t in tokens))

with open(sys.argv[1]) as file:
    doc = yaml.safe_load(file)
triggers = doc[True]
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

require_job = doc["jobs"]["require-pages"]
if require_job.get("permissions") != {"contents": "read", "pages": "read"}:
    problems.append(f"require-pages permissions are {require_job.get('permissions')}")

release_job = doc["jobs"]["release"]
if release_job.get("needs") != "require-pages":
    problems.append(f"release needs is {release_job.get('needs')}")
if release_job.get("permissions") != {"contents": "write"}:
    problems.append(f"release permissions are {release_job.get('permissions')}")
release_checkout = next((s for s in release_job["steps"] if str(s.get("uses", "")).startswith("actions/checkout@")), None)
if not release_checkout or release_checkout.get("with", {}).get("persist-credentials") is not False or release_checkout.get("with", {}).get("fetch-depth") != 0:
    problems.append(f"release checkout step is {release_checkout}")
if any(secret in release_job.get("env", {}) for secret in ("PGP_SIGNING_KEY", "PGP_SIGNING_PASSWORD")):
    problems.append("signing secrets are in release job env")
release_runs = [s for s in release_job["steps"] if "run" in s]
if len(release_runs) != 1:
    problems.append(f"expected 1 run step in release job, got {len(release_runs)}")
elif any(secret in release_runs[0].get("env", {}) for secret in ("PGP_SIGNING_KEY", "PGP_SIGNING_PASSWORD")):
    problems.append("signing secrets reach the release step")

pages_job = doc["jobs"].get("publish-pages")
if not pages_job:
    problems.append("missing publish-pages job")
else:
    if pages_job.get("needs") != "release":
        problems.append(f"publish-pages needs is {pages_job.get('needs')}")
    if pages_job.get("permissions") != {"contents": "write"}:
        problems.append(f"publish-pages permissions are {pages_job.get('permissions')}")
    if pages_job.get("concurrency") != {"group": "release-this-repo-pages", "cancel-in-progress": False}:
        problems.append(f"publish-pages concurrency is {pages_job.get('concurrency')}")
    pages_checkout = next((s for s in pages_job["steps"] if str(s.get("uses", "")).startswith("actions/checkout@")), None)
    if not pages_checkout or pages_checkout.get("with", {}).get("persist-credentials") is not False or pages_checkout.get("with", {}).get("fetch-depth") != 0:
        problems.append(f"publish-pages checkout step is {pages_checkout}")
    if any(secret in pages_job.get("env", {}) for secret in ("PGP_SIGNING_KEY", "PGP_SIGNING_PASSWORD")):
        problems.append("signing secrets are in publish-pages job env")
    pages_runs = [s for s in pages_job["steps"] if "run" in s]
    if len(pages_runs) != 1:
        problems.append(f"expected 1 run step in publish-pages job, got {len(pages_runs)}")
    else:
        pages_env = pages_runs[0].get("env", {})
        if pages_env.get("PGP_SIGNING_KEY") != "${{ secrets.PGP_SIGNING_KEY }}" or pages_env.get("PGP_SIGNING_PASSWORD") != "${{ secrets.PGP_SIGNING_PASSWORD }}":
            problems.append(f"pages step signing env is {pages_env}")

build_job = doc["jobs"].get("request-pages-build")
if not build_job:
    problems.append("missing request-pages-build job")
else:
    if build_job.get("needs") != "publish-pages":
        problems.append(f"request-pages-build needs is {build_job.get('needs')}")
    if build_job.get("permissions") != {"contents": "read", "pages": "write"}:
        problems.append(f"request-pages-build permissions are {build_job.get('permissions')}")
    build_checkout = next((s for s in build_job["steps"] if str(s.get("uses", "")).startswith("actions/checkout@")), None)
    if not build_checkout or build_checkout.get("with", {}).get("persist-credentials") is not False:
        problems.append(f"request-pages-build checkout step is {build_checkout}")
    if any(secret in build_job.get("env", {}) for secret in ("PGP_SIGNING_KEY", "PGP_SIGNING_PASSWORD")):
        problems.append("signing secrets are in request-pages-build job env")
    build_runs = [s for s in build_job["steps"] if "run" in s]
    if len(build_runs) != 1:
        problems.append(f"expected 1 run step in request-pages-build job, got {len(build_runs)}")
    elif any(secret in build_runs[0].get("env", {}) for secret in ("PGP_SIGNING_KEY", "PGP_SIGNING_PASSWORD")):
        problems.append("signing secrets reach request-pages-build step")
sys.stdout.writelines(problem + "\n" for problem in problems)
EOF
[ ! -s "$work/triggers" ] || fail "the workflow checks: $(<"$work/triggers")"

mkdir "$work/steps" "$work/bin" "$work/releases"
python3 -I -c '
import sys, yaml
workflow_path, steps_dir = sys.argv[1:]
with open(workflow_path) as workflow:
    jobs = yaml.safe_load(workflow)["jobs"]
for job_name in ("require-pages", "release", "publish-pages", "request-pages-build"):
    job = jobs[job_name]
    run_step = next(s for s in job["steps"] if "run" in s)
    with open(f"{steps_dir}/{job_name}.sh", "w") as script:
        script.write(run_step["run"])
for name, value in jobs["release"]["env"].items():
    if "${{" not in value:
        print(f"{name}={value}")' "$workflow" "$work/steps" >"$work/job.env"
while IFS= read -r setting; do export "${setting?}"; done <"$work/job.env"
ln -s "$source_root/.github/release-this-repo/test.sh" "$work/bin/gh"

signing_password='test-passphrase'
keyring=$work/keyring
mkdir -m 700 "$keyring"
release_key() { gpg --homedir "$keyring" --batch --quiet --pinentry-mode loopback --passphrase "$signing_password" "$@"; }
trap 'gpgconf --homedir "$keyring" --kill all; rm -rf "$work"' EXIT
release_key --quick-generate-key 'Conventions Test <test@example.com>' rsa3072 cert,sign never
release_key --armor --export >"$work/public.asc"
signing_key=$(release_key --armor --export-secret-keys)
key_fingerprint=$(release_key --with-colons --list-keys | sed -n 's/^fpr:*\([0-9A-F]*\):$/\1/p')

origin=$work/origin.git
git init --quiet --bare "$origin"

repository=$work/repository
git init --quiet "$repository"
cd "$repository"
git remote add origin "$origin"
mkdir -p .github/prerelease gradle/wrapper keys catalog plugins/src/main/java/sample rules/src/main/java/sample testing/src/main/java/sample
cp -R "$source_root/.github/release-this-repo" .github/
cp "$source_root/.github/prerelease/tag-unmoved.sh" .github/prerelease/
cp "$source_root/cliff.toml" .
cp "$source_root/gradlew" .
cp "$source_root/gradle/wrapper/gradle-wrapper.jar" gradle/wrapper/
cp "$source_root/gradle/wrapper/gradle-wrapper.properties" gradle/wrapper/
cp "$work/public.asc" keys/conventions-release.asc

cat >gradle.properties <<'EOF'
group=com.github.o.r
version=dev
org.gradle.configuration-cache=true
EOF

cat >settings.gradle.kts <<'EOF'
rootProject.name = "fixture"
include("catalog", "plugins", "rules", "testing")
EOF

cat >catalog/build.gradle.kts <<'EOF'
plugins {
    `version-catalog`
    `maven-publish`
}

catalog {
    versionCatalog {
        version("sample", "1.0.0")
    }
}

publishing {
    publications {
        create<MavenPublication>("catalog") {
            from(components["versionCatalog"])
        }
    }
}
EOF

cat >plugins/build.gradle.kts <<'EOF'
plugins {
    `java-gradle-plugin`
    `maven-publish`
}

gradlePlugin {
    plugins {
        create("sample") {
            id = "conventions.sample"
            implementationClass = "sample.SamplePlugin"
        }
    }
}
EOF

cat >plugins/src/main/java/sample/SamplePlugin.java <<'EOF'
package sample;

import org.gradle.api.Plugin;
import org.gradle.api.Project;

public final class SamplePlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        project.getTasks().register("verifySamplePlugin", task ->
            task.doLast(ignored -> System.out.println("sample-plugin-applied"))
        );
    }
}
EOF

cat >rules/build.gradle.kts <<'EOF'
plugins {
    `java-library`
    `maven-publish`
}

publishing {
    publications {
        create<MavenPublication>("rules") {
            from(components["java"])
        }
    }
}
EOF

cat >rules/src/main/java/sample/SampleRule.java <<'EOF'
package sample;

public final class SampleRule {}
EOF

cat >testing/build.gradle.kts <<'EOF'
plugins {
    `java-library`
    `maven-publish`
}

publishing {
    publications {
        create<MavenPublication>("testing") {
            from(components["java"])
        }
    }
}
EOF

cat >testing/src/main/java/sample/Heavy.java <<'EOF'
package sample;

public interface Heavy {}
EOF

git add -A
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

gh_pages_rev() {
  git -C "$origin" rev-parse --verify --quiet refs/heads/gh-pages || echo none
}

run_release_step() {
  export TAG=$1 remote_commit=${moved_to:-$(git rev-parse --verify --quiet "$1^{commit}" || true)}
  export GITHUB_STEP_SUMMARY="$work/summary"
  rm -f "$GITHUB_STEP_SUMMARY" "$work/released" "$work/released-notes"
  run_step release >"$work/log" 2>&1
}

run_step() { bash --noprofile --norc -eo pipefail "$work/steps/$1.sh"; }

run_job() {
  export TAG=$1 remote_commit=${moved_to:-$(git rev-parse --verify --quiet "$1^{commit}" || true)}
  rm -f "$work/summary" "$work/pages-summary" "$work/released" "$work/released-notes" "$work/api-writes"
  run_step require-pages >"$work/log" 2>&1 || return 1
  GITHUB_STEP_SUMMARY="$work/summary" run_step release >>"$work/log" 2>&1 || return 1
  GITHUB_STEP_SUMMARY="$work/pages-summary" PGP_SIGNING_KEY="$signing_key" PGP_SIGNING_PASSWORD="$signing_password" \
    run_step publish-pages >>"$work/log" 2>&1 || return 1
  run_step request-pages-build >>"$work/log" 2>&1 || return 1
}

releases_step_only() {
  local case=$1 tag=$2
  shift 2
  rm -f "$work/releases/$tag"
  run_release_step "$tag" || { fail "$case: the run failed"; return; }
  grep -Fxq -- "release create $tag --repo o/r --verify-tag --title $tag --notes" "$work/released" || fail "$case: wrong release: $(<"$work/released")"
  local expected
  for expected in "$@"; do
    grep -Fq -- "$expected" "$work/released-notes" || fail "$case: the notes lack $expected"
  done
  [ "$(<"$work/summary")" = "# $tag"$'\n\n'"$(<"$work/released-notes")" ] || fail "$case: the run summary is not the title and the notes"
}

releases_nothing() {
  local case=$1 tag=$2 reason=$3
  local before_pages
  before_pages=$(gh_pages_rev)
  rm -f "$work/releases/$tag"
  if (run_job "$tag"); then fail "$case: the run passed"; fi
  [ ! -e "$work/released" ] || fail "$case: released $(<"$work/released")"
  [ "$(gh_pages_rev)" = "$before_pages" ] || fail "$case: gh-pages changed"
  grep -Fq -- "$reason" "$work/log" || fail "$case: the run did not say $reason"
}

coordinates() { for module in catalog plugins rules testing; do printf -- '- `com.github.o.r:%s:%s`\n' "$module" "$1"; done; }

enable_pages() {
  rm -f "$work/api-writes"
  .github/release-this-repo/enable-pages.sh o/r >"$work/log" 2>&1
}

jitpack_built 100.1.0 ok
releases_nothing 'a release with Pages off' 100.1.0 \
  'GitHub Pages is off for o/r: run .github/release-this-repo/enable-pages.sh o/r'
git -C "$origin" fetch --quiet "$repository" 100.0.0:refs/heads/gh-pages-draft
enable_pages || fail 'enabling Pages failed'
[ "$(git -C "$origin" ls-tree -r --name-only gh-pages)" = .nojekyll ] || fail 'enabling Pages: gh-pages does not hold only .nojekyll'
grep -Fxq 'POST repos/o/r/pages' "$work/api-writes" || fail 'enabling Pages did not turn it on'
created_gh_pages=$(gh_pages_rev)
enable_pages || fail 'enabling Pages again failed'
[ ! -e "$work/api-writes" ] || fail "enabling Pages again wrote $(<"$work/api-writes")"
[ "$(gh_pages_rev)" = "$created_gh_pages" ] || fail 'enabling Pages again changed gh-pages'

echo '{"build_type":"legacy","source":{"branch":"main","path":"/docs"}}' >"$work/pages.json"
releases_nothing 'a release with Pages on another branch' 100.1.0 'does not deploy from the branch gh-pages, folder /'
enable_pages || fail 'moving Pages to gh-pages failed'
[ "$(<"$work/api-writes")" = 'PUT repos/o/r/pages' ] || fail "moving Pages to gh-pages wrote $(<"$work/api-writes")"

rm "$work/pages.json"
if pages_change_mode=refused enable_pages; then fail 'enabling Pages passed when GitHub refused the change'; fi
grep -Fq 'Internal Server Error (HTTP 500)' "$work/log" || fail 'enabling Pages did not report why GitHub refused the change'
pages_change_mode=applied-with-empty-error enable_pages || fail 'enabling Pages failed when GitHub applied the change but answered an empty error'

rm -f "$work/releases/100.1.0"
run_job 100.1.0 || fail 'D1: full release run failed'
grep -Fxq -- 'release create 100.1.0 --repo o/r --verify-tag --title 100.1.0 --notes' "$work/released" || fail "D1: wrong release: $(<"$work/released")"
for expected in '## 100.1.0 (' '### Detekt rules' '- A new rule' "$(coordinates 100.1.0)" \
  "Built from \`$(git rev-parse 100.1.0)\`" "[build log](file://$jitpack/com/github/o/r/100.1.0/build.log)"; do
  grep -Fq -- "$expected" "$work/released-notes" || fail "D1: the notes lack $expected"
done
grep -Fq '### Maven repository' "$work/released-notes" && fail 'R1-S1: release notes should not list Maven repository before Pages publish'
grep -Fq 'https://o.github.io/r/maven' "$work/pages-summary" || fail 'R1-S2: Pages summary lacks the Maven repository URL'
grep -Fq 'First plugins' "$work/released-notes" && fail 'the notes reach past the previous stable tag'
grep -Fxq 'POST repos/o/r/pages/builds' "$work/api-writes" || fail 'D1: did not request a Pages build'

pages_checkout=$work/pages-verify
git clone --quiet --branch gh-pages "$origin" "$pages_checkout"
[ -f "$pages_checkout/.nojekyll" ] || fail 'D1: missing .nojekyll on gh-pages'
for module in catalog plugins rules testing; do
  ext=jar
  if [ "$module" = catalog ]; then ext=toml; fi
  for suffix in "$ext" pom module; do
    file="$pages_checkout/maven/com/github/o/r/$module/100.1.0/$module-100.1.0.$suffix"
    [ -s "$file" ] || fail "D1: missing $file"
    [ -s "$file.asc" ] || fail "D1: missing $file.asc"
  done
done

consumer=$work/consumer
mkdir -p "$consumer/gradle/wrapper"
cp "$source_root/gradlew" "$consumer/"
cp "$source_root/gradle/wrapper/gradle-wrapper.jar" "$consumer/gradle/wrapper/"
cp "$source_root/gradle/wrapper/gradle-wrapper.properties" "$consumer/gradle/wrapper/"
cp "$work/public.asc" "$consumer/gradle/verification-keyring.keys"

cat >"$consumer/gradle/verification-metadata.xml" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
   <configuration>
      <verify-metadata>true</verify-metadata>
      <verify-signatures>true</verify-signatures>
      <key-servers enabled="false"/>
      <trusted-artifacts>
         <trust group="^(?!com\.github\.o\.r\$).*\$" regex="true" reason="Verify only conventions"/>
      </trusted-artifacts>
      <trusted-keys>
         <trusted-key id="$key_fingerprint" group="com.github.o.r"/>
      </trusted-keys>
   </configuration>
</verification-metadata>
EOF

cat >"$consumer/settings.gradle.kts" <<EOF
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven("file://$pages_checkout/maven")
            }
            filter {
                includeGroup("com.github.o.r")
            }
        }
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.namespace == "conventions") {
                useModule("com.github.o.r:plugins:100.1.0")
            }
        }
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven("file://$pages_checkout/maven")
            }
            filter {
                includeGroup("com.github.o.r")
            }
        }
    }
    versionCatalogs {
        create("conventions") {
            from("com.github.o.r:catalog:100.1.0")
        }
    }
}

rootProject.name = "consumer"
EOF

cat >"$consumer/build.gradle.kts" <<'EOF'
plugins {
    id("conventions.sample")
}

val sampleVersion = conventions.versions.sample.get()
tasks.register("verifyCatalog") {
    doLast {
        require(sampleVersion == "1.0.0") { "unexpected catalog version: $sampleVersion" }
        println("catalog-verified:$sampleVersion")
    }
}
EOF

(cd "$consumer" && ./gradlew --no-daemon --refresh-dependencies verifySamplePlugin verifyCatalog) >"$work/consumer-log" 2>&1 \
  || { cat "$work/consumer-log" >&2; fail 'D1: consumer build with signature verification failed'; }
grep -Fq 'sample-plugin-applied' "$work/consumer-log" || fail 'D1: consumer did not apply sample plugin'
grep -Fq 'catalog-verified:1.0.0' "$work/consumer-log" || fail 'D1: consumer did not resolve catalog'

tampered=$work/pages-tampered
cp -R "$pages_checkout" "$tampered"
rm "$tampered/maven/com/github/o/r/plugins/100.1.0/plugins-100.1.0.jar.asc"
sed -i.bak "s|$pages_checkout|$tampered|g" "$consumer/settings.gradle.kts"
if (cd "$consumer" && ./gradlew --no-daemon --refresh-dependencies verifySamplePlugin) >"$work/log" 2>&1; then
  fail 'D1: consumer build passed without plugin signature'
fi

rev_after_100_1_0=$(gh_pages_rev)
if PGP_SIGNING_KEY="$signing_key" PGP_SIGNING_PASSWORD="$signing_password" \
  .github/release-this-repo/publish-pages.sh --publish o/r 100.1.0 >"$work/log" 2>&1; then
  fail 'D2: republishing an existing version passed'
fi
grep -Fq 'is already published to gh-pages' "$work/log" || fail 'D2: did not report already published'
[ "$(gh_pages_rev)" = "$rev_after_100_1_0" ] || fail 'D2: gh-pages changed on duplicate publish'

jitpack_built 100.0.0 ok
: >"$work/releases/100.0.0"
run_job 100.0.0 || fail 'D3: backfill dispatch failed'
[ ! -e "$work/released" ] || fail "D3: created a duplicate GitHub release: $(<"$work/released")"
[ "$(gh_pages_rev)" != "$rev_after_100_1_0" ] || fail 'D3: backfill dispatch did not update gh-pages'
git -C "$origin" ls-tree -r --name-only gh-pages >"$work/pages-tree"
grep -Fq 'maven/com/github/o/r/catalog/100.0.0/catalog-100.0.0.toml.asc' "$work/pages-tree" || fail 'D3: backfill missing 100.0.0 catalog signature'
grep -Fq 'maven/com/github/o/r/plugins/100.1.0/plugins-100.1.0.jar.asc' "$work/pages-tree" || fail 'D3: backfill dropped 100.1.0 plugins'

rev_before_s5=$(gh_pages_rev)
git checkout --quiet -b tamper-test 100.1.1
cat >>catalog/build.gradle.kts <<'EOF'

tasks.matching { it.name == "publishToPagesRepository" }.configureEach {
    val pomFile = file("${providers.gradleProperty("pagesRepoDir").get()}/com/github/o/r/catalog/100.1.0/catalog-100.1.0.pom")
    doLast {
        pomFile.appendText("\n")
    }
}
EOF
git add catalog/build.gradle.kts
commit 'test: attempt to modify an existing published file'
git tag 100.1.3
git checkout --quiet -
: >"$work/releases/100.1.3"
if PGP_SIGNING_KEY="$signing_key" PGP_SIGNING_PASSWORD="$signing_password" \
  .github/release-this-repo/publish-pages.sh --publish o/r 100.1.3 >"$work/log" 2>&1; then
  fail 'R1-S5: modifying an existing published file passed'
fi
grep -Fq 'refusing to modify or delete existing file on gh-pages: maven/com/github/o/r/catalog/100.1.0/catalog-100.1.0.pom' "$work/log" \
  || fail 'R1-S5: diff guard did not report the modified file'
[ "$(gh_pages_rev)" = "$rev_before_s5" ] || fail 'R1-S5: gh-pages changed when an existing file was modified'

rev_before_s1=$(gh_pages_rev)
rm -f "$work/api-writes"
if pages_api_mode=500 run_step request-pages-build >"$work/log" 2>&1; then
  fail 'R1-S6: Pages API 500 error succeeded silently'
fi
grep -Fq 'failed to check GitHub Pages for o/r' "$work/log" || fail 'R1-S6: did not report Pages API 500 error'
if pages_build_mode=500 run_step request-pages-build >"$work/log" 2>&1; then
  fail 'R2-S1: Pages build POST 500 error succeeded silently'
fi
grep -Fq 'failed to request GitHub Pages build for o/r' "$work/log" || fail 'R2-S1: did not report Pages build POST 500 error'
run_step request-pages-build >"$work/log" 2>&1 \
  || fail 'R2-S1: rerunning request-pages-build after a Pages API failure failed'
grep -Fxq 'POST repos/o/r/pages/builds' "$work/api-writes" || fail 'R2-S1: rerun did not request a Pages build'
[ "$(gh_pages_rev)" = "$rev_before_s1" ] || fail 'R2-S1: rerunning request-pages-build changed gh-pages'

rev_before_d4=$(gh_pages_rev)
rm -f "$work/releases/100.1.1"
if PGP_SIGNING_KEY="$signing_key" PGP_SIGNING_PASSWORD="$signing_password" \
  .github/release-this-repo/publish-pages.sh --publish o/r 100.1.1 >"$work/log" 2>&1; then
  fail 'D4: Pages publish without GitHub release passed'
fi
grep -Fq 'no GitHub release exists for 100.1.1' "$work/log" || fail 'D4: did not report missing GitHub release'
[ "$(gh_pages_rev)" = "$rev_before_d4" ] || fail 'D4: gh-pages changed without GitHub release'

: >"$work/releases/100.1.1"
if PGP_SIGNING_KEY='' PGP_SIGNING_PASSWORD="$signing_password" \
  .github/release-this-repo/publish-pages.sh --publish o/r 100.1.1 >"$work/log" 2>&1; then
  fail 'D5: Pages publish without PGP_SIGNING_KEY passed'
fi
grep -Fq 'PGP_SIGNING_KEY is not set' "$work/log" || fail 'D5: did not report missing PGP_SIGNING_KEY'
[ "$(gh_pages_rev)" = "$rev_before_d4" ] || fail 'D5: gh-pages changed without PGP_SIGNING_KEY'

if PGP_SIGNING_KEY="$signing_key" PGP_SIGNING_PASSWORD='' \
  .github/release-this-repo/publish-pages.sh --publish o/r 100.1.1 >"$work/log" 2>&1; then
  fail 'D5: Pages publish without PGP_SIGNING_PASSWORD passed'
fi
grep -Fq 'PGP_SIGNING_PASSWORD is not set' "$work/log" || fail 'D5: did not report missing PGP_SIGNING_PASSWORD'
[ "$(gh_pages_rev)" = "$rev_before_d4" ] || fail 'D5: gh-pages changed without PGP_SIGNING_PASSWORD'

jitpack_built 100.0.0 ok
releases_step_only 'the first stable tag' 100.0.0 '## 100.0.0 (' '- First plugins'

jitpack_built 100.1.1 ok
releases_step_only 'a tag with only skipped commits' 100.1.1 '## 100.1.1 (' "$(coordinates 100.1.1)"

jitpack_built 100.1.2 ok
releases_step_only 'a tag with only a merge commit' 100.1.2 '## 100.1.2 (' "$(coordinates 100.1.2)"

jitpack_built 101.0.0 ok
releases_step_only 'a breaking release' 101.0.0 '## 101.0.0 (' "$(coordinates 101.0.0)"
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

cp keys/conventions-release.asc "$work/saved-public.asc"
cat >keys/conventions-release.asc <<'EOF'
-----BEGIN PGP PUBLIC KEY BLOCK-----

xgoGAQAAAAAAAA==
-----END PGP PUBLIC KEY BLOCK-----
EOF
.github/release-this-repo/release.sh o/r 100.1.0 >"$work/dry-run-v6" 2>"$work/log" || fail 'R1-B1: release.sh failed on a non-v4 key file'
mv "$work/saved-public.asc" keys/conventions-release.asc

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

for module in "$source_root"/toolchain/plugins/*/module.yaml; do
  grep -Fxq '  - //publishing.module-template.yaml' "$module" || fail "${module#"$source_root/"} does not apply publishing.module-template.yaml, so the release would fail"
done

add_toolchain_module() {
  mkdir -p "toolchain/plugins/$1/src"
  printf 'product: jvm/lib\n\napply:\n  - //publishing.module-template.yaml\n' >"toolchain/plugins/$1/module.yaml"
  printf 'fun %s() = Unit\n' "$1" >"toolchain/plugins/$1/src/$1.kt"
}

tag_toolchain() {
  git add toolchain
  commit "feat(toolchain): $1"
  git tag "$1"
  : >"$work/releases/$1"
}

publish_pages() {
  PGP_SIGNING_KEY="$signing_key" PGP_SIGNING_PASSWORD="$signing_password" \
    .github/release-this-repo/publish-pages.sh "$@" >"$work/published" 2>"$work/log"
}

publishes_nothing() {
  local case=$1 tag=$2 reason=$3 before
  before=$(gh_pages_rev)
  if publish_pages --publish o/r "$tag"; then fail "$case: the publish passed"; fi
  grep -Fq -- "$reason" "$work/log" || fail "$case: the publish did not say $reason"
  [ "$(gh_pages_rev)" = "$before" ] || fail "$case: gh-pages changed"
}

mkdir -p toolchain
cp "$source_root/toolchain/kotlin" "$source_root/toolchain/publishing-target.module-template.yaml" toolchain/
sed 's/group: .*/group: com.github.o.r/' "$source_root/toolchain/publishing.module-template.yaml" >toolchain/publishing.module-template.yaml
printf 'modules:\n  - plugins/*\n' >toolchain/project.yaml
add_toolchain_module greeting
tag_toolchain 102.0.0
publish_pages --publish o/r 102.0.0 || fail 'a release with a toolchain plugin failed'
git -C "$origin" ls-tree -r --name-only gh-pages >"$work/pages-tree"
for suffix in jar pom module; do
  file=maven/com/github/o/r/greeting/102.0.0/greeting-102.0.0.$suffix
  grep -Fxq "$file" "$work/pages-tree" || fail "a release with a toolchain plugin: missing $file"
  git -C "$origin" show "gh-pages:$file" >"$work/signed"
  git -C "$origin" show "gh-pages:$file.asc" >"$work/signed.asc"
  release_key --verify "$work/signed.asc" "$work/signed" 2>"$work/log" || fail "a release with a toolchain plugin: $file has no signature of the release key"
done

add_toolchain_module farewell
tag_toolchain 102.1.0
rev_before_dry_run=$(gh_pages_rev)
publish_pages o/r 102.1.0 || fail 'the dry run with a second toolchain plugin failed'
[ "$(gh_pages_rev)" = "$rev_before_dry_run" ] || fail 'the dry run changed gh-pages'
for file in farewell/102.1.0/farewell-102.1.0.jar.asc greeting/102.1.0/greeting-102.1.0.jar.asc greeting/maven-metadata.xml; do
  grep -Fxq "maven/com/github/o/r/$file" "$work/published" || fail "the dry run does not list $file"
done

echo 'product: jvm/lib' >toolchain/plugins/farewell/module.yaml
tag_toolchain 102.2.0
publishes_nothing 'a toolchain plugin that is not published' 102.2.0 "Module 'farewell' does not have repository with id 'release'"

add_toolchain_module farewell
echo 'fun farewell() = missing' >toolchain/plugins/farewell/src/farewell.kt
tag_toolchain 102.3.0
publishes_nothing 'a toolchain plugin that does not compile' 102.3.0 "Unresolved reference 'missing'"

add_toolchain_module farewell
tag_toolchain 102.4.0
key_that_gradle_alone_signs_with=$(
  release_key --quick-generate-key 'Certify only <certify@example.com>' rsa3072 cert never
  release_key --armor --export-secret-keys certify@example.com
)
signing_key=$key_that_gradle_alone_signs_with \
  publishes_nothing 'a toolchain plugin that cannot be signed' 102.4.0 "doesn't contain any signing-capable (sub-)key"

exit "$failed"
