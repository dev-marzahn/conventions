#!/usr/bin/env bash
set -euo pipefail

command=$*
echo "$command on ${CONVENTIONS_CHANNEL:-no channel}, CI=${CI:-unset}" >>"$CALLS"

outcome='' failures='[]'
if [ "$command" = "$FAILING" ]; then
  outcome='<failure type="java.lang.AssertionError">planted</failure>'
  failures='[{"test": "CartTest", "reachable": false, "message": "planted"}]'
fi
test="<testcase classname=\"CartTest\" name=\"adds\">$outcome</testcase>"
[ "$command" != "$WITHOUT_TESTS" ] || test=''
case $command in
  'do '*)
    mkdir -p build/reports/cart/jvm
    echo "<testsuite>$test</testsuite>" >build/reports/cart/jvm/TEST-junit-jupiter.xml
    echo '<testsuite/>' >build/reports/cart/jvm/TEST-junit-vintage.xml ;;
esac
if [ "$command, CI=${CI:-unset}" = 'do fast-check, CI=true' ]; then
  git merge-base HEAD refs/remotes/origin/HEAD
  mkdir -p build/flaky-tests
  echo "{\"failures\": $failures}" >build/flaky-tests/verdict.json
  exit 0
fi
[ -z "$outcome" ]
