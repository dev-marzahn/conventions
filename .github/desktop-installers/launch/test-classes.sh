#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/test-support.sh"

compiled=$work/compiled
javac -d "$compiled" $(find "$here/stand-in/as-compiled" -name '*.java')
javac -d "$compiled" $(find "$here/stand-in/as-shipped" -name '*.java')
export CODE_THAT_RAN=$work/code-that-ran

ship() {
  local class arguments=()
  for class in "$@"; do arguments+=(-C "$compiled" "planted/$class.class"); done
  jar --create --file "$work/planted.jar" "${arguments[@]}"
  class_path=$work/stand-in.jar:$work/planted.jar
}

ship_multi_release() {
  local versioned=$work/multi-release/META-INF/versions/$1/planted
  rm -rf "$work/multi-release"
  mkdir -p "$versioned" "$work/multi-release/planted"
  cp "$compiled/planted/Paper.class" "$work/multi-release/planted/"
  echo 'not a class' >"$versioned/Paper.class"
  echo 'Multi-Release: true' >"$work/manifest"
  jar --create --file "$work/planted.jar" --manifest "$work/manifest" -C "$work/multi-release" .
  class_path=$work/stand-in.jar:$work/planted.jar
}

ship_class_of_the_runtime() {
  mkdir -p "$work/of-the-runtime/org/w3c/dom"
  echo 'never read' >"$work/of-the-runtime/org/w3c/dom/Node.class"
  jar --create --file "$work/planted.jar" -C "$work/of-the-runtime" .
  class_path=$work/stand-in.jar:$work/planted.jar
}

said_once() {
  [ "$(grep -cF -- "$1" <<<"$said")" -eq 1 ]
}

refused_only() {
  local installer=$1 refusal
  shift
  [ "$status" -eq 1 ] && [ "$(grep -c '^::error::' <<<"$said")" -eq $# ] || return 1
  for refusal in "$@"; do
    said_once "::error::$installer: the app's class planted.$refusal" || return 1
  done
  said_once "$installer: the app drew its first screen after " && nothing_left
}

passed_naming() {
  passed stand-in.dmg && said_once "stand-in.dmg: the app's class $1"
}

passed_naming_no_class() {
  passed stand-in.dmg && [[ $said != *"the app's class "* ]]
}

changed_superclass="ExtendsInterface does not load: java.lang.IncompatibleClassChangeError: class planted.ExtendsInterface"
wrong_type='ReturnsWrongType does not load: java.lang.VerifyError: Bad return type'
removed_class='ExtendsRemovedClass does not load: java.lang.NoClassDefFoundError: planted/RemovedClass'

ship RunsCode Paper
make_dmg draws
start "$work/stand-in.dmg"
check 'an app whose classes all load passes' passed_naming_no_class
check 'no code of a loaded class runs' [ ! -e "$CODE_THAT_RAN" ]

ship ExtendsInterface Shape ReturnsWrongType Paper Sheet
make_dmg draws
start "$work/stand-in.dmg"
check 'a class that does not load and one that the verifier refuses each fail an app that draws' \
  refused_only stand-in.dmg "$changed_superclass" "$wrong_type"

ship ExtendsInterface Shape
make_msi draws
make_deb draws
make_appimage draws
for installer in stand-in.msi stand-in.deb stand-in.AppImage; do
  start "$work/$installer"
  check "a refused class in $installer fails" refused_only "$installer" "$changed_superclass"
done

make_dmg throws
start "$work/stand-in.dmg"
check 'a refused class is reported beside a failed first screen' failed_with \
  "stand-in.dmg: the app's class planted.$changed_superclass" \
  '::error::stand-in.dmg: the app failed: java.lang.IllegalStateException: planted while drawing'

ship ImplementsOptionalLibrary
make_dmg draws
start "$work/stand-in.dmg"
check 'a class that needs a library the app does not ship passes and is named' passed_naming \
  'planted.ImplementsOptionalLibrary is not checked: it needs optional.library.Listener, whose library the app does not ship'

ship ExtendsRemovedClass Paper
make_dmg draws
start "$work/stand-in.dmg"
check 'a class that needs a removed class of a shipped package fails' refused_only stand-in.dmg "$removed_class"

ship MentionsRemovedClass
make_dmg draws
start "$work/stand-in.dmg"
check 'a class that loads without the removed class it mentions passes' passed_naming_no_class

ship HasFieldOfRemovedClass InheritsFieldOfRemovedClass
make_dmg draws
start "$work/stand-in.dmg"
check 'a class with a public field of a removed class passes, and so does its subclass' passed_naming_no_class

ship_class_of_the_runtime
make_dmg draws
start "$work/stand-in.dmg"
check 'a class that the runtime has too passes' passed_naming_no_class

ship ImplementsSqlWrapper
jlink --add-modules java.desktop,java.instrument --output "$work/runtime"
make_dmg draws "$work/runtime/bin/java"
start "$work/stand-in.dmg"
check 'the classes are loaded on the runtime of the app' passed_naming \
  'planted.ImplementsSqlWrapper is not checked: it needs java.sql.Wrapper, whose library the app does not ship'

ship_multi_release 17
make_dmg draws
start "$work/stand-in.dmg"
check 'a broken class for the Java version of the app fails' refused_only stand-in.dmg \
  'Paper does not load: java.lang.ClassFormatError: '
ship_multi_release 99
make_dmg draws
start "$work/stand-in.dmg"
check 'a broken class for a later Java version passes' passed_naming_no_class

make_dmg draws false
start "$work/stand-in.dmg"
check 'an app that ends before its classes are checked fails' failed_with \
  "stand-in.dmg: the app's classes could not be checked" \
  '::error::stand-in.dmg: the app exited with status 1 before it was asked to end'

make_dmg draws
CLASS_CHECK_SECONDS=0 start "$work/stand-in.dmg"
check 'a check of the classes that reaches its time limit fails and the app is killed' failed_with \
  "stand-in.dmg: the app's classes could not be checked within 0 seconds" 'the app drew its first screen after '

exit "$failed"
