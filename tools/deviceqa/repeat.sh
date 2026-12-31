#!/usr/bin/env bash
# Same two selection jobs, same driver binary, launch a fresh process per job.
set -euo pipefail
[[ ${ANDROID_SERIAL:?} == emulator-* ]]
out=$1
file=$2
pkg=io.openworkspace.android
mkdir -p "$out"
exec > >(tee "$out/summary.log") 2>&1
test "$(adb shell -n getprop ro.kernel.qemu | tr -d '\r')" = 1
p=$(adb shell -n pm path "$pkg" | sed 's/^package://;s/\r//')
[[ $p = /data/app/* ]]
h=$(sha256sum "$file" | cut -d ' ' -f1)
test "$(adb shell -n sha256sum "$p" |cut -d ' ' -f1)" = "$h"
echo "PASS installed hash $h"
for test in style stress;do
    adb shell -n am force-stop "$pkg"
    adb shell -n am start -W -n "$pkg/.MainActivity" >"$out/$test-launch.txt"
    adb shell -n am instrument -w -r -e job "$test" io.openworkspace.deviceqa/.ReleaseJourney >"$out/$test.log"
    cat "$out/$test.log"
    grep -q "^INSTRUMENTATION_RESULT: result=PASS $test " "$out/$test.log"
done
adb shell -n dumpsys gfxinfo "$pkg" framestats >"$out/frames.txt"
adb shell -n dumpsys meminfo "$pkg" >"$out/memory-after.txt"
adb logcat -b crash -d | grep -F "$pkg" >"$out/crash-matches.txt" || true
adb logcat -b events -d | grep -E 'am_anr|am_crash' | grep -F "$pkg" >"$out/event-matches.txt" || true
if [[ -s "$out/crash-matches.txt" || -s "$out/event-matches.txt" ]];then exit 1;fi
