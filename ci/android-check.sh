#!/usr/bin/env bash
set -eu
mkdir -p capture
adb wait-for-device
adb install -r -g out/VoxAegis.apk
adb install -r -t android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell wm size 540x960
adb shell wm density 220
adb shell settings put system screen_off_timeout 600000
adb shell input keyevent 82
adb logcat -c
python ci/live_receiver.py capture &
listener=$!
for i in $(seq 1 50); do [ -f capture/port ] && break; sleep .1; done
adb reverse localabstract:voxaegis_ci "tcp:$(cat capture/port)"
adb shell am instrument -w app.voxaegis.live.test/app.voxaegis.Probe | tee capture/runner.log
adb logcat -d -s VoxQA:V VoxMovie:I AndroidRuntime:E MediaMuxer:E | tail -90
adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' || true
grep -q VOX_TEST_OK capture/runner.log || { kill "$listener" 2>/dev/null || true; exit 1; }
wait "$listener"
adb pull /sdcard/Download/VoxAegis/ capture/
find capture/VoxAegis -type f -exec mv {} capture/ \;
python ci/check_output.py capture
