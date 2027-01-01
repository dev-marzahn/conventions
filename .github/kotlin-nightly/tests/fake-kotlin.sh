#!/usr/bin/env bash
set -euo pipefail

command=$*
echo "$command on ${CONVENTIONS_CHANNEL:-no channel}, CI=${CI:-unset}" >>"$CALLS"

outcome=''
[ "$command" != "$FAILING" ] || outcome='<failure type="java.lang.AssertionError">planted</failure>'
test="<testcase classname=\"CartTest\" name=\"adds\">$outcome</testcase>"
[ "$command" != "$WITHOUT_TESTS" ] || test=''
case $command in
  'do '*)
    mkdir -p build/reports/cart/jvm
    echo "<testsuite>$test</testsuite>" >build/reports/cart/jvm/TEST-junit-jupiter.xml
    echo '<testsuite/>' >build/reports/cart/jvm/TEST-junit-vintage.xml ;;
esac
[ -z "$outcome" ]
