#!/usr/bin/env bash
set -euo pipefail
src=bare-sakuga-android/runtime-theme
testsrc=bare-sakuga-android/component-test
mkdir -p work/probe/classes work/probe/dex
tools="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n1)"
sdk="$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -n1)"
find "$src/stubs" -name '*.java' > work/probe/sources.txt
printf '%s\n' "$src/ChromeMotion.java" "$src/SakugaStyle.java" "$src/StylePicker.java" "$src/MotionMath.java" "$src/RefreshMotion.java" "$src/GlassOptics.java" "$src/BackdropGlass.java" "$src/SakugaLibrary.java" "$src/ComponentMotion.java" "$testsrc/ProbeActivity.java" "$testsrc/NativeUiTest.java" "$testsrc/OpticsRuntimeChecks.java" "$testsrc/CompositorView.java" >> work/probe/sources.txt
javac -source 8 -target 8 -classpath "$sdk" -d work/probe/classes @work/probe/sources.txt
(cd work/probe/classes && jar cf ../probe.jar .)
"$tools/d8" --min-api 29 --lib "$sdk" --output work/probe/dex work/probe/probe.jar
mkdir -p work/probe/assets
git init -q work/probe/sakuga-upstream
git -C work/probe/sakuga-upstream remote add origin https://github.com/finktheartist/sakuga-vfx.git
git -C work/probe/sakuga-upstream fetch --depth 1 origin 7528b254aad27dbb60273ad37961457139da6680
git -C work/probe/sakuga-upstream checkout -q --detach FETCH_HEAD
python3 "$src/pack-sakuga.py" work/probe/sakuga-upstream work/probe/assets/baresakuga
"$tools/aapt2" link -I "$sdk" -A work/probe/assets --manifest "$testsrc/AndroidManifest.xml" --min-sdk-version 29 --target-sdk-version 33 -o work/probe/unsigned.apk
(cd work/probe/dex && zip -q ../unsigned.apk classes*.dex)
"$tools/zipalign" -f 4 work/probe/unsigned.apk work/probe/aligned.apk
keytool -genkeypair -noprompt -keyalg RSA -keysize 2048 -validity 7 -alias probe -keystore work/probe/probe.jks -storepass test-probe-only -keypass test-probe-only -dname 'CN=Disposable native component probe'
"$tools/apksigner" sign --ks work/probe/probe.jks --ks-pass pass:test-probe-only --key-pass pass:test-probe-only --out work/probe/test-only.apk work/probe/aligned.apk
"$tools/apksigner" verify --min-sdk-version 33 --max-sdk-version 33 work/probe/test-only.apk
