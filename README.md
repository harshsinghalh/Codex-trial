# Open Workspace for Android

Write a note, give a task a due date or keep a file handy on your phone. The Android client has two ways to connect.

- **Personal space** uses your Supabase project for notes, tasks and private files. You can use it without running a server. [Set up a personal space](docs/PERSONAL.md).
- **Team workspace** connects to an existing Open Workspace server. Your server decides which tools you can use. [Check the feature list](docs/FEATURE_SUPPORT_MATRIX.md).

**0.5.1 is a test build for Android 9 and newer.** The app has no built-in project address, account or key. You supply the connection file on your device. See [what we tested](TASK_STATE.md) before using it.

[Download the Android test APK](downloads/OpenWorkspace-0.5.1-release-test.apk?raw=1) · [SHA-256 checksum](downloads/SHA256SUMS)

This APK is an optimized build signed with a disposable test certificate. It cannot update an installation signed with a different key. Back up any local work first. For regular use, build from source with your own long-term signing key. Never upload the key or your project file.

## Inside a personal space

| Home | Tasks | Calendar | Drive |
| --- | --- | --- | --- |
| ![Notes and tasks due today](docs/media/home.png) | ![Three tasks in date order](docs/media/tasks.png) | ![Upcoming tasks](docs/media/upcoming.png) | ![Private files](docs/media/files.png) |

[Watch the note editor and tab changes](docs/media/personal.mp4) · [First launch](docs/media/connect.png) · [Import a project](docs/media/personal.png) · [Edit a note](docs/media/note.png)

The screenshots and recording come from the Android 9 debug walkthrough in 0.5.0. The walkthrough uses sample records. Playback is six times faster than the software emulator. Version 0.5.1 changes the sign-in step after project import.

## Sign in without a website

Choose **Open personal space → Choose project file** and select the JSON file for your project. Check the address before continuing. Enter the account email and select **Send sign-in email**. If the email contains a button, press and hold it, copy its link and paste it into **Email code or link**. If it contains a number, enter that code instead. Select **Sign in**.

Already opened the link and reached an unavailable page? Request a new email. The app verifies a copied link directly with your project. It ignores the browser redirect. Keep the email and project file private.

## Make it yours

Open Style Studio before you sign in. Change the accent, adjust the glass dock or turn on falling petals. If the motion gets in the way, choose reduced motion or a solid bar. Personal space keeps Home, Tasks, Calendar and Drive in place. In a team workspace you can also pin tools your server supports.

## Connect a team workspace

Enter the HTTPS address you use in your browser, choose **Check workspace**, then **Sign in with browser**. Review the request on your server. To switch accounts, first remove the current workspace under Settings.

## Server prerequisites

The compatibility target is dream-num/openworkspace at 50b76838c1d1cf04a212cc8656beb96a754cdb9a. Follow the server’s docs/guides/installation.md for deployment. Expose the web front end, embedded editor, /.well-known/oauth-authorization-server and /workspace-api on the same trusted HTTPS origin. Proxy WebSocket upgrades, HEAD and PATCH. The server must support public client registration, PKCE S256, read and write consent, refresh rotation and the debug redirect io.openworkspace.android.debug://oauth/callback. The release scheme omits .debug. Access to individual modules depends on the caller’s enabled HTTP operations and resource permissions.

Only the debug client accepts HTTP at 127.0.0.1 with an unprivileged port. For a disposable server on the development machine, run `adb reverse tcp:4999 tcp:4999` and enter `http://127.0.0.1:4999`. The API test fixture does not provide an interactive web login or HTTPS Office renderer. Never use that fixture with personal data.

## Optional configuration

No Firebase settings or verified domain are built into the delivered debug APK. The app uses its native inbox without Firebase. For an authorized test project, pass `-PfirebaseConfig=/private/path/google-services.json` with the Firebase Android client file. The Gradle script selects a client matching each variant and warns when there is no match. Keep the file outside the repository. Never supply a service account. Configure the server separately. Push is opt-in under Settings. Do not rely on it for sensitive messages until background display policies have been checked on real devices.

After approving a release app ID, signing certificate and domain, set WORKSPACE_ANDROID_APPS on the server, then build the release variant with `-PappLinkHost=your.domain`. This adds an auto-verifying /d/ manifest filter for that release build. The Android handler requires Android 12 or later, verified association, an existing matching HTTPS workspace and a fresh server-authorized file lookup. Older devices should use the browser. No association was tested.

See the [standalone release driver](tools/deviceqa/README.md) for testing the optimized artifact without modifying it.

## Build from source

Use the checked-in Gradle 8.14.3 wrapper, a JDK 21 installation, Android SDK platform 36, Build Tools 35.0.0 and platform-tools. The Kotlin and Java bytecode targets are 17. Set JAVA_HOME and ANDROID_HOME. Dependency resolution uses Google Maven and Maven Central. No private service keys or signing files are included.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

The debug output is app/build/outputs/apk/debug/app-debug.apk. Gradle creates a local debug signing key. A new key or a different toolchain changes the APK hash. Release builds use R8 and resource shrinking. They require owner-managed signing before installation. Do not use the development certificate for distribution.

See [the test plan](docs/TEST_PLAN.md) for the disposable server, device runner and integration suite. Read [the support matrix](docs/FEATURE_SUPPORT_MATRIX.md), [limitations](docs/KNOWN_LIMITATIONS.md), [security review](docs/SECURITY_REVIEW.md) and [build record](TASK_STATE.md) before evaluating the app. The project includes the Apache 2.0 license and third-party notices under app/src/main/assets/licenses.
