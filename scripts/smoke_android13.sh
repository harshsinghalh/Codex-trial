#!/usr/bin/env bash
set -euo pipefail
mkdir -p startup-diagnostics
PACKAGE="com.euthopiar.sakugaci"
APK="$(find . -type f -name '*.apk' -print -quit)"
test -n "$APK"
adb devices -l | tee startup-diagnostics/devices.txt
adb shell getprop ro.build.version.release | tee startup-diagnostics/android-version.txt
adb install -r "$APK" | tee startup-diagnostics/install.txt
adb shell dumpsys package "$PACKAGE" > startup-diagnostics/package.txt || true
failure=0
for COMPONENT in com.euthopiar.SakugaComponentsActivity com.euthopiar.MainActivity; do
  for ATTEMPT in 1 2 3; do
    NAME="$(echo "$COMPONENT" | tr '.' '_')-$ATTEMPT"
    echo "Smoke launch $NAME"
    adb shell am force-stop "$PACKAGE" || true
    adb logcat -c || true
    adb shell am start -W -n "$PACKAGE/$COMPONENT" > "startup-diagnostics/$NAME-activity.txt" 2>&1 || true
    sleep 7
    adb logcat -d -v threadtime -t 3000 > "startup-diagnostics/$NAME-logcat.txt" || true
    adb shell dumpsys activity activities > "startup-diagnostics/$NAME-activities.txt" || true
    if [ "$COMPONENT" = "com.euthopiar.SakugaComponentsActivity" ]; then
      PROCESS="$PACKAGE:sakuga"
    else
      PROCESS="$PACKAGE"
    fi
    PID="$(adb shell pidof "$PROCESS" | tr -d '\r' || true)"
    echo "PID=$PID" | tee "startup-diagnostics/$NAME-pid.txt"
    if [ -z "$PID" ]; then
      echo "FAIL: process not running after launch $NAME"
      failure=1
    fi
    if grep -E 'FATAL EXCEPTION|am_crash' "startup-diagnostics/$NAME-logcat.txt" >/dev/null; then
      echo "FAIL: crash log for $NAME"
      failure=1
    fi
  done
done
exit "$failure"
