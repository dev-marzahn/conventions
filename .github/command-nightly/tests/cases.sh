#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/../../command-setup/tests/workflow-test.sh"

git init -q -b main "$work/remote"
cd "$work/remote"
cp "$here/../../command-setup/tests/check-surroundings.sh" .
cat >junit.xml <<'XML'
<testsuite name="cart">
  <testcase classname="cart" name="adds"/>
  <testcase classname="cart" name="pays later"><skipped/></testcase>
  <testcase classname="cart" name="pays"><failure type="AssertionError" message="planted message">planted trace</failure></testcase>
</testsuite>
XML
first=$(commit first)
git -c tag.gpgSign=false tag 1.0.0
gated=$(commit gated)
later=$(commit 'main moves on')

ln -s "$here/fake-stat.sh" "$work/bin/stat"
ln -s "$here/../../release-gating/test.sh" "$work/bin/gh"

export GITHUB_SHA="$later" GITHUB_WORKFLOW_REF=o/r/.github/workflows/nightly.yml@refs/heads/main
event=$(jq -n --arg gated "$gated" --arg clone_url "file://$work/remote" \
  '{pull_request: {head: {sha: $gated}}, repository: {default_branch: "main", $clone_url}}')

nightly() {
  history=${history:-} GITHUB_EVENT_NAME=${event_name:-schedule} \
    run_workflow command-nightly.yml "$event" "$1" "$2" bun-version=1.4 node-version=24 "${@:3}"
}
summary_has() { grep -qF -- "$1" "$GITHUB_STEP_SUMMARY" || complain "no '$1' in the summary: $(<"$GITHUB_STEP_SUMMARY")"; }
summary_lacks() { ! grep -qF -- "$1" "$GITHUB_STEP_SUMMARY" || complain "'$1' in the summary: $(<"$GITHUB_STEP_SUMMARY")"; }

one_job='jobs=[{"name": "heavy", "run": "echo tested $(git rev-parse HEAD)"}]'

history="$gated success 1" nightly passes 'a scheduled run on a commit a nightly passed on' "$one_job"
log_has 'job plan: skipped'
log_has 'job tests: skipped'
log_has 'output tested=false'
calls_are ''

for conclusion in failure cancelled; do
  history="$gated $conclusion 1" nightly passes "a scheduled run on a commit whose nightly ended with $conclusion" "$one_job"
  log_has 'job heavy: success'
  log_has 'output tested=true'
done

history="$gated success 1" event_name=workflow_dispatch nightly passes 'a manual run on a commit a nightly passed on' "$one_job"
log_has "tested $gated"
log_has 'output tested=true'
log_has 'set up oven-sh/setup-bun {"bun-version": "1.4"}'
log_has 'set up actions/setup-node {"node-version": "24"}'
calls_are 'bun install --frozen-lockfile'
[ ! -s "$GITHUB_STEP_SUMMARY" ] || complain "a green job without JUnit reports wrote a summary: $(<"$GITHUB_STEP_SUMMARY")"

nightly fails 'a failed job between two others' 'jobs=[
  {"name": "first", "run": "true"},
  {"name": "second", "run": "false\necho went on"},
  {"name": "third", "run": "true"}
]'
log_has 'job first: success'
log_has 'job second: failure'
log_has 'job third: success'
log_lacks 'went on'
summary_has '## second'
summary_has 'The test command failed or could not start.'
summary_has 'No test report of this run was found.'
summary_lacks '## first'

nightly passes "an entry's own packages and variables, beside a job without them" system-packages=unar 'jobs=[
  {"name": "own", "run": "echo \"got $IMAGE\"", "system-packages": ["ffmpeg", "g++"], "env": {"IMAGE": "a \"b\" $c\nd"}},
  {"name": "plain", "run": "echo \"image: ${IMAGE:-none}\""}
]'
log_has 'got a "b" $c'
log_has 'image: none'
calls_are 'apt-get update -qq
apt-get install -y -qq --no-install-recommends unar ffmpeg g++
bun install --frozen-lockfile
apt-get update -qq
apt-get install -y -qq --no-install-recommends unar
bun install --frozen-lockfile'

