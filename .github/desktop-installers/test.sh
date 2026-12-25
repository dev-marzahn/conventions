#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

failed=0
check() {
  local case=$1
  shift
  if "$@"; then
    echo "ok: $case"
  else
    printf 'FAIL: %s\nexit %s, said:\n%s\n' "$case" "$status" "$said" >&2
    failed=1
  fi
}

passed_with() {
  [ "$status" -eq 0 ] && [[ $said == *"$1"* ]]
}

failed_with() {
  [ "$status" -ne 0 ] && [[ $said == *"::error::"*"$1"* ]]
}

plan() {
  : >"$work/output"
  status=0
  said=$(env APP_NAME=sample VERSION=1.2.3 CHANNEL=release COMMIT=0123456789abcdef0123456789abcdef01234567 \
    MACOS_APP_TASK='' MSI_TASK='' DEB_TASK='' LINUX_APP_TASK='' APPIMAGE_DESKTOP_ENTRY='' APPIMAGE_ICON='' \
    MAX_INSTALLER_MB='' GITHUB_OUTPUT="$work/output" "$@" "$here/plan.sh" 2>&1) || status=$?
}

planned() {
  [ "$status" -eq 0 ] && grep -qxF -- "$1" "$work/output"
}

planned_platforms() {
  [ "$status" -eq 0 ] && [ "$(sed -n 's/^platforms=//p' "$work/output" | jq -r 'map(.name + " on " + .runner) | join(", ")')" = "$1" ]
}

plan MACOS_APP_TASK=app MSI_TASK=msi DEB_TASK=deb LINUX_APP_TASK=app APPIMAGE_DESKTOP_ENTRY=a.desktop APPIMAGE_ICON=a.png
check 'all four tasks build on four runners' planned_platforms \
  'macos-arm64 on macos-15, macos-x64 on macos-15-intel, windows-x64 on windows-latest, linux-x64 on ubuntu-latest'
plan MACOS_APP_TASK=app
check 'the macOS task alone starts no Windows or Linux runner' planned_platforms \
  'macos-arm64 on macos-15, macos-x64 on macos-15-intel'
plan MSI_TASK=msi
check 'the msi task alone starts only Windows' planned_platforms 'windows-x64 on windows-latest'
plan DEB_TASK=deb
check 'the deb task alone starts only Linux' planned_platforms 'linux-x64 on ubuntu-latest'
plan LINUX_APP_TASK=app APPIMAGE_DESKTOP_ENTRY=a.desktop APPIMAGE_ICON=a.png
check 'the Linux app task alone starts only Linux' planned_platforms 'linux-x64 on ubuntu-latest'
plan
check 'no task at all is refused' failed_with 'Nothing to build'

plan DEB_TASK=deb VERSION=102.11.0+5.abcdef0 CHANNEL=nightly
check 'a prerelease version installs as X.Y.Z' planned 'package-version=102.11.0'
check 'a nightly is labelled with its channel' planned 'label=nightly'
plan DEB_TASK=deb VERSION=102.11.0
check 'a release is labelled with its version' planned 'label=102.11.0'
plan DEB_TASK=deb VERSION=v1.2.3
check 'a release is built without the leading v' planned 'version=1.2.3'
check 'a release installs without the leading v' planned 'package-version=1.2.3'
check 'a release is labelled without the leading v' planned 'label=1.2.3'
plan DEB_TASK=deb VERSION=v1.2.3+5.abcdef0 CHANNEL=nightly
check 'a nightly is built without the leading v' planned 'version=1.2.3+5.abcdef0'
check 'a nightly installs without the leading v' planned 'package-version=1.2.3'

sha=0123456789abcdef0123456789abcdef01234567
for version in "1.2.3+5.${sha:0:7}" "1.2.3+5.$sha"; do
  plan DEB_TASK=deb VERSION="$version" CHANNEL=nightly
  check "the prerelease version '$version' is accepted" planned "version=$version"
done
for version in '' 1.2 vv1.2.3 1.2.3-rc.1 1.2.3+5 1.2.3+5.xyz "1.2.3+5.${sha:0:6}" "1.2.3+5.${sha}0" '1.2.3 '; do
  plan DEB_TASK=deb VERSION="$version" CHANNEL=nightly
  check "the version '$version' is refused" failed_with "version must be X.Y.Z or X.Y.Z+<commits>.<sha>, not '$version'"
done
plan DEB_TASK=deb VERSION=1.2.3+5.abcdef0 CHANNEL=release
check 'a prerelease version on a release is refused' failed_with "a release needs a version X.Y.Z, not '1.2.3+5.abcdef0'"
for channel in '' beta Canary; do
  plan DEB_TASK=deb CHANNEL="$channel"
  check "the channel '$channel' is refused" failed_with "not '$channel'"
