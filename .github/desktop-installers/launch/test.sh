#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
source "$here/test-support.sh"

app_failed_with() {
  failed_with "stand-in.dmg: $1" 'the stand-in started'
}

one_jvm_picked_up_the_options() {
  [ "$(grep -c '^Picked up JAVA_TOOL_OPTIONS' <<<"$said")" -eq 1 ]
}

make_dmg draws
start "$work/stand-in.dmg"
check 'the app from a dmg passes once it has drawn' passed stand-in.dmg
make_msi draws
start "$work/stand-in.msi"
check 'the app from an msi passes once it has drawn' passed stand-in.msi
make_deb draws
make_appimage draws
(unset DISPLAY && "$here/check.sh" "$work/stand-in.deb" "$work/stand-in.AppImage") >"$work/said" 2>&1 && status=0 || status=$?
said=$(<"$work/said")
check 'the app from a deb with a menu entry passes on a virtual display' passed stand-in.deb
check 'the app from an AppImage passes on a virtual display' passed stand-in.AppImage

make_dmg throws
make_msi throws
start "$work/stand-in.dmg" "$work/stand-in.msi" "$work/stand-in.AppImage"
check 'the installer after two failed ones is started too' grep -qF 'stand-in.AppImage: the app drew' <<<"$said"
check 'the first of two failed apps is reported and ended' app_failed_with \
  'the app failed: java.lang.IllegalStateException: planted while drawing'
check 'the second of two failed apps is reported and ended' failed_with \
  'stand-in.msi: the app failed: java.lang.IllegalStateException: planted while drawing' 'the stand-in started'

make_dmg throws-after-the-first-screen
start "$work/stand-in.dmg"
check 'an uncaught exception after the first screen fails' app_failed_with \
  'the app failed: java.lang.IllegalStateException: planted after drawing'

for scenario in draws-nothing draws-one-colour; do
  make_dmg "$scenario"
  FIRST_SCREEN_SECONDS=3 start "$work/stand-in.dmg"
  check "an app that $scenario fails at the time limit" app_failed_with \
    'the app did not draw its first screen within 3 seconds'
done

make_dmg draws-once-it-has-a-size
start "$work/stand-in.dmg"
check 'an app whose window gets its size late passes' passed stand-in.dmg
make_dmg draws-unreadably
start "$work/stand-in.dmg"
check 'a check that cannot look at the app does not blame the app' app_failed_with \
  "the check could not look at the app's first screen"

make_dmg logs
while IFS='|' read -r logged reported; do
  LOGGED=$logged start "$work/stand-in.dmg"
  check "the app fails on the output '$logged'" app_failed_with "the app failed: $reported"
done <<'FAILURES'
java.lang.VerifyError: Bad type on operand stack|java.lang.VerifyError: Bad type on operand stack
12:00 WARN Caused by: java.lang.NoSuchMethodError: 'void a.b()'|java.lang.NoSuchMethodError: 'void a.b()'
Exception: java.lang.StackOverflowError thrown from the UncaughtExceptionHandler in thread "main"|java.lang.StackOverflowError thrown
FAILURES
LOGGED='org.jetbrains.skiko.RenderException: Cannot create Linux GL context
	at org.jetbrains.skiko.redrawer.LinuxOpenGLRedrawer.<init>(LinuxOpenGLRedrawer.kt:23)
Caused by: java.lang.IllegalStateException: handled
java.lang.VerifyErrorHandler started' start "$work/stand-in.dmg"
check 'an exception that the app handles and logs passes' passed stand-in.dmg

make_dmg exits
start "$work/stand-in.dmg"
check 'an app that exits before it draws fails with its status' app_failed_with \
  'the app exited with status 7 before it was asked to end'
make_msi exits
start "$work/stand-in.msi"
check 'an app from an msi that exits before it draws fails with its status' failed_with \
  'stand-in.msi: the app exited with status 7 before it was asked to end' 'the stand-in started'
check 'only the app from an msi is started with the options of the check' one_jvm_picked_up_the_options
make_dmg exits-after-the-first-screen
start "$work/stand-in.dmg"
check 'an app that exits after its first screen fails with its status' app_failed_with \
  'the app exited with status 8 before it was asked to end'
make_dmg never-ends
start "$work/stand-in.dmg"
check 'an app that does not end when asked to fails and is killed' app_failed_with \
  'the app was still running 5 seconds after it was asked to end'
make_dmg leaves-a-process
make_msi leaves-a-process
for installer in stand-in.dmg stand-in.msi; do
  start "$work/$installer"
  check "an app from $installer that leaves a process behind fails and the process is killed" failed_with \
    "$installer: the app was still running 5 seconds after it was asked to end" 'the stand-in started'
done

jlink --add-modules java.desktop --output "$work/runtime"
make_dmg draws "$work/runtime/bin/java"
start "$work/stand-in.dmg"
check 'a runtime without java.instrument is told what to add' failed_with \
  "stand-in.dmg: the app's runtime lacks the module java.instrument: add it to modules(...) in nativeDistributions" \
  'java.instrument'

busy='Resource temporarily unavailable'
mkdir "$work/without-waiting"
ln -s "$here/../fakes/bin/sleep" "$work/without-waiting/sleep"
make_dmg draws
PATH=$work/without-waiting:$PATH ATTACH_FAILURES=1 ATTACH_FAILURE=$busy start "$work/stand-in.dmg"
check 'the app from a dmg that is busy once passes' passed stand-in.dmg
check 'the log shows the busy attempt to open a dmg' grep -qF 'busy (attempt 1 of 5)' <<<"$said"
make_dmg draws
ATTACH_FAILURES=1 ATTACH_FAILURE='image not recognised' start "$work/stand-in.dmg"
check 'a dmg that cannot be opened for another reason is not opened again' failed_with \
  'stand-in.dmg: the app could not be installed' 'hdiutil: attach failed - image not recognised'
make_dmg draws
PATH=$work/without-waiting:$PATH ATTACH_FAILURES=9 ATTACH_FAILURE=$busy start "$work/stand-in.dmg"
check 'a dmg that stays busy is named with the reason' failed_with \
  'stand-in.dmg: the app could not be installed' "hdiutil: attach failed - $busy"

echo 'no package' >"$work/stand-in.deb"
start "$work/stand-in.deb"
check 'an installer that cannot be opened is named' failed_with 'stand-in.deb: the app could not be installed' 'stand-in.deb'

exit "$failed"
