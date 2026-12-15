#!/usr/bin/env bash
set -euo pipefail
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 33
pkg=dev.baresakuga.componenttest
adb install work/probe/test-only.apk
adb shell settings put global animator_duration_scale 1
mkdir -p work/probe/report
trap 'adb logcat -d -s BareOptics:V BareOpticsTest:V AndroidRuntime:E > work/probe/report/optics-log.txt || true' EXIT
adb logcat -c
adb shell am instrument -w -r "$pkg/dev.baresakuga.nativechrome.NativeUiTest" | tee work/probe/report/components.txt
grep -q 'PASS: .*real Android 13 native component checks' work/probe/report/components.txt
grep -q 'INSTRUMENTATION_CODE: -1' work/probe/report/components.txt
sleep 2
adb shell am force-stop "$pkg"
adb shell am instrument -w -r -e mode verify "$pkg/dev.baresakuga.nativechrome.NativeUiTest" | tee work/probe/report/persistence.txt
grep -q 'PASS: .*real Android 13 native component checks' work/probe/report/persistence.txt
grep -q 'INSTRUMENTATION_CODE: -1' work/probe/report/persistence.txt