done
plan DEB_TASK=deb COMMIT=main
check 'a branch in place of a commit is refused' failed_with "not 'main'"
plan DEB_TASK=deb APP_NAME='../sample'
check 'an app name that is no file name is refused' failed_with "not '../sample'"
plan DEB_TASK=deb MAX_INSTALLER_MB=0.5
check 'a size limit that is no whole number is refused' failed_with "not '0.5'"
plan LINUX_APP_TASK=app APPIMAGE_ICON=a.png
check 'an AppImage without its desktop entry is refused' failed_with 'needs appimage-desktop-entry and appimage-icon'

mkdir -p "$work/scripts" "$work/repository/app"
cp "$here/build-installer.sh" "$here/create-dmg.sh" "$here/retry-hdiutil.sh" "$here/verify-signature.sh" \
  "$here/fakes/appimage.sh" "$work/scripts"
cp "$here/fakes/gradlew" "$work/repository/app"

build() {
  local platform=$1 format=$2 task=$3
  shift 3
  rm -rf "$work/temp" "$work/repository/app/desktop"
  mkdir "$work/temp"
  : >"$work/calls"
  status=0
  said=$(cd "$work/repository" && env PATH="$here/fakes/bin:$PATH" RUNNER_TEMP="$work/temp" CALLS="$work/calls" FAILURES=0 \
    FAILURE='' ATTACH_FAILURES=0 ATTACH_FAILURE='' REFUSAL='' APP_NAME=sample LABEL=canary PLATFORM="$platform" WORKING_DIRECTORY=app MAX_INSTALLER_MB='' \
    APPIMAGE_DESKTOP_ENTRY=packaging/a.desktop APPIMAGE_ICON=packaging/a.png "$@" \
    "$work/scripts/build-installer.sh" "$format" "$task" 2>&1) || status=$?
}

left() {
  [ "$status" -eq 0 ] && [ "$(ls "$work/temp/desktop-installers")" = "$1" ]
}

calls() {
  [ "$(<"$work/calls")" = "$1" ]
}

attempts() {
  [ "$(grep -cx "$1" "$work/calls")" -eq "$2" ]
}

busy_attempts_shown() {
  [ "$(grep -c '^hdiutil found the disk image busy (attempt [1-4] of 5)$' <<<"$said")" -eq "$1" ]
}

volume_holds() {
  [ "$(<"$work/calls.volume")" = "$1" ]
}

codesign_got() {
  [ "$(<"$work/calls.codesign")" = "$1" ]
}

build linux-x64 deb deb
check 'a deb is named for its app, channel and platform' left sample-canary-linux-x64.deb
build linux-x64 AppImage linuxApp
check 'an AppImage is named for its app, channel and platform' left sample-canary-linux-x64.AppImage
check 'the AppImage script gets the app directory, desktop entry, icon and output' calls \
  "./desktop/build/compose/binaries/main-release/app/My App|$work/repository/packaging/a.desktop|$work/repository/packaging/a.png|$work/temp/desktop-installers/sample-canary-linux-x64.AppImage|"
build macos-arm64 dmg app
check 'an app that holds another .app makes one dmg' left sample-canary-macos-arm64.dmg
check 'the dmg holds the app beside a link to Applications' volume_holds $'Applications\nMy App.app'

build linux-x64 deb app
check 'a task that leaves no installer is named' failed_with 'app left no .deb file in build/compose/binaries'
build macos-x64 dmg deb
check 'a task that leaves no .app is named' failed_with 'deb left no .app directory in build/compose/binaries'
build windows-x64 msi twoMsis
check 'a task that leaves two installers is named' failed_with 'twoMsis must leave one .msi file in build/compose/binaries, but left 2'
build linux-x64 deb brokenDeb
check 'a failed Gradle run leaves no installer' [ ! -e "$work/temp/desktop-installers" ]

build linux-x64 deb deb MAX_INSTALLER_MB=1
check 'an installer over the limit is named with its size' failed_with \
  'sample-canary-linux-x64.deb is 2000000 bytes, over the limit of 1 MB'
build linux-x64 deb deb MAX_INSTALLER_MB=2
check 'an installer at the limit passes' passed_with 'sample-canary-linux-x64.deb is 2000000 bytes'

build macos-arm64 dmg app FAILURES=4 FAILURE='Resource busy'
check 'a busy disk image is retried' left sample-canary-macos-arm64.dmg
build macos-arm64 dmg app FAILURES=9 FAILURE='Resource busy'
check 'a disk image that stays busy fails' failed_with 'hdiutil could not create sample-canary-macos-arm64.dmg'
check 'a disk image that stays busy is tried five times' attempts create 5
build macos-arm64 dmg app FAILURES=9 FAILURE='No space left on device'
check 'any other hdiutil failure is not retried' attempts create 1

