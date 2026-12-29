#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Start a throwaway AVD. The SDK and the six debug APKs must already exist.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK directory}"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
case "${1:-}" in
    --gateway) : "${GATEWAY_TEST_BROKER:?Use a disposable Redpanda broker}" ;;
    "") ;;
    *) echo "Use --gateway to include delivery integration" >&2; exit 2 ;;
esac
port=5580
serial="emulator-$port"
image='system-images;android-35;default;x86_64'
emulator="$ANDROID_HOME/emulator/emulator"
test -x "$emulator"
test -f "$ANDROID_HOME/system-images/android-35/default/x86_64/system.img"
"$emulator" -accel-check
adb start-server
devices=$(adb devices)
if grep -q "^$serial[[:space:]]" <<<"$devices"; then
    echo "$serial is in use" >&2
    exit 1
fi

work=$(mktemp -d)
pid=
cleanup() {
    if [[ -n $pid ]]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT
export ANDROID_AVD_HOME="$work/avd"
export ANDROID_EMULATOR_HOME="$work/emulator"
mkdir "$ANDROID_AVD_HOME" "$ANDROID_EMULATOR_HOME"
avdmanager create avd --name HulyChecks --package "$image" --device pixel_5 <<<no
"$emulator" -avd HulyChecks -port "$port" -no-window -no-boot-anim -no-audio \
    -no-snapshot -no-metrics -accel on -gpu swiftshader -cores 2 -memory 2048 \
    > "$work/boot.log" 2>&1 &
pid=$!
device() { timeout 30 adb -s "$serial" "$@"; }
deadline=$((SECONDS + 360))
until [[ $(timeout 5 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null) == 1 ]]; do
    if (( SECONDS >= deadline )) || ! kill -0 "$pid" 2>/dev/null; then
        tail -80 "$work/boot.log" >&2
        exit 1
    fi
    sleep 2
done
kill -0 "$pid"
device shell wm dismiss-keyguard
device shell settings put system screen_off_timeout 1800000
for key in window_animation_scale transition_animation_scale animator_duration_scale; do
    device shell settings put global "$key" 0
done
python3 scripts/device_checks.py --serial "$serial"
if [[ ${1:-} == --gateway ]]; then
    python3 scripts/check-gateway.py --serial "$serial"
fi
