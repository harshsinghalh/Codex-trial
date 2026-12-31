# Android device tests

Use a fresh, disposable environment and a single [TinyDroid release](https://github.com/zhinea/tinydroid/releases/tag/v0.11.5) permitted by its license. Install the emulator separately. The client archive contains no emulator, system image, user account, data disk or SDK. ADB and the display socket must be reachable only on a private test machine. Do not attach a phone, publish either port, put private documents on this device or use this test harness for personal accounts.

## Setup

Use JDK 21, Android platform tools, Python 3.12, websockets 15 or later and FFmpeg with VP8. Start the disposable upstream fixture using [TEST_PLAN.md](TEST_PLAN.md) in its own empty directory. In the same session namespace set APP to the Android project and FIXTURE to the directory containing its synthetic caller.json. Keep the web endpoint on 127.0.0.1 port 4999. Nothing here needs an Internet-facing endpoint. Do not run the server integration suite against the device fixture.

Run the unmodified Linux binary in its distribution directory. Use the optional network only inside the isolated test network. This profile fixes the viewport for the initial input step.

```sh
./tinydroid --no-stats --serve 8087 --net --adb --size 540x1080 --dpi 240 --gl cpu --fps 20 --safe-writes --budget 256 --log 4
```

For this run the Linux host was a Debian guest with two emulated CPUs, 1620 MiB and QEMU TCG software execution. It used restricted user networking. The host forwarded only its loopback display port 8088 to guest 8087 and ADB port 5556 to guest 5555. A direct Linux setup can use 8087 for the recorder and the normal ADB connection instead. This isolates one device and avoids needing hardware acceleration. No runtime patches were applied. Android reported Tinydroid, Android 11, SDK 30, arm64-v8a, 540 × 1080 and density 240. The display stream was captured on the host at four frames per second. It includes guest delays and host contention. It cannot measure phone frame rate, thermal behavior or energy use.

Install onto a clean emulator. Select the exact serial with ANDROID_SERIAL. Inspect the device identity before running. Only the device with the Tinydroid model and debug application ID is accepted by the Python test runner.

```sh
cd "$APP"
export ANDROID_SERIAL=127.0.0.1:5556
adb connect "$ANDROID_SERIAL"
adb shell getprop ro.product.model
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb reverse tcp:4999 tcp:4999
export OUT="$(mktemp -d)"
umask 077
python3 -u tools/tinycapture.py "$OUT/connect.webm" --port 8088 --fixture "$FIXTURE" --seconds 300 >"$OUT/connect.log" 2>&1 &
capture=$!
```

Wait for the recorder log to show the first screen dimensions. Only one display client may be active. Only use the fixture option for the sign-in recording. In that mode the driver accepts a single exact loopback authorization request, checks the expected callback, PKCE method and scopes, validates the returned state and sends the one-use result to the debug activity. The disposable server uses its owner’s real authorization and consent endpoints. There is no mock token, production browser UI or credentials in the recording. Do not collect shell history, process arguments or raw logs while handling callbacks.

```sh
python3 -u tools/tinydroid.py first "$OUT/access"
touch "$OUT/connect.stop"
wait "$capture"
python3 -u tools/tinydroid.py tasks "$OUT/tasks"
python3 -u tools/tinydroid.py drive "$OUT/drive"
python3 -u tools/tinydroid.py transfer "$OUT/transfer"
python3 -u tools/tinydroid.py search "$OUT/search"
python3 -u tools/tinydroid.py feed "$OUT/feed"
python3 -u tools/tinydroid.py recover "$OUT/recover"
python3 -u tools/tinydroid.py chat "$OUT/chat"
python3 -u tools/tinydroid.py lists "$OUT/lists"
python3 -u tools/tinydroid.py adaptive "$OUT/adaptive"
python3 -u tools/tinydroid.py reloads "$OUT/reloads"
python3 -u tools/tinydroid.py logout "$OUT/logout"
```

Commands above describe the test plan. Use the evidence index to distinguish completed checks from tests requiring follow-up. Each scenario starts from a signed-in workspace unless stated otherwise. For additional recordings reuse tinycapture.py with a unique WebM path and no fixture option. A matching empty .stop file ends recording. Keep orientation fixed while recording. Rotation evidence is collected by ADB in the tasks test. To repeat the appearance stress test use the settings command on the signed-out connection screen. Run only one UI driver at a time.

The recovery test disconnects ADB reverse after stopping the app, then reconnects after the offline state. The live test requests a folder from the independent owner session and waits for it without tapping refresh. The application requires HTTPS and an updated WebView before invoking its Office client. The HTTP-only fixture must display a safe refusal. A server-side saved-base test and an editor refusal do not establish Android editing.

The transfer command expects empty destinations on the disposable device in Download and Pictures. It creates one 1,179,648-byte synthetic UTF-8 file, uses Android’s file picker to upload it to the folder opened in the drive step, refreshes the folder and saves a copy into Pictures. It rejects an existing source or destination. It checks both SHA-256 digests. The supplied recording used the same sequence of ADB inputs and readbacks. The lists scenario builds on the six tasks and checks a named list, notes, a child and the star toggle. The adaptive test uses a rotated phone. It cannot qualify a tablet.

## Optimized app startup

On the disposable machine, run `tools/test-optimized-local.sh` from the Android project after building the release. This uses command-line SDK tools on PATH and requires ANDROID_SERIAL. It signs a separate copy with a one-use test key, checks all original ZIP entries against the unsigned input, verifies alignment and signature, installs it on the selected device, checks the compiled manifest and network security configuration, and confirms the optimized activity is resumed and focused after a cold start. The last step separately attempts UI checks for Settings, Back and HTTP rejection. TinyDroid 0.11.5 explicitly refuses UI automation of a non-debuggable APK. The script exits nonzero at that point and reports the blocker. Keep the release configuration intact. Finish the control checks manually on a supported test device. The release uses FLAG_SECURE. The smoke test records no screenshot or video. The script removes the temporary key and host test APK. Use a dedicated emulator and discard it after testing. This check cannot validate production signing or domain association.

Stop the fixture by writing `stop` to fixture.in. Confirm clean shutdown. Remove the temporary fixture and disposable device data, including browser requests and callbacks. Retain only reviewed screenshots, recordings, summaries and checksums. Never run the fixture as an Internet service.
