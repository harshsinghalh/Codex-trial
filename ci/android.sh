#!/usr/bin/env bash
set -euo pipefail
python3 ci/deps.py android
gradle -p android --no-daemon --console=plain :app:assembleDebug
mkdir -p out
cp android/app/build/outputs/apk/debug/app-debug.apk out/VoxAegis.apk
buildtools=$(find "$ANDROID_HOME/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -n 1)
"$buildtools/apksigner" verify --verbose out/VoxAegis.apk
"$buildtools/aapt" dump badging out/VoxAegis.apk | grep -E '^package:|^native-code:|^launchable-activity:'
unzip -tq out/VoxAegis.apk
unzip -Z1 out/VoxAegis.apk | grep -E '/final.mdl|arm64-v8a/(libvosk|libjnidispatch).so'
ls -lh out
