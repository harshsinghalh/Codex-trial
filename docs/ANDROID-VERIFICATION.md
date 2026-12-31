# Testing the Android client

Use a clean emulator with no personal accounts. The debug walkthrough uses the regular Compose screens. A client installed from the instrumentation APK intercepts its own HTTP requests and answers with sample records. The release app contains neither this client nor the examples.

## Run the personal walkthrough

Build with JDK 21, Android SDK 36 and Build Tools 35.0.0. Select one disposable emulator with ANDROID_SERIAL. Start from a fresh install. A saved project or team grant stops the walkthrough.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e flow personal io.openworkspace.android.debug.test/io.openworkspace.android.Journeys
```

Check for a PASS result. Look for the Home, Tasks, Calendar and Drive screens and the opened note. The last section alternates Home and Tasks twelve times. The runner writes PNGs in the debug app's private files directory.

```sh
mkdir -p device-artifacts
for view in connect personal home tasks upcoming files note; do
  adb exec-out run-as io.openworkspace.android.debug cat files/$view.png >"device-artifacts/$view.png"
done
```

For motion, run Android screenrecord on the emulator during the walkthrough. Check the full recording for personal data before sharing. Use a new emulator for testing real authentication, outside the capture session.

## Release checks

[Use the independent test driver](../tools/deviceqa/README.md) with a locally signed, optimized APK. To check the personal entry point, start the release app from a signed-out state, install the driver and run the command below.

```sh
adb shell am instrument -w -r -e job personal io.openworkspace.deviceqa/.ReleaseJourney
```

Each round opens Personal space, visits Style Studio, selects a bar style and destination, changes a seasonal effect and goes back to the team sign-in screen. The driver uses Android accessibility controls and checks the selected state. It never enters credentials. The release build blocks screen capture.

### Hosted verification

Use a project set up with [the personal guide](PERSONAL.md). Sign in on two devices. Edit the same item from both. After saving on the first device, check that the second shows a conflict and keeps its unsaved text. Check task completion and calendar order. Verify that downloaded bytes match the uploaded file. Cancel an export, retry it and delete the test object. Reopen the app after session expiry. Sign out, revoke other sessions and check that protected content cannot be fetched. Keep passwords, email codes, bearer tokens and test project identifiers out of test reports.
