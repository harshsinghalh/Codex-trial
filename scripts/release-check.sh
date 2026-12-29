#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Local verification only. No GitHub or app-store steps.
set -euo pipefail
cd "$(dirname "$0")/../android"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"
tools="$ANDROID_HOME/build-tools/35.0.0"
case "${1:-check}" in
    check) flavors=(foss play) ;;
    sign-foss|sign-play)
        : "${HULY_KEYSTORE:?Missing keystore path}"
        : "${HULY_KEY_ALIAS:?Missing signing alias}"
        : "${HULY_STORE_PASSWORD:?Missing keystore password}"
        : "${HULY_KEY_PASSWORD:?Missing key password}"
        : "${HULY_CERT_SHA256:?Missing trusted signing certificate fingerprint}"
        [[ -f "$HULY_KEYSTORE" && "$HULY_CERT_SHA256" =~ ^[a-fA-F0-9]{64}$ ]]
        flavors=("${1#sign-}")
        ;;
    *) echo 'Use check, sign-foss or sign-play' >&2; exit 2 ;;
esac
"${GRADLE_EXEC:-./gradlew}" --no-daemon --console=plain --max-workers="${HULY_GRADLE_WORKERS:-2}" \
    :app:assembleFossRelease :app:assemblePlayRelease
for dist in "${flavors[@]}"; do
    folder="app/build/outputs/apk/$dist/release"
    apk="$folder/app-$dist-release-unsigned.apk"
    test -s "$apk"
    test -s "app/build/outputs/mapping/${dist}Release/mapping.txt"
    unzip -tq "$apk"
    meta=$("$tools/aapt" dump badging "$apk")
    grep -q "package: name='io.huly.android'" <<< "$meta"
    grep -q "sdkVersion:'26'" <<< "$meta"
    grep -q "targetSdkVersion:'36'" <<< "$meta"
    grep -q "launchable-activity: name='io.huly.android.MainActivity'" <<< "$meta"
    if grep -q 'application-debuggable\|testOnly' <<< "$meta"; then exit 1; fi
    "$tools/zipalign" -c -P 16 4 "$apk"
    for arch in arm64-v8a armeabi-v7a x86_64; do
        name="$arch/libhuly_uniffi.so"
        unzip -p "$apk" "lib/$name" | cmp - "../target/android/jniLibs/$name"
    done
    sha256sum "$apk"
    if [[ "${1:-check}" == check ]]; then continue; fi
    work=$(mktemp -d "$folder/sign-XXXXXX")
    trap 'rm -rf -- "$work"' EXIT
    "$tools/apksigner" sign --ks "$HULY_KEYSTORE" --ks-key-alias "$HULY_KEY_ALIAS" \
        --ks-pass env:HULY_STORE_PASSWORD --key-pass env:HULY_KEY_PASSWORD \
        --out "$work/app.apk" "$apk"
    signer=$("$tools/apksigner" verify --print-certs "$work/app.apk")
    fingerprint=$(awk '/Signer #1 certificate SHA-256 digest:/ { print $NF }' <<< "$signer")
    [[ "${fingerprint,,}" == "${HULY_CERT_SHA256,,}" ]] || { echo 'Unexpected signing certificate' >&2; exit 1; }
    "$tools/zipalign" -c -P 16 4 "$work/app.apk"
    signed="$folder/huly-$dist-${fingerprint:0:12}.apk"
    mv "$work/app.apk" "$signed"
    sha256sum "$signed"
done
