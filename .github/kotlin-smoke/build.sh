#!/usr/bin/env bash
set -euo pipefail

: "${MODULE:?}" "${WALK_MODULE:?}" "${VARIANT:?}"

first_letter=$(tr '[:lower:]' '[:upper:]' <<<"${VARIANT:0:1}")
mapping=build/tasks/_${MODULE}_codeAndroid$first_letter${VARIANT:1}/mapping.txt

rm -f "$mapping"
./kotlin build -m "$MODULE" -m "$WALK_MODULE" -v "$VARIANT"
[ -e "$mapping" ] || {
  echo "::error::The build did not shrink the variant $VARIANT of the module $MODULE: there is no $mapping. Base the variant on release."
  exit 1
}
echo "R8_MAPPINGS=./$mapping" >>"$GITHUB_ENV"