busy='Resource temporarily unavailable'
build macos-arm64 dmg app ATTACH_FAILURES=4 ATTACH_FAILURE="$busy"
check 'a dmg that is busy four times is opened again' left sample-canary-macos-arm64.dmg
check 'the log shows each busy attempt to open a dmg' busy_attempts_shown 4
build macos-arm64 dmg app ATTACH_FAILURES=9 ATTACH_FAILURE="$busy"
check 'a dmg that stays busy is named with the reason' failed_with \
  "hdiutil could not open sample-canary-macos-arm64.dmg: hdiutil: attach failed - $busy"
check 'a dmg that stays busy is opened five times' attempts attach 5
build macos-arm64 dmg app ATTACH_FAILURES=9 ATTACH_FAILURE='image not recognised'
check 'a dmg that cannot be opened is named with the reason' failed_with \
  'hdiutil could not open sample-canary-macos-arm64.dmg: hdiutil: attach failed - image not recognised'
check 'a dmg that cannot be opened for another reason is not opened again' attempts attach 1
build macos-arm64 dmg app
check 'the signature is checked on the app in the finished dmg' codesign_got \
  '--verify --deep --strict --verbose=1 sample-canary-macos-arm64.dmg/My App.app'
for platform in macos-arm64 macos-x64; do
  build "$platform" dmg app REFUSAL=$'a sealed resource is missing or invalid\nfile added: /My App.app/Contents/added'
  check "a broken signature on $platform fails with the reason" failed_with \
    "sample-canary-$platform.dmg: the signature of My App.app is not valid: a sealed resource is missing or invalid"
done
unsigned='code object is not signed at all'
build macos-arm64 dmg app REFUSAL="$unsigned"$'\nIn architecture: arm64'
check 'an unsigned arm64 app fails' failed_with \
  "sample-canary-macos-arm64.dmg: the signature of My App.app is not valid: $unsigned"
build macos-x64 dmg app REFUSAL="$unsigned"$'\nIn architecture: x86_64'
check 'an unsigned x64 app passes and is named as unsigned' passed_with \
  'sample-canary-macos-x64.dmg: My App.app is unsigned, which Intel Macs accept'
build macos-x64 dmg app REFUSAL="$unsigned"$'\nIn subcomponent: /My App.app/Contents/a.dylib\nIn architecture: x86_64'
check 'a signed x64 app with an unsigned library fails' failed_with \
  "sample-canary-macos-x64.dmg: the signature of My App.app is not valid: $unsigned"

add_extra_files() {
  local installers=$work/temp/desktop-installers build=$work/repository/build
  rm -rf "$work/temp" "$build"
  mkdir -p "$installers" "$build/other"
  echo installer >"$installers/sample-canary-linux-x64.deb"
  echo renamed >"$build/sample-canary-linux-x64.deb"
  echo source >"$build/library source.tar"
  echo other >"$build/other/library source.tar"
  echo hidden >"$build/.notice"
  ln -s 'library source.tar' "$build/link.tar"
  echo outside >"$work/outside.tar"
  echo outside >"$work/repository/..\\outside.tar"
  status=0
  said=$(cd "$work/repository" && RUNNER_TEMP="$work/temp" EXTRA_FILES="$1" "$here/add-extra-files.sh" 2>&1) || status=$?
}

to_upload() {
  [ "$(cd "$work/temp/desktop-installers" && find . -type f -exec grep -H '' {} + | LC_ALL=C sort)" = "$1" ]
}

added() {
  [ "$status" -eq 0 ] && to_upload "$1"
}

installer='./sample-canary-linux-x64.deb:installer'
add_extra_files $'\nbuild/library source.tar\n  \nbuild/.notice\n'
check 'extra files join the installers under their own names, blank lines ignored' added \
  $'./.notice:hidden\n./library source.tar:source\n'"$installer"
add_extra_files $'\n \n'
check 'blank lines alone add nothing' added "$installer"
add_extra_files $'build/100%25.tar\nbuild/library source.tar\nbuild/other\nbuild/link.tar\n/etc/hosts\n../outside.tar\nbuild/../../outside.tar\n..\\outside.tar'
check 'one error names every path that is no regular file in the repository' failed_with \
  'These are not: build/100%2525.tar, build/other, build/link.tar, /etc/hosts, ../outside.tar, build/../../outside.tar, ..\outside.tar'
add_extra_files build/sample-canary-linux-x64.deb
check 'an extra file with the name of an installer is refused' failed_with 'has the name of: build/sample-canary-linux-x64.deb'
check 'an extra file does not replace an installer' to_upload "$installer"
add_extra_files $'build/library source.tar\nbuild/other/library source.tar'
check 'an extra file with the name of another is refused' failed_with 'has the name of: build/other/library source.tar'
check 'an extra file does not replace another' to_upload $'./library source.tar:source\n'"$installer"

exit "$failed"
