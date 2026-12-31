#!/usr/bin/env bash
# For an otherwise empty TinyDroid instance. Never use for distribution.
set -euo pipefail
umask 077
: "${ANDROID_SERIAL:?Select exactly one disposable TinyDroid instance}"
test "$(adb shell -n getprop ro.product.model | tr -d '\r')" = Tinydroid
pkg=io.openworkspace.android
if adb shell -n pm path "$pkg" | grep -q '^package:'; then
    printf '%s\n' 'The release ID is already installed. Use a fresh emulator.'
    exit 1
fi
file=${1:-app/build/outputs/apk/release/app-release-unsigned.apk}
test -f "$file"
if apksigner verify "$file" >/dev/null 2>&1; then
    echo 'Select an unsigned test input.'
    exit 1
fi
aapt2 dump badging "$file" | grep "^package: name='io.openworkspace.android' "
folder=$(mktemp -d)
trap 'rm -rf "$folder"' EXIT
export OWS_LOCAL_PASS="$(python3 -c 'import secrets; print(secrets.token_hex(20))')"
keytool -genkeypair -keystore "$folder/local.p12" -storetype PKCS12 -storepass:env OWS_LOCAL_PASS -keypass:env OWS_LOCAL_PASS -alias emulator -dname 'CN=Local emulator test only' -keyalg RSA -keysize 2048 -validity 2 </dev/null
apksigner sign --ks "$folder/local.p12" --ks-pass env:OWS_LOCAL_PASS --ks-key-alias emulator --out "$folder/test.apk" "$file"
unset OWS_LOCAL_PASS
apksigner verify --verbose --print-certs "$folder/test.apk"
zipalign -c -P 16 4 "$folder/test.apk"
python3 - "$file" "$folder/test.apk" <<'PY'
from zipfile import ZipFile
import sys
with ZipFile(sys.argv[1]) as src, ZipFile(sys.argv[2]) as signed:
    for name in src.namelist():
        if signed.read(name) != src.read(name):
            raise SystemExit('Input entry changed')
    print('Unchanged input entries',len(src.namelist()))
PY
sha256sum "$file" "$folder/test.apk"
adb install -t "$folder/test.apk"
python3 -u "$(dirname "$0")/verify-optimized.py" "$folder/test.apk"
python3 -u "$(dirname "$0")/tinyrelease.py"
