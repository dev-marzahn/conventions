#!/usr/bin/env bash
set -euo pipefail

task=$1
echo "$task on ${ORG_GRADLE_PROJECT_conventionsChannel:-no channel}" >>"$CALLS"

outcome=''
[ "$task" != "$FAILING" ] || outcome='<failure type="java.lang.AssertionError">planted</failure>'
case $task in
  fastCheck | heavyTest)
    mkdir -p "build/test-results/$task"
    echo "<testsuite><testcase classname=\"$task.CartTest\" name=\"adds\">$outcome</testcase></testsuite>" \
      >"build/test-results/$task/TEST-$task.xml" ;;
esac
[ -z "$outcome" ]
