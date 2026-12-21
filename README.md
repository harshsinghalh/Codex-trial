# VoxAegis

VoxAegis filters selected words in live audio, voice recordings and screen recordings. These native Android and Windows prototypes share a local Java audio engine. Speech stays on the device. They use the small English Vosk model and need no paid API, sign-in or model download after installation.

## Downloads

The build workflow places the two packages in [downloads](downloads) after both verification jobs pass.

- [Android test APK](https://github.com/harshsinghalh/Codex-trial/raw/refs/heads/voxaegis/downloads/VoxAegis.apk) for Android 10 or later. Supports arm64-v8a, armeabi-v7a and x86_64. Each CI build uses a new debug signing key. Updating a previously installed test APK may require removing the old installation.
- [Windows x64 installer](https://github.com/harshsinghalh/Codex-trial/raw/refs/heads/voxaegis/downloads/VoxAegis.exe) for Windows 10 or 11. Java is included. The installer is unsigned and Windows may display an unknown publisher warning.
- [SHA-256 checksums](downloads/SHA256SUMS) and [workflow runs](https://github.com/harshsinghalh/Codex-trial/actions/workflows/voxaegis.yml?query=branch%3Avoxaegis).

## Use the filter

Choose **Live**, **Voice** or **Screen**. Edit the English word list and start at the default 2.4 second delay. Wait until the recording timer appears. Stop to finish the queued audio before opening the saved recording.

- **Live** plays the filtered microphone through the selected Windows output or Android media route and saves a filtered WAV. Use headphones to avoid feedback. On Windows, send audio to a virtual cable and choose the cable's receiving end as the microphone in OBS. Disable direct microphone capture in OBS to avoid leaking unfiltered audio. Delay the picture to match, then calibrate with a clap. The app does not install a virtual microphone.
- **Voice** saves a mono, 16 kHz PCM WAV. The mute button silences output, including the recording. On Windows, M is the shortcut while the app has focus.
- **Screen on Android** uses the system screen-sharing dialog. Choose microphone or permitted app playback in Settings. Android can exclude protected screens or audio. Only the filtered audio is encoded into the MP4 when you stop. Stop from the app or its notification. If MP4 assembly fails, check Downloads for the filtered WAV.
- **Screen on Windows** records the primary display and selected audio input to an AVI with MJPEG video and PCM audio. It uses up to 1280 × 720 at 12.5 fps. The single-file limit is approximately 1.9 GB.
- Android stores recordings in `Downloads/VoxAegis`. Windows stores them in `%USERPROFILE%\VoxAegis`.

## Behavior and limits

The recognizer emits word times. The filter estimates both sound transitions separately using energy, changes in high-frequency content, and zero crossings. It applies 5 ms fades to a silent middle and preserves samples outside that region. A late match cannot change samples already played. Choose a 3.6 second delay for more processing time. Use 1.2 seconds only after testing on your device.

Recognition can miss words, produce false matches or misplace a cut. The late counter only covers words the recognizer identifies. A new word must be in the model's vocabulary. Test the actual recording and streaming path before relying on it. Android playback is local monitoring. This app does not reroute other apps' microphones or broadcast directly to a streaming platform.

## Build

Use JDK 17 and Python 3 on a clean checkout of the `voxaegis` branch. The [CI workflow](.github/workflows/voxaegis.yml) runs the shared audio tests, then builds and checks both platforms. The tools download pinned dependencies and a test clip.

- On Linux, run `bash ci/test.sh` for the native speech fixture and DSP tests.
- For Android, use Gradle 8.10.2 and Android SDK 35. Run `bash ci/android.sh` in a fresh checkout.
- For Windows, install Inno Setup 6 and use PowerShell 7 to run `./ci/windows.ps1`. Set RUNNER_TEMP to a temporary directory for the installer check.

These are native implementations of the VoxAegis recording and live filtering workflow. The earlier browser editor, Spanish model, OBS browser relay and WHIP transport are separate from this source tree.

[Third-party dependencies](NOTICE.md)
