# Known limitations

## Personal space

Personal mode is online only. Verify sign-in, refresh, file transfer and logout on your own isolated test project before entrusting it with private work. See [setup and limits](PERSONAL.md).

## Team workspace

* This client offers a subset of the server catalog. It uses a single active workspace, has no persistent offline document store and cannot reconcile offline edits. Finish any in-progress work before removing an account. Newly granted operations may require reopening the workspace.
* Browser login and the embedded Office client need a production-like HTTPS deployment with frontend assets. The test fixture exercises server APIs using synthetic consent. A server-issued grant alone does not prove typing, saving, PDF behavior or recovery on Android.
* Background upload is limited to one file. The worker can resume from an acknowledged offset. The source must remain available and unchanged. A 1,179,648-byte round trip passed in the emulated document picker. Very large jobs, provider failure, background limits, device restart and cancellation timing still need testing. Downloads are foreground-only.
* Firebase Messaging is integrated but the build has no project configuration. Push delivery, lock-screen behavior, provider preview controls, refresh and routing require real device qualification. Device-only chat dictation needs Android 12+, a local speech engine, permission and server policy. No server or vendor speech fallback is offered.
* The Android interface uses English. Locale-specific formatting is limited to selected dates. Screen-reader order, keyboard navigation, 200% type, RTL, tablet and foldable behavior, older WebViews and sustained display performance have no release qualification.

## Device boundary

See [the verification record](../TASK_STATE.md) for exact coverage of this build. The older device results below are historical. The driver uses Android UiAutomation on a dedicated AOSP emulator. Its separate package does not add any permissions or debug access to the release app.

### Previous build

The 0.3.0 debug build was verified on one TinyDroid Android 11 guest. Its constrained software execution produced visible pauses and skipped frames. The device timings include ADB polling, virtual CPU overhead and concurrent server and build activity. There is no phone frame budget or startup SLA claim. We observed successful app-side rotation and process restart. A forced app stop is not a physical power cycle or battery restriction. ADB reverse removal tests reachability without simulating actual cellular handover. Direct JSON and concurrency tests do not establish visual smoothness with a large list. Details are in the private evidence index.