reported='"mkdir -p out/.trace; cp junit.xml out/; echo planted output | tee -a out/.trace/log \"$GITHUB_STEP_SUMMARY\"; exit ${EXIT:-0}"'
nightly fails 'the reports and files of a failed job and a green one' "jobs=[
  {\"name\": \"broken\", \"run\": $reported, \"env\": {\"EXIT\": \"1\"}, \"junit\": [\"none/*.xml\", \"out/*.xml\"], \"failure-artifacts\": [\"out/*.xml\", \"out/.trace/*\"]},
  {\"name\": \"green\", \"run\": $reported, \"junit\": [\"out/*.xml\"], \"failure-artifacts\": [\"out/*.xml\"]}
]"
summary_has '## broken'
summary_has '## green'
summary_has '` cart#pays `: ` AssertionError `'
summary_has '` cart#pays later `'
summary_lacks planted
log_has 'kept in broken: out/junit.xml'
log_has 'kept in broken: out/.trace/log'
log_lacks 'kept in green'

nightly fails 'an install that fails' install=false 'jobs=[{"name": "heavy", "run": "echo ran heavy", "junit": ["junit.xml"]}]'
log_lacks 'ran heavy'
summary_has '## heavy'
summary_has 'The test command failed or could not start.'
summary_has 'No test report of this run was found.'
summary_lacks 'cart#pays'

nightly passes 'a list a command of the repo prints' \
  'jobs-command=BASE_SHA=$(git rev-parse HEAD^) ./check-surroundings.sh >&2; jq -n "[{name: \"cart\", run: \"echo ran cart\"}, {name: \"shop\", run: \"echo ran shop\"}]"'
log_has 'ran cart'
log_has 'ran shop'

nightly fails 'a command for the list that fails' "jobs-command=echo '[{\"name\": \"cart\", \"run\": \"true\"}]'; false"
log_has 'job tests: skipped'

nightly passes 'what the commands of the repo see' 'install=! env | grep "ghs[_]"' 'jobs=[{
  "name": "surroundings",
  "run": "./check-surroundings.sh; git describe --tags; if env | grep ^COMMAND=; then exit 1; fi; for file in \"$GITHUB_ENV\" \"$GITHUB_PATH\"; do [ \"$file\" = /dev/null ]; done",
  "env": {"BASE_SHA": "'"$first"'"}
}]'
log_has '1.0.0-1-g'

stops() {
  nightly fails "$1" "${@:3}"
  log_has "::error::$2"
  log_has 'job tests: skipped'
}
stops 'both a list and a command for it' 'Give either jobs or jobs-command, not both' "$one_job" 'jobs-command=echo'
stops 'neither a list nor a command for it' 'Give either jobs or jobs-command'
stops 'an empty list' 'The list of jobs is empty' 'jobs=[]'
stops 'a list that is no JSON' 'The jobs are no JSON list: ' 'jobs=- name: heavy'
stops 'an object in place of the list' 'The jobs are no JSON list' 'jobs={"name": "heavy", "run": "true"}'
stops 'a text in place of an entry' 'Job 1 is no object' 'jobs=["heavy"]'
stops 'an entry without a name' 'Job 2 has no name' 'jobs=[{"name": "heavy", "run": "true"}, {"run": "true"}]'
stops 'two entries of the same name' 'Job 2 ("heavy") has the name of an earlier job' \
  'jobs=[{"name": "heavy", "run": "true"}, {"name": "heavy", "run": "false"}]'
stops 'an entry without a command' 'Job 1 ("heavy") has no run' 'jobs=[{"name": "heavy"}]'
stops 'a name no artifact can have' 'Job 1 ("a/b") has a wrong name: ' 'jobs=[{"name": "a/b", "run": "true"}]'
stops 'an unknown key' 'Job 1 ("heavy") has the unknown key "timeout"' 'jobs=[{"name": "heavy", "run": "true", "timeout": 5}]'

wrong_value() {
  stops "a wrong $1: $2" "Job 1 (\"heavy\") has a wrong $1: " "jobs=[{\"name\": \"heavy\", \"run\": \"true\", \"$1\": $2}]"
}
wrong_value run '" "'
wrong_value timeout-minutes 0
wrong_value timeout-minutes 301
wrong_value timeout-minutes '"45"'
wrong_value timeout-minutes true
wrong_value system-packages '"ffmpeg"'
wrong_value junit '[1]'
wrong_value failure-artifacts '[""]'
wrong_value env '{"CI": 1}'
wrong_value env '{"A B": "1"}'

exit "$failed"
