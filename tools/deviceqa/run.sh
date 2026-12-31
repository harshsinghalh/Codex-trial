#!/usr/bin/env bash
# One otherwise empty AOSP emulator. Drive the installed, independently signed app.
set -euo pipefail
: "${ANDROID_SERIAL:?Set ANDROID_SERIAL to a disposable emulator}"
[[ $ANDROID_SERIAL == emulator-* ]]
pkg=io.openworkspace.android
out=$1
file=$2
mkdir -p "$out"
exec > >(tee -a "$out/summary.log") 2>&1
test "$(adb shell -n getprop ro.kernel.qemu | tr -d '\r')" = 1
adb shell -n 'getprop ro.build.description; getprop ro.product.model; wm size; wm density'
if ! adb shell -n pm path io.openworkspace.deviceqa | grep -q '^package:'; then
    adb install --no-incremental -t "$3"
fi
apksigner verify "$file"
if ! adb shell -n pm path "$pkg" | grep -q '^package:'; then
    adb install --no-incremental "$file"
fi
path=$(adb shell -n pm path "$pkg" | sed 's/^package://;s/\r//')
[[ $path == /data/app/* ]] && [[ $path != *" "* ]] && [[ $path != *$'\n'* ]]
test "$(adb shell -n sha256sum "$path" | cut -d ' ' -f1)" = "$(sha256sum "$file" | cut -d ' ' -f1)"
echo "PASS installed hash $(sha256sum "$file")"
adb shell -n dumpsys package "$pkg" >"$out/package.txt"
grep -E 'versionCode=|versionName=' "$out/package.txt"
if grep -E 'flags=\[.*DEBUGGABLE' "$out/package.txt";then exit 9;fi
adb shell -n input keyevent 82
cold(){
    adb shell -n am force-stop "$pkg"
    adb shell -n am start -W -n "$pkg/.MainActivity" >"$out/$1-launch.txt"
    cat "$out/$1-launch.txt"
}
cold initial
adb shell -n dumpsys gfxinfo "$pkg" reset >"$out/initial-frames.txt"
adb shell -n dumpsys meminfo "$pkg" >"$out/memory-before.txt"
result=0
journey(){
    local step=$1
    local job=$2
    echo "Starting $step"
    adb shell -n am instrument -w -r -e job "$job" io.openworkspace.deviceqa/.ReleaseJourney >"$out/$step.log"
    cat "$out/$step.log"
    if ! grep -q "^INSTRUMENTATION_RESULT: result=PASS $job " "$out/$step.log";then result=1;fi
}
journey appearance style
cold second
journey rapid stress
adb shell -n dumpsys gfxinfo "$pkg" framestats >"$out/frames.txt"
adb shell -n dumpsys meminfo "$pkg" >"$out/memory-after.txt"
cold plain
journey http rejection
original=$(adb shell -n settings get system font_scale | tr -d '\r')
rotation=$(adb shell -n settings get system user_rotation | tr -d '\r')
auto=$(adb shell -n settings get system accelerometer_rotation | tr -d '\r')
restore() {
    for k in font_scale user_rotation accelerometer_rotation;do
        case "$k" in font_scale) v=$original;;user_rotation) v=$rotation;;*) v=$auto;;esac
        if [ "$v" = null ];then adb shell -n settings delete system "$k";else adb shell -n settings put system "$k" "$v";fi
    done
}
trap restore EXIT
adb shell -n 'settings put system accelerometer_rotation 0;settings put system user_rotation 1;settings get system user_rotation'
cold rotated
journey landscape adaptive
adb shell -n 'settings put system user_rotation 0;settings put system font_scale 2;settings get system font_scale'
cold scaled
journey large adaptive
adb logcat -b crash -d | grep -F "$pkg" >"$out/crash-matches.txt" || true
adb logcat -b events -d | grep -E 'am_anr|am_crash' | grep -F "$pkg" >"$out/event-matches.txt" || true
if [[ -s "$out/crash-matches.txt" || -s "$out/event-matches.txt" ]];then result=1;fi
echo "Suite exit $result"
exit "$result"
