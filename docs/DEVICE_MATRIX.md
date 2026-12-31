# Device test plan

These are test targets. For completed runs and remaining limits, see [the build record](../TASK_STATE.md).

| Target | Package | What the run can establish |
| --- | --- | --- |
| Android 9 AOSP x86_64, API 28 | Optimized test APK | Lower API boundary, scripted appearance interaction, restart, local HTTP denial, accessibility scaling, randomized input |
| Android 11 TinyDroid 0.11.5, API 30 | Debug | Native sign-in UI, PKCE with synthetic consent, permissions-filtered tabs and real server data, appearance fallback and visual captures |
| Android 12 AOSP x86_64, API 31 | Optimized test APK | RenderEffect and layer path, navigation, appearance and process stability on an emulated GPU |
| Android 12 AOSP, API 31 | Debug | Inspect the app-rendered appearance in a signed-out studio with the privacy flag absent in this variant |
| JVM on JDK 21 | Both unit-test configurations | Storage parsers, authentication boundaries, transfer logic, errors, accessibility preference overrides, RTL drag math, pin permutations |
| Node 24 and the client JVM | Synthetic server | Contract, OAuth, file permission, concurrency and transfer cases on the pinned server |
| Physical phones, current Android, foldables and tablets | Required before distribution | OEM rendering and haptics, 120 Hz frame budget, battery, input devices, biometrics, device services, real notification delivery, account lifecycle |

## Review before distribution

Verify the final approved app identity, host and signing certificate together. Exercise browser login and logout, offline relaunch, App Links, Office document loading, collaborative save, session expiry, downloads and uploads through actual providers. Verify the Android accessibility tree with TalkBack and keyboard navigation. Check font scaling, RTL and a device with reduced animations. Recheck memory and slow frames on production hardware. A single automation pass at two font sizes does not qualify the whole app for accessibility.

Use synthetic accounts for screenshots. Do not capture a personal project file, sign-in message or session.
