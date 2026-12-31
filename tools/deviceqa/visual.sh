#!/usr/bin/env bash
# Capture only the debug package on an empty API 31+ emulator.
set -euo pipefail
[[ ${ANDROID_SERIAL:?} == emulator-* ]]
test "$(adb shell -n getprop ro.kernel.qemu | tr -d '\r')" = 1
test "$(adb shell -n getprop ro.build.version.sdk | tr -d '\r')" -ge 31
out=$1
apk=$2
helper=$3
pkg=io.openworkspace.android.debug
mkdir -p "$out"
exec > >(tee "$out/summary.log") 2>&1
apksigner verify "$apk"
aapt2 dump badging "$apk" >"$out/badging.txt"
grep -q "package: name='$pkg'" "$out/badging.txt"
grep -q "application-debuggable" "$out/badging.txt"
if adb shell -n pm path "$pkg" | grep -q '^package:';then
    echo 'Use a separate emulator with no existing debug installation.'
    exit 1
fi
adb install --no-incremental -t "$helper"
adb install --no-incremental "$apk"
path=$(adb shell -n pm path "$pkg" | sed 's/^package://;s/\r//')
[[ $path = /data/app/* ]]
digest=$(sha256sum "$apk" | cut -d ' ' -f1)
test "$(adb shell -n sha256sum "$path" | cut -d ' ' -f1)" = "$digest"
echo "PASS installed debug hash $digest"
adb shell -n am start -W -n "$pkg/io.openworkspace.android.MainActivity"
adb shell -n am instrument -w -r io.openworkspace.renderqa/.ReleaseJourney | python3 -u "$(dirname "$0")/visual/read.py" "$out"
adb shell -n dumpsys gfxinfo "$pkg" framestats >"$out/frames.txt"
