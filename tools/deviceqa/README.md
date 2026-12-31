# Isolated device qualification

Use a fresh, disposable Android Virtual Device with no personal data or real accounts. Keep an Android SDK 36 platform, ADB, JDK 21 and Android build tools on PATH. Set ANDROID_HOME and ANDROID_SERIAL to the SDK and selected emulator. Make sure the launcher is unlocked. The runner instruments only its own test package. It exercises the release app through UiAutomation and does not use run-as, screenshots, debugger access, a network exception or a test switch in the app.

From the project root, point APK to a locally signed optimized APK. The app and runner have separate signing identities. The driver is test-only. Its temporary signing key is discarded during the build. Use a fresh AVD for a new driver.

```sh
set -eu
bash tools/deviceqa/build.sh /tmp/ow-driver.apk
bash tools/deviceqa/run.sh /tmp/ow-results "$APK" /tmp/ow-driver.apk
bash tools/deviceqa/monkey.sh /tmp/ow-monkey
```

The deterministic suite verifies installation by digest, loads the studio, selects colors, surfaces, effects, heights and destinations, and checks the selected state. It checks persistence after process death, reset and cancellation, repeated changes, an HTTP refusal, rotation and large text. Font and rotation overrides are restored on exit. The randomized workload is a separate run with a fixed seed, 200 requested events and package restriction. Inspect all logs, foreground activity, frame and memory data. Reaching the event count only establishes input delivery. Software emulation cannot measure physical handset performance.

The app uses FLAG_SECURE in release. Capture visual evidence from the matching debug build on a dedicated TinyDroid as described in docs/TINYDROID.md. Start signed in on Home with the default pins. For each command use a separate output directory. These scripts exercise synthetic data and change local appearance.

```sh
python3 tools/style-test.py scene visual-scene
python3 tools/style-test.py drag visual-drag
python3 tools/style-test.py tabs visual-tabs
python3 tools/style-test.py cycle visual-cycle
```

The quick cycle checks the Effects page after each set of eight dispatched taps. Use the separate instrumentation suite for assertions on individual selected controls. Neither command connects a physical device, approves a server domain, or signs a production artifact.

## Repeating and reading a run

The supplied driver checks the selected state again directly from Android's accessibility node after each selection. It never accepts a stale selected result. It can look up a focused application window when the active root is temporarily missing. On Android 12 and newer the final driver also reapplies its accessibility service info after each click and while looking for missing labels. This refreshes the cached tree when a neighboring label may still be stale. The selection deadline, test actions and assertions are the same as in the first driver. The first version is archived in the evidence folder driver-original. The intermediate driver is in driver-refresh. If replacing the helper on the same disposable AVD, remove only the old helper package io.openworkspace.deviceqa and install the new one with `adb install -t /tmp/ow-driver.apk`. This leaves the application and its data in place.

With the helper installed and the app signed out, run the following from the project root.

```sh
bash tools/deviceqa/repeat.sh /tmp/ow-repeat "$APK"
bash tools/deviceqa/fontcheck.sh /tmp/ow-font
python3 tools/deviceqa/report.py full=/tmp/ow-results repeat=/tmp/ow-repeat font=/tmp/ow-font monkey=/tmp/ow-monkey > /tmp/ow-report.csv
```

The font check stops the app, applies 2.0 system text scaling and lets the display settle before launch. Its scope is opening and navigating the studio. The separate repeat test verifies the installed APK digest and starts a fresh app process for each job. Use separate output directories and preserve earlier failures.

The report reads existing results. It returns a nonzero exit for any failed or incomplete job in its inputs, a missing crash or event log where expected, or a matching app event. It does not grade frame times, launch status, dropped pointer counts or visual fidelity. Inspect those separately. A frame summary is for the process sampled after the stress job. Never combine two samples of the same run. The independent font check has no process frame or event files.

## Optional debug visual comparison

The visual companion is separate from the release driver. Use a clean API 31+ emulator with no accounts, no existing debug installation and no private content or notifications. It captures the whole display only after the studio opens in the signed-out debug client. It cannot be used to capture the optimized build. Enable the normal Android animation and transparency settings before inspecting visual effects.

```sh
bash tools/deviceqa/build.sh /tmp/ow-visual.apk visual
bash tools/deviceqa/visual.sh /tmp/ow-visual "$DEBUG_APK" /tmp/ow-visual.apk
```

The visual companion expects the initial settings of a new installation. Compare liquid.png with opaque.png and inspect season.png. The companion checks for controls and valid PNG capture. A visual comparison is still required.

For a separate warmed run using a previously installed release and the standard driver, use the following commands on a disposable AVD with no user data. Verify that Android reports successful compilation before interpreting the results. Keep startup results separate from normal installation.

```sh
adb shell -n am force-stop io.openworkspace.android
adb shell -n cmd package compile -m speed -f io.openworkspace.android
bash tools/deviceqa/repeat.sh /tmp/ow-compiled "$APK"
```

For the personal mode test and the debug screenshot workflow, see [Android verification](../../docs/ANDROID-VERIFICATION.md).
