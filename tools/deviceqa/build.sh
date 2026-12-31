#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")";pwd)
if [[ ${2:-} == visual ]]; then here=$here/visual; fi
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
target=$1
android="$ANDROID_HOME/platforms/android-36/android.jar"
umask 077
mkdir "$dir/classes"
aapt2 link -I "$android" --manifest "$here/AndroidManifest.xml" -o "$dir/base.apk"
javac -J-XX:ActiveProcessorCount=2 -encoding UTF-8 --release 11 -cp "$android" -d "$dir/classes" "$here/ReleaseJourney.java"
jar cf "$dir/runner.jar" -C "$dir/classes" .
d8 --lib "$android" --min-api 28 --output "$dir" "$dir/runner.jar"
(cd "$dir"; jar uf base.apk classes.dex)
zipalign -P 16 -f 4 "$dir/base.apk" "$dir/aligned.apk"
export QA_PASS="$(python3 -c 'import secrets; print(secrets.token_hex(18))')"
keytool -genkeypair -keystore "$dir/test.p12" -storepass:env QA_PASS -keypass:env QA_PASS -alias drive -dname 'CN=Local standalone instrumentation' -keyalg RSA -validity 10 </dev/null
apksigner sign --ks "$dir/test.p12" --ks-pass env:QA_PASS --out "$target" "$dir/aligned.apk"
apksigner verify --verbose "$target"
