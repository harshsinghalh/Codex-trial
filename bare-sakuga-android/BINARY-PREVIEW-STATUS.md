# Bare x Sakuga - signed ARM64 binary previews (15 December 2026)

**These are NOT the completed Bare x Sakuga UI designs.** The full native Chromium source build is still waiting for a large self-hosted runner. This GitHub-hosted test pipeline produced two separately signed APK files from the **checksum-verified official Bare Browser 2.0.10 ARM64 APK**.

## Verified artifacts

[GitHub Actions binary preview run #49529230970](https://github.com/harshsinghalh/Codex-trial/actions/runs/49529230970), completed successfully.

| Edition | SHA-256 | GitHub artifact |
| --- | --- | --- |
| Glass launcher preview | `579d5f6f2303d1506e10f0ec55f20616ca1607c897e2ed60db0b648876443611` | [Glass APK artifact](https://github.com/harshsinghalh/Codex-trial/actions/runs/49529230970/artifacts/16872553238) |
| Original Sakuga launcher preview | `41f19cd03a287751ee33032fcfc79668a5e3b9eea86ac128ba76622e5c162726` | [Original APK artifact](https://github.com/harshsinghalh/Codex-trial/actions/runs/49529230970/artifacts/16873720338) |

Both are ~311 MB, contain `classes.dex` and original ARM64 Chromium libraries, and passed Android APK Signature Scheme v3 verification plus 16 KiB ZIP alignment. The workflow verified that AndroidManifest.xml is identical to official Bare, and the DEX/ARM64 entries have unchanged lengths and CRCs.

The **only Android launcher UI changes** are 25 processed icon bitmap resources in each edition. There is a text notice under APK assets. In-browser controls, genuine backdrop refraction, draggable toolbar actions and the 30 native Sakuga components are NOT implemented by these binary previews.

## Installation and signing warning

- Android package ID is still **`org.barebrowser`** for *both* APKs, version 2.0.10.
- Neither is signed by the original Bare developer. They **cannot update** an official Bare installation. Android installation will reject a signature conflict.
- Do **not** uninstall official Bare without first safely backing up data, including tabs, bookmarks, profile files and extensions. Uninstalling an app normally deletes its data.
- The two previews from **this same GitHub run** use the same ephemeral test signing key and can replace each other subject to Android version-code rules. Subsequent runs will not share the key.
- These have **NOT** been physically tested for startup or browsing on ColorOS 13 or any other phone. Prefer a spare or test device and do not treat these builds as a secure browser release.
- GitHub Actions artifacts expire after 3 days, so save a copy if testing is needed.

## Outstanding work

To deliver the requested real Glass+Sakuga and Original Sakuga browser apps, the pinned Chromium 158 checkout must be compiled from source with the native overlays, tested on Android 13/ColorOS 13, and signed and released with a persistent independent key. The associated full build workflow still needs a Linux x64 runner with at least **32 GB RAM and approximately 100 GB free disk**; no such runner is currently connected.

The binary preview run does **not** satisfy that completion gate.
