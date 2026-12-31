# Open Workspace Android 0.5.1

This branch contains an independent Android project. Download the branch as a ZIP or clone it directly. Open the repository root in Android Studio. Use JDK 21, Android SDK 36 and the included Gradle wrapper. The minimum supported API is 28. The version code is 7.

## What changed

Personal space connects directly to Supabase. A project can restrict access to a single confirmed identity. It stores plain-text notes, tasks and private files. The app gets its connection details from a file that you select on the phone. No server address is bundled with the app.

Version 0.5.1 lets you paste a fresh sign-in link from email, even when the project has no website to receive the browser redirect. The app checks the expected project and account, and accepts numeric codes too. See the [personal setup guide](docs/PERSONAL.md).

## What was checked

- Gradle assembled the debug, instrumentation and optimized release builds. An initial Gradle worker connection timed out. The full build passed on a repeat run. Lint reported two warnings in each configuration and no errors.
- The downloadable APK passed Android signature verification and 16 KiB ZIP alignment. The repository contains no signing key. To check the download, run `sha256sum -c SHA256SUMS` in the downloads directory.
- The debug and release unit suites each ran 70 tests. They cover profile validation, note and file rules, session refresh, and rejection of unrelated, expired, duplicate or mismatched sign-in links. The authentication responses in these tests are simulated.
- The Android 9 debug walkthrough in 0.5.0 visited the home screen, tasks, calendar, files and note editor, then switched tabs 24 times. The seven screenshots and the sped-up recording in this branch use sample data. The [walkthrough](docs/ANDROID-VERIFICATION.md) is reproducible.
- The 0.5.0 release driver completed three personal-space rounds. Its fourth round tried to reselect Home when it was already active. The updated driver visits Tasks first so it can check an actual transition back to Home. The original failure is retained in the test record.
- Database checks covered owner restrictions, anonymous access and private storage. These checks cannot establish that an owner has received an email or completed a sign-in.

## Before relying on the app

Check email delivery, initial sign-in, refresh after the app restarts, two-device edits, file transfers and sign-out on a real device. A successful emulator run cannot establish frame rate, battery use or stability on a phone. Keep another copy of important files. Personal space needs a network connection.

A test certificate cannot provide stable Android updates. Back up local work before replacing a build that used a different certificate. Keep production signing material outside this repository.

The team client still needs a compatible HTTPS server. Collaborative Office, App Links and push require deployment-specific configuration and separate verification. See the [release checklist](docs/RELEASE_CHECKLIST.md) and [known limitations](docs/KNOWN_LIMITATIONS.md).
