#!/usr/bin/env bash
# Run only on a dedicated unsigned-in Android emulator after the deterministic jobs.
set -euo pipefail
: "${ANDROID_SERIAL:?Set ANDROID_SERIAL}"
pkg=io.openworkspace.android
[[ $ANDROID_SERIAL == emulator-* ]]
test "$(adb shell -n getprop ro.kernel.qemu | tr -d '\r')" = 1
out=$1
mkdir -p "$out"
adb shell -n am force-stop "$pkg"
adb shell -n am start -W -n "$pkg/.MainActivity" >"$out/start.txt"
adb shell -n dumpsys gfxinfo "$pkg" reset >"$out/reset.txt"
adb shell -n dumpsys meminfo "$pkg" >"$out/before.txt"
set +e
adb shell -n monkey -p "$pkg" -s 409506 --throttle 300 --pct-touch 55 --pct-motion 25 --pct-nav 10 --pct-majornav 10 --pct-syskeys 0 --pct-appswitch 0 --pct-anyevent 0 -v 200 >"$out/monkey.log" 2>&1
status=$?
set -e
adb shell -n dumpsys gfxinfo "$pkg" framestats >"$out/frames.txt"
adb shell -n dumpsys meminfo "$pkg" >"$out/after.txt"
adb logcat -b crash -d | grep -F "$pkg" >"$out/crash-matches.txt" || true
adb logcat -b events -d | grep -E 'am_anr|am_crash' | grep -F "$pkg" >"$out/event-matches.txt" || true
if [[ -s "$out/crash-matches.txt" || -s "$out/event-matches.txt" ]];then exit 1;fi
grep 'Events injected: 200' "$out/monkey.log"
exit "$status"
