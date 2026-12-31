#!/bin/bash
set -euo pipefail
: "${ANDROID_SERIAL:?}"
[[ $ANDROID_SERIAL == emulator-* ]]
test "$(adb shell -n getprop ro.kernel.qemu | tr -d '\r')" = 1
pkg=io.openworkspace.android
out=$1
mkdir -p "$out"
prev=$(adb shell -n settings get system font_scale|tr -d '\r')
restore() {
    if [ "$prev" = null ];then adb shell -n settings delete system font_scale;else adb shell -n settings put system font_scale "$prev";fi
}
trap restore EXIT
adb shell -n am force-stop "$pkg"
adb shell -n settings put system font_scale 2.0
sleep 6
adb shell -n settings get system font_scale >"$out/font.txt"
adb shell -n am start -W -n "$pkg/.MainActivity" >"$out/large-launch.txt"
sleep 3
adb shell -n 'dumpsys window|grep mCurrentFocus' >"$out/focus.txt"
adb shell -n am instrument -w -r -e job adaptive io.openworkspace.deviceqa/.ReleaseJourney >"$out/large.log"
cat "$out/large.log"
grep 'result=PASS adaptive' "$out/large.log"
